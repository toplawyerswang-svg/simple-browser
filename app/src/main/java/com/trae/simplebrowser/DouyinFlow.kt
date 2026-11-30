package com.trae.simplebrowser

import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.trae.simplebrowser.core.DouyinLink
import com.trae.simplebrowser.core.ProfileManager
import org.json.JSONObject
import java.io.File
import java.lang.ref.WeakReference

/** 抖音视频文案提取流程（F-53）：分享文本/网页菜单/独立页三个入口统一走这里。
 *  直链解析由「隐身嗅探层」后台完成：嗅探 WebView 挂宿主 decorView 最底层（被当前内容
 *  完全遮挡、不占浏览页面），视频静音自动开播触发媒体请求，抓到 douyinvod 直链即销毁；
 *  提交后的下载+转写跑在 AsrProcessingService（dataSync 前台服务）里轮询，进度走
 *  悬浮条与系统通知；结果复用 AsrResultActivity 展示，页面不在前台时完成的结果回前台统一展示。 */
object DouyinFlow {
    private const val TAG = "LiteBrowser"
    private const val POLL_INTERVAL_MS = 5000L
    private const val POLL_MAX_MS = 2 * 60 * 60 * 1000L  // 服务端含长视频下载+转写，轮询上限2小时
    private const val SNIFF_TIMEOUT_TICKS = 60           // 隐身嗅探观察上限（秒）
    private const val SNIFF_FRESH_WINDOW_MS = 90_000L    // 菜单入口候选新鲜窗（直链带时效签名）
    private const val PENDING_SNIFF_MAX_AGE_MS = 24 * 60 * 60 * 1000L
    private const val NOTIF_CHANNEL_RESULT = "asr_result"
    private const val NOTIF_ID_RESULT = 2004

    /** 静音自动播放：抓直链只需媒体请求发出，静音开播即可，不外放不打扰 */
    private const val MUTE_PLAY_JS =
        "(function(){var vs=document.querySelectorAll('video'),n=0;" +
        "for(var i=0;i<vs.length;i++){var v=vs[i];try{v.muted=true}catch(e){}" +
        "try{if(v.paused)v.play()}catch(e){}n++}return n})()"
    /** 兜底：部分播放器要点播放按钮才发媒体请求 */
    private const val CLICK_PLAY_JS =
        "(function(){var es=document.querySelectorAll('[class*=\"play\"]'),n=0;" +
        "for(var i=0;i<es.length;i++){try{es[i].click()}catch(e){}n++}return n})()"

    private class Success(val resultFile: File, val displayName: String, val taskId: String,
                          val options: JSONObject?)

    /** 悬浮条所在的 MainActivity：onResume 里维护（见 MainActivity.refreshDouyinUiRef）。 */
    private var uiRef = WeakReference<MainActivity>(null)

    /** 页面不在前台期间完成的结果，回前台时统一展示。 */
    private val pendingResults = ArrayDeque<Success>()

    internal fun refreshUiRef(activity: MainActivity) {
        uiRef = WeakReference(activity)
    }

    // ---------- 隐身嗅探层（F-53 全后台化） ----------
    // 嗅探 WebView 挂宿主 decorView index 0（最底层），被当前内容完全遮挡；不在
    // tabWebViews 里，标签切换/onPause 循环/热池冻结都碰不到它——用户切走 APP、锁屏
    // 它都继续跑。不做成标签：后台标签会被 removeView+onPause，跑不动播放器。

    private class SniffSession(
        val host: Activity,
        val pageUrl: String,
        val webview: WebView,
        val sniffed: LinkedHashSet<String>
    ) {
        var ticks = 0
        var pageTitle: String? = null
        var done = false
    }

    private val sniffHandler = Handler(Looper.getMainLooper())
    private var sniff: SniffSession? = null

    /** 开始后台提取：隐身层渲染分享页，静音开播嗅探直链，全程不占浏览页面、不外放。
     *  （旧方案独立解析页独立窗口在真机白屏废弃，主 WebView 方案占页面且外放——本层
     *   复用主窗口渲染环境，规避前两者的问题） */
    fun startBackgroundSniff(activity: Activity, pageUrl: String, titleHint: String?) {
        if (sniff != null) {
            Toast.makeText(activity.applicationContext, R.string.douyin_sniff_busy,
                Toast.LENGTH_SHORT).show()
            return
        }
        // 留档：中途进程被杀/宿主销毁，回前台自动续跑
        AppPrefs.setDouyinPendingSniff(activity.applicationContext, pageUrl, titleHint)
        val appCtx = activity.applicationContext
        val webview = WebView(activity)
        webview.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false  // 自动播放才会发出媒体请求（直链来源）
            loadsImagesAutomatically = true
            useWideViewPort = true
            loadWithOverviewMode = true
            databaseEnabled = true
            mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            // 与主 WebView 同 UA：默认 WebView UA 带 "; wv)" 会被抖音 share 页空响应
            userAgentString = MainActivity.MOBILE_USER_AGENT
        }
        runCatching {
            if (!ProfileManager.applyTo(webview, ProfileManager.profileNameOf(1))) {
                Log.w(TAG, "sniff webview profile bind failed, use default cookie store")
            }
            android.webkit.CookieManager.getInstance().setAcceptCookie(true)
            android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(webview, true)
        }
        val sniffed = LinkedHashSet<String>()
        val session = SniffSession(activity, pageUrl, webview, sniffed)
        webview.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView, request: WebResourceRequest
            ): WebResourceResponse? {
                val u = request.url.toString()
                if (DouyinLink.isDouyinMediaUrl(u)) {
                    synchronized(sniffed) { sniffed.add(u) }
                }
                return null  // 只观察不拦截
            }

            override fun onPageFinished(view: WebView, url: String) {
                session.pageTitle = view.title
            }
        }
        val decor = activity.window.decorView as? ViewGroup
        if (decor == null) {
            AppPrefs.clearDouyinPendingSniff(appCtx)
            Toast.makeText(appCtx, R.string.douyin_sniff_fail, Toast.LENGTH_LONG).show()
            return
        }
        decor.addView(webview, 0, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        sniff = session
        report(appCtx, appCtx.getString(R.string.douyin_pill_resolving_bg, 0))
        Log.i(TAG, "douyin bg sniff start: $pageUrl")
        webview.loadUrl(pageUrl)
        sniffHandler.postDelayed({ sniffTick(session) }, 1500)
    }

    /** 嗅探观察循环：每秒查本地候选集；第 2/12 秒注入静音自动播放，第 6/12 秒点播放按钮兜底。 */
    private fun sniffTick(session: SniffSession) {
        if (session.done || sniff !== session) return
        session.ticks++
        val picked = synchronized(session.sniffed) {
            DouyinLink.pickMediaUrl(session.sniffed.toList())
        }
        if (picked != null) {
            session.done = true
            teardownSniff(session)
            AppPrefs.clearDouyinPendingSniff(session.host.applicationContext)
            val title = DouyinLink.cleanTitle(session.pageTitle ?: session.pageUrl)
            submit(session.host.applicationContext, picked, session.pageUrl, title)
            return
        }
        val ctx = session.host.applicationContext
        if (session.ticks == 2 || session.ticks == 12) injectJs(session, MUTE_PLAY_JS)
        if (session.ticks == 6 || session.ticks == 12) injectJs(session, CLICK_PLAY_JS)
        if (session.ticks >= SNIFF_TIMEOUT_TICKS) {
            session.done = true
            teardownSniff(session)
            AppPrefs.clearDouyinPendingSniff(ctx)
            Toast.makeText(ctx, R.string.douyin_sniff_fail, Toast.LENGTH_LONG).show()
            hidePill(ctx)
            return
        }
        if (session.ticks % 5 == 0) {
            report(ctx, ctx.getString(R.string.douyin_pill_resolving_bg, session.ticks))
        }
        sniffHandler.postDelayed({ sniffTick(session) }, 1000)
    }

    private fun injectJs(session: SniffSession, js: String) {
        session.host.runOnUiThread {
            if (sniff !== session || session.done) return@runOnUiThread
            runCatching { session.webview.evaluateJavascript(js, null) }
        }
    }

    /** 嗅探收尾：销毁隐身层 WebView（UI 线程收口），进度由后续轮询接管。 */
    private fun teardownSniff(session: SniffSession) {
        sniffHandler.post {
            if (sniff !== session) return@post
            sniff = null
            runCatching {
                (session.webview.parent as? ViewGroup)?.removeView(session.webview)
                session.webview.stopLoading()
                session.webview.destroy()
            }
            Log.i(TAG, "douyin bg sniff teardown")
        }
    }

    /** MainActivity 回前台：接续上次没跑完的后台嗅探待办（进程被杀/宿主销毁后恢复）。 */
    fun resumePendingSniff(activity: MainActivity) {
        if (sniff != null) return
        val pending = AppPrefs.getDouyinPendingSniff(activity) ?: return
        if (System.currentTimeMillis() - pending.third > PENDING_SNIFF_MAX_AGE_MS) {
            AppPrefs.clearDouyinPendingSniff(activity)
            return
        }
        startBackgroundSniff(activity, pending.first, pending.second.ifEmpty { null })
    }

    /** 宿主销毁：隐身层 WebView 属于该 Activity 必须随宿主销毁；待办已留档会自动续跑。 */
    fun onHostDestroyed(activity: Activity) {
        val session = sniff ?: return
        if (session.host !== activity) return
        session.done = true
        sniffHandler.post {
            if (sniff !== session) return@post
            sniff = null
            runCatching {
                (session.webview.parent as? ViewGroup)?.removeView(session.webview)
                session.webview.stopLoading()
                session.webview.destroy()
            }
        }
    }

    /** 剪贴板通道：检测到没见过的新抖音链接时浮条提示一键提取
     *  （Android 10+ 只允许前台应用读剪贴板，回前台时检测）。 */
    fun checkClipboard(activity: MainActivity) {
        val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE)
            as? android.content.ClipboardManager ?: return
        val text = runCatching {
            cm.primaryClip?.getItemAt(0)?.coerceToText(activity)?.toString()
        }.getOrNull().orEmpty()
        if (text.isEmpty()) return
        val link = DouyinLink.extractShareUrl(text)?.takeIf { DouyinLink.isDouyinUrl(it) } ?: return
        if (link == AppPrefs.getDouyinClipSeen(activity)) return
        AppPrefs.setDouyinClipSeen(activity, link)
        val act = uiRef.get() ?: return
        act.runOnUiThread {
            if (act.isFinishing) return@runOnUiThread
            act.findViewById<TextView>(R.id.asrProgressPill)?.apply {
                setText(act.getString(R.string.douyin_clip_found))
                visibility = android.view.View.VISIBLE
                setOnClickListener {
                    visibility = android.view.View.GONE
                    setOnClickListener(null)
                    startBackgroundSniff(act, link, null)
                    Toast.makeText(act.applicationContext, R.string.douyin_bg_toast,
                        Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    // ---------- 三入口 ----------

    /** 分享入口：从分享文本提取抖音链接，弹「提取文案 / 仅打开链接」选择。
     *  非抖音链接返回 false（调用方按普通文本分享处理）。
     *  （抖音分享面板不挂系统分享目标，本入口主要服务其他 APP 的系统分享） */
    fun offer(activity: MainActivity, shareText: String): Boolean {
        val link = DouyinLink.extractShareUrl(shareText)
        if (link == null || !DouyinLink.isDouyinUrl(link)) return false
        refreshUiRef(activity)
        AsrAuth.ensureVerified(activity) {
            AlertDialog.Builder(activity)
                .setTitle(R.string.douyin_offer_title)
                .setMessage(activity.getString(R.string.douyin_offer_msg, link))
                .setNegativeButton(R.string.douyin_offer_just_open) { _, _ ->
                    activity.openSharedLink(link)
                }
                .setNeutralButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.douyin_offer_extract) { _, _ ->
                    startBackgroundSniff(activity, link, null)
                    Toast.makeText(activity, R.string.douyin_bg_toast, Toast.LENGTH_SHORT).show()
                }
                .show()
        }
        return true
    }

    /** 网页菜单入口：当前页是抖音时优先用嗅探池现成直链（页面播过即有，只认新鲜签名）秒级提交；
     *  没有现成直链则起隐身层后台重嗅探——不再向主页面注入播放。 */
    fun offerFromMenu(activity: MainActivity, pageUrl: String,
                      entries: List<Pair<String, Long>>) {
        refreshUiRef(activity)
        AsrAuth.ensureVerified(activity) {
            val picked = DouyinLink.pickMediaUrlFresh(
                entries, android.os.SystemClock.uptimeMillis(), SNIFF_FRESH_WINDOW_MS)
            if (picked != null) {
                submit(activity, picked, pageUrl,
                    DouyinLink.cleanTitle(activity.currentDouyinPageTitle()))
            } else {
                startBackgroundSniff(activity, pageUrl, activity.currentDouyinPageTitle())
                Toast.makeText(activity, R.string.douyin_bg_toast, Toast.LENGTH_SHORT).show()
            }
        }
    }

    /** 独立提取页入口：粘贴的分享文本/链接，原地后台提取（不再跳浏览器）。 */
    fun offerFromExtractPage(activity: Activity, input: String): Boolean {
        val link = DouyinLink.extractShareUrl(input)?.takeIf { DouyinLink.isDouyinUrl(it) }
        if (link == null) return false
        startBackgroundSniff(activity, link, null)
        return true
    }

    /** 嗅探到直链后调用：提交任务并启动前台服务轮询。后台时机启动被拒时留档，
     *  回前台自动重提（直链签名数小时有效，等待几分钟不致过期）。 */
    fun submit(context: Context, mediaUrl: String, pageUrl: String, displayTitle: String) {
        val appCtx = context.applicationContext
        val dedup = DouyinLink.dedupKey(pageUrl)
        if (AsrProcessingService.startDouyin(appCtx, mediaUrl, pageUrl, displayTitle, dedup)) {
            Toast.makeText(appCtx, R.string.douyin_toast_submitted, Toast.LENGTH_SHORT).show()
        } else {
            AppPrefs.setDouyinDeferredSubmit(appCtx, mediaUrl, pageUrl, displayTitle, dedup)
            Toast.makeText(appCtx, R.string.douyin_deferred_toast, Toast.LENGTH_SHORT).show()
        }
    }

    /** MainActivity 回前台：重提后台时机没发出去的抖音任务。 */
    fun drainDeferredSubmit(activity: MainActivity) {
        val d = AppPrefs.getDouyinDeferredSubmit(activity) ?: return
        AppPrefs.clearDouyinDeferredSubmit(activity)
        if (!AsrProcessingService.startDouyin(activity.applicationContext,
                d[0], d[1], d[2], d[3])) {
            AppPrefs.setDouyinDeferredSubmit(activity, d[0], d[1], d[2], d[3])
        }
    }

    /** 服务线程入口：去重命中直接复用既有结果，否则提交并轮询到终态（下载/转写阶段透传悬浮条）。 */
    fun runPolling(context: Context, mediaUrl: String, pageUrl: String,
                   displayTitle: String, dedupKey: String) {
        val appCtx = context.applicationContext
        val optionsTag = "douyin"
        try {
            val reused = reuseIfTranscribed(appCtx, dedupKey, optionsTag, displayTitle)
            if (reused != null) {
                deliver(appCtx, reused)
                return
            }
            report(appCtx, appCtx.getString(R.string.douyin_pill_submitting))
            val taskId = AsrClient.createDouyinTask(appCtx, mediaUrl, displayTitle)
            Log.i(TAG, "douyin task created: $taskId")
            val deadline = System.currentTimeMillis() + POLL_MAX_MS
            while (System.currentTimeMillis() < deadline) {
                Thread.sleep(POLL_INTERVAL_MS)
                val task = AsrClient.getTask(appCtx, taskId)
                val status = task.optString("status")
                val stage = buildStageLabel(appCtx, task)
                if (stage.isNotEmpty()) report(appCtx, stage)
                when (status) {
                    "SUCCEEDED" -> {
                        val resultFile = File(appCtx.cacheDir, "asr_result_$taskId.json")
                        resultFile.writeText(task.getJSONObject("result").toString(), Charsets.UTF_8)
                        val name = task.optString("display_name").ifEmpty { displayTitle }
                        AsrDupStore.remember(appCtx, dedupKey, optionsTag, taskId)
                        deliver(appCtx, Success(resultFile, name, taskId, task.optJSONObject("options")))
                        return
                    }
                    "FAILED" -> throw IllegalStateException(task.optString("error", "提取失败"))
                }
            }
            throw IllegalStateException("处理超时")
        } catch (e: AsrAuthException) {
            showFailure(appCtx, e.message ?: "令牌无效或已失效")
        } catch (e: Exception) {
            Log.e(TAG, "douyin poll failed", e)
            showFailure(appCtx, e.message ?: e.toString())
        }
    }

    private fun buildStageLabel(context: Context, task: JSONObject): String {
        val pct = task.optInt("download_progress", -1)
        if (pct in 0..99) return context.getString(R.string.douyin_pill_downloading, pct)
        return task.optString("stage")
    }

    /** 去重命中：同视频已成功提取过 → 直接复用既有结果（不重复消耗转写费）。 */
    private fun reuseIfTranscribed(context: Context, dedupKey: String, optionsTag: String,
                                   displayTitle: String): Success? {
        val taskId = AsrDupStore.findTaskId(context, dedupKey, optionsTag) ?: return null
        return try {
            val task = AsrClient.getTask(context, taskId)
            if (task.optString("status") != "SUCCEEDED") return null
            val resultFile = File(context.cacheDir, "asr_result_$taskId.json")
            resultFile.writeText(task.getJSONObject("result").toString(), Charsets.UTF_8)
            Log.i(TAG, "douyin dedup reuse: $taskId")
            Toast.makeText(context, R.string.douyin_toast_dup_reuse, Toast.LENGTH_SHORT).show()
            Success(resultFile, task.optString("display_name").ifEmpty { displayTitle },
                taskId, task.optJSONObject("options"))
        } catch (e: Exception) {
            Log.i(TAG, "douyin dedup miss for $taskId: ${e.message}")
            null
        }
    }

    /** 完成：页面在前台直接开结果页，否则排队等回前台（与 AsrShareFlow 同节奏）。 */
    private fun deliver(context: Context, s: Success) {
        hidePill(context)
        runCatching { NotificationManagerCompat.from(context).cancel(AsrShareFlow.NOTIF_ID_PROGRESS) }
        postDoneNotification(context)
        val activity = uiRef.get()
        if (AsrShareFlow.activityResumed && activity != null && !activity.isFinishing) {
            openResult(activity, s)
        } else {
            synchronized(pendingResults) { pendingResults.add(s) }
        }
    }

    /** MainActivity 回前台时调用：开后台期间完成的结果页。 */
    fun drainPending(activity: MainActivity) {
        refreshUiRef(activity)
        val first = synchronized(pendingResults) {
            val list = pendingResults.toList()
            pendingResults.clear()
            list.firstOrNull()
        }
        if (first != null && !activity.isFinishing) openResult(activity, first)
    }

    private fun openResult(activity: MainActivity, s: Success) {
        if (activity.isFinishing) return
        val it = Intent(activity, AsrResultActivity::class.java)
            .putExtra("result_path", s.resultFile.absolutePath)
            .putExtra("filename", s.displayName)
            .putExtra("task_id", s.taskId)
            .putExtra("source", "douyin")
        s.options?.let { options ->
            it.putExtra("opt_timestamps", options.optBoolean("timestamps"))
            it.putExtra("opt_diarize", options.optBoolean("diarize"))
            it.putExtra("opt_mandarin", options.optBoolean("dialect2mandarin"))
        }
        activity.startActivity(it)
    }

    private fun showFailure(context: Context, detail: String) {
        hidePill(context)
        val activity = uiRef.get()
        if (AsrShareFlow.activityResumed && activity != null && !activity.isFinishing) {
            activity.runOnUiThread {
                if (activity.isFinishing) return@runOnUiThread
                AlertDialog.Builder(activity)
                    .setTitle(R.string.douyin_offer_title)
                    .setMessage(context.getString(R.string.asr_failed_prefix) + detail)
                    .setPositiveButton(android.R.string.ok, null)
                    .show()
            }
        } else {
            Toast.makeText(context, context.getString(R.string.asr_failed_prefix) + detail,
                Toast.LENGTH_LONG).show()
        }
    }

    private fun hidePill(context: Context) {
        uiRef.get()?.let { activity ->
            activity.runOnUiThread {
                activity.findViewById<TextView>(R.id.asrProgressPill)?.visibility = android.view.View.GONE
            }
        }
    }

    /** 进度上报：悬浮条必更新；系统通知仅在通知权限开启时发（该权限被拒则静默跳过）。 */
    private fun report(context: Context, stage: String) {
        uiRef.get()?.let { activity ->
            activity.runOnUiThread {
                activity.findViewById<TextView>(R.id.asrProgressPill)?.apply {
                    text = stage
                    visibility = android.view.View.VISIBLE
                }
            }
        }
        DouyinNotify.postProgress(context, stage)
    }

    private fun postDoneNotification(context: Context) {
        val nm = NotificationManagerCompat.from(context)
        if (!nm.areNotificationsEnabled()) return
        DouyinNotify.ensureChannels(context)
        val contentIntent = PendingIntent.getActivity(
            context, 2,
            Intent(context, MainActivity::class.java)
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, NOTIF_CHANNEL_RESULT)
            .setSmallIcon(R.drawable.ic_stat_transcribe)
            .setContentTitle(context.getString(R.string.douyin_notif_title))
            .setContentText(context.getString(R.string.douyin_notif_done))
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .build()
        runCatching { nm.notify(NOTIF_ID_RESULT, notification) }
    }
}

/** 抖音提取通知：与 AsrShareFlow 共用 asr_progress 通道，样式一致。 */
internal object DouyinNotify {
    private var lastNotifyAt = 0L

    fun postProgress(context: Context, text: String) {
        val nm = NotificationManagerCompat.from(context)
        if (!nm.areNotificationsEnabled()) return
        val now = System.currentTimeMillis()
        if (now - lastNotifyAt < 400) return
        lastNotifyAt = now
        ensureChannels(context)
        val notification = NotificationCompat.Builder(context, "asr_progress")
            .setSmallIcon(R.drawable.ic_stat_transcribe)
            .setContentTitle(context.getString(R.string.douyin_notif_title))
            .setContentText(text)
            .setProgress(100, 0, true)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
        runCatching { nm.notify(AsrShareFlow.NOTIF_ID_PROGRESS, notification) }
    }

    fun ensureChannels(context: Context) {
        if (android.os.Build.VERSION.SDK_INT < 26) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel("asr_progress",
                context.getString(R.string.asr_notif_channel_progress),
                NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(
            NotificationChannel("asr_result",
                context.getString(R.string.asr_notif_channel_result),
                NotificationManager.IMPORTANCE_DEFAULT))
    }
}
