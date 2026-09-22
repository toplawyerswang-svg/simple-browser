package com.trae.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.trae.reminder.logic.QuietHours

/** 屏蔽窗口结束时刻的闹钟：触发补响错过的提醒，并排下一个窗口的闹钟 */
class QuietReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val result = goAsync()
        Thread {
            try {
                QuietHours.catchUpIfNeeded(context)
                QuietHours.scheduleCatchUp(context)
            } finally {
                result.finish()
            }
        }.start()
    }
}
