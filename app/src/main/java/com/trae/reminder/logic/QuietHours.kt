package com.trae.reminder.logic

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.trae.reminder.QuietReceiver
import com.trae.reminder.RingLauncher
import com.trae.reminder.StatusService
import com.trae.reminder.data.ReminderStore
import com.trae.reminder.data.ReportQueue
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 每日自动屏蔽：配置存本地 SharedPreferences。
 * 屏蔽期间闹钟到点不响铃；窗口结束后由补响逻辑反推错过的触发点并统一补响。
 * 手动免打扰（DndManager）复用同一条补响链路：免打扰区间作为 extraIntervals 参与
 * 错过反推，水位 last_processed 保证周期窗口与免打扰重叠的提醒只补响一次。
 */
object QuietHours {
    private const val PREFS = "quiet_hours"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_DAYS = "days"
    private const val KEY_START = "start"
    private const val KEY_END = "end"
    private const val KEY_LAST_PROCESSED = "last_processed"
    private const val REQUEST_CODE = 9002
    private const val MAX_LOOKBACK_DAYS = 7L

    private val FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    private val HM = DateTimeFormatter.ofPattern("HH:mm")

    fun config(context: Context): QuietConfig {
        val p = prefs(context)
        return QuietConfig(
            enabled = p.getBoolean(KEY_ENABLED, false),
            days = p.getString(KEY_DAYS, null)
                ?.split(',')?.mapNotNull { it.toIntOrNull() }?.toSet()
                ?: emptySet(),
            start = parseTime(p.getString(KEY_START, null), LocalTime.of(22, 0)),
            end = parseTime(p.getString(KEY_END, null), LocalTime.of(8, 0))
        )
    }

    /** 保存配置。旧配置若有未补响的错过（含进行中窗口已过去的部分），先立即补响再生效新配置 */
    fun applyConfig(context: Context, newCfg: QuietConfig) {
        val old = config(context)
        if (old.valid) catchUp(context, old, includeActive = true)
        prefs(context).edit()
            .putBoolean(KEY_ENABLED, newCfg.enabled)
            .putString(KEY_DAYS, newCfg.days.sorted().joinToString(","))
            .putString(KEY_START, newCfg.start.format(HM))
            .putString(KEY_END, newCfg.end.format(HM))
            .apply()
        // 仅首次使用时初始化水位；已有水位时不动，避免吞掉待补响进度（如免打扰中改配置被推迟的补响）
        if (lastProcessed(context) == null) markProcessed(context, LocalDateTime.now())
        // 按新配置再释放一次：若新配置已不在窗口内（如停用屏蔽/缩短窗口），
        // 此前被推迟的补响（含免打扰窗口内退出积压的）在此立即补响；仍在窗口内则继续推迟
        catchUpIfNeeded(context)
        scheduleCatchUp(context)
        StatusService.start(context)
    }

    fun isQuietNow(context: Context): Boolean =
        QuietWindows.isQuiet(config(context), LocalDateTime.now())

    /** 窗口结束（或开机/同步等时机）后检查并补响错过的提醒 */
    fun catchUpIfNeeded(context: Context) {
        val c = config(context)
        if (c.valid) catchUp(context, c, includeActive = false)
    }

    /** 当前待补响的错过数量（已结束但未补响的周期窗口 + 免打扰区间内的触发点） */
    fun pendingMissedCount(context: Context): Int {
        val c = config(context)
        val now = LocalDateTime.now()
        val from = lastProcessed(context)?.coerceAtLeast(now.minusDays(MAX_LOOKBACK_DAYS)) ?: return 0
        val until = listOfNotNull(
            QuietWindows.latestEndedEnd(c, now),
            DndManager.endedEnd(context)
        ).maxOrNull() ?: return 0
        if (!until.isAfter(from)) return 0
        return QuietWindows.missedInWindows(
            c, sources(context), from, until, includeActive = false,
            extraIntervals = listOfNotNull(DndManager.sessionInterval(context))
        ).size
    }

    /** 在下一个窗口结束时刻排精确闹钟；功能关闭则取消 */
    fun scheduleCatchUp(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = PendingIntent.getBroadcast(
            context, REQUEST_CODE,
            Intent(context, QuietReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val at = QuietWindows.nextEndAfter(config(context), LocalDateTime.now())
        if (at == null) {
            am.cancel(pi)
            return
        }
        val triggerAt = at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val canExact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        if (canExact) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
        } else {
            am.setWindow(AlarmManager.RTC_WAKEUP, triggerAt, 10 * 60_000L, pi)
        }
    }

    private fun catchUp(context: Context, c: QuietConfig, includeActive: Boolean) {
        val now = LocalDateTime.now()
        if (QuietWindows.makeupDeferred(c, now, DndManager.isActive(context))) {
            // 免打扰中/屏蔽窗口内：一切补响推迟（免打扰在窗口中退出时，
            // 由窗口结束的例行补响统一处理），不推进水位，避免吞掉待补响进度
            return
        }
        var from = lastProcessed(context)
        if (from == null) {
            // 首次启用：不追溯历史，从现在开始观察
            markProcessed(context, now)
            return
        }
        from = from.coerceAtLeast(now.minusDays(MAX_LOOKBACK_DAYS))
        // 补响边界取「周期窗口结束」与「免打扰会话结束」中更晚的一个（DndManager.endedEnd 已保证 <= now）
        val until = listOfNotNull(
            if (includeActive) now else QuietWindows.latestEndedEnd(c, now),
            DndManager.endedEnd(context)
        ).maxOrNull() ?: return
        if (!until.isAfter(from)) return

        val missed = QuietWindows.missedInWindows(
            c, sources(context), from, until, includeActive,
            extraIntervals = listOfNotNull(DndManager.sessionInterval(context))
        )
        markProcessed(context, until)
        if (missed.isNotEmpty()) {
            RingLauncher.ringMissed(context, missed.map { it.source.title to it.at })
            val reports = missed.map {
                ReportQueue.executed(context, it.source.id, it.at.format(FMT))
            }
            // 可能从主线程（改配置/开 App）调进来，网络上报放后台
            Thread { ReportQueue.flush(context, reports) }.start()
        }
        StatusService.start(context)
    }

    private fun sources(context: Context): List<QuietWindows.Source> =
        ReminderStore.load(context).filter { it.enabled }.map {
            QuietWindows.Source(it.id, it.title, it.time, it.repeat, it.intervalDays)
        }

    private fun lastProcessed(context: Context): LocalDateTime? =
        prefs(context).getString(KEY_LAST_PROCESSED, null)?.let {
            runCatching { LocalDateTime.parse(it, FMT) }.getOrNull()
        }

    private fun markProcessed(context: Context, at: LocalDateTime) {
        prefs(context).edit().putString(KEY_LAST_PROCESSED, at.format(FMT)).apply()
    }

    private fun parseTime(s: String?, fallback: LocalTime): LocalTime =
        s?.let { runCatching { LocalTime.parse(it, HM) }.getOrNull() } ?: fallback

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
