package com.trae.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.trae.reminder.logic.AlarmScheduler
import com.trae.reminder.logic.QuietHours
import com.trae.reminder.logic.SyncScheduler

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            Channels.ensure(context)
            AlarmScheduler.rescheduleAll(context)
            QuietHours.catchUpIfNeeded(context)
            QuietHours.scheduleCatchUp(context)
            SyncScheduler.schedule(context)
        }
    }
}
