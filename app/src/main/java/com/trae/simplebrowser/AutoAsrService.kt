package com.trae.simplebrowser

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.trae.simplebrowser.core.AutoAsrRules
import java.io.File
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 自动转写新录音的前台服务（F-57）。
 *
 * 工作方式：
 * - 常驻 dataSync 前台服务，每 3 秒检查监听目录的 mtime 签名；目录有变化才做全量扫描，
 *   避免 9700+ 个历史通话录音每几秒被 stat 一遍；
 * - 新文件先进入待定队列，静置 8 秒且大小/mtime 不变才排队上传（防止录到一半就传）；
 * - 处理线程串行调用 AsrShareFlow.processAuto（复用 MD5 去重/上传/轮询），
 *   成功记入 filesDir/auto_asr_seen.tsv 并发结果通知，失败最多重试 3 次；
 * - 令牌缺失/失效时暂停并提示，用户重新输入令牌后自动续跑；
 * - 服务只在用户开启开关后运行；开机由 AutoAsrBootReceiver 恢复，打开轻舟时自愈。
 *
 * 重要边界：轻舟无法直接录制电话/微信通话（Android 系统限制），
 * 本服务只处理「录音机」已经保存到公共目录的音频文件。
 */
class AutoAsrService : Service() {

    private data class Pending(val file: File, val size: Long, val mtime: Long, val firstSeen: Long)

    private val lock = Any()
    private val pending = HashMap<String, Pending>()   // 绝对路径 → 待定
    private val inFlight = HashSet<String>()           // 已排队/处理中的绝对路径
    private val queue = LinkedBlockingQueue<File>()

    @Volatile private var alive = false
    private var scanner: Thread? = null
    private var processor: Thread? = null
    private var knownDirs: List<File> = emptyList()
    private var lastDirSignature = ""
    private var lastFullScanAt = 0L
    private var lastAuthNotifyAt = 0L
    private var lastFailNotifyAt = 0L
    private var processedCount = 0
    private val forceScan = AtomicBoolean(false)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        // 先读累计数再发前台通知：否则启动瞬间的通知永远显示 0 条（后续只有新任务成功才刷新）
        processedCount = AppPrefs.getAutoAsrDoneCount(this)
        ensureChannels()
        startForegroundCompat()
        running = true
        if (!AppPrefs.isAutoAsrEnabled(this)) {
            stopSelf()
            return
        }
        if (AppPrefs.getAutoAsrEnabledAt(this) <= 0L) {
            AppPrefs.setAutoAsrEnabledAt(this, System.currentTimeMillis())
        }
        alive = true
        startScanner()
        startProcessor()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_SCAN_NOW) forceScan.set(true)
        if (!AppPrefs.isAutoAsrEnabled(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        alive = false
        scanner?.interrupt()
        processor?.interrupt()
        running = false
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        super.onDestroy()
    }

    // ---------- 扫描 ----------

    private fun startScanner() {
        scanner = Thread {
            while (alive) {
                try {
                    scanOnce()
                } catch (e: Exception) {
                    Log.w(TAG, "scan failed", e)
                }
                try {
                    Thread.sleep(TICK_MS)
                } catch (e: InterruptedException) {
                    break
                }
            }
        }.apply { name = "auto-asr-scan"; start() }
    }

    private fun scanOnce() {
        if (!AutoAsrAccess.canReadRecordings(this)) {
            // 权限被回收：停服，等用户在设置页重新授权后由应用自愈拉起
            stopSelf()
            return
        }
        val roots = AppPrefs.getAutoAsrDirs(this).orEmpty()
            .map { File(it) }.filter { it.isDirectory }
        if (roots.isEmpty()) {
            updateForeground()
            return
        }
        val now = System.currentTimeMillis()
        val signature = dirSignature(roots)
        val force = forceScan.getAndSet(false) || now - lastFullScanAt >= FULL_SCAN_INTERVAL_MS
        val needFull = force || signature != lastDirSignature
        lastDirSignature = signature
        if (needFull) {
            lastFullScanAt = now
            fullScan(roots, now)
        }
        checkPending(now)
    }

    /** 目录 mtime 签名：根目录 + 上次全量扫描发现的一级/二级子目录。
     *  文件新增/改名会更新所在目录的 mtime，以此触发全量扫描。 */
    private fun dirSignature(roots: List<File>): String {
        val sb = StringBuilder()
        for (r in roots) {
            sb.append(r.absolutePath).append(':').append(r.lastModified()).append(';')
        }
        for (d in knownDirs) {
            sb.append(d.absolutePath).append(':').append(d.lastModified()).append(';')
        }
        return sb.toString()
    }

    private fun fullScan(roots: List<File>, now: Long) {
        val enabledAt = AppPrefs.getAutoAsrEnabledAt(this)
        if (enabledAt <= 0L) return
        val seen = AutoAsrSeenStore.load(this)
        val dirs = ArrayList<File>()
        val files = ArrayList<File>()
        for (root in roots) walk(root, 0, dirs, files)
        knownDirs = dirs
        val synced = HashMap<String, Pending>()
        for (f in files) {
            val name = f.name
            val size = f.length()
            val mtime = f.lastModified()
            // 先按「开启后新产生的音频」纳入待定：录制中的文件会继续变大，
            // 等 checkPending 确认大小稳定且达到下限才上传（避免漏掉刚创建时还很小的小文件）
            if (!AutoAsrRules.isTrackable(name, mtime, enabledAt, now)) continue
            val key = AutoAsrRules.seenKey(f.absolutePath, size, mtime)
            if (!AutoAsrRules.shouldProcess(seen[key], now)) continue
            val path = f.absolutePath
            if (isInFlight(path)) continue
            val old = synchronized(lock) { pending[path] }
            synced[path] = if (old != null && old.size == size && old.mtime == mtime) old
            else Pending(f, size, mtime, now)
        }
        synchronized(lock) {
            pending.clear()
            pending.putAll(synced)
        }
    }

    /** 递归收集文件与目录；跳过隐藏目录（如 Sounds/.backup），最多两层子目录。 */
    private fun walk(dir: File, depth: Int, dirs: MutableList<File>, files: MutableList<File>) {
        dirs.add(dir)
        val children = dir.listFiles() ?: return
        for (child in children) {
            if (child.isDirectory) {
                if (!child.name.startsWith(".") && depth < MAX_DEPTH) {
                    walk(child, depth + 1, dirs, files)
                }
            } else {
                files.add(child)
            }
        }
    }

    private fun checkPending(now: Long) {
        val ready = ArrayList<File>()
        synchronized(lock) {
            val it = pending.entries.iterator()
            while (it.hasNext()) {
                val entry = it.next()
                val path = entry.key
                val p = entry.value
                val f = p.file
                if (!f.exists()) {
                    it.remove()
                    continue
                }
                val size = f.length()
                val mtime = f.lastModified()
                if (size != p.size || mtime != p.mtime) {
                    // 还在写：重置静置计时，等下一次稳定
                    entry.setValue(Pending(f, size, mtime, now))
                    continue
                }
                if (now - p.firstSeen > PENDING_MAX_AGE_MS) {
                    // 长时间没有长到可用大小（如空录音/损坏文件）：放弃
                    it.remove()
                    continue
                }
                if (size < AutoAsrRules.MIN_SIZE_BYTES) continue
                if (AutoAsrRules.isStable(p.firstSeen, now)) {
                    it.remove()
                    inFlight.add(path)
                    ready.add(f)
                }
            }
        }
        for (f in ready) {
            queue.offer(f)
        }
    }

    private fun isInFlight(path: String): Boolean = synchronized(lock) { path in inFlight }

    // ---------- 处理 ----------

    private fun startProcessor() {
        processor = Thread {
            while (alive) {
                val f = try {
                    queue.poll(1, TimeUnit.SECONDS)
                } catch (e: InterruptedException) {
                    break
                } ?: continue
                try {
                    process(f)
                } catch (e: Exception) {
                    Log.w(TAG, "process failed", e)
                } finally {
                    synchronized(lock) { inFlight.remove(f.absolutePath) }
                }
            }
        }.apply { name = "auto-asr-process"; start() }
    }

    private fun process(file: File) {
        if (!file.exists()) return
        if (AppPrefs.getAsrToken(this).isEmpty()) {
            requeueAfterAuth(file)
            notifyAuthNeeded()
            return
        }
        val mime = AutoAsrRules.mimeOf(file.name) ?: return
        val outcome = AsrShareFlow.processAuto(
            this,
            AsrShareFlow.MediaItem(Uri.fromFile(file), mime),
            AUTO_OPTS
        )
        val key = AutoAsrRules.seenKey(file.absolutePath, file.length(), file.lastModified())
        when {
            outcome.success -> {
                AutoAsrSeenStore.mark(this, key, ok = true, attempts = 0)
                processedCount = AppPrefs.getAutoAsrDoneCount(this) + 1
                AppPrefs.setAutoAsrDoneCount(this, processedCount)
                updateForeground()
                postResultNotification(outcome)
            }
            outcome.authFailed -> {
                requeueAfterAuth(file)
                notifyAuthNeeded()
            }
            else -> {
                val attempts = (AutoAsrSeenStore.find(this, key)?.attempts ?: 0) + 1
                AutoAsrSeenStore.mark(this, key, ok = false, attempts = attempts)
                if (attempts >= AutoAsrRules.MAX_ATTEMPTS) {
                    postFailureNotification(file.name, outcome.error)
                }
            }
        }
    }

    /** 令牌问题：文件不记失败，回待定队列，等用户补令牌后自动续跑。 */
    private fun requeueAfterAuth(file: File) {
        synchronized(lock) {
            pending[file.absolutePath] = Pending(
                file, file.length(), file.lastModified(), System.currentTimeMillis()
            )
        }
    }

    // ---------- 通知 ----------

    private fun ensureChannels() {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_AUTO, getString(R.string.auto_asr_notif_channel),
                NotificationManager.IMPORTANCE_LOW)
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_RESULT, getString(R.string.asr_notif_channel_result),
                NotificationManager.IMPORTANCE_DEFAULT)
        )
    }

    private fun startForegroundCompat() {
        val n = buildForegroundNotification()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_FOREGROUND, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIF_FOREGROUND, n)
        }
    }

    private fun buildForegroundNotification(): Notification {
        val dirs = AppPrefs.getAutoAsrDirs(this).orEmpty()
        val text = when {
            AppPrefs.getAsrToken(this).isEmpty() ->
                getString(R.string.auto_asr_notif_paused_token)
            dirs.isEmpty() -> getString(R.string.auto_asr_notif_no_dirs)
            else -> getString(R.string.auto_asr_notif_status_fmt, processedCount, dirs.size)
        }
        return NotificationCompat.Builder(this, CHANNEL_AUTO)
            .setSmallIcon(R.drawable.ic_stat_transcribe)
            .setContentTitle(getString(R.string.auto_asr_notif_title))
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setContentIntent(settingsPendingIntent(REQUEST_SETTINGS))
            .build()
    }

    private fun updateForeground() {
        runCatching {
            NotificationManagerCompat.from(this)
                .notify(NOTIF_FOREGROUND, buildForegroundNotification())
        }
    }

    private fun settingsPendingIntent(code: Int): PendingIntent {
        val it = Intent(this, SettingsActivity::class.java)
            .putExtra(SettingsActivity.EXTRA_INITIAL_TAB, SettingsActivity.TAB_ASR)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(
            this, code, it,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun postResultNotification(outcome: AsrShareFlow.AutoOutcome) {
        val nm = NotificationManagerCompat.from(this)
        if (!nm.areNotificationsEnabled()) return
        val name = outcome.displayName ?: return
        val content = if (outcome.resultPath != null) {
            Intent(this, AsrResultActivity::class.java)
                .putExtra("result_path", outcome.resultPath)
                .putExtra("filename", name)
                .putExtra("task_id", outcome.taskId)
                .putExtra("opt_timestamps", true)
                .putExtra("opt_diarize", true)
                .putExtra("opt_mandarin", false)
                .putExtra("source", "auto")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } else {
            Intent(this, SettingsActivity::class.java)
                .putExtra(SettingsActivity.EXTRA_INITIAL_TAB, SettingsActivity.TAB_ASR)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val pi = PendingIntent.getActivity(
            this, REQUEST_RESULT, content,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = NotificationCompat.Builder(this, CHANNEL_RESULT)
            .setSmallIcon(R.drawable.ic_stat_transcribe)
            .setContentTitle(getString(R.string.auto_asr_notif_done_title))
            .setContentText(getString(R.string.auto_asr_notif_done_one, name))
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        runCatching { nm.notify(NOTIF_RESULT, n) }
    }

    private fun notifyAuthNeeded() {
        val now = System.currentTimeMillis()
        if (now - lastAuthNotifyAt < AUTH_NOTIFY_GAP_MS) return
        lastAuthNotifyAt = now
        val nm = NotificationManagerCompat.from(this)
        if (!nm.areNotificationsEnabled()) return
        val n = NotificationCompat.Builder(this, CHANNEL_RESULT)
            .setSmallIcon(R.drawable.ic_stat_transcribe)
            .setContentTitle(getString(R.string.auto_asr_notif_title))
            .setContentText(getString(R.string.auto_asr_notif_auth))
            .setAutoCancel(true)
            .setContentIntent(settingsPendingIntent(REQUEST_SETTINGS))
            .build()
        updateForeground()
        runCatching { nm.notify(NOTIF_AUTH, n) }
    }

    private fun postFailureNotification(name: String, error: String?) {
        val now = System.currentTimeMillis()
        if (now - lastFailNotifyAt < FAIL_NOTIFY_GAP_MS) return
        lastFailNotifyAt = now
        val nm = NotificationManagerCompat.from(this)
        if (!nm.areNotificationsEnabled()) return
        val text = if (error.isNullOrBlank()) getString(R.string.auto_asr_notif_failed, name)
        else getString(R.string.auto_asr_notif_failed, "$name（$error）")
        val n = NotificationCompat.Builder(this, CHANNEL_RESULT)
            .setSmallIcon(R.drawable.ic_stat_transcribe)
            .setContentTitle(getString(R.string.auto_asr_notif_title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(settingsPendingIntent(REQUEST_SETTINGS))
            .build()
        runCatching { nm.notify(NOTIF_FAILURE, n) }
    }

    companion object {
        private const val TAG = "AutoAsrService"
        private const val CHANNEL_AUTO = "auto_asr"
        private const val CHANNEL_RESULT = "asr_result"
        private const val NOTIF_FOREGROUND = 2101
        private const val NOTIF_RESULT = 2102
        private const val NOTIF_AUTH = 2103
        private const val NOTIF_FAILURE = 2104
        private const val REQUEST_SETTINGS = 101
        private const val REQUEST_RESULT = 102
        private const val TICK_MS = 3_000L
        private const val FULL_SCAN_INTERVAL_MS = 10 * 60 * 1000L
        private const val PENDING_MAX_AGE_MS = 24 * 60 * 60 * 1000L
        private const val MAX_DEPTH = 2
        private const val AUTH_NOTIFY_GAP_MS = 30 * 60 * 1000L
        private const val FAIL_NOTIFY_GAP_MS = 30 * 60 * 1000L

        const val ACTION_SCAN_NOW = "com.trae.lightboat.action.AUTO_ASR_SCAN_NOW"

        /** 与手动分享默认选项一致：转写 + 起止时间 + 区分说话人；方言翻译默认关。 */
        private val AUTO_OPTS = AsrClient.Options(
            transcribe = true, timestamps = true, diarize = true, dialect2mandarin = false
        )

        /** 设置页状态展示用；进程内有效。 */
        @Volatile
        var running: Boolean = false
            private set

        fun start(context: Context): Boolean = startInternal(context, null)

        fun scanNow(context: Context): Boolean = startInternal(context, ACTION_SCAN_NOW)

        fun stop(context: Context) {
            context.stopService(Intent(context, AutoAsrService::class.java))
        }

        /** 打开轻舟/开机时自愈：条件满足且服务未在跑则拉起。调用方须处于前台或开机广播。 */
        fun ensureRunning(context: Context) {
            if (!AppPrefs.isAutoAsrEnabled(context)) return
            if (!AutoAsrAccess.canReadRecordings(context)) return
            if (running) return
            start(context)
        }

        private fun startInternal(context: Context, action: String?): Boolean {
            if (!AppPrefs.isAutoAsrEnabled(context)) return false
            if (!AutoAsrAccess.canReadRecordings(context)) return false
            val intent = Intent(context, AutoAsrService::class.java)
            if (action != null) intent.action = action
            return try {
                if (Build.VERSION.SDK_INT >= 26) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
                true
            } catch (e: IllegalStateException) {
                Log.w(TAG, "startForegroundService rejected: ${e.message}")
                false
            }
        }
    }
}