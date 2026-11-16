package com.trae.reminder.logic

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.trae.reminder.DndReceiver
import com.trae.reminder.StatusService
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 手动免打扰：主页开关临时静音，默认 N 小时（用户可改，1–72）后自动退出。
 * 会话状态持久化（进程被杀/重启不丢）；期间到点的提醒不响铃（见 AlarmReceiver），
 * 退出时由 QuietHours 统一补响（免打扰区间作为 extraIntervals 参与反推错过）。
 */
object DndManager {
    private const val PREFS = "dnd"
    private const val KEY_ACTIVE = "active"
    private const val KEY_STARTED_AT = "started_at"
    private const val KEY_UNTIL = "until"
    private const val KEY_ENDED_AT = "ended_at"
    private const val KEY_HOURS = "hours"
    private const val REQUEST_CODE = 9003

    const val DEFAULT_HOURS = 4L
    const val MIN_HOURS = 1L
    const val MAX_HOURS = 72L

    private val FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    /** 默认时长（小时），开启免打扰时使用 */
    fun hours(context: Context): Long =
        prefs(context).getLong(KEY_HOURS, DEFAULT_HOURS).coerceIn(MIN_HOURS, MAX_HOURS)

    fun setHours(context: Context, hours: Long) {
        prefs(context).edit().putLong(KEY_HOURS, hours.coerceIn(MIN_HOURS, MAX_HOURS)).apply()
    }

    /** 当前是否处于免打扰中。退出闹钟被系统吞掉时按时间自愈：到点即视为已退出 */
    fun isActive(context: Context): Boolean = activeUntil(context) != null

    /** 当前会话的自动退出时刻；不在免打扰中返回 null */
    fun activeUntil(context: Context): LocalDateTime? {
        val p = prefs(context)
        if (!p.getBoolean(KEY_ACTIVE, false)) return null
        val until = parse(p.getString(KEY_UNTIL, null)) ?: return null
        return until.takeIf { LocalDateTime.now().isBefore(it) }
    }

    /** 最近一次会话的结束时刻（自动到期、手动关闭或闹钟被吞后的 until，均 <= now）；无记录返回 null */
    fun endedEnd(context: Context): LocalDateTime? {
        val now = LocalDateTime.now()
        parse(prefs(context).getString(KEY_ENDED_AT, null))?.let { return it.takeIf { e -> !e.isAfter(now) } }
        // 闹钟未触发但时间已过（自愈场景）：按 until 计
        val p = prefs(context)
        if (!p.getBoolean(KEY_ACTIVE, false)) return null
        val until = parse(p.getString(KEY_UNTIL, null)) ?: return null
        return until.takeIf { !it.isAfter(now) }
    }

    /** 最近一次会话区间 (开始, 结束]；供统一补响反推免打扰期间错过的触发点 */
    fun sessionInterval(context: Context): Pair<LocalDateTime, LocalDateTime>? {
        val start = parse(prefs(context).getString(KEY_STARTED_AT, null)) ?: return null
        val end = endedEnd(context) ?: return null
        if (!end.isAfter(start)) return null
        return start to end
    }

    /** 开启免打扰。先释放可能残留的上一轮会话（统一补响），再记录新会话 */
    fun enable(context: Context, hoursOverride: Long? = null) {
        QuietHours.catchUpIfNeeded(context)
        val hours = (hoursOverride ?: hours(context)).coerceIn(MIN_HOURS, MAX_HOURS)
        val now = LocalDateTime.now()
        val until = now.plusHours(hours)
        prefs(context).edit()
            .putBoolean(KEY_ACTIVE, true)
            .putString(KEY_STARTED_AT, now.format(FMT))
            .putString(KEY_UNTIL, until.format(FMT))
            .remove(KEY_ENDED_AT)
            .apply()
        scheduleExit(context)
        StatusService.start(context)
    }

    /**
     * 结束免打扰。manual=true（手动关开关）时未到点按当前时刻截断区间；
     * 随后统一补响错过的提醒（QuietHours 内部把免打扰区间纳入检测）
     */
    fun disable(context: Context, manual: Boolean) {
        val p = prefs(context)
        if (manual) cancelExit(context)
        if (p.getBoolean(KEY_ACTIVE, false)) {
            val now = LocalDateTime.now()
            val until = parse(p.getString(KEY_UNTIL, null)) ?: now
            val end = if (manual && until.isAfter(now)) now else until
            p.edit()
                .putBoolean(KEY_ACTIVE, false)
                .putString(KEY_ENDED_AT, end.format(FMT))
                .apply()
        }
        QuietHours.catchUpIfNeeded(context)
        StatusService.start(context)
    }

    /** 在自动退出时刻排精确闹钟；不在免打扰中则取消 */
    fun scheduleExit(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = pendingIntent(context)
        val at = rawUntil(context)
        if (at == null) {
            am.cancel(pi)
            return
        }
        // 已过点（闹钟曾被吞）也照排：立即触发 DndReceiver 走正常退出 + 补响
        val triggerAt = at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val canExact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        if (canExact) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
        } else {
            am.setWindow(AlarmManager.RTC_WAKEUP, triggerAt, 10 * 60_000L, pi)
        }
    }

    fun cancelExit(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(pendingIntent(context))
    }

    /** 会话的原始退出时刻（不判断是否已过，供排闹钟用）；无会话返回 null */
    private fun rawUntil(context: Context): LocalDateTime? {
        val p = prefs(context)
        if (!p.getBoolean(KEY_ACTIVE, false)) return null
        return parse(p.getString(KEY_UNTIL, null))
    }

    private fun pendingIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context, REQUEST_CODE,
        Intent(context, DndReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun parse(s: String?): LocalDateTime? =
        s?.let { runCatching { LocalDateTime.parse(it, FMT) }.getOrNull() }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
