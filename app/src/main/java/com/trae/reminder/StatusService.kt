package com.trae.reminder

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.trae.reminder.data.Reminder
import com.trae.reminder.data.ReminderStore
import com.trae.reminder.logic.QuietHours
import com.trae.reminder.logic.ReminderQuery
import com.trae.reminder.logic.TimeText
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * 前台服务：APP 运行期间在通知栏常驻一条状态通知（系统级 NO_CLEAR，划不掉）。
 * 内容 = 最近同步时间 + 进行中提醒数 + 下次提醒 + 错过数量。
 */
class StatusService : Service() {

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ServiceCompat.startForeground(
            this,
            ONGOING_ID,
            buildNotification(this),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        )
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ONGOING_ID = 0x1001
        private val FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

        fun start(context: Context) {
            runCatching {
                ContextCompat.startForegroundService(
                    context, Intent(context, StatusService::class.java)
                )
            }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, StatusService::class.java)) }
        }

        /** 通知被划掉后，由同步/回 App 触发重建：重启前台服务即可恢复常驻通知 */
        fun buildNotification(context: Context): Notification {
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
            val summary = buildString {
                append("上次同步 $last · 进行中 ${active.size} 条")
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