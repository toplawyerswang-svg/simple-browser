package com.trae.reminder.data

import android.content.Context
import android.provider.Settings
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

object ReportQueue {
    private const val PREFS = "reminders"
    private const val KEY_PENDING = "pending_reports"
    private const val KEY_DEVICE_ID = "device_id"
    private const val EVENT_RECEIVED = "received"
    private const val EVENT_EXECUTED = "executed"

    /** 服务端单次最多接收 200 条，留出余量分批上报 */
    private const val MAX_BATCH = 100

    fun deviceId(context: Context): String {
        val p = prefs(context)
        val cached = p.getString(KEY_DEVICE_ID, null)
        if (isValidId(cached)) return cached!!
        val id = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull()?.takeIf { isValidId(it) }
            ?: UUID.randomUUID().toString().replace("-", "").take(16)
        p.edit().putString(KEY_DEVICE_ID, id).apply()
        return id
    }

    private fun isValidId(s: String?): Boolean =
        !s.isNullOrEmpty() && s != "9774d56d682e549c" && s != "android_id"

    fun buildReport(event: String, reminderId: String, deviceId: String, at: String): JSONObject =
        JSONObject()
            .put("reminder_id", reminderId)
            .put("device_id", deviceId)
            .put("event", event)
            .put("at", at)

    fun received(context: Context, reminderId: String): JSONObject =
        buildReport(EVENT_RECEIVED, reminderId, deviceId(context), now())

    fun executed(context: Context, reminderId: String): JSONObject =
        buildReport(EVENT_EXECUTED, reminderId, deviceId(context), now())

    /** 补响场景：at 传原定的触发时刻，服务端按触发点去重 */
    fun executed(context: Context, reminderId: String, at: String): JSONObject =
        buildReport(EVENT_EXECUTED, reminderId, deviceId(context), at)

    @Synchronized
    fun enqueue(context: Context, reports: List<JSONObject>) {
        if (reports.isEmpty()) return
        val arr = runCatching {
            JSONArray(prefs(context).getString(KEY_PENDING, "[]") ?: "[]")
        }.getOrDefault(JSONArray())
        reports.forEach { arr.put(it) }
        prefs(context).edit().putString(KEY_PENDING, arr.toString()).apply()
    }

    @Synchronized
    private fun takeAll(context: Context): List<JSONObject> {
        val s = prefs(context).getString(KEY_PENDING, "[]") ?: "[]"
        val arr = runCatching { JSONArray(s) }.getOrDefault(JSONArray())
        prefs(context).edit().putString(KEY_PENDING, "[]").apply()
        return (0 until arr.length()).map { arr.getJSONObject(it) }
    }

    fun flush(context: Context, extra: List<JSONObject> = emptyList()): Boolean {
        val queue = takeAll(context) + extra
        if (queue.isEmpty()) return true
        var allOk = true
        queue.chunked(MAX_BATCH).forEach { chunk ->
            try {
                ApiClient.postReports(chunk)
            } catch (e: Exception) {
                // 只把失败的分批放回队列，已成功的部分不重复上报
                enqueue(context, chunk)
                allOk = false
            }
        }
        return allOk
    }

    private fun now(): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}