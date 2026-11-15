package com.trae.reminder

import com.trae.reminder.data.Reminder
import com.trae.reminder.data.ReminderReport
import com.trae.reminder.logic.ReminderQuery
import com.trae.reminder.logic.ReminderState
import com.trae.reminder.logic.TimeText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class ReminderQueryTest {

    private fun t(s: String): LocalDateTime = LocalDateTime.parse(s.replace(' ', 'T'))

    private fun reminder(
        id: String,
        title: String = "标题",
        time: String = "2026-11-20 09:00:00",
        repeat: String = "once",
        enabled: Boolean = true,
        next: String? = null,
        interval: Long? = null
    ) = Reminder(
        id = id,
        title = title,
        time = time,
        repeat = repeat,
        intervalDays = interval,
        enabled = enabled,
        nextTriggerAt = next
    )

    @Test
    fun state_active_paused_expired() {
        assertEquals(ReminderState.ACTIVE, ReminderQuery.state(reminder("a", next = "2026-11-20 09:00:00")))
        assertEquals(ReminderState.PAUSED, ReminderQuery.state(reminder("b", enabled = false)))
        assertEquals(ReminderState.EXPIRED, ReminderQuery.state(reminder("c")))
    }

    @Test
    fun active_sorted_by_next_trigger() {
        val items = listOf(
            reminder("a", next = "2026-11-22 09:00:00"),
            reminder("b", next = "2026-11-20 09:00:00"),
            reminder("c", enabled = false, time = "2026-11-19 09:00:00")
        )
        val active = ReminderQuery.active(items)
        assertEquals(listOf("b", "a"), active.map { it.id })
    }

    @Test
    fun history_sorted_by_time_desc_and_excludes_active() {
        val items = listOf(
            reminder("a", time = "2026-11-01 09:00:00"),
            reminder("b", time = "2026-11-03 09:00:00"),
            reminder("c", time = "2026-11-02 09:00:00", next = "2026-12-01 09:00:00", repeat = "monthly")
        )
        val history = ReminderQuery.history(items)
        assertEquals(listOf("b", "a"), history.map { it.id })
    }

    @Test
    fun ended_includes_expired_and_paused() {
        val items = listOf(
            reminder("active", next = "2026-11-20 09:00:00"),
            reminder("expired"),
            reminder("paused", enabled = false)
        )
        assertEquals(setOf("expired", "paused"), ReminderQuery.ended(items).map { it.id }.toSet())
    }

    @Test
    fun search_by_title_is_case_insensitive() {
        val r = reminder("a", title = "WeChat 监听掉线")
        assertTrue(ReminderQuery.matches(r, "wechat"))
        assertTrue(ReminderQuery.matches(r, "掉线"))
        assertFalse(ReminderQuery.matches(r, "钉钉"))
    }

    @Test
    fun search_requires_all_tokens() {
        val r = reminder("a", title = "微信监听掉线", time = "2026-11-20 09:00:00")
        assertTrue(ReminderQuery.matches(r, "微信 11-20"))
        assertFalse(ReminderQuery.matches(r, "微信 11-21"))
    }

    @Test
    fun search_matches_repeat_and_state_labels() {
        val weekly = reminder("a", repeat = "weekly", next = "2026-11-22 09:00:00")
        assertTrue(ReminderQuery.matches(weekly, "每周"))
        assertTrue(ReminderQuery.matches(weekly, "进行中"))

        val expired = reminder("b")
        assertTrue(ReminderQuery.matches(expired, "已过期"))
        assertTrue(ReminderQuery.matches(expired, "单次"))
    }

    @Test
    fun empty_query_matches_everything() {
        assertTrue(ReminderQuery.matches(reminder("a"), ""))
        assertTrue(ReminderQuery.matches(reminder("a"), "   "))
    }

    @Test
    fun expired_before_cutoff() {
        val items = listOf(
            reminder("old", time = "2026-09-01 09:00:00"),
            reminder("recent", time = "2026-11-10 09:00:00"),
            reminder("active", time = "2026-09-01 09:00:00", next = "2026-12-01 09:00:00")
        )
        val result = ReminderQuery.expiredBefore(items, t("2026-10-16 00:00:00"))
        assertEquals(listOf("old"), result.map { it.id })
    }

    @Test
    fun repeat_label_formats_interval() {
        assertEquals("每隔 3 天", ReminderQuery.repeatLabel(reminder("a", repeat = "every_n_days", interval = 3)))
        assertEquals("每周", ReminderQuery.repeatLabel(reminder("b", repeat = "weekly")))
        assertEquals("自定义", ReminderQuery.repeatLabel(reminder("c", repeat = "自定义")))
    }

    @Test
    fun relative_time_text() {
        val now = t("2026-11-15 20:00:00")
        assertEquals("已过", TimeText.relative(t("2026-11-15 19:59:00"), now))
        assertEquals("5 分钟后", TimeText.relative(t("2026-11-15 20:05:00"), now))
        assertEquals("今天 22:30", TimeText.relative(t("2026-11-15 22:30:00"), now))
        assertEquals("明天 09:00", TimeText.relative(t("2026-11-16 09:00:00"), now))
        assertEquals("后天 09:00", TimeText.relative(t("2026-11-17 09:00:00"), now))
        assertEquals("周五 09:00", TimeText.relative(t("2026-11-20 09:00:00"), now))
        assertEquals("12-01 09:00", TimeText.relative(t("2026-12-01 09:00:00"), now))
        assertEquals("2027-01-01 09:00", TimeText.relative(t("2027-01-01 09:00:00"), now))
    }

    @Test
    fun short_time_text() {
        val now = t("2026-11-15 20:00:00")
        assertEquals("11-20 09:00", TimeText.short("2026-11-20 09:00:00", now))
        assertEquals("2027-01-02 08:30", TimeText.short("2027-01-02 08:30:00", now))
        assertEquals("", TimeText.short(null, now))
        assertEquals("bad", TimeText.short("bad", now))
    }
}