package com.wearbuddy.nxym.data

import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Stateful phone authentication; account validation is independent of conversation loading. */
class NativeLogin(private val settings: CloudSettings) {

    /** 本次登录会话的 `session_state`。 */
    private var sessionState: String? = null
    private var loginPhone: String? = null
    private var tokenDialect = true

    class SecurityVerificationRequired(val pageUrl: String) : IllegalStateException("请完成官方安全验证")

    private fun checkSecurity(json: JSONObject?) {
        if (json?.optString("status") in setOf("captcha_required", "oneid_required", "confirm_bind", "mfa_required") ||
            json?.optString("error") in setOf("captcha_required", "mfa_required")) {
            val candidate = json?.optString("verification_url").orEmpty().ifBlank { json?.optString("auth_url").orEmpty() }
            val url = runCatching { URL(candidate) }.getOrNull()
            val host = URL(base()).host
            throw SecurityVerificationRequired(if (url?.protocol == "https" && url.host == host) candidate else settings.loginPageUrl())
        }
    }

    fun completeWebLogin(phone: String): Boolean {
        settings.cookies.reloadFromDisk()
        if (!verify()) return false
        settings.saveSession(account = phone)
        return true
    }

    /**
     * 第 1~2 步：建登录会话并发短信验证码。
     *
     * @return 重发倒计时秒数；若 Keycloak SSO 仍有效、无需短信即可换到新会话，
     *   直接完成登录并返回 [ALREADY_SIGNED_IN]。
     */
    fun sendCode(phone: String): Int {
        if (loginPhone != phone) {
            sessionState = null
            loginPhone = phone
        }
        val state = sessionState ?: createAuthSession().also { sessionState = it }

        val payload = JSONObject()
            .put(if (tokenDialect) "state_token" else "session_state", state)
            .put(if (tokenDialect) "mobile" else "phone", phoneNumber(phone))
            .toString()
        val res = call("POST", authV2(SMS_PATH), payload, follow = true, jsonLike = true)
        val json = runCatching { JSONObject(res.body) }.getOrNull()
            ?: throw IllegalStateException("验证码发送失败，请稍后重试")

        checkSecurity(json)
        when (json.optString("status")) {
            "ok" -> return json.optInt("retry_after", DEFAULT_COOLDOWN)
                .takeIf { it > 0 } ?: DEFAULT_COOLDOWN

            "cooldown" -> throw IllegalStateException(
                "发送过于频繁，请 " + json.optInt("retry_after", DEFAULT_COOLDOWN) + " 秒后再试"
            )

        }
        if (json.optString("error") == "invalid_session") sessionState = null
        throw IllegalStateException(smsErrorText(json))
    }

    /**
     * 第 3~5 步：提交验证码 → 签发 code → 换会话 → 校验并保存。
     * 必须在 [sendCode] 之后调用（依赖同一次登录会话）。
     */
    fun submit(phone: String, code: String): String {
        check(phone == loginPhone) { "手机号已变化，请重新获取验证码" }
        val state = sessionState ?: throw IllegalStateException("请先获取验证码")

        val payload = JSONObject()
            .put(if (tokenDialect) "state_token" else "session_state", state)
            .put(if (tokenDialect) "mobile" else "phone", phoneNumber(phone))
            .put(if (tokenDialect) "code" else "sms_code", code.trim())
            .put("skip_enterprise", true)
            .toString()
        val res = call("POST", authV2(PHONE_VERIFY_PATH), payload, follow = true, jsonLike = true)
        val json = runCatching { JSONObject(res.body) }.getOrNull()

        // 官方前端的成功状态是 ready_to_login（带 ticket，还带 nickname）。
        checkSecurity(json)
        val status = json?.optString("status").orEmpty()
        when (status) {
            "ready_to_login" -> Unit
            "oneid_required" -> throw IllegalStateException("该账号需要企业身份验证，请改用官方页面登录")
            "confirm_bind" -> throw IllegalStateException("该手机号需要确认绑定，请改用官方页面登录")
            else -> throw IllegalStateException(verifyErrorText(json, res.status))
        }
        val ticket = json?.optString("ticket").orEmpty()
        if (ticket.isBlank()) throw IllegalStateException("登录票据缺失，请重新获取验证码")
        // 顺手把云端返回的昵称记下来，设置页资料卡展示用。
        val nickname = json?.optString("nickname").orEmpty()

        // finalize 直接签发 OIDC authorization code
        val finalizeUrl = authV2(FINALIZE_PATH) + "?ticket=" + enc(ticket) +
            "&response_type=token&" + (if (tokenDialect) "state_token=" else "session_state=") + enc(state)
        val result = call("GET", finalizeUrl, null, follow = true, jsonLike = true)
        val finalized = JSONObject(result.body)
        checkSecurity(finalized)
        check(result.status in 200..299) { "换取业务令牌失败，请重新登录" }
        val authCode = finalized.optString("code")
        val accessToken = finalized.optString("access_token")
        check(accessToken.isNotBlank() || authCode.isNotBlank()) { "服务器未返回业务令牌，请重新登录" }
        if (accessToken.isNotBlank()) settings.saveTokens(finalized)
        if (authCode.isNotBlank()) shortSession(authCode)

        // 官方页面在非企微场景下不调 short-session，而是「由后续拉账号列表补种登录态」
        if (!verify()) {
            bootstrapConsoleSession()
            if (!verify()) throw IllegalStateException("登录未生效，请稍后重试")
        }

        settings.saveSession(account = phone, nickname = nickname)
        return phone
    }

    /**
     * 静默续期：不需要验证码。网关会话过期或被顶掉后，只要 Keycloak 的 SSO cookie
     * 还有效，就能重走一次 OIDC 拿新的 `session`。
     */
    fun renew(): Boolean = synchronized(settings.cookies) {
        if (settings.refreshToken.isNotBlank()) {
            val refreshed = runCatching {
                val response = call("POST", base() + "/v2/plugin/auth/token/refresh", "{}", follow = false, jsonLike = true,
                    refreshToken = settings.refreshToken)
                if (response.status !in 200..299) return@runCatching false
                val root = JSONObject(response.body)
                val data = root.optJSONObject("data") ?: root
                settings.saveTokens(data)
                verify()
            }.getOrDefault(false)
            if (refreshed) return@synchronized true
        }
        runCatching { bootstrapConsoleSession() && verify() }.getOrDefault(false)
    }

    // ---------- auth-v2 ----------

    /** 建登录会话：`GET {de}/phone/login?platform=web` → `{session_state}`。 */
    private fun createAuthSession(): String {
        val url = authV2(PHONE_LOGIN_PATH) + "?platform=" + PLATFORM
        val res = call("GET", url, null, follow = true, jsonLike = true)
        val json = runCatching { JSONObject(res.body) }.getOrNull()
        checkSecurity(json)
        tokenDialect = !json?.optString("state_token").isNullOrBlank()
        val state = json?.optString(if (tokenDialect) "state_token" else "session_state")
        if (state.isNullOrBlank()) throw IllegalStateException("无法发起登录，请检查网络后重试")
        return state
    }

    /** 拿 code 换会话 cookie。 */
    private fun shortSession(authCode: String) {
        val payload = JSONObject()
            .put("code", authCode)
            .put("issuer", base() + ISSUER_PATH)
            .put("redirect_uri", base() + CALLBACK_PATH)
            .toString()
        call("POST", authV2(SHORT_SESSION_PATH), payload, follow = true, jsonLike = true)
    }

    /**
     * 用 SSO 静默走一遍 OIDC，让网关把 `session` 种下来。
     * 关键：先丢掉失效的网关会话——实测网关只在完全没有 `session` / `session_2` 时
     * 才把入口 302 到 Keycloak。
     */
    private fun bootstrapConsoleSession(): Boolean = runCatching {
        settings.cookies.dropGatewaySession()
        val boot = call("GET", base() + OIDC_ENTRY, null, follow = false)
        val authUrl = boot.location
        if (authUrl.isNullOrBlank()) return@runCatching false
        call("GET", absolute(authUrl), null, follow = true)
        true
    }.getOrDefault(false)

    /** Validate the real account independently of conversation availability. */
    private fun verify(): Boolean {
        val res = call("GET", base() + SESSION_PROBE_PATH, null, follow = true)
        val envelope = runCatching { JSONObject(res.body).optInt("code", -1) }.getOrDefault(-1)
        val data = runCatching { JSONObject(res.body).optJSONObject("data") }.getOrNull()
        val accounts = data?.optJSONArray("accounts")
        return res.status in 200..299 && envelope == 0 && accounts != null && accounts.length() > 0
    }

    /** 把短信通道的真实原因翻译成人话。 */
    private fun smsErrorText(json: JSONObject): String {
        val error = json.optString("error")
        val desc = json.optString("error_description")
        return when {
            desc.contains("PhoneNumberDailyLimit", ignoreCase = true) ->
                "该号码今日验证码次数已达上限，请明天再试"

            desc.contains("MinuteLimit", ignoreCase = true) ||
                desc.contains("ThirtySecondLimit", ignoreCase = true) ||
                desc.contains("SecondLimit", ignoreCase = true) -> "发送过于频繁，请稍后再试"

            error == "invalid_request" -> "手机号不可用，请检查后重试"
            error == "invalid_session" -> "登录会话已失效，请重新获取验证码"
            error == "account_unavailable" -> "该账号暂不可用，请更换手机号"
            desc.isNotBlank() -> "短信发送失败：$desc"
            error.isNotBlank() -> "短信发送失败（$error）"
            else -> "验证码发送失败，请稍后重试"
        }
    }

    /** 校验阶段的错误。 */
    private fun verifyErrorText(json: JSONObject?, status: Int): String {
        val error = json?.optString("error").orEmpty()
        val errno = json?.optString("errno").orEmpty()
        val desc = json?.optString("error_description").orEmpty()
        return when {
            error == "invalid_grant" || errno == "invalid_sms_code" -> "验证码错误或已失效，请重新输入"
            error == "invalid_session" || errno == "invalid_session" -> "登录会话已失效，请重新获取验证码"
            error == "account_unavailable" || errno == "account_unavailable" -> "该账号暂不可用，请更换手机号"
            desc.isNotBlank() -> "验证码校验失败（$desc）"
            errno.isNotBlank() -> "验证码校验失败（$errno）"
            error.isNotBlank() -> "验证码校验失败（$error）"
            json != null && json.optString("status").isNotBlank() ->
                "验证码校验失败（HTTP $status，status=${json.optString("status")}）"

            else -> "验证码校验失败（HTTP $status，响应无法解析）"
        }
    }

    private fun authV2(path: String) = base() + AUTH_V2 + path

    /** 统一加区号，与服务端一致（中国大陆 +86）。 */
    private fun phoneNumber(phone: String): String = "+86" + phone.trim().filter { it.isDigit() }

    // ---------- 内部：HTTP ----------

    private class Response(val status: Int, val location: String?, val body: String)

    private fun call(
        method: String,
        url: String,
        body: String?,
        follow: Boolean,
        jsonLike: Boolean = false,
        refreshToken: String? = null
    ): Response {
        var target = url
        var verb = method
        var payload = body
        var hops = 0

        while (true) {
            val conn = (URL(target).openConnection() as HttpURLConnection).apply {
                requestMethod = verb
                instanceFollowRedirects = false
                connectTimeout = CONNECT_TIMEOUT
                readTimeout = READ_TIMEOUT
                setRequestProperty("User-Agent", settings.userAgent)
                if (URL(target).host == URL(base()).host) {
                    if (settings.accessToken.isNotBlank()) setRequestProperty("Authorization", "Bearer ${settings.accessToken}")
                    refreshToken?.let { setRequestProperty("X-Refresh-Token", it); setRequestProperty("X-Auth-Refresh-Source", "plugin") }
                }
                setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9")
                if (jsonLike) {
                    setRequestProperty("Referer", settings.loginPageUrl())
                    setRequestProperty("Origin", originOf(base()))
                    setRequestProperty("Accept", "application/json, text/plain, */*")
                } else {
                    setRequestProperty("Referer", "${base()}/")
                    setRequestProperty("Accept", "text/html, application/json, */*")
                }
                settings.cookies.header(target)?.let { setRequestProperty("Cookie", it) }
                if (payload != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                }
            }
            val status: Int
            val text: String
            val location: String?
            try {
                if (payload != null) conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                status = conn.responseCode
                conn.headerFields?.let { settings.cookies.absorb(it, target) }
                location = conn.getHeaderField("Location")
                val stream = if (status in 200..299) conn.inputStream else conn.errorStream
                text = stream?.let { s ->
                    BufferedReader(InputStreamReader(s, Charsets.UTF_8)).use { it.readText() }
                }.orEmpty()
            } finally {
                conn.disconnect()
            }

            val redirect = status == 301 || status == 302 || status == 303 || status == 307 || status == 308
            if (!redirect || location.isNullOrBlank()) return Response(status, location, text)
            hops++
            if (!follow || hops > MAX_HOPS) return Response(status, location, text)

            if (status == 303 || (status == 302 && verb == "POST")) {
                verb = "GET"
                payload = null
            }
            target = URL(URL(target), location).toString()
        }
    }

    private fun base() = settings.baseUrl.trimEnd('/').ifBlank { CloudSettings.DEFAULT_BASE_URL }

    private fun absolute(url: String): String = when {
        url.startsWith("http://") || url.startsWith("https://") -> url
        url.startsWith("/") -> base() + url
        else -> "${base()}/$url"
    }

    private fun originOf(url: String): String = runCatching {
        val u = URL(url)
        buildString {
            append(u.protocol).append("://").append(u.host)
            if (u.port > 0) append(':').append(u.port)
        }
    }.getOrDefault(url.trimEnd('/'))

    private fun enc(raw: String) = URLEncoder.encode(raw, "UTF-8")

    companion object {
        /** [sendCode] 的返回值：SSO 仍有效，已在无短信的情况下换到新会话。 */
        const val ALREADY_SIGNED_IN = 0

        private const val OIDC_ENTRY = "/console/accounts"
        private const val SESSION_PROBE_PATH = "/console/accounts"

        private const val AUTH_V2 = "/auth-v2/realms/copilot/signin"
        private const val PHONE_LOGIN_PATH = "/phone/login"
        private const val SMS_PATH = "/phone/sms"
        private const val PHONE_VERIFY_PATH = "/phone/verify"
        private const val FINALIZE_PATH = "/finalize"
        private const val SHORT_SESSION_PATH = "/session"

        private const val PLATFORM = "web"
        private const val ISSUER_PATH = "/auth/realms/copilot"
        private const val CALLBACK_PATH = "/app"

        private const val DEFAULT_COOLDOWN = 60
        private const val CONNECT_TIMEOUT = 10_000
        private const val READ_TIMEOUT = 20_000
        private const val MAX_HOPS = 8
    }
}
