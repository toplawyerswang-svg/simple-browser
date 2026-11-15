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
    private const val PREFS = "alarm_state"
    private const val KEY_IDS = "scheduled_ids"

    fun rescheduleAll(context: Context) {
        val now = LocalDateTime.now()
        val wanted = LinkedHashSet<String>()
        ReminderStore.load(context).filter { it.enabled }.forEach { r ->
            if (scheduleNext(context, r, now)) wanted += r.id
        }
        // 已删除 / 已停用 / 已过期的提醒，取消残留闹钟
        val previous = scheduledIds(context)
        cancelPending(context, previous - wanted)
        saveIds(context, wanted)
    }

    fun rescheduleOne(context: Context, r: Reminder) {
        val scheduled = scheduleNext(context, r, LocalDateTime.now())
        val ids = scheduledIds(context)
        if (scheduled) {
            ids += r.id
        } else {
            cancelPending(context, setOf(r.id))
            ids -= r.id
        }
        saveIds(context, ids)
    }

    fun cancel(context: Context, id: String) = cancelMany(context, listOf(id))

    fun cancelMany(context: Context, ids: Collection<String>) {
        if (ids.isEmpty()) return
        val set = ids.toSet()
        cancelPending(context, set)
        saveIds(context, scheduledIds(context) - set)
    }

    fun intentFor(context: Context, id: String): Intent =
        Intent(context, AlarmReceiver::class.java).putExtra("reminder_id", id)

    private fun scheduleNext(context: Context, r: Reminder, ref: LocalDateTime): Boolean {
        val next = runCatching {
            OccurrenceCalc.nextOccurrence(r.time, r.repeat, r.intervalDays, ref)
        }.getOrNull() ?: return false
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val triggerAt = next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val pi = PendingIntent.getBroadcast(
            context,
            requestCode(r.id),
            intentFor(context, r.id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val canExact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        if (canExact) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
        } else {
            am.setWindow(AlarmManager.RTC_WAKEUP, triggerAt, 10 * 60_000L, pi)
        }
        return true
    }

    private fun cancelPending(context: Context, ids: Set<String>) {
        if (ids.isEmpty()) return
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        ids.forEach { id ->
            val pi = PendingIntent.getBroadcast(
                context,
                requestCode(id),
                intentFor(context, id),
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            if (pi != null) {
                am.cancel(pi)
                pi.cancel()
            }
        }
    }

    private fun requestCode(id: String): Int = id.hashCode()

    private fun scheduledIds(context: Context): MutableSet<String> =
        prefs(context).getStringSet(KEY_IDS, emptySet())?.toMutableSet() ?: mutableSetOf()

    private fun saveIds(context: Context, ids: Set<String>) {
        // 复制一份，避免 SharedPreferences 复用同一 Set 实例
        prefs(context).edit().putStringSet(KEY_IDS, LinkedHashSet(ids)).apply()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}