package com.trae.reminder.logic

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.trae.reminder.AlarmReceiver
import com.trae.reminder.data.Reminder
import com.trae.reminder.data.ReminderStore
import java.time.LocalDateTime
import java.time.ZoneId

object AlarmScheduler {
    fun rescheduleAll(context: Context) {
        val now = LocalDateTime.now()
        ReminderStore.load(context).filter { it.enabled }.forEach { r ->
            scheduleNext(context, r, now)
        }
    }

    fun rescheduleOne(context: Context, r: Reminder) {
        scheduleNext(context, r, LocalDateTime.now())
    }

    private fun scheduleNext(context: Context, r: Reminder, ref: LocalDateTime) {
        val next = runCatching {
            OccurrenceCalc.nextOccurrence(r.time, r.repeat, r.intervalDays, ref)
        }.getOrNull() ?: return
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val triggerAt = next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val pi = PendingIntent.getBroadcast(
            context,
            r.id.hashCode(),
            intentFor(context, r.id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val canExact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        if (canExact) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
        } else {
            am.setWindow(AlarmManager.RTC_WAKEUP, triggerAt, 10 * 60_000L, pi)
        }
    }

    fun intentFor(context: Context, id: String): Intent =
        Intent(context, AlarmReceiver::class.java).putExtra("reminder_id", id)
}
