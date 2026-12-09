package com.trae.simplebrowser

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.trae.simplebrowser.core.AutoAsrRules
import java.io.File

/** 录音目录候选与「所有文件访问」权限判定（Android 层，与纯逻辑分离便于单测）。 */
object AutoAsrDirs {

    /**
     * 候选录音目录。本机实测（FCP-AN10 / Android 17）：
     * - 通话录音与微信「应用通话录音」都在 /storage/emulated/0/Sounds/CallRecord/
     * - 录音机手动录音在 /storage/emulated/0/Sounds/ 根目录
     * 监听 Sounds 根目录（递归 2 层）即全覆盖；其余为常见 ROM 的兜底候选。
     */
    fun candidates(): List<String> {
        val base = runCatching { Environment.getExternalStorageDirectory()?.absolutePath }
            .getOrNull()?.takeIf { it.isNotBlank() } ?: "/storage/emulated/0"
        return listOf(
            "$base/Sounds",
            "$base/Recordings",
            "$base/Recordings/CallRecord",
            "$base/Music/Recordings",
            "$base/Record",
            "$base/录音",
            "$base/通话录音"
        )
    }

    fun existingCandidates(): List<String> = candidates().filter { File(it).isDirectory }

    /** 首次配置的默认勾选：实际存在且去掉被父目录覆盖的子目录。 */
    fun initialSelection(): List<String> =
        AutoAsrRules.dedupeNestedDirs(existingCandidates())
}

object AutoAsrAccess {

    /** 能否直接读取公共目录里的录音文件。 */
    fun canReadRecordings(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 30) {
            return runCatching { Environment.isExternalStorageManager() }.getOrDefault(false)
        }
        return ContextCompat.checkSelfPermission(
            context, Manifest.permission.READ_EXTERNAL_STORAGE
        ) == PackageManager.PERMISSION_GRANTED
    }

    /** 跳系统「所有文件访问权限」页；失败退到应用详情页。 */
    fun openAllFilesAccess(context: Context) {
        if (Build.VERSION.SDK_INT >= 30) {
            val intent = Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:${context.packageName}")
            )
            if (context !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val ok = runCatching { context.startActivity(intent) }.isSuccess
            if (ok) return
        }
        val details = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}")
        )
        if (context !is android.app.Activity) details.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(details) }
    }
}