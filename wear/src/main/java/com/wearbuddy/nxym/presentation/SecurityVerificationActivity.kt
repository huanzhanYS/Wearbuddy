package com.wearbuddy.nxym.presentation

import android.app.Activity
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebResourceRequest
import android.widget.Button
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import com.wearbuddy.nxym.data.CloudSettings
import java.net.URL

/** Official verification UI; the user completes the challenge in the app. */
class SecurityVerificationActivity : ComponentActivity() {
    private var web: WebView? = null
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val profile = intent.getStringExtra("profile") ?: return finish()
        val settings = CloudSettings(this, profile)
        val target = intent.getStringExtra("url") ?: return finish()
        val origin = URL(settings.baseUrl)
        val url = runCatching { URL(target) }.getOrNull() ?: return finish()
        if (url.protocol != "https" || url.host != origin.host) return finish()
        val manager = CookieManager.getInstance()
        // Never mix an old WebView account with this pending account.
        manager.removeAllCookies {
            settings.cookies.header(target)?.split("; ")?.forEach { manager.setCookie(target, "$it; Path=/; Secure") }
            runOnUiThread { openPage(settings, target) }
        }
    }
    private fun openPage(settings: CloudSettings, target: String) {
        val view = runCatching { WebView(this) }.getOrElse { finish(); return }
        web = view
        view.settings.javaScriptEnabled = true
        view.settings.domStorageEnabled = true
        view.settings.allowFileAccess = false
        view.settings.allowContentAccess = false
        view.settings.userAgentString = settings.userAgent
        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                return uri.scheme != "https" || !(uri.host == "www.workbuddy.cn" || uri.host?.endsWith(".workbuddy.cn") == true ||
                    uri.host == "turing.captcha.qcloud.com" || uri.host?.endsWith(".qq.com") == true)
            }
        }
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        layout.addView(view, LinearLayout.LayoutParams(-1, 0, 1f))
        layout.addView(Button(this).apply {
            text = "验证完成，继续登录"
            setOnClickListener {
                val manager = CookieManager.getInstance()
                for (path in listOf("/", "/console", "/auth-v2", "/auth", "/auth/realms/copilot", "/auth-v2/realms/copilot")) {
                    val url = settings.baseUrl.trimEnd('/') + path
                    manager.getCookie(url)?.split("; ")?.forEach {
                        settings.cookies.absorb(mapOf("Set-Cookie" to listOf("$it; Path=$path; Secure")), url)
                    }
                }
                manager.removeAllCookies(null)
                setResult(Activity.RESULT_OK)
                finish()
            }
        })
        setContentView(layout)
        view.loadUrl(target)
    }
    override fun onDestroy() { web?.destroy(); super.onDestroy() }
}
