package com.trae.reminder.logic

import com.trae.reminder.data.Reminder

/**
 * 同步差异计算：只有新出现或服务端更新过的提醒才需要上报 received，
 * 避免每 5 分钟为几百条历史提醒重复上报回执。
 */
object SyncDiff {
    fun newlyReceived(fresh: List<Reminder>, cached: List<Reminder>): List<String> {
        val previous = cached.associateBy { it.id }
        return fresh.filter { r ->
            r.enabled && (previous[r.id] == null || previous[r.id]!!.updatedAt != r.updatedAt)
        }.map { it.id }
    }
}