package com.trae.reminder.logic

import java.time.Duration
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** 时间展示：相对时间（"12 分钟后"/"明天 09:00"）与紧凑时间 */
object TimeText {
    private val HM = DateTimeFormatter.ofPattern("HH:mm")
    private val MD_HM = DateTimeFormatter.ofPattern("MM-dd HH:mm")
    private val YMD_HM = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
    private val DAY_NAMES = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

    fun relative(target: LocalDateTime, now: LocalDateTime): String {
        if (!target.isAfter(now)) return "已过"
        val minutes = Duration.between(now, target).toMinutes()
        if (minutes < 1) return "不到 1 分钟"
        if (minutes < 60) return "$minutes 分钟后"
        val today = now.toLocalDate()
        return when {
            target.toLocalDate() == today -> "今天 ${target.format(HM)}"
            target.toLocalDate() == today.plusDays(1) -> "明天 ${target.format(HM)}"
            target.toLocalDate() == today.plusDays(2) -> "后天 ${target.format(HM)}"
            target.toLocalDate().isBefore(today.plusDays(7)) ->
                "${DAY_NAMES[target.dayOfWeek.value - 1]} ${target.format(HM)}"
            target.year == now.year -> target.format(MD_HM)
            else -> target.format(YMD_HM)
        }
    }

    /** 把 "yyyy-MM-dd HH:mm:ss" 压成 "MM-dd HH:mm"；今年以外带年份，解析失败原样返回 */
    fun short(raw: String?, now: LocalDateTime = LocalDateTime.now()): String {
        val t = ReminderQuery.parseTime(raw) ?: return raw.orEmpty()
        return if (t.year == now.year) t.format(MD_HM) else t.format(YMD_HM)
    }

    fun short(target: LocalDateTime, now: LocalDateTime): String =
        if (target.year == now.year) target.format(MD_HM) else target.format(YMD_HM)
}