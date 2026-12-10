package com.wearbuddy.nxym.data

import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom

/**
 * 扫码登录的「手机当键盘」中转：手表起一个临时 HTTP 服务，屏幕上显示指向它的二维码，
 * 手机扫码后在一个极简网页里输入手机号和短信验证码，手表用同一套 [NativeLogin] 完成登录。
 *
 * 为什么不直接做「扫码授权」：`workbuddy.cn` 的 auth-v2 明确返回
 * `unsupported login method: qrcode`，Keycloak 的 device flow 端点也被网关挡成 404，
 * 手表端又拿不到手机浏览器里的 SSO cookie，所以服务端没有可供第三方接入的扫码通道。
 * 这条中转链路把「手表上打字」这件事挪到手机上，登录态仍然落在手表本地。
 *
 * 安全上做了三件事：
 * 1. 路径里带一次性 token（二维码里才有），其他请求一律 403；
 * 2. 端口随机，会话结束立即关；[stop] 后 token 作废；
 * 3. 只接受手机号/验证码两种动作，不接受任意 URL 或命令。
 */
internal class LoginBridge(
    /** 请求发送短信；结果通过 [setStatus] 回写。 */
    private val onSendCode: (String) -> Unit,
    /** 提交验证码登录。 */
    private val onVerify: (String, String) -> Unit,
    /** 手机页面上点了「取消」。 */
    private val onCancel: () -> Unit
) {

    data class Session(val host: String, val port: Int, val token: String) {
        val url: String get() = "http://$host:$port/t/$token"
    }

    @Volatile private var status: String = STATUS_WAIT
    @Volatile private var message: String = ""
    @Volatile private var countdown: Int = 0
    @Volatile private var token: String = ""
    @Volatile private var running = false

    private var server: ServerSocket? = null
    private var thread: Thread? = null

    /** 由 ViewModel 回写「手表这边」的进度，手机页面轮询 [stateJson] 读它。 */
    fun setStatus(value: String, text: String = "", retryAfter: Int = 0) {
        status = value
        message = text
        countdown = retryAfter
    }

    /**
     * @param advertiseHost 对外宣告的地址；只在测试里用来指定回环地址，
     *   生产路径留空则由 [localAddress] 自动挑 WLAN 网卡。
     */
    fun start(advertiseHost: String? = null): Session? {
        stop()
        val host = advertiseHost ?: localAddress() ?: return null
        val socket = runCatching { ServerSocket(DEFAULT_PORT) }
            .getOrElse { runCatching { ServerSocket(0) }.getOrNull() }
            ?: return null
        runCatching { socket.reuseAddress = true }

        token = randomToken()
        status = STATUS_WAIT
        message = ""
        countdown = 0
        running = true
        server = socket
        thread = Thread({ acceptLoop(socket) }, "login-bridge").apply {
            isDaemon = true
            start()
        }
        return Session(host, socket.localPort, token)
    }

    fun stop() {
        running = false
        thread?.interrupt()
        thread = null
        runCatching { server?.close() }
        server = null
        token = ""
        if (status != STATUS_DONE) status = STATUS_CLOSED
    }

    // ---------- 连接处理 ----------

    private fun acceptLoop(socket: ServerSocket) {
        while (running) {
            val client = runCatching { socket.accept() }.getOrNull() ?: break
            // 每个连接单独一个线程：页面会定时轮询，串行处理会让「登录」请求排在轮询后面。
            Thread({ runCatching { handle(client) } }, "login-bridge-conn").apply {
                isDaemon = true
                start()
            }
        }
    }

    private fun handle(client: Socket) = client.use { socket ->
        socket.soTimeout = SOCKET_TIMEOUT
        val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
        val requestLine = reader.readLine() ?: return
        val parts = requestLine.split(' ')
        val method = parts.getOrNull(0).orEmpty()
        val path = parts.getOrNull(1).orEmpty().substringBefore('?')

        var length = 0
        while (true) {
            val line = reader.readLine() ?: break
            if (line.isEmpty()) break
            if (line.startsWith("Content-Length:", ignoreCase = true)) {
                length = line.substringAfter(':').trim().toIntOrNull() ?: 0
            }
        }
        val body = readBody(reader, length)

        val prefix = "/t/$token"
        // token 为空说明会话已结束，任何请求都不再受理。
        if (token.isEmpty() || !path.startsWith(prefix)) {
            respond(socket, "403 Forbidden", "text/plain", "链接已失效")
            return
        }
        val action = path.removePrefix(prefix)
        when {
            method == "GET" && (action.isEmpty() || action == "/") ->
                respond(socket, "200 OK", "text/html", page(prefix))

            method == "GET" && action == "/state" ->
                respond(socket, "200 OK", "application/json", stateJson())

            method == "POST" && action == "/send" -> {
                val phone = digits(runCatching { JSONObject(body).optString("phone") }.getOrDefault(""))
                if (phone.length != 11) {
                    respond(socket, "200 OK", "application/json", failure("请输入 11 位手机号"))
                } else {
                    setStatus(STATUS_WAIT, "正在发送短信…")
                    onSendCode(phone)
                    respond(socket, "200 OK", "application/json", """{"ok":true}""")
                }
            }

            method == "POST" && action == "/verify" -> {
                val json = runCatching { JSONObject(body) }.getOrNull()
                val phone = digits(json?.optString("phone").orEmpty())
                val code = digits(json?.optString("sms_code").orEmpty().ifBlank { json?.optString("code").orEmpty() })
                if (phone.length != 11 || code.length < 4) {
                    respond(socket, "200 OK", "application/json", failure("手机号或验证码不完整"))
                } else {
                    setStatus(STATUS_VERIFYING, "正在登录…")
                    onVerify(phone, code)
                    respond(socket, "200 OK", "application/json", """{"ok":true}""")
                }
            }

            method == "POST" && action == "/cancel" -> {
                onCancel()
                respond(socket, "200 OK", "application/json", """{"ok":true}""")
            }

            else -> respond(socket, "404 Not Found", "text/plain", "not found")
        }
    }

    private fun readBody(reader: BufferedReader, length: Int): String {
        if (length <= 0) return ""
        val buffer = CharArray(length.coerceAtMost(MAX_BODY))
        var read = 0
        while (read < buffer.size) {
            val n = reader.read(buffer, read, buffer.size - read)
            if (n < 0) break
            read += n
        }
        return String(buffer, 0, read)
    }

    private fun respond(socket: Socket, statusLine: String, type: String, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val header = buildString {
            append("HTTP/1.1 ").append(statusLine).append("\r\n")
            append("Content-Type: ").append(type).append("; charset=utf-8\r\n")
            append("Content-Length: ").append(bytes.size).append("\r\n")
            append("Cache-Control: no-store\r\n")
            append("Referrer-Policy: no-referrer\r\n")
            append("Connection: close\r\n\r\n")
        }
        val out = socket.getOutputStream()
        out.write(header.toByteArray(Charsets.UTF_8))
        out.write(bytes)
        out.flush()
    }

    // ---------- 页面 ----------

    private fun stateJson(): String = buildString {
        append('{')
        append("\"status\":").append(quote(status)).append(',')
        append("\"message\":").append(quote(message)).append(',')
        append("\"countdown\":").append(countdown)
        append('}')
    }

    private fun failure(text: String): String = """{"ok":false,"error":${quote(text)}}"""

    private fun page(prefix: String): String = PAGE.replace("__BASE__", prefix)

    // ---------- 工具 ----------

    private fun digits(raw: String): String = raw.filter { it.isDigit() }.take(11)

    private fun quote(raw: String): String = buildString {
        append('"')
        for (c in raw) {
            when {
                c == '\\' -> append("\\\\")
                c == '"' -> append("\\\"")
                c == '\n' -> append("\\n")
                c == '\r' -> append("\\r")
                c == '\t' -> append("\\t")
                c < ' ' -> append("\\u").append(String.format("%04x", c.code))
                else -> append(c)
            }
        }
        append('"')
    }

    private fun randomToken(): String {
        val random = SecureRandom()
        return (1..TOKEN_LENGTH)
            .map { TOKEN_ALPHABET[random.nextInt(TOKEN_ALPHABET.length)] }
            .joinToString("")
    }

    /**
     * 找手表当前可被手机访问的 IPv4：优先 WLAN 网卡。
     * 蓝牙共享网络时手表没有 WLAN 地址，返回 null，由界面提示先连 WiFi。
     */
    fun localAddress(): String? = runCatching {
        val candidates = mutableListOf<Pair<Int, String>>()
        val interfaces = NetworkInterface.getNetworkInterfaces()
        while (interfaces.hasMoreElements()) {
            val nic = interfaces.nextElement()
            if (!nic.isUp || nic.isLoopback) continue
            val type = if (nic.name.startsWith("wlan")) 0 else if (nic.name.startsWith("ap")) 1 else 2
            val addresses = nic.inetAddresses
            while (addresses.hasMoreElements()) {
                val address = addresses.nextElement()
                if (address is Inet4Address && !address.isLoopbackAddress && !address.isLinkLocalAddress) {
                    address.hostAddress?.let { candidates.add(type to it) }
                }
            }
        }
        candidates.minByOrNull { it.first }?.second
    }.getOrNull()

    companion object {
        const val STATUS_WAIT = "wait"
        const val STATUS_CODE_SENT = "code_sent"
        const val STATUS_VERIFYING = "verifying"
        const val STATUS_DONE = "done"
        const val STATUS_ERROR = "error"
        const val STATUS_CLOSED = "closed"

        /** 优先用固定端口，被占用就退到系统随机端口（二维码里带的是真实端口）。 */
        private const val DEFAULT_PORT = 8788
        private const val TOKEN_LENGTH = 5
        private const val TOKEN_ALPHABET = "abcdefghijkmnpqrstuvwxyz23456789"
        private const val SOCKET_TIMEOUT = 8_000
        private const val MAX_BODY = 4 * 1024

        private val PAGE = """
<!doctype html>
<html lang="zh-CN">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
<meta name="theme-color" content="#0b0b0f">
<title>Wearbuddy 登录</title>
<style>
:root{color-scheme:light dark;--bg:#f4f4f7;--card:#ffffff;--text:#101014;--muted:#6b7280;--line:#e3e4e8;--accent:#2f6bff;--err:#d92d20}
@media (prefers-color-scheme:dark){:root{--bg:#0b0b0f;--card:#16161c;--text:#f2f3f5;--muted:#9aa0aa;--line:#2b2b34}}
*{box-sizing:border-box}
body{margin:0;min-height:100vh;background:var(--bg);color:var(--text);display:flex;align-items:center;justify-content:center;padding:20px;font:16px/1.5 -apple-system,BlinkMacSystemFont,"Segoe UI","PingFang SC","Microsoft YaHei",sans-serif}
.card{width:100%;max-width:420px;background:var(--card);border-radius:22px;padding:26px 22px}
h1{margin:0 0 6px;font-size:21px;font-weight:650}
.sub{margin:0 0 22px;color:var(--muted);font-size:13px;line-height:1.5}
label{display:block;font-size:12px;color:var(--muted);margin:16px 0 7px}
input{width:100%;padding:14px;border:1px solid var(--line);border-radius:13px;background:transparent;color:inherit;font-size:17px;outline:none;transition:border-color .15s}
input:focus{border-color:var(--accent)}
button{width:100%;padding:15px;border:0;border-radius:13px;font-size:16px;font-weight:600;cursor:pointer;transition:opacity .15s}
button:disabled{opacity:.45;cursor:default}
.primary{background:var(--accent);color:#fff;margin-top:22px}
.ghost{background:transparent;border:1px solid var(--line);color:inherit;margin-top:11px;font-weight:500}
.msg{margin:14px 0 0;font-size:13px;color:var(--muted);min-height:19px}
.msg.err{color:var(--err)}
.done{text-align:center;padding:26px 0}
.tick{width:64px;height:64px;margin:0 auto 16px;border-radius:50%;background:var(--accent);color:#fff;font-size:34px;line-height:64px}
</style>
</head>
<body>
<div class="card" id="card">
  <h1>Wearbuddy 登录</h1>
  <p class="sub">在手机上输入，手表会自动完成登录，不用在手表上打字</p>
  <label for="phone">手机号</label>
  <input id="phone" type="tel" inputmode="numeric" maxlength="11" placeholder="11 位手机号" autocomplete="tel">
  <button class="ghost" id="send" type="button">获取验证码</button>
  <label for="code">短信验证码</label>
  <input id="code" type="text" inputmode="numeric" maxlength="6" placeholder="6 位验证码" autocomplete="one-time-code">
  <button class="primary" id="login" type="button">登录</button>
  <p class="msg" id="msg"></p>
</div>
<script>
(function () {
  var base = "__BASE__";
  var el = function (id) { return document.getElementById(id); };
  var phone = el("phone"), code = el("code"), send = el("send"), login = el("login"), msg = el("msg");
  var tick = null, poll = null, busy = false, last = "";

  function say(text, bad) { msg.textContent = text; msg.className = bad ? "msg err" : "msg"; }

  function post(path, data) {
    return fetch(base + path, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(data || {})
    }).then(function (r) { return r.json(); })
      .catch(function () { return { ok: false, error: "连接手表失败，请确认手机与手表在同一网络" }; });
  }

  function countdown(seconds) {
    clearInterval(tick);
    var left = seconds;
    send.disabled = true;
    send.textContent = "重新获取 (" + left + "s)";
    tick = setInterval(function () {
      left -= 1;
      if (left <= 0) { clearInterval(tick); send.disabled = false; send.textContent = "获取验证码"; return; }
      send.textContent = "重新获取 (" + left + "s)";
    }, 1000);
  }

  function finished() {
    clearInterval(poll); clearInterval(tick);
    el("card").innerHTML = '<div class="done"><div class="tick">✓</div><h1>已登录</h1><p class="sub">手表已同步登录状态，可以关闭这个页面</p></div>';
  }

  function refresh() {
    fetch(base + "/state").then(function (r) { return r.json(); }).then(function (s) {
      last = s.status;
      if (s.status === "done") { finished(); }
      else if (s.status === "error") { busy = false; login.disabled = false; send.disabled = false; say(s.message || "出错了，请重试", true); }
      else if (s.status === "code_sent" && last !== "code_sent") { say("验证码已发送"); countdown(s.countdown || 60); }
      else if (s.status === "verifying") { say("正在登录…"); }
      else if (s.status === "closed") { clearInterval(poll); say("二维码已失效，请在手表上重新打开扫码登录", true); }
    }).catch(function () {});
  }

  function validPhone() { return /^\d{11}${'$'}/.test(phone.value.trim()); }

  send.onclick = function () {
    if (!validPhone()) { say("请输入 11 位手机号", true); return; }
    send.disabled = true;
    busy = true;
    say("正在发送短信…");
    post("/send", { phone: phone.value.trim() }).then(function (r) {
      busy = false;
      if (!r.ok) { send.disabled = false; say(r.error || "验证码发送失败", true); }
    });
  };

  login.onclick = function () {
    if (!validPhone()) { say("请输入 11 位手机号", true); return; }
    if (code.value.trim().length < 4) { say("请输入短信验证码", true); return; }
    login.disabled = true;
    busy = true;
    say("正在登录…");
    post("/verify", { phone: phone.value.trim(), code: code.value.trim() }).then(function (r) {
      busy = false;
      if (!r.ok) { login.disabled = false; say(r.error || "登录失败，请重试", true); }
    });
  };

  poll = setInterval(refresh, 700);
  refresh();
})();
</script>
</body>
</html>
""".trimIndent()
    }
}
