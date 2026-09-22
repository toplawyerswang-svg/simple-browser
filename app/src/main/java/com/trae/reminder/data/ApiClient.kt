package com.trae.reminder.data

import com.trae.reminder.ApiConfig
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object ApiClient {
    fun fetchReminders(): List<Reminder> {
        val conn = URL("${ApiConfig.BASE_URL}/api/reminder/reminders?enabled=1")
            .openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 10000
            conn.readTimeout = 10000
            conn.setRequestProperty("X-Api-Key", ApiConfig.API_KEY)
            val code = conn.responseCode
            if (code != 200) throw RuntimeException("HTTP $code")
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val root = JSONObject(body)
            if (!root.optBoolean("ok", false)) throw RuntimeException(root.optString("error", "服务端返回异常"))
            val data = root.getJSONArray("data")
            return (0 until data.length()).map { Reminder.fromJson(data.getJSONObject(it)) }
        } finally {
            conn.disconnect()
        }
    }

    fun postReports(reports: List<JSONObject>) {
        if (reports.isEmpty()) return
        val conn = URL("${ApiConfig.BASE_URL}/api/reminder/reports")
            .openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 10000
            conn.readTimeout = 10000
            conn.doOutput = true
            conn.setRequestProperty("X-Api-Key", ApiConfig.API_KEY)
            conn.setRequestProperty("Content-Type", "application/json")
            val arr = JSONArray()
            reports.forEach { arr.put(it) }
            conn.outputStream.use { it.write(arr.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code != 200) throw RuntimeException("HTTP $code")
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val root = JSONObject(body)
            if (!root.optBoolean("ok", false)) {
                throw RuntimeException(root.optString("error", "服务端返回异常"))
            }
        } finally {
            conn.disconnect()
        }
    }
}
