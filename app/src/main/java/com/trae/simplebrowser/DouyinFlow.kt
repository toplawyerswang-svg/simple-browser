package com.trae.simplebrowser

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.trae.simplebrowser.core.DouyinLink
import org.json.JSONObject
import java.io.File
import java.lang.ref.WeakReference

/** 抖音视频文案提取流程（F-53）：分享文本/网页菜单/独立页三个入口统一走这里。
 *  直链解析在 DouyinResolveActivity（WebView 渲染嗅探）完成，提交后的下载+转写跑在
 *  AsrProcessingService（dataSync 前台服务）里轮询，进度走工具栏上方悬浮条与系统通知；
 *  结果复用 AsrResultActivity 展示，页面不在前台时完成的结果回前台统一展示。 */
object DouyinFlow {
    private const val TAG = "LiteBrowser"
    private const val POLL_INTERVAL_MS = 5000L
    private const val POLL_MAX_MS = 2 * 60 * 60 * 1000L  // 服务端含长视频下载+转写，轮询上限2小时
    private const val WATCH_TIMEOUT_SEC = 45             // 页面嗅探观察上限（秒）
    private const val NOTIF_CHANNEL_RESULT = "asr_result"
    private const val NOTIF_ID_RESULT = 2004

    private class Success(val resultFile: File, val displayName: String, val taskId: String,
                          val options: JSONObject?)

    /** 悬浮条所在的 MainActivity：onResume 里维护（见 MainActivity.refreshDouyinUiRef）。 */
    private var uiRef = WeakReference<MainActivity>(null)

    /** 页面不在前台期间完成的结果，回前台时统一展示。 */
    private val pendingResults = ArrayDeque<Success>()

    /** 页面观察待办：链接先交给 MainActivity 打开，回前台时接管嗅探观察（独立页入口用）。 */
    private var pendingWatchUrl: String? = null

    internal fun refreshUiRef(activity: MainActivity) {
        uiRef = WeakReference(activity)
    }

    /** 分享入口：从分享文本提取抖音链接，弹「提取文案 / 仅打开链接」选择。
     *  非抖音链接返回 false（调用方按普通文本分享处理）。 */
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
                    openAndWatch(activity, link)
                }
                .show()
        }
        return true
    }

    /** 网页菜单入口：当前页是抖音时优先用嗅探池现成直链（页面播过即有），秒级提交；
     *  没有现成直链则注入 JS 播放视频触发媒体请求，再挂在嗅探池上等。 */
    fun offerFromMenu(activity: MainActivity, pageUrl: String, sniffed: List<String>) {
        refreshUiRef(activity)
        AsrAuth.ensureVerified(activity) {
            val picked = DouyinLink.pickMediaUrl(sniffed)
            if (picked != null) {
                submit(activity, picked, pageUrl, DouyinLink.cleanTitle(activity.currentDouyinPageTitle()))
            } else {
                activity.playCurrentPageVideo()
                armPageWatch(activity, pageUrl)
            }
        }
    }

    /** 独立提取页入口：粘贴的分享文本/链接。 */
    fun offerFromExtractPage(activity: android.app.Activity, input: String): Boolean {
        val link = DouyinLink.extractShareUrl(input)?.takeIf { DouyinLink.isDouyinUrl(it) }
        if (link == null) return false
        pendingWatchUrl = link
        // 链接交给 MainActivity 打开（主 WebView 渲染抖音页最稳），回前台时接管嗅探观察
        activity.startActivity(
            Intent(activity, MainActivity::class.java)
                .setAction(Intent.ACTION_VIEW)
                .setData(android.net.Uri.parse(link)))
        return true
    }

    /** MainActivity 回前台时调用：独立页留下的待观察链接，当前页已是抖音则开始观察。 */
    fun resumePendingWatch(activity: MainActivity) {
        val link = pendingWatchUrl ?: return
        val cur = activity.currentDouyinPageUrl()
        if (!cur.isNullOrEmpty() && DouyinLink.isDouyinUrl(cur)) {
            pendingWatchUrl = null
            armPageWatch(activity, cur)
        }
    }

    /** 打开链接并启动嗅探观察：主 WebView 渲染抖音页（渲染/播放能力与日常浏览完全一致），
     *  视频播放发出的媒体请求由嗅探池捕获，音频轨出现即提交转写。
     *  （旧方案解析页独立 WebView 在真机上白屏挂起，已废弃——主 WebView 实测渲染正常） */
    private fun openAndWatch(activity: MainActivity, link: String) {
        activity.openSharedLink(link)
        armPageWatch(activity, link)
    }

    private val watchHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var watchToken: String? = null

    /** 嗅探观察循环：每秒查嗅探池，音频轨直链出现即提交；45 秒未出现按失败收口。
     *  第 2 秒注入 JS 播放页面视频——share 页有播放封面不自动播，播放才会发媒体请求。 */
    private fun armPageWatch(activity: MainActivity, link: String) {
        refreshUiRef(activity)
        watchToken = link
        report(activity, activity.getString(R.string.douyin_pill_resolving))
        var ticks = 0
        fun tick() {
            val act = uiRef.get()
            if (act == null || act.isFinishing || watchToken != link) return  // 页面离开/新任务
            ticks++
            val picked = DouyinLink.pickMediaUrl(act.douyinSniffCandidates())
            if (picked != null) {
                watchToken = null
                hidePill(act)
                submit(act, picked, link, DouyinLink.cleanTitle(act.currentDouyinPageTitle()))
                return
            }
            if (ticks == 2) act.playCurrentPageVideo()
            if (ticks >= WATCH_TIMEOUT_SEC) {
                watchToken = null
                hidePill(act)
                Toast.makeText(act, R.string.douyin_err_timeout, Toast.LENGTH_LONG).show()
                return
            }
            if (ticks % 5 == 0) {
                report(act, act.getString(R.string.douyin_pill_resolving_secs, ticks))
            }
            watchHandler.postDelayed(::tick, 1000)
        }
        watchHandler.postDelayed(::tick, 1500)
    }

    /** 解析页嗅探到直链后调用：提交任务并启动前台服务轮询（解析页属前台动作链，
     *  startForegroundService 不受后台启动限制）。 */
    fun submit(context: Context, mediaUrl: String, pageUrl: String, displayTitle: String) {
        val appCtx = context.applicationContext
        Toast.makeText(appCtx, R.string.douyin_toast_submitted, Toast.LENGTH_SHORT).show()
        AsrProcessingService.startDouyin(appCtx, mediaUrl, pageUrl, displayTitle,
            DouyinLink.dedupKey(pageUrl))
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
