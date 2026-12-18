package com.trae.simplebrowser.core

import android.content.Context
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 弹窗/关窗事件取证落盘（常驻，体量封顶 256KB）。
 *
 * 背景：ZCode 远程控制页等 WebSocket 长连接页面在断线重连时会 window.open 自己，
 * 每次都会经 onCreateWindow 变成真实新标签，标签越堆越多。这里把每一次
 * 开窗/拦截/收敛/关窗事件的来源页、目标地址原样追加到 filesDir/popup_trace.log，
 * 让"是谁在开窗"永远可回查，不再靠猜。
 *
 * 取证失败（磁盘满等）静默吞掉，绝不影响浏览主流程。
 */
object PopupTrace {
    private const val TAG = "PopupTrace"
    private const val FILE_NAME = "popup_trace.log"
    private const val MAX_BYTES = 256 * 1024
    private val lock = Any()

    /** event 取值：blocked(拦截) / download(blob/data 转下载) / reuse(同页收敛) / new_tab(新标签) / probe_timeout / close_window */
    fun log(
        context: Context,
        event: String,
        sourceUrl: String?,
        targetUrl: String?,
        gesture: Boolean?,
        profile: String?
    ) {
        val line = JSONObject().apply {
            put("ts", SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date()))
            put("event", event)
            put("source", sourceUrl.orEmpty().take(200))
            put("target", targetUrl.orEmpty().take(200))
            if (gesture != null) put("gesture", gesture)
            put("profile", profile.orEmpty())
        }.toString()
        Log.i(TAG, "$event src=${sourceUrl.orEmpty().take(80)} target=${targetUrl.orEmpty().take(80)}")
        try {
            synchronized(lock) {
                val file = File(context.filesDir, FILE_NAME)
                if (file.length() > MAX_BYTES) {
                    // 截断保尾：留最新的一半事件，日志永不无限膨胀
                    val text = file.readText()
                    file.writeText(text.substring(text.length - MAX_BYTES / 2))
                }
                file.appendText(line + "\n")
            }
        } catch (e: Exception) {
            Log.w(TAG, "trace write failed: ${e.message}")
        }
    }
}
