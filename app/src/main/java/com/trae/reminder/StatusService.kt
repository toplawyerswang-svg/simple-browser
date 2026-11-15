package com.trae.reminder

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.trae.reminder.data.Reminder
import com.trae.reminder.data.ReminderStore
import com.trae.reminder.data.SyncEngine
import com.trae.reminder.data.WatchClient
import com.trae.reminder.logic.QuietHours
import com.trae.reminder.logic.ReminderQuery
import com.trae.reminder.logic.TimeText
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * 前台服务：常驻通知 + /watch 长轮询实时通道。
 * 服务端版本号变化时立即触发一次同步，把“新建/修改提醒”的送达延迟从分钟级降到秒级；
 * 连接失败时自动退避重连，同时每 5 分钟的定时同步仍然兜底。
 */
class StatusService : Service() {

    @Volatile
    private var running = false
    private var worker: Thread? = null

    @Volatile
    private var online = false

    override fun onCreate() {
        super.onCreate()
        running = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        running = true
        online = true
        ServiceCompat.startForeground(
            this,
            ONGOING_ID,
            buildNotification(this, online = true),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        )
        startWatchLoop()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        running = false
        worker?.interrupt()
        worker = null
        super.onDestroy()
    }

    private fun startWatchLoop() {
        if (worker?.isAlive == true) return
        val ctx = applicationContext
        worker = Thread({
            var failures = 0
            var wasOnline = true
            while (running) {
                try {
                    val result = WatchClient.wait(ReminderStore.watchVersion(ctx), WATCH_TIMEOUT_SECONDS)
                    if (!running) return@Thread
                    if (!result.changed) {
                        ReminderStore.setWatchVersion(ctx, result.version)
                    } else {
                        // 同步成功后才推进版本号；失败则保留旧版本，下一轮立即重试
                        val synced = SyncEngine.sync(ctx)
                        if (synced.isSuccess) {
                            ReminderStore.setWatchVersion(ctx, result.version)
                            sendBroadcast(
                                Intent(ACTION_REMINDERS_CHANGED).setPackage(packageName)
                            )
                        } else {
                            Thread.sleep(10_000L)
                        }
                    }
                    if (!wasOnline) {
                        wasOnline = true
                        online = true
                    }
                    updateNotification(ctx)
                    failures = 0
                } catch (e: InterruptedException) {
                    return@Thread
                } catch (e: Exception) {
                    if (!running) return@Thread
                    failures++
                    if (wasOnline) {
                        wasOnline = false
                        online = false
                        updateNotification(ctx)
                    }
                    val delay = minOf(60_000L, 3_000L shl minOf(failures, 4))
                    try {
                        Thread.sleep(delay)
                    } catch (ie: InterruptedException) {
                        return@Thread
                    }
                }
            }
        }, "watch-loop").apply {
            isDaemon = true
            start()
        }
    }

    private fun updateNotification(context: Context) {
        runCatching {
            NotificationManagerCompat.from(context)
                .notify(ONGOING_ID, buildNotification(context, online))
        }
    }

    companion object {
        const val ONGOING_ID = 0x1001
        const val ACTION_REMINDERS_CHANGED = "com.trae.reminder.REMINDERS_CHANGED"
        private const val WATCH_TIMEOUT_SECONDS = 90
        private val FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

        fun start(context: Context) {
            if (!ReminderStore.watchEnabled(context)) return
            runCatching {
                ContextCompat.startForegroundService(
                    context, Intent(context, StatusService::class.java)
                )
            }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, StatusService::class.java)) }
        }

        fun buildNotification(context: Context, online: Boolean): Notification {
            val pi = PendingIntent.getActivity(
                context, 0,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val last = ReminderStore.lastSync(context).ifEmpty { "从未" }
            val items = ReminderStore.load(context)
            val active = ReminderQuery.active(items)
            val missed = missedCount(context, items)
            val next = active.firstOrNull()?.let { r ->
                ReminderQuery.parseTime(r.nextTriggerAt)?.let { TimeText.relative(it, LocalDateTime.now()) }
            }
            val state = if (online) "实时监听中" else "实时重连中"
            val summary = buildString {
                append("$state · 上次同步 $last · 进行中 ${active.size} 条")
                if (next != null) append(" · 下次 $next")
                if (missed > 0) append(" · 错过 $missed 条")
            }
            return NotificationCompat.Builder(context, Channels.STATUS)
                .setSmallIcon(R.drawable.ic_app)
                .setContentTitle(context.getString(R.string.app_name))
                .setContentText(summary)
                .setStyle(NotificationCompat.BigTextStyle().bigText(summary))
                .setOngoing(true)
                .setContentIntent(pi)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .build()
        }

        /** 错过 = 服务端 next_trigger_at 已过的 + 屏蔽窗口内已结束待补响的 */
        private fun missedCount(context: Context, items: List<Reminder>): Int {
            val now = LocalDateTime.now()
            val serverPending = items.count { r ->
                r.enabled && r.nextTriggerAt != null &&
                    runCatching { LocalDateTime.parse(r.nextTriggerAt, FMT).isBefore(now) }
                        .getOrDefault(false)
            }
            return serverPending + QuietHours.pendingMissedCount(context)
        }
    }
}