package com.trae.reminder.data

import android.content.Context
import org.json.JSONArray

object ReminderStore {
    private const val PREFS = "reminders"
    private const val KEY = "json"
    private const val KEY_LAST_SYNC = "last_sync"
    private const val KEY_WATCH_VERSION = "watch_version"
    private const val KEY_WATCH_ENABLED = "watch_enabled"

    /** 是否开启后台实时监听（默认开启） */
    fun watchEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_WATCH_ENABLED, true)

    fun setWatchEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_WATCH_ENABLED, enabled).apply()
    }

    /** 服务端变更版本号；-1 表示尚未与服务端对齐 */
    fun watchVersion(context: Context): Long =
        prefs(context).getLong(KEY_WATCH_VERSION, -1L)

    fun setWatchVersion(context: Context, version: Long) {
        prefs(context).edit().putLong(KEY_WATCH_VERSION, version).apply()
    }

    fun load(context: Context): List<Reminder> {
        val s = prefs(context).getString(KEY, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(s)
            (0 until arr.length()).mapNotNull { i ->
                runCatching { Reminder.fromJson(arr.getJSONObject(i)) }.getOrNull()
            }
        }.getOrDefault(emptyList())
    }

    fun save(context: Context, items: List<Reminder>) {
        val arr = JSONArray()
        items.forEach { arr.put(it.toJson()) }
        prefs(context).edit().putString(KEY, arr.toString()).apply()
    }

    fun find(context: Context, id: String): Reminder? = load(context).find { it.id == id }

    fun replace(context: Context, reminder: Reminder) {
        val items = load(context)
        var found = false
        val updated = items.map {
            if (it.id == reminder.id) {
                found = true
                reminder
            } else {
                it
            }
        }
        save(context, if (found) updated else items + reminder)
    }

    fun remove(context: Context, id: String) {
        val items = load(context)
        if (items.none { it.id == id }) return
        save(context, items.filterNot { it.id == id })
    }

    /** 批量移除（清理历史时只写一次缓存） */
    fun removeAll(context: Context, ids: Collection<String>) {
        if (ids.isEmpty()) return
        val set = ids.toSet()
        val items = load(context)
        if (items.none { it.id in set }) return
        save(context, items.filterNot { it.id in set })
    }

    fun setLastSync(context: Context, value: String) {
        prefs(context).edit().putString(KEY_LAST_SYNC, value).apply()
    }

    fun lastSync(context: Context): String =
        prefs(context).getString(KEY_LAST_SYNC, "") ?: ""

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}