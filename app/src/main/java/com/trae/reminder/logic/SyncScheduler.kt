package com.trae.reminder.logic

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import com.trae.reminder.SyncReceiver

object SyncScheduler {
    private const val REQUEST_CODE = 9001
    private const val FIRST_DELAY_MS = 30_000L
    private const val INTERVAL_MS = 5 * 60_000L

    fun schedule(context: Context) = schedule(context, FIRST_DELAY_MS)

    fun scheduleNext(context: Context) = schedule(context, INTERVAL_MS)

    private fun schedule(context: Context, delayMs: Long) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = PendingIntent.getBroadcast(
            context, REQUEST_CODE,
            Intent(context, SyncReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val triggerAt = SystemClock.elapsedRealtime() + delayMs
        val canExact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        if (canExact) {
            am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi)
        } else {
            am.setInexactRepeating(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, INTERVAL_MS, pi)
        }
    }
}
