package com.trae.reminder.logic

import java.time.LocalDateTime

object OccurrenceCalc {
    private const val MAX_LOOP = 5000

    fun nextOccurrence(
        time: String,
        repeat: String,
        intervalDays: Long?,
        ref: LocalDateTime
    ): LocalDateTime? {
        val base = LocalDateTime.parse(time.trim().replace(' ', 'T'))
        if (repeat == "once") return if (base.isAfter(ref)) base else null
        val step = intervalDays ?: 0L
        for (k in 1..MAX_LOOP) {
            val candidate = when (repeat) {
                "weekly" -> base.plusDays(7L * k)
                "monthly" -> base.plusMonths(k.toLong())
                "yearly" -> base.plusYears(k.toLong())
                "every_n_days" -> base.plusDays(step * k)
                else -> return null
            }
            if (candidate.isAfter(ref)) return candidate
        }
        return null
    }
}
