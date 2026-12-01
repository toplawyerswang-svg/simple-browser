package com.trae.reminder

import com.trae.reminder.logic.QuietConfig
import com.trae.reminder.logic.QuietWindows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.LocalTime

class QuietWindowsTest {

    // 周一~周五 22:00 – 次日 08:00（跨零点）
    private val weekdayNight = QuietConfig(
        enabled = true,
        days = setOf(1, 2, 3, 4, 5),
        start = LocalTime.of(22, 0),
        end = LocalTime.of(8, 0)
    )

    private fun t(s: String) = LocalDateTime.parse(s.replace(' ', 'T'))

    @Test
    fun config_invalid_cases() {
        assertFalse(QuietConfig(enabled = false, days = setOf(1), start = LocalTime.of(22, 0), end = LocalTime.of(8, 0)).valid)
        assertFalse(QuietConfig(enabled = true, days = emptySet(), start = LocalTime.of(22, 0), end = LocalTime.of(8, 0)).valid)
        assertFalse(QuietConfig(enabled = true, days = setOf(1), start = LocalTime.of(8, 0), end = LocalTime.of(8, 0)).valid)
        assertTrue(weekdayNight.valid)
    }

    @Test
    fun quiet_inside_window_crossing_midnight() {
        // 2026-09-22 是周二（窗口从周二 22:00 到周三 08:00）
        assertTrue(QuietWindows.isQuiet(weekdayNight, t("2026-09-22 23:30:00")))
        assertTrue(QuietWindows.isQuiet(weekdayNight, t("2026-09-23 03:00:00")))
        assertTrue(QuietWindows.isQuiet(weekdayNight, t("2026-09-23 07:59:59")))
    }

    @Test
    fun quiet_outside_window() {
        assertFalse(QuietWindows.isQuiet(weekdayNight, t("2026-09-23 08:00:00")))  // 结束时刻不含
        assertFalse(QuietWindows.isQuiet(weekdayNight, t("2026-09-23 21:59:59")))
        assertFalse(QuietWindows.isQuiet(weekdayNight, t("2026-09-20 23:00:00")))  // 周日不在生效日
        assertFalse(QuietWindows.isQuiet(weekdayNight, t("2026-09-19 23:00:00")))  // 周六
    }

    @Test
    fun quiet_same_day_window() {
        val noon = QuietConfig(enabled = true, days = setOf(3), start = LocalTime.of(12, 0), end = LocalTime.of(14, 0))
        assertTrue(QuietWindows.isQuiet(noon, t("2026-09-23 12:00:00")))
        assertTrue(QuietWindows.isQuiet(noon, t("2026-09-23 13:30:00")))
        assertFalse(QuietWindows.isQuiet(noon, t("2026-09-23 14:00:00")))
        assertFalse(QuietWindows.isQuiet(noon, t("2026-09-24 13:00:00")))
    }

    @Test
    fun latest_end_boundary() {
        // 周三 10:00：周二晚的窗口已在 08:00 结束
        assertEquals(t("2026-09-23 08:00:00"), QuietWindows.latestEndedEnd(weekdayNight, t("2026-09-23 10:00:00")))
        // 周三 03:00（处于周二窗口内）：最近结束的是周一晚窗口，08:00 周二
        assertEquals(t("2026-09-22 08:00:00"), QuietWindows.latestEndedEnd(weekdayNight, t("2026-09-23 03:00:00")))
        // 恰在结束时刻：算已结束
        assertEquals(t("2026-09-23 08:00:00"), QuietWindows.latestEndedEnd(weekdayNight, t("2026-09-23 08:00:00")))
    }

    @Test
    fun next_end_boundary() {
        // 周三 10:00（白天）：下一个结束点是周三晚窗口，次日 08:00
        assertEquals(t("2026-09-24 08:00:00"), QuietWindows.nextEndAfter(weekdayNight, t("2026-09-23 10:00:00")))
        // 周三 03:00（窗口进行中）：结束点是当天 08:00
        assertEquals(t("2026-09-23 08:00:00"), QuietWindows.nextEndAfter(weekdayNight, t("2026-09-23 03:00:00")))
    }

    @Test
    fun missed_inside_window_detected() {
        // weekly 的触发点从基准 +7 天起算，基准需早于窗口所在周
        val drink = QuietWindows.Source("r1", "喝水", "2026-09-14 22:30:00", "weekly", null)
        val missed = QuietWindows.missedInWindows(
            weekdayNight, listOf(drink),
            fromExcl = t("2026-09-21 21:00:00"),
            until = t("2026-09-22 08:00:00"),
            includeActive = false
        )
        assertEquals(1, missed.size)
        assertEquals("r1", missed[0].source.id)
        assertEquals(t("2026-09-21 22:30:00"), missed[0].at)
    }

    @Test
    fun missed_outside_window_ignored() {
        // 白天 09:00 的每周提醒已在正常响铃，不属于"错过"
        val day = QuietWindows.Source("r2", "日报", "2026-09-15 09:00:00", "weekly", null)
        val missed = QuietWindows.missedInWindows(
            weekdayNight, listOf(day),
            fromExcl = t("2026-09-21 21:00:00"),
            until = t("2026-09-22 08:00:00"),
            includeActive = false
        )
        assertTrue(missed.isEmpty())
    }

    @Test
    fun missed_active_window_excluded_unless_includeActive() {
        // 周二 23:00，周二晚窗口进行中：22:30 的触发点默认不算，includeActive 时算
        val src = QuietWindows.Source("r1", "喝水", "2026-09-22 22:30:00", "once", null)
        val excluded = QuietWindows.missedInWindows(
            weekdayNight, listOf(src),
            fromExcl = t("2026-09-22 21:00:00"),
            until = t("2026-09-22 23:00:00"),
            includeActive = false
        )
        assertTrue(excluded.isEmpty())
        val included = QuietWindows.missedInWindows(
            weekdayNight, listOf(src),
            fromExcl = t("2026-09-22 21:00:00"),
            until = t("2026-09-22 23:00:00"),
            includeActive = true
        )
        assertEquals(1, included.size)
    }

    @Test
    fun missed_once_before_range_not_resurrected() {
        val old = QuietWindows.Source("r3", "过期单次", "2026-09-01 22:30:00", "once", null)
        val missed = QuietWindows.missedInWindows(
            weekdayNight, listOf(old),
            fromExcl = t("2026-09-21 21:00:00"),
            until = t("2026-09-22 08:00:00"),
            includeActive = false
        )
        assertTrue(missed.isEmpty())
    }

    @Test
    fun missed_window_end_boundary_excluded() {
        // 提醒定在 08:00 整 = 窗口结束时刻，不属于屏蔽范围
        val src = QuietWindows.Source("r4", "早安", "2026-09-22 08:00:00", "once", null)
        val missed = QuietWindows.missedInWindows(
            weekdayNight, listOf(src),
            fromExcl = t("2026-09-21 21:00:00"),
            until = t("2026-09-22 08:00:00"),
            includeActive = false
        )
        assertTrue(missed.isEmpty())
    }

    @Test
    fun disabled_config_no_windows() {
        val off = weekdayNight.copy(enabled = false)
        assertNull(QuietWindows.latestEndedEnd(off, t("2026-09-23 10:00:00")))
        assertNull(QuietWindows.nextEndAfter(off, t("2026-09-23 10:00:00")))
    }

    // ---------------- 免打扰区间（extraIntervals）----------------

    private val dndInterval = t("2026-09-22 12:00:00") to t("2026-09-22 16:00:00")

    @Test
    fun missed_inside_extra_interval_detected_without_quiet_config() {
        // 周期屏蔽未启用，仅手动免打扰区间：区间内触发点应被检出
        val src = QuietWindows.Source("r5", "开会提醒", "2026-09-22 14:00:00", "once", null)
        val missed = QuietWindows.missedInWindows(
            QuietConfig(enabled = false), listOf(src),
            fromExcl = t("2026-09-22 11:00:00"),
            until = t("2026-09-22 16:00:00"),
            includeActive = false,
            extraIntervals = listOf(dndInterval)
        )
        assertEquals(1, missed.size)
        assertEquals("r5", missed[0].source.id)
        assertEquals(t("2026-09-22 14:00:00"), missed[0].at)
    }

    @Test
    fun missed_in_both_window_and_extra_interval_counted_once() {
        // 触发点既在周期窗口又在免打扰区间：只补响一次
        val src = QuietWindows.Source("r6", "双静音", "2026-09-21 23:00:00", "once", null)
        val missed = QuietWindows.missedInWindows(
            weekdayNight, listOf(src),
            fromExcl = t("2026-09-21 21:00:00"),
            until = t("2026-09-22 08:00:00"),
            includeActive = false,
            extraIntervals = listOf(t("2026-09-21 22:30:00") to t("2026-09-22 02:00:00"))
        )
        assertEquals(1, missed.size)
    }

    @Test
    fun missed_outside_extra_interval_not_counted() {
        // 免打扰区间外的触发点不算错过
        val inside = QuietWindows.Source("r5", "区间内", "2026-09-22 14:00:00", "once", null)
        val outside = QuietWindows.Source("r7", "区间外", "2026-09-22 18:00:00", "once", null)
        val missed = QuietWindows.missedInWindows(
            QuietConfig(enabled = false), listOf(inside, outside),
            fromExcl = t("2026-09-22 11:00:00"),
            until = t("2026-09-22 20:00:00"),
            includeActive = false,
            extraIntervals = listOf(dndInterval)
        )
        assertEquals(listOf("r5"), missed.map { it.source.id })
    }

    @Test
    fun missed_extra_interval_start_inclusive_end_exclusive() {
        // 提醒定在区间开始时刻 12:00 整（含起点）应算错过；区间结束时刻 16:00 整不算
        val atStart = QuietWindows.Source("r8", "起点提醒", "2026-09-22 12:00:00", "once", null)
        val missedStart = QuietWindows.missedInWindows(
            QuietConfig(enabled = false), listOf(atStart),
            fromExcl = t("2026-09-22 11:00:00"),
            until = t("2026-09-22 20:00:00"),
            includeActive = false,
            extraIntervals = listOf(dndInterval)
        )
        assertEquals(1, missedStart.size)
        val atEnd = QuietWindows.Source("r9", "终点提醒", "2026-09-22 16:00:00", "once", null)
        val missedEnd = QuietWindows.missedInWindows(
            QuietConfig(enabled = false), listOf(atEnd),
            fromExcl = t("2026-09-22 11:00:00"),
            until = t("2026-09-22 20:00:00"),
            includeActive = false,
            extraIntervals = listOf(dndInterval)
        )
        assertTrue(missedEnd.isEmpty())
    }

    // ---------------- 补响时机决策（makeupDeferred）----------------
    // 场景原型：2026-12-01（周二）21:53 开免打扰、次日 00:53 退出，
    // 退出补响 19 条穿透当日屏蔽窗（22:00–08:00）

    @Test
    fun makeup_deferred_when_dnd_exits_inside_window() {
        // 免打扰退出时刻仍在屏蔽窗口内 → 一切补响推迟到窗口结束
        assertTrue(QuietWindows.makeupDeferred(weekdayNight, t("2026-12-02 00:53:04"), dndActive = false))
        assertTrue(QuietWindows.makeupDeferred(weekdayNight, t("2026-12-02 02:00:00"), dndActive = false))
        // 窗口结束时刻不含 → 窗口刚结束即可补响
        assertFalse(QuietWindows.makeupDeferred(weekdayNight, t("2026-12-02 08:00:00"), dndActive = false))
        // 白天免打扰退出（窗口外）→ 立即补响，维持原行为
        assertFalse(QuietWindows.makeupDeferred(weekdayNight, t("2026-12-01 15:00:00"), dndActive = false))
    }

    @Test
    fun makeup_deferred_while_dnd_active() {
        // 免打扰进行中一律推迟，无论是否在屏蔽窗口内
        assertTrue(QuietWindows.makeupDeferred(weekdayNight, t("2026-12-01 15:00:00"), dndActive = true))
        assertTrue(QuietWindows.makeupDeferred(weekdayNight, t("2026-12-01 23:30:00"), dndActive = true))
    }

    @Test
    fun makeup_not_deferred_when_quiet_disabled() {
        // 屏蔽功能停用时，退出免打扰立即补响；免打扰进行中仍推迟
        val off = QuietConfig(enabled = false)
        assertFalse(QuietWindows.makeupDeferred(off, t("2026-12-02 00:53:04"), dndActive = false))
        assertTrue(QuietWindows.makeupDeferred(off, t("2026-12-02 00:53:04"), dndActive = true))
    }
}
