package com.trae.simplebrowser

import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import com.trae.simplebrowser.core.AsrServiceGate
import android.os.IBinder

/** 转写处理前台服务：分享的音视频转写、微信聊天记录转存都放在 dataSync 前台服务里跑。
 *  应用切后台后系统会掐断普通进程的网络（DNS 解析失败）并可能冻结进程，
 *  前台服务可保住网络与运行状态，处理不因用户离开而中断。 */
class AsrProcessingService : Service() {

    /** 在途作业计数：多任务并行轮询（如多个抖音任务）时，先完成的不得停掉
     *  前台状态——最后一个完成才 stopForeground/stopSelf（否则余下任务切后台被掐网）。 */
    private val activeJobs = java.util.concurrent.atomic.AtomicInteger(0)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // 先无条件兑现前台承诺：startForegroundService 的 5 秒超时炸的是整个进程，
        // 任何门禁拒绝/参数缺失路径都不得阻止 startForeground 先行（事故复盘 #7 结构级修复）
        AsrShareFlow.startForeground(this)
        val uris = intent?.getStringArrayListExtra(EXTRA_URIS).orEmpty()
        val mimes = intent?.getStringArrayListExtra(EXTRA_MIMES).orEmpty()
        val isWxChat = intent?.getBooleanExtra(EXTRA_WXCHAT, false) == true
        val isDouyin = intent?.getBooleanExtra(EXTRA_DOUYIN, false) == true
        if (!AsrServiceGate.allow(uris.isEmpty(), isDouyin, isWxChat,
                intent?.getStringExtra(EXTRA_OPTS).isNullOrEmpty())) {
            stopSelf()
            return START_NOT_STICKY
        }
        activeJobs.incrementAndGet()
        val items = uris.zip(mimes) { u, m -> AsrShareFlow.MediaItem(Uri.parse(u), m) }
        val optsJson = intent?.getStringExtra(EXTRA_OPTS)
        val appendTo = intent?.getStringExtra(EXTRA_WXCHAT_APPEND)
        val appendTitle = intent?.getStringExtra(EXTRA_WXCHAT_APPEND_TITLE)
        val dyMedia = intent?.getStringExtra(EXTRA_DOUYIN_MEDIA).orEmpty()
        val dyPageUrl = intent?.getStringExtra(EXTRA_DOUYIN_PAGEURL).orEmpty()
        val dyTitle = intent?.getStringExtra(EXTRA_DOUYIN_TITLE).orEmpty()
        val dyDedup = intent?.getStringExtra(EXTRA_DOUYIN_DEDUP).orEmpty()
        Thread {
            try {
                when {
                    isDouyin -> DouyinFlow.runPolling(this, dyMedia, dyPageUrl, dyTitle, dyDedup)
                    isWxChat -> WxChatShareFlow.runBatch(this, items, appendTo, appendTitle)
                    else -> {
                        val opts = AsrClient.Options.fromJson(optsJson ?: "{}")
                        AsrShareFlow.runBatch(this, items, opts)
                    }
                }
            } finally {
                if (activeJobs.decrementAndGet() <= 0) {
                    AsrShareFlow.stopForeground(this)
                    stopSelf()
                }
            }
        }.start()
        return START_NOT_STICKY
    }

    companion object {
        private const val EXTRA_URIS = "uris"
        private const val EXTRA_MIMES = "mimes"
        private const val EXTRA_OPTS = "opts"
        private const val EXTRA_WXCHAT = "wxchat"
        private const val EXTRA_WXCHAT_APPEND = "wxchat_append"
        private const val EXTRA_WXCHAT_APPEND_TITLE = "wxchat_append_title"
        private const val EXTRA_DOUYIN = "douyin"
        private const val EXTRA_DOUYIN_MEDIA = "douyin_media"
        private const val EXTRA_DOUYIN_PAGEURL = "douyin_pageurl"
        private const val EXTRA_DOUYIN_TITLE = "douyin_title"
        private const val EXTRA_DOUYIN_DEDUP = "douyin_dedup"

        /** 从处理选项页启动（用户点了「开始处理」，属前台启动，不受后台启动限制）。
         *  返回 false=后台时机被系统拒绝（调用方自行留档延迟）。 */
        fun start(context: Context, items: List<AsrShareFlow.MediaItem>, opts: AsrClient.Options): Boolean {
            if (items.isEmpty()) return false
            val it = Intent(context, AsrProcessingService::class.java)
                .putStringArrayListExtra(EXTRA_URIS, ArrayList(items.map { it.uri.toString() }))
                .putStringArrayListExtra(EXTRA_MIMES, ArrayList(items.map { it.mime }))
                .putExtra(EXTRA_OPTS, opts.toJson())
            return startFgs(context, it)
        }

        /** 微信聊天记录转存：令牌核验通过后启动，无选项页。
         *  appendTo 非空=追加进已有记录（appendTitle 为其展示名，供结果弹窗显示）。
         *  返回 false=后台时机被系统拒绝（调用方留档，回前台重试）。 */
        fun startWxChat(context: Context, items: List<AsrShareFlow.MediaItem>,
                        appendTo: String? = null, appendTitle: String? = null): Boolean {
            if (items.isEmpty()) return false
            val it = Intent(context, AsrProcessingService::class.java)
                .putStringArrayListExtra(EXTRA_URIS, ArrayList(items.map { it.uri.toString() }))
                .putStringArrayListExtra(EXTRA_MIMES, ArrayList(items.map { it.mime }))
                .putExtra(EXTRA_WXCHAT, true)
            if (appendTo != null) {
                it.putExtra(EXTRA_WXCHAT_APPEND, appendTo)
                it.putExtra(EXTRA_WXCHAT_APPEND_TITLE, appendTitle ?: "")
            }
            return startFgs(context, it)
        }

        /** 抖音文案提取（F-53）：嗅探到直链后启动，服务端下载+转写期间轮询。
         *  返回 false=后台时机被系统拒绝（调用方留档，回前台重提）。 */
        fun startDouyin(context: Context, mediaUrl: String, pageUrl: String,
                        displayTitle: String, dedupKey: String): Boolean {
            if (mediaUrl.isBlank()) return false
            val it = Intent(context, AsrProcessingService::class.java)
                .putExtra(EXTRA_DOUYIN, true)
                .putExtra(EXTRA_DOUYIN_MEDIA, mediaUrl)
                .putExtra(EXTRA_DOUYIN_PAGEURL, pageUrl)
                .putExtra(EXTRA_DOUYIN_TITLE, displayTitle)
                .putExtra(EXTRA_DOUYIN_DEDUP, dedupKey)
            return startFgs(context, it)
        }

        /** startForegroundService 的统一入口：后台时机被拒（Android 12+）不炸进程，
         *  返回 false 交调用方走「留档+回前台重试」。ForegroundServiceStartNotAllowedException
         *  继承自 IllegalStateException，按父类捕获以兼容 API<31。 */
        private fun startFgs(context: Context, intent: Intent): Boolean = try {
            context.startForegroundService(intent)
            true
        } catch (e: IllegalStateException) {
            Log.w("LiteBrowser", "startForegroundService rejected (background start): ${e.message}")
            false
        }
    }
}
