package com.trae.reminder.data

import android.content.Context
import org.json.JSONArray

object ReminderStore {
    private const val PREFS = "reminders"
    private const val KEY = "json"
    private const val KEY_LAST_SYNC = "last_sync"

    fun load(context: Context): List<Reminder> {
        val s = prefs(context).getString(KEY, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(s)
            (0 until arr.length()).map { Reminder.fromJson(arr.getJSONObject(it)) }
        }.getOrDefault(emptyList())
    }

    fun save(context: Context, items: List<Reminder>) {
        val arr = JSONArray()
        items.forEach { arr.put(it.toJson()) }
        prefs(context).edit().putString(KEY, arr.toString()).apply()
    }

    fun find(context: Context, id: String): Reminder? = load(context).find { it.id == id }

    fun setLastSync(context: Context, value: String) {
        prefs(context).edit().putString(KEY_LAST_SYNC, value).apply()
    }

    fun lastSync(context: Context): String =
        prefs(context).getString(KEY_LAST_SYNC, "") ?: ""

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
