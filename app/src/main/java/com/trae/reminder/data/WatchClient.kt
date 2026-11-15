package com.trae.reminder.data

import com.trae.reminder.ApiConfig
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** 服务端 /watch 长轮询客户端：版本变化立即返回，否则等到超时。 */
object WatchClient {
    data class WatchResult(val changed: Boolean, val version: Long)

    fun wait(version: Long, timeoutSeconds: Int = 90): WatchResult {
        val url = "${ApiConfig.BASE_URL}/api/reminder/watch?version=$version&timeout=$timeoutSeconds"
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15_000
            // 服务端最长挂起 timeoutSeconds，留出网络与 nginx 余量
            conn.readTimeout = (timeoutSeconds + 25) * 1000
            conn.setRequestProperty("Accept", "application/json")
            val code = conn.responseCode
            if (code != 200) throw ApiException("实时通道失败（HTTP $code）")
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            val root = JSONObject(text)
            if (!root.optBoolean("ok", false)) {
                throw ApiException(root.optString("error", "实时通道返回异常"))
            }
            return WatchResult(
                changed = root.optBoolean("changed", false),
                version = root.optLong("version", -1L)
            )
        } finally {
            conn.disconnect()
        }
    }
}