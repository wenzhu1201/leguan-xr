package com.itemshop.app.platform

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.TextView

/**
 * 头显里打开闲鱼 / B站这类要登录、要输验证码的网页：用竖屏 9:19.5 的 2D 窗口 + 真 WebView，
 * 这样点得动、能弹输入法。以前贴 WebView 位图的面板点不进去，这条路作废。
 */
class WebActivity : Activity() {
    private val TAG = "ItemShop"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val url = intent?.getStringExtra("url").orEmpty()
        val label = intent?.getStringExtra("label").orEmpty().ifBlank { "网页" }
        Log.i(TAG, "网页窗口打开 $label $url")

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0A0F16"))
        }
        // 顶部一条：现在开的哪个站 + 关掉
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#14202C"))
            setPadding(dp(14), dp(10), dp(10), dp(10))
        }
        val title = TextView(this).apply {
            text = label
            setTextColor(Color.parseColor("#8CF0CE"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        }
        bar.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        // 万一这个站还是白屏，一键丢给系统浏览器（横屏也能登录，只是要自己转回来）
        val sys = TextView(this).apply {
            text = "系统浏览器"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            setBackgroundColor(Color.parseColor("#24405C"))
            setOnClickListener {
                runCatching {
                    startActivity(
                        Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }.onFailure { Log.w(TAG, "转系统浏览器失败: ${it.message}") }
            }
        }
        bar.addView(sys, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val close = TextView(this).apply {
            text = "✕ 关掉"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setPadding(dp(14), dp(6), dp(14), dp(6))
            setBackgroundColor(Color.parseColor("#6E2A2A"))
            setOnClickListener { finish() }
        }
        bar.addView(close, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val web = WebView(this)
        // 用一个「普通手机 Chrome」的身份，闲鱼会挡掉带 wv 的 WebView 内核，挡了就白屏
        val mobileUa = "Mozilla/5.0 (Linux; Android 12; PICO) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/120.0.0.0 Mobile Safari/537.36"
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            loadsImagesAutomatically = true
            useWideViewPort = true
            loadWithOverviewMode = false
            builtInZoomControls = false
            allowFileAccess = true
            javaScriptCanOpenWindowsAutomatically = true
            setSupportMultipleWindows(false)
            userAgentString = mobileUa
            if (android.os.Build.VERSION.SDK_INT >= 21) mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        }
        runCatching {
            android.webkit.CookieManager.getInstance().apply {
                setAcceptCookie(true)
                setAcceptThirdPartyCookies(web, true)
            }
        }
        web.webViewClient = object : WebViewClient() {
            override fun onPageStarted(v: WebView?, u: String?, f: android.graphics.Bitmap?) {
                Log.i(TAG, "网页开始加载 $u")
            }

            override fun onPageFinished(v: WebView?, u: String?) {
                Log.i(TAG, "网页加载完 $u 标题=${v?.title}")
            }

            override fun onReceivedError(
                v: WebView?, req: android.webkit.WebResourceRequest?, err: android.webkit.WebResourceError?,
            ) {
                Log.w(TAG, "网页出错 ${req?.url} ${err?.errorCode} ${err?.description}")
            }
        }
        web.webChromeClient = WebChromeClient()
        root.addView(web, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        setContentView(root)
        if (url.isNotBlank()) web.loadUrl(url) else Log.w(TAG, "网页窗口：网址是空的")
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
