package com.trae.reminder.data

import org.json.JSONObject

data class Reminder(
    val id: String,
    val title: String,
    val time: String,
    val repeat: String,
    val intervalDays: Long?,
    val enabled: Boolean,
    val nextTriggerAt: String?
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("title", title)
        put("time", time)
        put("repeat", repeat)
        put("interval_days", intervalDays ?: JSONObject.NULL)
        put("enabled", enabled)
        put("next_trigger_at", nextTriggerAt ?: JSONObject.NULL)
    }

    companion object {
        fun fromJson(o: JSONObject): Reminder = Reminder(
            id = o.getString("id"),
            title = o.getString("title"),
            time = o.getString("time"),
            repeat = o.getString("repeat"),
            intervalDays = if (o.isNull("interval_days")) null else o.getLong("interval_days"),
            enabled = o.optBoolean("enabled", true),
            nextTriggerAt = if (o.isNull("next_trigger_at")) null else o.getString("next_trigger_at")
        )
    }
}
