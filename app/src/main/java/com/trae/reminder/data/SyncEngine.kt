package com.trae.reminder.data

import android.content.Context
import com.trae.reminder.logic.AlarmScheduler
import com.trae.reminder.logic.QuietHours
import com.trae.reminder.logic.SyncDiff
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 统一的同步入口：拉取提醒、落地缓存、重排闹钟、补响检查、回执上报。
 * 定时同步、实时通道、手动同步、开机同步都走这里，避免并发写入缓存。
 */
object SyncEngine {
    private val lock = Any()

    fun sync(context: Context): Result<List<Reminder>> = synchronized(lock) {
        return try {
            val cached = ReminderStore.load(context)
            val items = ApiClient.fetchReminders()
            ReminderStore.save(context, items)
            ReminderStore.setLastSync(context, now())
            AlarmScheduler.rescheduleAll(context)
            QuietHours.catchUpIfNeeded(context)
            QuietHours.scheduleCatchUp(context)
            val changed = SyncDiff.newlyReceived(items, cached)
            if (changed.isNotEmpty()) {
                Thread {
                    ReportQueue.flush(context, changed.map { ReportQueue.received(context, it) })
                }.start()
            }
            Result.success(items)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun now(): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
}