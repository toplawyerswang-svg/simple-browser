package com.trae.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.trae.reminder.data.ApiClient
import com.trae.reminder.data.ReportQueue
import com.trae.reminder.data.ReminderStore
import com.trae.reminder.logic.AlarmScheduler
import com.trae.reminder.logic.QuietHours
import com.trae.reminder.logic.SyncDiff
import com.trae.reminder.logic.SyncScheduler
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class SyncReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val result = goAsync()
        val cached = ReminderStore.load(context)
        Thread {
            try {
                val items = runCatching { ApiClient.fetchReminders() }.getOrNull()
                if (items != null) {
                    ReminderStore.save(context, items)
                    ReminderStore.setLastSync(context, nowStr())
                    val changed = SyncDiff.newlyReceived(items, cached)
                    if (changed.isNotEmpty()) {
                        ReportQueue.flush(context, changed.map { ReportQueue.received(context, it) })
                    }
                    AlarmScheduler.rescheduleAll(context)
                    QuietHours.catchUpIfNeeded(context)
                    QuietHours.scheduleCatchUp(context)
                    StatusService.start(context)
                }
            } finally {
                runCatching { SyncScheduler.scheduleNext(context) }
                result.finish()
            }
        }.start()
    }

    private fun nowStr(): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
}