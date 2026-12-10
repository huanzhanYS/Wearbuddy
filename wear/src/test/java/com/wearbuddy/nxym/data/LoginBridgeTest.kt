package com.wearbuddy.nxym.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.net.HttpURLConnection
import java.net.URL

/**
 * 扫码登录中转服务的链路测试：真起一个 ServerSocket，用 HTTP 客户端打过去，
 * 覆盖页面、状态、令牌校验和两个动作回调。
 *
 * 监听仍绑在 0.0.0.0，只是把「对外宣告的地址」换成回环，
 * 这样在只有 link-local 网卡的 CI 容器里也能跑通整条链路。
 */
class LoginBridgeTest {

    @Test
    fun `page state and actions work over http`() {
        val sent = mutableListOf<String>()
        val verified = mutableListOf<String>()
        val bridge = LoginBridge(
            onSendCode = { sent.add(it) },
            onVerify = { phone, code -> verified.add("$phone:$code") },
            onCancel = {}
        )
        val session = bridge.start("127.0.0.1")
        assumeTrue("无法启动本地监听端口", session != null)
        val live = session!!

        try {
            // 首页
            val page = request(live.url, "GET")
            assertEquals(200, page.first)
            assertTrue("页面里应嵌入本次会话的路径", page.second.contains("/t/${live.token}"))
            assertTrue(page.second.contains("<meta charset=\"utf-8\">"))
            assertTrue("二维码地址要替换掉占位符", !page.second.contains("__BASE__"))

            // 状态
            val state = request("${live.url}/state", "GET")
            assertEquals(200, state.first)
            assertTrue(state.second.contains("\"status\":\"wait\""))
            assertTrue(state.second.contains("\"countdown\":0"))

            // 令牌不对一律拒绝
            assertEquals(403, request("http://${live.host}:${live.port}/t/zzzzz", "GET").first)
            assertEquals(403, request("http://${live.host}:${live.port}/", "GET").first)

            // 发送验证码
            val send = request("${live.url}/send", "POST", """{"phone":"13800138000"}""")
            assertEquals(200, send.first)
            assertEquals(listOf("13800138000"), sent)

            // 手机号不合法时不触发动作
            val bad = request("${live.url}/send", "POST", """{"phone":"1380013"}""")
            assertEquals(200, bad.first)
            assertTrue(bad.second.contains("\"ok\":false"))
            assertEquals(1, sent.size)

            // 提交验证码
            val verify = request(
                "${live.url}/verify",
                "POST",
                """{"phone":"13800138000","code":"123456"}"""
            )
            assertEquals(200, verify.first)
            assertEquals(listOf("13800138000:123456"), verified)

            // 手表端回写进度后，手机能看到
            bridge.setStatus(LoginBridge.STATUS_CODE_SENT, "", 42)
            val sentState = request("${live.url}/state", "GET").second
            assertTrue(sentState.contains("\"status\":\"code_sent\""))
            assertTrue(sentState.contains("\"countdown\":42"))

            bridge.setStatus(LoginBridge.STATUS_DONE)
            assertTrue(request("${live.url}/state", "GET").second.contains("\"status\":\"done\""))
        } finally {
            bridge.stop()
        }
    }

    @Test
    fun `stopping the session invalidates the token`() {
        val bridge = LoginBridge({}, { _, _ -> }, {})
        val session = bridge.start("127.0.0.1")
        assumeTrue("无法启动本地监听端口", session != null)
        val live = session!!
        bridge.stop()
        // 端口已释放，再次请求要么被拒要么连不上，都不能再拿到页面。
        val outcome = runCatching { request(live.url, "GET") }
        assertTrue(
            "停止后不应再返回页面",
            outcome.isFailure || outcome.getOrNull()?.first != 200
        )
    }

    @Test
    fun `regenerating the code drops the old token`() {
        val bridge = LoginBridge({}, { _, _ -> }, {})
        val first = bridge.start("127.0.0.1")
        assumeTrue("无法启动本地监听端口", first != null)
        val old = first!!
        // 登录页上点「重新生成」= 先停掉旧会话，再起一个新的
        val second = bridge.start("127.0.0.1")
        assumeTrue("无法第二次启动监听端口", second != null)
        val fresh = second!!
        try {
            assertTrue("重新生成后令牌必须换新", fresh.token != old.token)
            assertEquals(200, request(fresh.url, "GET").first)
            // 旧二维码已经作废：要么端口换了连不上，要么被令牌校验挡回 403
            val stale = runCatching { request("http://${fresh.host}:${fresh.port}/t/${old.token}", "GET") }
            assertTrue(
                "旧令牌不应再能打开页面",
                stale.isFailure || stale.getOrNull()?.first != 200
            )
        } finally {
            bridge.stop()
        }
    }

    @Test
    fun `message escaping keeps json valid`() {
        val bridge = LoginBridge({}, { _, _ -> }, {})
        val session = bridge.start("127.0.0.1")
        assumeTrue("无法启动本地监听端口", session != null)
        val live = session!!
        try {
            bridge.setStatus(LoginBridge.STATUS_ERROR, """失败 "引号" \ 反斜杠""")
            val body = request("${live.url}/state", "GET").second
            // 引号和反斜杠都要被转义，否则前端 JSON.parse 会炸
            assertTrue(body.contains("\\\"引号\\\""))
            assertTrue(body.contains("\\\\"))
        } finally {
            bridge.stop()
        }
    }

    private fun request(url: String, method: String, body: String? = null): Pair<Int, String> {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 4_000
            readTimeout = 4_000
            instanceFollowRedirects = false
        }
        if (body != null) {
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        conn.disconnect()
        return code to text
    }
}
