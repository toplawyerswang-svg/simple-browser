package com.trae.reminder.data

import com.trae.reminder.ApiConfig
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException

/** 服务端返回 ok=false 或响应异常 */
class ApiException(message: String, val httpCode: Int = 0) : RuntimeException(message)

object ApiClient {
    private const val CONNECT_TIMEOUT = 10_000
    private const val READ_TIMEOUT = 20_000

    /** 拉取全部提醒（含已停用/已过期），供列表与历史检索使用 */
    fun fetchReminders(): List<Reminder> {
        val root = request("GET", "/api/reminder/reminders", null)
        val data: JSONArray = root.optJSONArray("data") ?: throw ApiException("服务端返回数据格式异常")
        // 单条数据异常时跳过，避免整次同步失败
        return (0 until data.length()).mapNotNull { i ->
            runCatching { Reminder.fromJson(data.getJSONObject(i)) }.getOrNull()
        }
    }

    fun deleteReminder(id: String) {
        request("DELETE", "/api/reminder/reminders/$id", null)
    }

    fun setEnabled(id: String, enabled: Boolean): Reminder {
        val root = request(
            "PUT",
            "/api/reminder/reminders/$id",
            JSONObject().put("enabled", enabled)
        )
        val data = root.optJSONObject("data") ?: throw ApiException("服务端返回数据格式异常")
        return Reminder.fromJson(data)
    }

    fun postReports(reports: List<JSONObject>) {
        if (reports.isEmpty()) return
        val arr = JSONArray()
        reports.forEach { arr.put(it) }
        request("POST", "/api/reminder/reports", arr)
    }

    /** 拉取 APP 自更新清单；服务器未发布时 data 为 null */
    fun fetchUpdateManifest(): JSONObject? {
        val root = request("GET", "/api/reminder/app/version", null)
        return root.optJSONObject("data")
    }

    private fun request(method: String, path: String, body: Any?): JSONObject {
        val conn = URL("${ApiConfig.BASE_URL}$path").openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            conn.connectTimeout = CONNECT_TIMEOUT
            conn.readTimeout = READ_TIMEOUT
            conn.setRequestProperty("X-Api-Key", ApiConfig.API_KEY)
            conn.setRequestProperty("Accept", "application/json")
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.outputStream.use {
                    it.write(body.toString().toByteArray(Charsets.UTF_8))
                }
            }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            val root = runCatching { JSONObject(text) }.getOrElse {
                throw ApiException(
                    if (code in 200..299) "服务端响应格式异常" else "请求失败（HTTP $code）",
                    code
                )
            }
            if (!root.optBoolean("ok", false)) {
                throw ApiException(
                    root.optString("error", "服务端返回异常（HTTP $code）"),
                    code
                )
            }
            return root
        } finally {
            conn.disconnect()
        }
    }

    /** 把网络异常转换成用户能看懂的中文提示 */
    fun friendlyMessage(e: Throwable): String = when (e) {
        is ApiException -> e.message ?: "服务端返回异常"
        is SocketTimeoutException -> "连接超时，请检查网络后重试"
        is UnknownHostException -> "无法解析服务器地址，请检查网络"
        is ConnectException -> "无法连接服务器，请检查网络"
        is IOException -> "网络异常：${e.message ?: "请稍后重试"}"
        else -> e.message ?: "未知错误"
    }
}