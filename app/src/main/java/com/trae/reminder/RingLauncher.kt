package com.trae.reminder

import android.app.KeyguardManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** 响铃 + 全屏界面 + 高优先级通知。正常触发与"错过补响"共用 */
object RingLauncher {
    private val HM = DateTimeFormatter.ofPattern("HH:mm")

    fun start(context: Context, title: String) {
        Channels.ensure(context)
        Ringer.start(context)
        showRingUi(context, title)
    }

    /** 补响：单条显示原提醒；多条汇总标题，原定时间附在条目后 */
    fun ringMissed(context: Context, missed: List<Pair<String, LocalDateTime>>) {
        if (missed.isEmpty()) return
        Channels.ensure(context)
        Ringer.start(context)
        val title = when (missed.size) {
            1 -> "错过提醒：${missed[0].first}（原定 ${missed[0].second.format(HM)}）"
            else -> {
                val head = missed.take(3).joinToString("、") { "${it.first} ${it.second.format(HM)}" }
                val tail = if (missed.size > 3) " 等${missed.size}条" else ""
                "错过提醒×${missed.size}：$head$tail"
            }
        }
        showRingUi(context, title)
    }

    private fun showRingUi(context: Context, title: String) {
        val launch = Intent(context, RingActivity::class.java)
            .putExtra("title", title)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(launch) }
        val pi = PendingIntent.getActivity(
            context,
            title.hashCode(),
            launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(context, Channels.RING)
            .setSmallIcon(R.drawable.ic_app)
            .setContentTitle("提醒")
            .setContentText(title)
            .setStyle(NotificationCompat.BigTextStyle().bigText(title))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
        if (isKeyguardShowing(context)) {
            builder.setFullScreenIntent(pi, true)
        } else {
            builder.setContentIntent(pi)
        }
        runCatching {
            NotificationManagerCompat.from(context).notify(title.hashCode(), builder.build())
        }
    }

    private fun isKeyguardShowing(context: Context): Boolean {
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        return km.isKeyguardLocked
    }
}
