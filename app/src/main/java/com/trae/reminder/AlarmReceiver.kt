package com.trae.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.trae.reminder.data.ReminderStore
import com.trae.reminder.data.ReportQueue
import com.trae.reminder.logic.AlarmScheduler
import com.trae.reminder.logic.DndManager
import com.trae.reminder.logic.QuietHours

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra("reminder_id") ?: return
        val r = ReminderStore.find(context, id)
        if (r == null || !r.enabled) {
            // 已删除或已暂停：清掉残留闹钟，不再响铃
            AlarmScheduler.cancel(context, id)
            StatusService.start(context)
            return
        }
        if (r.repeat != "once") {
            AlarmScheduler.rescheduleOne(context, r)
        } else {
            AlarmScheduler.cancel(context, id)
        }
        if (QuietHours.isQuietNow(context) || DndManager.isActive(context)) {
            // 屏蔽时段/免打扰：不响铃，留到屏蔽窗口结束或免打扰退出后统一补响
            StatusService.start(context)
            return
        }
        startRing(context, r.title)
        val result = goAsync()
        Thread {
            try {
                ReportQueue.flush(context, listOf(ReportQueue.executed(context, id)))
            } finally {
                result.finish()
            }
        }.start()
    }

    private fun startRing(context: Context, title: String) {
        RingLauncher.start(context, title)
    }
}