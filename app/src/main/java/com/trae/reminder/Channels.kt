package com.trae.reminder

import android.app.NotificationChannel
import android.app.NotificationManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build

object Channels {
    const val RING = "ring"
    const val STATUS = "status"

    fun ensure(context: android.content.Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = context.getSystemService(NotificationManager::class.java)
            ensureRing(nm)
            ensureStatus(nm)
        }
    }

    private fun ensureRing(nm: NotificationManager) {
        val old = nm.getNotificationChannel(RING)
        if (old != null && old.sound != null) return
        if (old != null) nm.deleteNotificationChannel(RING)
        nm.createNotificationChannel(buildRingChannel())
    }

    private fun ensureStatus(nm: NotificationManager) {
        if (nm.getNotificationChannel(STATUS) == null) {
            nm.createNotificationChannel(
                NotificationChannel(STATUS, "运行状态", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "APP 运行时在通知栏常驻显示提醒状态"
                    setShowBadge(false)
                }
            )
        }
    }

    private fun buildRingChannel(): NotificationChannel =
        NotificationChannel(RING, "响铃提醒", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "提醒触发时响铃并震动"
            setBypassDnd(true)
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val audio = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            setSound(uri, audio)
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 600, 400, 600, 1200)
        }
}
