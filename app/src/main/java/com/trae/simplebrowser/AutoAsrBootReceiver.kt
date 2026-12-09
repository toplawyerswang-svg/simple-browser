package com.trae.simplebrowser

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** 开机/应用更新后恢复自动转写前台服务（BOOT_COMPLETED 属 Android 12+ 后台启动豁免）。 */
class AutoAsrBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        if (!AppPrefs.isAutoAsrEnabled(context)) return
        if (!AutoAsrAccess.canReadRecordings(context)) return
        AutoAsrService.start(context)
    }
}