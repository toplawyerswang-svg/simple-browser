package com.trae.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.trae.reminder.logic.DndManager

/** 免打扰自动退出闹钟：结束会话并统一补响错过的提醒 */
class DndReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val result = goAsync()
        Thread {
            try {
                DndManager.disable(context, manual = false)
            } finally {
                result.finish()
            }
        }.start()
    }
}
