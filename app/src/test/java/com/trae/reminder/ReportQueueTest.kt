package com.trae.reminder

import com.trae.reminder.data.ReportQueue
import org.junit.Assert.assertEquals
import org.junit.Test

class ReportQueueTest {

    @Test
    fun buildReportHasAllFields() {
        val r = ReportQueue.buildReport("received", "abc123", "dev1", "2026-09-04 12:00:00")
        assertEquals("abc123", r.getString("reminder_id"))
        assertEquals("dev1", r.getString("device_id"))
        assertEquals("received", r.getString("event"))
        assertEquals("2026-09-04 12:00:00", r.getString("at"))
    }

    @Test
    fun buildReportExecuted() {
        val r = ReportQueue.buildReport("executed", "abc123", "dev1", "2026-09-04 12:00:05")
        assertEquals("executed", r.getString("event"))
        assertEquals("abc123", r.getString("reminder_id"))
    }
}
