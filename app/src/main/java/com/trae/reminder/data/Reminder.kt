package com.trae.reminder.data

import org.json.JSONObject

/** 服务端返回的送达/执行摘要 */
data class ReminderReport(
    val received: Boolean = false,
    val receivedCount: Int = 0,
    val lastReceivedAt: String? = null,
    val executedCount: Int = 0,
    val lastExecutedAt: String? = null
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("received", received)
        put("received_count", receivedCount)
        put("last_received_at", lastReceivedAt ?: JSONObject.NULL)
        put("executed_count", executedCount)
        put("last_executed_at", lastExecutedAt ?: JSONObject.NULL)
    }

    companion object {
        fun fromJson(o: JSONObject?): ReminderReport {
            if (o == null) return ReminderReport()
            return ReminderReport(
                received = o.optBoolean("received", false),
                receivedCount = o.optInt("received_count", 0),
                lastReceivedAt = if (o.isNull("last_received_at")) null else o.optString("last_received_at"),
                executedCount = o.optInt("executed_count", 0),
                lastExecutedAt = if (o.isNull("last_executed_at")) null else o.optString("last_executed_at")
            )
        }
    }
}

data class Reminder(
    val id: String,
    val title: String,
    val time: String,
    val repeat: String,
    val intervalDays: Long?,
    val enabled: Boolean,
    val nextTriggerAt: String?,
    val createdAt: String? = null,
    val updatedAt: String? = null,
    val report: ReminderReport = ReminderReport()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("title", title)
        put("time", time)
        put("repeat", repeat)
        put("interval_days", intervalDays ?: JSONObject.NULL)
        put("enabled", enabled)
        put("next_trigger_at", nextTriggerAt ?: JSONObject.NULL)
        put("created_at", createdAt ?: JSONObject.NULL)
        put("updated_at", updatedAt ?: JSONObject.NULL)
        put("report", report.toJson())
    }

    companion object {
        fun fromJson(o: JSONObject): Reminder = Reminder(
            id = o.getString("id"),
            title = o.getString("title"),
            time = o.getString("time"),
            repeat = o.getString("repeat"),
            intervalDays = if (o.isNull("interval_days")) null else o.optLong("interval_days"),
            enabled = o.optBoolean("enabled", true),
            nextTriggerAt = if (o.isNull("next_trigger_at")) null else o.optString("next_trigger_at"),
            createdAt = if (o.isNull("created_at")) null else o.optString("created_at"),
            updatedAt = if (o.isNull("updated_at")) null else o.optString("updated_at"),
            report = ReminderReport.fromJson(o.optJSONObject("report"))
        )
    }
}