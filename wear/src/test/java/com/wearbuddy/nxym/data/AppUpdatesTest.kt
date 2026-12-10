package com.wearbuddy.nxym.data

import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject
import org.json.JSONArray
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.nio.file.Files
import java.io.File
import java.security.MessageDigest

class AppUpdatesTest {
    private fun release(tag: String = "v1.0.10") = JSONObject().put("tag_name", tag).put("body", "修复连接和更新")
        .put("assets", JSONArray().put(JSONObject().put("name", "Wearbuddy-$tag-release.apk")
            .put("browser_download_url", "https://github.com/huanzhanYS/Wearbuddy/releases/download/$tag/Wearbuddy-$tag-release.apk")
            .put("size", 3).put("digest", "sha256:" + "a".repeat(64))))
    @Test fun versionsAreComparedNumericallyAndIgnorePreviewAndDowngrades() {
        assertTrue(AppUpdates.isNewer("v1.0.10", "1.0.9"))
        for (v in listOf("1.0.9", "1.0.8", "v1.1.0-beta", "latest", "999999999999999999999999.0.0"))
            assertFalse(v, AppUpdates.isNewer(v, "1.0.9"))
        assertNull(AppUpdates.parseRelease(release().put("prerelease", true).toString(), "1.0.9"))
        assertNull(AppUpdates.parseRelease(release("v1.0.8").toString(), "1.0.9"))
    }
    @Test fun onlyOfficialReleaseApksWithChecksumsAreAccepted() {
        assertEquals("1.0.10", AppUpdates.parseRelease(release().toString(), "1.0.9")!!.version)
        for (field in listOf("name", "browser_download_url", "digest")) {
            val r = release()
            r.getJSONArray("assets").getJSONObject(0).put(field, "invalid")
            assertTrue(field, runCatching { AppUpdates.parseRelease(r.toString(), "1.0.9") }.isFailure)
        }
    }
    @Test fun downloadChecksIntegrityAndNeverLeavesPartialFilesAsApks() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val bytes = "real-apk-content".toByteArray()
        server.createContext("/app.apk") { it.sendResponseHeaders(200, bytes.size.toLong()); it.responseBody.use { out -> out.write(bytes) } }
        server.start()
        val dir = Files.createTempDirectory("wearbuddy-update-test").toFile()
        val target = File(dir, "app.apk")
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        val r = AppRelease("1.0.10", "notes", "http://127.0.0.1:${server.address.port}/app.apk", bytes.size.toLong(), hash)
        try {
            var progress = 0L
            AppUpdates.download(r, target, { progress = it }, {})
            assertArrayEquals(bytes, target.readBytes())
            assertEquals(bytes.size.toLong(), progress)
            // Repeating a valid download can replace a previous verified download.
            AppUpdates.download(r, target, {}, {})
            for (bad in listOf(r.copy(sha256 = "0".repeat(64)), r.copy(size = 100))) {
                assertTrue(runCatching { AppUpdates.download(bad, target, {}, {}) }.isFailure)
                assertFalse(File(dir, "app.apk.part").exists())
                assertArrayEquals(bytes, target.readBytes())
            }
            assertTrue(runCatching { AppUpdates.download(r, target, {}, { error("cancelled") }) }.isFailure)
            assertFalse(File(dir, "app.apk.part").exists())
        } finally { server.stop(0); dir.listFiles()?.forEach { it.delete() }; dir.delete() }
    }

    @Test fun dialogNotesDropInheritedSection() {
        val notes = """
            本版调整了安装流程。
            ## 继承（来自原版，未作改动）
            - 会话列表
            - 工作区浏览
            ## 更新（本版自行修改）
            - 华为手表自动冻结安装器
            - 积分明细
        """.trimIndent()
        val shown = AppUpdates.notesForDialog(notes)
        assertFalse(shown.contains("继承"))
        assertFalse(shown.contains("会话列表"))
        assertTrue(shown.contains("华为手表自动冻结安装器"))
        assertTrue(shown.contains("积分明细"))
        // 只有「继承」一节时退回全文，避免弹窗空白。
        val only = "## 继承（来自原版，未作改动）\n- 会话列表"
        assertEquals(only, AppUpdates.notesForDialog(only))
        // 英文标题同样过滤。
        assertFalse(AppUpdates.notesForDialog("## Inherited from upstream\n- x\n## Updated\n- y").contains("Inherited"))
        // 没有分节标题的旧说明原样返回。
        assertEquals("修复连接", AppUpdates.notesForDialog("修复连接"))
    }

    @Test fun fourPartVersionsAreSupported() {
        // 本项目使用 主.次.修订.构建 四段版本号，旧的三段版本仍要能正确比较。
        assertTrue(AppUpdates.isNewer("v1.0.0.1", "1.0.0"))
        assertTrue(AppUpdates.isNewer("v1.0.0.2", "1.0.0.1"))
        assertTrue(AppUpdates.isNewer("v1.0.1", "1.0.0.99"))
        assertFalse(AppUpdates.isNewer("v1.0.0.1", "1.0.0.1"))
        assertFalse(AppUpdates.isNewer("v1.0.0.1", "1.0.0.2"))
        // 缺失的段按 0 处理：1.0.0 == 1.0.0.0
        assertFalse(AppUpdates.isNewer("v1.0.0", "1.0.0.0"))
        assertFalse(AppUpdates.isNewer("v1.0.0.0", "1.0.0"))
        assertTrue(AppUpdates.isNewer("v1.0.1.0", "1.0.0.9"))
        // 解析发布信息时同样认四段
        assertEquals("1.0.0.7", AppUpdates.parseRelease(release("v1.0.0.7").toString(), "1.0.0.6")!!.version)
        assertNull(AppUpdates.parseRelease(release("v1.0.0.6").toString(), "1.0.0.6"))
    }
}
