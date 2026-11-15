package com.trae.reminder

import com.trae.reminder.data.Reminder
import com.trae.reminder.logic.SyncDiff
import org.junit.Assert.assertEquals
import org.junit.Test

class SyncDiffTest {

    private fun reminder(
        id: String,
        updated: String? = "2026-11-01 10:00:00",
        enabled: Boolean = true
    ) = Reminder(
        id = id,
        title = "标题",
        time = "2026-11-20 09:00:00",
        repeat = "once",
        intervalDays = null,
        enabled = enabled,
        nextTriggerAt = null,
        updatedAt = updated
    )

    @Test
    fun reports_only_new_or_updated() {
        val cached = listOf(reminder("a"), reminder("b"))
        val fresh = listOf(
            reminder("a"),
            reminder("b", updated = "2026-11-02 10:00:00"),
            reminder("c", updated = "2026-11-02 10:00:00")
        )
        assertEquals(listOf("b", "c"), SyncDiff.newlyReceived(fresh, cached))
    }

    @Test
    fun skips_disabled_items() {
        val fresh = listOf(reminder("a", enabled = false), reminder("b"))
        assertEquals(listOf("b"), SyncDiff.newlyReceived(fresh, emptyList()))
    }

    @Test
    fun empty_cache_reports_all_enabled() {
        val fresh = listOf(reminder("a"), reminder("b"), reminder("c", enabled = false))
        assertEquals(listOf("a", "b"), SyncDiff.newlyReceived(fresh, emptyList()))
    }
}