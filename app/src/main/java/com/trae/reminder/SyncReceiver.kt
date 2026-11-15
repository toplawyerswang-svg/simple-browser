package com.trae.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.trae.reminder.data.SyncEngine
import com.trae.reminder.logic.SyncScheduler

class SyncReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val result = goAsync()
        Thread {
            try {
                if (SyncEngine.sync(context).isSuccess) {
                    StatusService.start(context)
                }
            } finally {
                runCatching { SyncScheduler.scheduleNext(context) }
                result.finish()
            }
        }.start()
    }
}