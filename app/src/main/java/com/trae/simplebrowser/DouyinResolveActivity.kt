package com.trae.simplebrowser

import android.annotation.SuppressLint
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.trae.simplebrowser.core.DouyinLink

/** 抖音直链解析页（F-53）：内嵌 WebView 渲染抖音页面，视频自动播放产生的媒体请求里
 *  就有 douyinvod 直链（shouldInterceptRequest 观察），音频轨最优先；
 *  嗅探到立即提交转写并关闭本页，后续进度由悬浮条/通知接管。
 *  60 秒未嗅到视为失败（页面被风控/未自动播放），给出重试与替代路径提示。 */
class DouyinResolveActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var stateText: TextView
    private lateinit var stateHint: TextView
    private lateinit var spinner: ProgressBar
    private lateinit var btnCancel: Button

    private val sniffed = LinkedHashSet<String>()
    private var pageUrl: String? = null
    private var pageTitle: String? = null
    private var submitted = false
    private val main = Handler(Looper.getMainLooper())

    private val timeoutRunnable = Runnable {
        if (!submitted) fail(getString(R.string.douyin_err_timeout))
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_douyin_resolve)
        title = getString(R.string.douyin_resolve_title)
        pageUrl = intent.getStringExtra("url")
        if (pageUrl.isNullOrBlank()) {
            finish()
            return
        }
        stateText = findViewById(R.id.douyin_state_text)
        stateHint = findViewById(R.id.douyin_state_hint)
        spinner = findViewById(R.id.douyin_spin)
        btnCancel = findViewById(R.id.douyin_btn_cancel)
        btnCancel.setOnClickListener {
            submitted = true  // 返回即放弃，不再提交
            finish()
        }
        webView = findViewById(R.id.douyin_webview)
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false  // 自动播放才会发出媒体请求（直链来源）
            loadsImagesAutomatically = true
            useWideViewPort = true
            loadWithOverviewMode = true
            databaseEnabled = true
            mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            // 与主 WebView 同 UA：干净 Chrome 移动 UA。默认 WebView UA 带 "; wv)" 标记，
            // 抖音 share 页识别后直接空响应（真机对照实测：主 UA 正常渲染、默认 UA 全白）
            userAgentString = MainActivity.MOBILE_USER_AGENT
        }
        runCatching {
            android.webkit.CookieManager.getInstance().setAcceptCookie(true)
            android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)
        }
        webView.webChromeClient = object : android.webkit.WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                if (!submitted && newProgress < 100) {
                    stateHint.text = getString(R.string.douyin_state_progress, newProgress)
                }
            }
        }
        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView, request: WebResourceRequest
            ): WebResourceResponse? {
                val u = request.url.toString()
                if (DouyinLink.isDouyinMediaUrl(u)) {
                    var pickedNow: String? = null
                    synchronized(sniffed) {
                        if (sniffed.add(u)) {
                            pickedNow = DouyinLink.pickMediaUrl(sniffed)
                        }
                    }
                    if (pickedNow != null) onPicked(pickedNow!!)
                }
                return null  // 只观察不拦截
            }

            override fun onPageFinished(view: WebView, url: String) {
                pageTitle = view.title
                if (!submitted) {
                    stateHint.text = getString(R.string.douyin_state_playing_hint)
                }
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest,
                                         error: android.webkit.WebResourceError) {
                if (request.isForMainFrame && !submitted) {
                    fail(getString(R.string.douyin_err_load_fail,
                        error.description?.toString() ?: "未知错误"))
                }
            }

            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest,
                                             errorResponse: WebResourceResponse) {
                if (request.isForMainFrame && !submitted) {
                    fail(getString(R.string.douyin_err_load_fail,
                        "HTTP ${errorResponse.statusCode}"))
                }
            }
        }
        stateHint.text = getString(R.string.douyin_state_loading_hint)
        webView.loadUrl(pageUrl!!)
        main.postDelayed(timeoutRunnable, RESOLVE_TIMEOUT_MS)
    }

    /** 嗅探到可转写直链：任意线程进入，UI 线程收口提交。 */
    private fun onPicked(mediaUrl: String) {
        if (submitted) return
        submitted = true
        main.post {
            if (isFinishing || isDestroyed) return@post
            main.removeCallbacks(timeoutRunnable)
            stateText.text = getString(R.string.douyin_state_picked)
            stateHint.text = getString(R.string.douyin_state_submitting_hint)
            spinner.visibility = View.INVISIBLE
            btnCancel.visibility = View.INVISIBLE
            val title = DouyinLink.cleanTitle(pageTitle)
            DouyinFlow.submit(this, mediaUrl, pageUrl.orEmpty(), title)
            finish()
        }
    }

    private fun fail(reason: String) {
        if (isFinishing || isDestroyed) return
        spinner.visibility = View.INVISIBLE
        btnCancel.setText(R.string.douyin_btn_close)
        btnCancel.setOnClickListener { finish() }
        stateText.text = getString(R.string.douyin_state_failed)
        stateHint.text = reason
        Toast.makeText(this, reason, Toast.LENGTH_LONG).show()
    }

    override fun onDestroy() {
        main.removeCallbacks(timeoutRunnable)
        webView.destroy()
        super.onDestroy()
    }

    private companion object {
        const val RESOLVE_TIMEOUT_MS = 60_000L
    }
}
