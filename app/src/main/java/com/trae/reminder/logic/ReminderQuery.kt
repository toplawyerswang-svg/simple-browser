package com.trae.reminder.logic

import com.trae.reminder.data.Reminder
import java.time.LocalDateTime

/** 提醒在手机端展示时的三种状态 */
enum class ReminderState {
    /** 启用中且还有下一次触发 */
    ACTIVE,

    /** 服务端已停用（enabled=false） */
    PAUSED,

    /** 启用中但不再有触发（一次性提醒已过期） */
    EXPIRED
}

/**
 * 提醒列表的纯计算：状态分类、排序、搜索、历史清理范围。
 * 不依赖 Android，可直接在 JVM 单测。
 */
object ReminderQuery {
    private val SPLIT = Regex("\\s+")

    fun state(r: Reminder): ReminderState = when {
        !r.enabled -> ReminderState.PAUSED
        r.nextTriggerAt.isNullOrBlank() -> ReminderState.EXPIRED
        else -> ReminderState.ACTIVE
    }

    fun stateLabel(r: Reminder): String = when (state(r)) {
        ReminderState.ACTIVE -> "进行中"
        ReminderState.PAUSED -> "已停用"
        ReminderState.EXPIRED -> "已过期"
    }

    fun repeatLabel(r: Reminder): String = when (r.repeat) {
        "once" -> "单次"
        "weekly" -> "每周"
        "monthly" -> "每月"
        "yearly" -> "每年"
        "every_n_days" -> "每隔 ${r.intervalDays ?: 1} 天"
        else -> r.repeat
    }

    /** 进行中：按下次触发时间升序（无时间的排最后） */
    fun active(items: List<Reminder>): List<Reminder> =
        items.filter { state(it) == ReminderState.ACTIVE }
            .sortedWith(compareBy({ it.nextTriggerAt ?: "" }, { it.time }, { it.id }))

    /** 历史：已过期/已停用，按原定时间倒序（最新的在最前） */
    fun history(items: List<Reminder>): List<Reminder> =
        items.filter { state(it) != ReminderState.ACTIVE }
            .sortedWith(compareByDescending<Reminder> { it.time }.thenByDescending { it.id })

    fun ended(items: List<Reminder>): List<Reminder> =
        items.filter { state(it) != ReminderState.ACTIVE }

    fun expired(items: List<Reminder>): List<Reminder> =
        items.filter { state(it) == ReminderState.EXPIRED }

    /** 已过期且原定时间早于 cutoff（用于「清理 30 天前的历史」） */
    fun expiredBefore(items: List<Reminder>, cutoff: LocalDateTime): List<Reminder> =
        expired(items).filter { parseTime(it.time)?.isBefore(cutoff) == true }

    /**
     * 多关键词 AND 搜索：空格分隔，每个关键词都要命中标题/时间/重复规则/状态/ID。
     * 空查询视为全部命中。
     */
    fun matches(r: Reminder, query: String): Boolean {
        val tokens = query.trim().lowercase().split(SPLIT).filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return true
        val haystack = searchableText(r)
        return tokens.all { haystack.contains(it) }
    }

    fun searchableText(r: Reminder): String = buildString {
        append(r.title.lowercase()).append(' ')
        append(r.time.lowercase()).append(' ')
        append(repeatLabel(r).lowercase()).append(' ')
        append(stateLabel(r).lowercase()).append(' ')
        append(r.id.lowercase())
    }

    fun parseTime(s: String?): LocalDateTime? {
        if (s.isNullOrBlank()) return null
        return runCatching { LocalDateTime.parse(s.trim().replace(' ', 'T')) }.getOrNull()
    }
}