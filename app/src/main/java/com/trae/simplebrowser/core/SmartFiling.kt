package com.trae.simplebrowser.core

/**
 * 智能归档的纯展示/选择逻辑（无 Android 依赖，可 JVM 单测）。
 * 服务端给出建议候选；这里负责列表 chip 文案、待确认计数、高置信度选择、
 * 按目标夹分组、每组 ≤50 分片、新建夹名清洗与同名复用。
 */
object SmartFiling {

    /** 一个候选目标：kind=folder 现有夹；kind=new 建议新建（folderId 为空）。 */
    data class Target(
        val kind: String,
        val folderId: String,
        val name: String,
        val confidence: Double,
        val reason: String
    )

    /** 一条录音 + 它的候选目标。 */
    data class Task(val id: String, val title: String, val targets: List<Target>)

    /** 一条「录音 → 目标夹」选择。 */
    data class Choice(val taskId: String, val target: Target)

    fun percent(confidence: Double): Int =
        (confidence.coerceIn(0.0, 1.0) * 100).toInt()

    fun label(target: Target): String =
        if (target.kind == "new") "建议新建「${target.name}」并移入"
        else "建议移入「${target.name}」"

    fun chip(target: Target): String = label(target) + " · ${percent(target.confidence)}%"

    /** 有候选的录音条数（列表入口/审核页计数）。 */
    fun pendingCount(tasks: List<Task>): Int = tasks.count { it.targets.isNotEmpty() }

    fun top(task: Task): Target? = task.targets.maxByOrNull { it.confidence }

    /** 全选高置信度：每条录音只取最高分候选，且达到阈值。 */
    fun selectTopConfident(tasks: List<Task>, threshold: Double = 0.85): List<Choice> =
        tasks.mapNotNull { task ->
            top(task)?.takeIf { it.confidence >= threshold }?.let { Choice(task.id, it) }
        }

    /** 现有夹分组：folderId → taskIds（稳定顺序，去重）。 */
    fun groupExisting(choices: List<Choice>): LinkedHashMap<String, MutableList<String>> {
        val out = LinkedHashMap<String, MutableList<String>>()
        for (c in choices) {
            if (c.target.kind != "folder" || c.target.folderId.isBlank()) continue
            val list = out.getOrPut(c.target.folderId) { ArrayList() }
            if (!list.contains(c.taskId)) list.add(c.taskId)
        }
        return out
    }

    /** 新建夹分组：夹名 → taskIds；同名（忽略大小写）合并到首次出现的名字。 */
    fun groupNew(choices: List<Choice>): LinkedHashMap<String, MutableList<String>> {
        val out = LinkedHashMap<String, MutableList<String>>()
        val canonical = HashMap<String, String>()
        for (c in choices) {
            if (c.target.kind != "new") continue
            val name = normalizeFolderName(c.target.name) ?: continue
            val key = canonical[name.lowercase()] ?: name.also { canonical[it.lowercase()] = it }
            val list = out.getOrPut(key) { ArrayList() }
            if (!list.contains(c.taskId)) list.add(c.taskId)
        }
        return out
    }

    /** 服务端单夹 50 条上限：按 50 一片提交。 */
    fun chunk(ids: List<String>, max: Int = 50): List<List<String>> =
        ids.chunked(max.coerceAtLeast(1))

    /** 夹名清洗：去控制字符、trim、限 100 字；空串返回 null。 */
    fun normalizeFolderName(raw: String): String? {
        val s = raw.trim().replace(Regex("[\\p{Cntrl}]"), "").take(100).trim()
        return s.ifEmpty { null }
    }

    /** 新建夹提交前：与现有夹同名（忽略大小写）则复用现有名字，否则用清洗后的输入。 */
    fun resolveFolderName(raw: String, existingNames: List<String>): String? {
        val name = normalizeFolderName(raw) ?: return null
        return existingNames.firstOrNull { it.equals(name, ignoreCase = true) } ?: name
    }
}