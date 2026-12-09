package com.trae.simplebrowser

import android.content.Context
import com.trae.simplebrowser.core.HistoryEntry
import com.trae.simplebrowser.core.HistoryStore
import com.trae.simplebrowser.core.SearchEngines
import org.json.JSONArray
import org.json.JSONObject

data class Bookmark(
    val title: String,
    val url: String
)

object AppPrefs {
    private const val PREFS_NAME = "lite_browser_prefs"
    private const val KEY_HIDE_CONTROLS = "hide_controls"
    private const val KEY_BOOKMARKS_JSON = "bookmarks_json"
    private const val KEY_ASR_TOKEN = "asr_token"
    private const val KEY_ASR_USER = "asr_user"
    private const val KEY_IDENTITY_COUNT = "identity_count"
    private const val KEY_HISTORY_JSON = "history_json"
    private const val KEY_SEARCH_ENGINE = "search_engine_id"
    private const val KEY_HOME_PAGE = "home_page"
    private const val KEY_DATA_SAVER = "data_saver"
    private const val KEY_TEXT_ZOOM = "text_zoom"
    private const val KEY_PENDING_CLEAR_CACHE = "pending_clear_cache"
    private const val KEY_LOGIN_HINT_DISABLED_HOSTS = "login_hint_disabled_hosts"
    private const val KEY_SHARE_VALIDITY_HOURS = "share_validity_hours"
    private const val KEY_SHARE_MAX_OPENS = "share_max_opens"
    private const val KEY_ASR_RESULT_TEXT_SIZE = "asr_result_text_size"
    private const val KEY_ASR_RESULT_SCROLL = "asr_result_scroll_"
    private const val KEY_DOUYIN_PENDING_SNIFF = "douyin_pending_sniff"
    private const val KEY_DOUYIN_DEFERRED_SUBMIT = "douyin_deferred_submit"
    private const val KEY_DOUYIN_CLIP_SEEN = "douyin_clip_seen"
    private const val KEY_DOUYIN_SNIFF_QUEUE = "douyin_sniff_queue"
    private const val KEY_AUTO_ASR_ENABLED = "auto_asr_enabled"
    private const val KEY_AUTO_ASR_DIRS = "auto_asr_dirs"
    private const val KEY_AUTO_ASR_ENABLED_AT = "auto_asr_enabled_at"
    private const val KEY_AUTO_ASR_DONE_COUNT = "auto_asr_done_count"

    /** 嗅探等待队列（多视频并行提取）：嗅探单飞，余下的排队等自动续跑。 */
    fun getDouyinSniffQueue(context: Context): List<Pair<String, String>> {
        val s = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_DOUYIN_SNIFF_QUEUE, null) ?: return emptyList()
        val arr = runCatching { org.json.JSONArray(s) }.getOrNull() ?: return emptyList()
        val out = ArrayList<Pair<String, String>>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val u = o.optString("url")
            if (u.isNotEmpty()) out.add(u to o.optString("title"))
        }
        return out
    }

    fun setDouyinSniffQueue(context: Context, queue: List<Pair<String, String>>) {
        val arr = org.json.JSONArray()
        for ((url, title) in queue) {
            arr.put(org.json.JSONObject().put("url", url).put("title", title))
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putString(KEY_DOUYIN_SNIFF_QUEUE,
                if (queue.isEmpty()) null else arr.toString()).apply()
    }

    /** 抖音后台嗅探待办（url/title/ts JSON）：嗅探中途进程被杀/宿主销毁时留档，
     *  MainActivity 回前台自动续跑（DouyinFlow.resumePendingSniff）。 */
    fun getDouyinPendingSniff(context: Context): Triple<String, String, Long>? {
        val s = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_DOUYIN_PENDING_SNIFF, null) ?: return null
        val o = runCatching { JSONObject(s) }.getOrNull() ?: return null
        val url = o.optString("url")
        return if (url.isEmpty()) null else Triple(url, o.optString("title"), o.optLong("ts"))
    }

    fun setDouyinPendingSniff(context: Context, url: String, title: String?) {
        val o = JSONObject().put("url", url).put("title", title ?: "")
            .put("ts", System.currentTimeMillis())
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putString(KEY_DOUYIN_PENDING_SNIFF, o.toString()).apply()
    }

    fun clearDouyinPendingSniff(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .remove(KEY_DOUYIN_PENDING_SNIFF).apply()
    }

    /** 抖音延迟提交（嗅探完成后后台时机启动服务被拒时留档，回前台重提）。 */
    fun getDouyinDeferredSubmit(context: Context): List<String>? {
        val s = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_DOUYIN_DEFERRED_SUBMIT, null) ?: return null
        val o = runCatching { JSONObject(s) }.getOrNull() ?: return null
        val media = o.optString("media")
        return if (media.isEmpty()) null
        else listOf(media, o.optString("page"), o.optString("title"), o.optString("dedup"))
    }

    fun setDouyinDeferredSubmit(context: Context, mediaUrl: String, pageUrl: String,
                                displayTitle: String, dedupKey: String) {
        val o = JSONObject().put("media", mediaUrl).put("page", pageUrl)
            .put("title", displayTitle).put("dedup", dedupKey)
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putString(KEY_DOUYIN_DEFERRED_SUBMIT, o.toString()).apply()
    }

    fun clearDouyinDeferredSubmit(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .remove(KEY_DOUYIN_DEFERRED_SUBMIT).apply()
    }

    /** 剪贴板上次提示过的抖音链接：同一条只提示一次，不反复打扰。 */
    fun getDouyinClipSeen(context: Context): String? =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_DOUYIN_CLIP_SEEN, null)

    fun setDouyinClipSeen(context: Context, link: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putString(KEY_DOUYIN_CLIP_SEEN, link).apply()
    }

    /** 转写结果页正文字号（sp，13~24）：阅读体验偏好，跨会话保留（F-53）。 */
    fun getAsrResultTextSize(context: Context): Int =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_ASR_RESULT_TEXT_SIZE, 15)

    fun setAsrResultTextSize(context: Context, sizeSp: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putInt(KEY_ASR_RESULT_TEXT_SIZE, sizeSp.coerceIn(13, 24)).apply()
    }

    /** 转写结果页阅读进度（滚动位置，按任务记忆）：重开结果页回到上次读到的位置（F-53）。 */
    fun getAsrResultScroll(context: Context, taskId: String): Int =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_ASR_RESULT_SCROLL + taskId, -1)

    fun setAsrResultScroll(context: Context, taskId: String, scrollY: Int) {
        if (taskId.isEmpty()) return
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putInt(KEY_ASR_RESULT_SCROLL + taskId, scrollY).apply()
    }

    /** 已创建的身份数量（含身份1）；默认 1，即升级用户保持原单身份行为 */
    fun getIdentityCount(context: Context): Int {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_IDENTITY_COUNT, 1)
            .coerceAtLeast(1)
    }

    fun setIdentityCount(context: Context, count: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_IDENTITY_COUNT, count.coerceAtLeast(1))
            .apply()
    }

    fun getHideControls(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_HIDE_CONTROLS, false)
    }

    fun setHideControls(context: Context, hide: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_HIDE_CONTROLS, hide)
            .apply()
    }

    fun getAsrToken(context: Context): String {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_ASR_TOKEN, "")
            ?: ""
    }

    fun getAsrUser(context: Context): String {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_ASR_USER, "")
            ?: ""
    }

    fun setAsrAuth(context: Context, token: String, user: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ASR_TOKEN, token)
            .putString(KEY_ASR_USER, user)
            .apply()
    }

    fun clearAsrAuth(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_ASR_TOKEN)
            .remove(KEY_ASR_USER)
            .apply()
    }

    // ---------- 自动转写新录音（F-57） ----------

    fun isAutoAsrEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_AUTO_ASR_ENABLED, false)

    fun setAutoAsrEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_AUTO_ASR_ENABLED, enabled).apply()
    }

    /** 监听目录；null 表示从未配置过（首次进入设置页时按实际存在的候选目录播种）。 */
    fun getAutoAsrDirs(context: Context): List<String>? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!prefs.contains(KEY_AUTO_ASR_DIRS)) return null
        val arr = runCatching { JSONArray(prefs.getString(KEY_AUTO_ASR_DIRS, "[]")) }.getOrNull()
            ?: return emptyList()
        val out = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) {
            val path = arr.optString(i)
            if (path.isNotBlank()) out.add(path)
        }
        return out
    }

    fun setAutoAsrDirs(context: Context, dirs: List<String>) {
        val arr = JSONArray()
        for (d in dirs) arr.put(d)
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_AUTO_ASR_DIRS, arr.toString()).apply()
    }

    /** 开启时刻：早于该时间的录音一律不自动处理（避免首次开启灌入历史录音）。 */
    fun getAutoAsrEnabledAt(context: Context): Long =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getLong(KEY_AUTO_ASR_ENABLED_AT, 0L)

    fun setAutoAsrEnabledAt(context: Context, ts: Long) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putLong(KEY_AUTO_ASR_ENABLED_AT, ts).apply()
    }

    fun getAutoAsrDoneCount(context: Context): Int =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_AUTO_ASR_DONE_COUNT, 0)

    fun setAutoAsrDoneCount(context: Context, count: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putInt(KEY_AUTO_ASR_DONE_COUNT, count.coerceAtLeast(0)).apply()
    }

    /** 上次分享选择的有效期（小时）/可打开次数（0=不限）：录音分享与文件夹分享共用，
     *  下次打开分享设置时作为默认值。首次使用回落到产品默认 24 小时 / 5 次。 */
    fun getShareValidityHours(context: Context): Int {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_SHARE_VALIDITY_HOURS, 24)
    }

    fun getShareMaxOpens(context: Context): Int {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_SHARE_MAX_OPENS, 5)
    }

    fun setShareDefaults(context: Context, validityHours: Int, maxOpens: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_SHARE_VALIDITY_HOURS, validityHours)
            .putInt(KEY_SHARE_MAX_OPENS, maxOpens)
            .apply()
    }

    fun getBookmarks(context: Context): List<Bookmark> {
        val json = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_BOOKMARKS_JSON, "[]")
            ?: "[]"

        val array = runCatching { JSONArray(json) }.getOrElse { JSONArray() }
        val result = ArrayList<Bookmark>(array.length())
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val title = obj.optString("title", "")
            val url = obj.optString("url", "")
            if (url.isNotBlank()) {
                result.add(Bookmark(title, url))
            }
        }
        return result
    }

    fun isBookmarked(context: Context, url: String): Boolean {
        return getBookmarks(context).any { it.url == url }
    }

    fun addBookmark(context: Context, title: String, url: String) {
        val current = getBookmarks(context).toMutableList()
        if (current.any { it.url == url }) return
        current.add(0, Bookmark(title, url))
        saveBookmarks(context, current)
    }

    fun removeBookmark(context: Context, url: String) {
        val current = getBookmarks(context).filterNot { it.url == url }
        saveBookmarks(context, current)
    }

    private fun saveBookmarks(context: Context, bookmarks: List<Bookmark>) {
        val array = JSONArray()
        for (b in bookmarks) {
            val obj = JSONObject()
            obj.put("title", b.title)
            obj.put("url", b.url)
            array.put(obj)
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_BOOKMARKS_JSON, array.toString())
            .apply()
    }

    // ---------- 浏览历史（F-15） ----------
    fun getHistory(context: Context): List<HistoryEntry> {
        val json = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_HISTORY_JSON, "[]")
            ?: "[]"
        val array = runCatching { JSONArray(json) }.getOrElse { return emptyList() }
        val result = ArrayList<HistoryEntry>(array.length())
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val url = obj.optString("url", "")
            if (url.isNotBlank()) {
                result.add(HistoryEntry(obj.optString("title", url), url, obj.optLong("ts", 0L)))
            }
        }
        return result
    }

    fun addHistory(context: Context, title: String, url: String) {
        if (!url.startsWith("http")) return
        val updated = HistoryStore.add(getHistory(context), title, url, System.currentTimeMillis())
        saveHistory(context, updated)
    }

    fun removeHistory(context: Context, url: String) {
        saveHistory(context, HistoryStore.remove(getHistory(context), url))
    }

    fun clearHistory(context: Context) {
        saveHistory(context, emptyList())
    }

    private fun saveHistory(context: Context, entries: List<HistoryEntry>) {
        val array = JSONArray()
        for (e in entries) {
            val obj = JSONObject()
            obj.put("title", e.title)
            obj.put("url", e.url)
            obj.put("ts", e.ts)
            array.put(obj)
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_HISTORY_JSON, array.toString())
            .apply()
    }

    // ---------- 搜索引擎 / 主页 / 浏览体验（F-15） ----------
    fun getSearchEngineId(context: Context): String =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_SEARCH_ENGINE, SearchEngines.DEFAULT_ID)
            ?: SearchEngines.DEFAULT_ID

    fun setSearchEngineId(context: Context, id: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_SEARCH_ENGINE, id).apply()
    }

    /** 主页为空时返回 null，调用方用默认主页 */
    fun getHomePage(context: Context): String? =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_HOME_PAGE, null)?.takeIf { it.isNotBlank() }

    fun setHomePage(context: Context, url: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_HOME_PAGE, url.trim()).apply()
    }

    fun isDataSaver(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_DATA_SAVER, false)

    fun setDataSaver(context: Context, value: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_DATA_SAVER, value).apply()
    }

    /** 网页文字缩放百分比，范围 50-200；非法值回落 100 */
    fun getTextZoom(context: Context): Int =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_TEXT_ZOOM, 100)
            .coerceIn(50, 200)

    fun setTextZoom(context: Context, percent: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putInt(KEY_TEXT_ZOOM, percent.coerceIn(50, 200)).apply()
    }

    /** 用户点过「此网站不再提示」的站点（跨身份登录态提示），不再打扰 */
    fun getLoginHintDisabledHosts(context: Context): Set<String> =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getStringSet(KEY_LOGIN_HINT_DISABLED_HOSTS, emptySet()) ?: emptySet()

    fun addLoginHintDisabledHost(context: Context, host: String) {
        if (host.isBlank()) return
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val updated = prefs.getStringSet(KEY_LOGIN_HINT_DISABLED_HOSTS, emptySet()).orEmpty() + host
        prefs.edit().putStringSet(KEY_LOGIN_HINT_DISABLED_HOSTS, updated).apply()
    }

    /** 设置页发起的"清缓存"请求，由 MainActivity.onResume 执行（缓存清理需要 WebView 实例） */
    fun consumePendingClearCache(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val pending = prefs.getBoolean(KEY_PENDING_CLEAR_CACHE, false)
        if (pending) prefs.edit().putBoolean(KEY_PENDING_CLEAR_CACHE, false).apply()
        return pending
    }

    fun markPendingClearCache(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_PENDING_CLEAR_CACHE, true).apply()
    }
}
