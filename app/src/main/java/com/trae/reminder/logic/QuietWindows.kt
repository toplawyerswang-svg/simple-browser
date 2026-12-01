package com.trae.reminder.logic

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * 每日自动屏蔽配置。
 * days 为 ISO 周几（1=周一 … 7=周日）；窗口 = 生效日 d 的 [d+start, d+end)，
 * end <= start 表示跨零点（结束时刻属于次日）。start == end 视为无效配置。
 */
data class QuietConfig(
    val enabled: Boolean = false,
    val days: Set<Int> = emptySet(),
    val start: LocalTime = LocalTime.of(22, 0),
    val end: LocalTime = LocalTime.of(8, 0)
) {
    val valid: Boolean
        get() = enabled && days.isNotEmpty() && start != end
}

/** 屏蔽窗口与错过提醒的纯计算，无 Android 依赖，可直接单测 */
object QuietWindows {

    /** 参与"错过判断"的提醒来源（与 Reminder 解耦，便于纯 JVM 测试） */
    data class Source(
        val id: String,
        val title: String,
        val time: String,
        val repeat: String,
        val intervalDays: Long?
    )

    data class Missed(val source: Source, val at: LocalDateTime)

    /** now 是否处于屏蔽窗口内（含开始时刻，不含结束时刻） */
    fun isQuiet(c: QuietConfig, now: LocalDateTime): Boolean {
        if (!c.valid) return false
        // 窗口长度必小于 24h，只需检查今天与昨天开始的窗口
        for (back in 0..1L) {
            val d = now.minusDays(back)
            if (d.dayOfWeek.value !in c.days) continue
            val (s, e) = windowOf(d.toLocalDate(), c)
            if (!now.isBefore(s) && now.isBefore(e)) return true
        }
        return false
    }

    /** 最近一个已结束窗口的结束时刻（<= now）；没有则 null */
    fun latestEndedEnd(c: QuietConfig, now: LocalDateTime): LocalDateTime? {
        if (!c.valid) return null
        for (back in 0..8L) {
            val d = now.minusDays(back).toLocalDate()
            if (d.dayOfWeek.value !in c.days) continue
            val e = windowEnd(d, c)
            if (!e.isAfter(now)) return e
        }
        return null
    }

    /** 下一个窗口结束时刻（> now），用于排"补响"闹钟；配置无效则 null */
    fun nextEndAfter(c: QuietConfig, now: LocalDateTime): LocalDateTime? {
        if (!c.valid) return null
        for (ahead in -1..8) {
            val d = now.plusDays(ahead.toLong()).toLocalDate()
            if (d.dayOfWeek.value !in c.days) continue
            val e = windowEnd(d, c)
            if (e.isAfter(now)) return e
        }
        return null
    }

    /**
     * 此刻是否应当推迟一切补响：免打扰进行中，或当前正处于屏蔽窗口内。
     * 免打扰可能在窗口中结束（手动关/自动退出），其退出补响若立即执行会穿透夜间静音
     * （2026-12-02 实证：00:53 免打扰退出连补 19 条，打穿每日屏蔽窗），
     * 故统一推迟到窗口结束后的例行补响，由水位保证只补一次。
     */
    fun makeupDeferred(c: QuietConfig, now: LocalDateTime, dndActive: Boolean): Boolean =
        dndActive || isQuiet(c, now)

    /**
     * 反推 (fromExcl, until] 内落在屏蔽窗口中的提醒触发点。
     * includeActive=false 时只统计已结束的窗口（进行中窗口的错过留到窗口结束再补响）；
     * includeActive=true 时把进行中窗口已过去的部分也算上（用于改配置/关闭屏蔽时立即释放）。
     * extraIntervals：一次性静音区间（如手动免打扰会话，[start, end)），与周期窗口合并检测；
     * 区间需已结束（end <= until 由调用方保证）。周期配置无效时仅按 extraIntervals 检测。
     */
    fun missedInWindows(
        c: QuietConfig,
        sources: List<Source>,
        fromExcl: LocalDateTime,
        until: LocalDateTime,
        includeActive: Boolean,
        extraIntervals: List<Pair<LocalDateTime, LocalDateTime>> = emptyList()
    ): List<Missed> {
        if (!until.isAfter(fromExcl)) return emptyList()
        val intervals = ArrayList<Pair<LocalDateTime, LocalDateTime>>()
        if (c.valid) {
            var d = fromExcl.minusDays(1).toLocalDate()
            val lastDay = until.toLocalDate()
            while (!d.isAfter(lastDay)) {
                if (d.dayOfWeek.value in c.days) {
                    val (s, e) = windowOf(d, c)
                    val ended = !e.isAfter(until)
                    if (ended || (includeActive && !s.isAfter(until))) intervals += s to e
                }
                d = d.plusDays(1)
            }
        }
        intervals += extraIntervals
        if (intervals.isEmpty()) return emptyList()

        val out = ArrayList<Missed>()
        for (src in sources) {
            var ref = fromExcl.minusSeconds(1)
            var guard = 0
            while (guard++ < 400) {
                val occ = runCatching {
                    OccurrenceCalc.nextOccurrence(src.time, src.repeat, src.intervalDays, ref)
                }.getOrNull() ?: break
                if (!occ.isBefore(until)) break
                if (intervals.any { (s, e) -> !occ.isBefore(s) && occ.isBefore(e) }) {
                    out += Missed(src, occ)
                }
                ref = occ
            }
        }
        return out.sortedBy { it.at }
    }

    private fun windowEnd(d: LocalDate, c: QuietConfig): LocalDateTime {
        var e = d.atTime(c.end)
        if (!c.end.isAfter(c.start)) e = e.plusDays(1)
        return e
    }

    private fun windowOf(d: LocalDate, c: QuietConfig): Pair<LocalDateTime, LocalDateTime> =
        d.atTime(c.start) to windowEnd(d, c)
}
