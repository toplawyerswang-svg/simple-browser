package com.trae.reminder

import com.trae.reminder.logic.OccurrenceCalc
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime

class OccurrenceCalcTest {

    private fun t(s: String) = LocalDateTime.parse(s.replace(' ', 'T'))

    @Test
    fun once_future_returns_base() {
        val ref = t("2026-09-04 12:00:00")
        assertEquals(
            t("2026-09-05 08:00:00"),
            OccurrenceCalc.nextOccurrence("2026-09-05 08:00:00", "once", null, ref)
        )
    }

    @Test
    fun once_expired_returns_null() {
        val ref = t("2026-09-04 12:00:00")
        assertNull(OccurrenceCalc.nextOccurrence("2025-01-01 00:00:00", "once", null, ref))
    }

    @Test
    fun weekly_next_is_plus7d() {
        val ref = t("2026-09-04 12:00:00")
        assertEquals(
            t("2026-09-10 08:00:00"),
            OccurrenceCalc.nextOccurrence("2026-09-03 08:00:00", "weekly", null, ref)
        )
    }

    @Test
    fun monthly_clamps_to_month_end() {
        val ref = t("2026-09-04 12:00:00")
        assertEquals(
            t("2026-09-30 08:00:00"),
            OccurrenceCalc.nextOccurrence("2026-01-31 08:00:00", "monthly", null, ref)
        )
    }

    @Test
    fun yearly_leap_clamps_to_feb28() {
        val ref = t("2026-09-04 12:00:00")
        assertEquals(
            t("2027-02-28 09:00:00"),
            OccurrenceCalc.nextOccurrence("2024-02-29 09:00:00", "yearly", null, ref)
        )
    }

    @Test
    fun every_n_days_steps() {
        val ref = t("2026-09-04 07:30:00")
        assertEquals(
            t("2026-09-07 07:00:00"),
            OccurrenceCalc.nextOccurrence("2026-09-04 07:00:00", "every_n_days", 3L, ref)
        )
    }

    @Test
    fun unsupported_repeat_returns_null() {
        val ref = t("2026-09-04 12:00:00")
        assertNull(OccurrenceCalc.nextOccurrence("2026-09-05 08:00:00", "daily", null, ref))
    }
}
