package com.trae.simplebrowser.core

/**
 * 录音自动转写的纯判定逻辑（无 Android 依赖，可 JVM 单测）。
 *
 * 设计要点：
 * - 只认录音机产出的音频文件（m4a/amr/...），跳过隐藏文件与下载未完成的临时文件；
 * - 开启时刻（enabledAt）之前的文件一律不处理，避免首次开启把几年历史录音一次灌进转写服务；
 * - 文件必须连续两次扫描大小/mtime 不变且已静置 [SETTLE_MS]，避免录到一半就上传；
 * - 已处理索引以 path|size|mtime 为键：同一文件改名/覆盖后算新文件，可重新转写；
 * - 失败最多重试 [MAX_ATTEMPTS] 次，两次重试至少间隔 [RETRY_GAP_MS]。
 */
object AutoAsrRules {

    const val MIN_SIZE_BYTES = 8L * 1024
    const val SETTLE_MS = 8_000L
    const val MAX_ATTEMPTS = 3
    const val RETRY_GAP_MS = 5L * 60 * 1000
    const val MAX_SEEN = 2000

    /** 录音机导出的音频扩展名 → MIME（与 AsrShareFlow 的 EXT_MIME 保持口径一致）。 */
    val AUDIO_EXT_MIME: Map<String, String> = linkedMapOf(
        "m4a" to "audio/mp4",
        "mp3" to "audio/mpeg",
        "amr" to "audio/amr",
        "wav" to "audio/x-wav",
        "aac" to "audio/aac",
        "ogg" to "audio/ogg",
        "flac" to "audio/flac",
        "opus" to "audio/opus",
        "3gp" to "audio/3gpp"
    )

    fun mimeOf(fileName: String): String? =
        AUDIO_EXT_MIME[fileName.substringAfterLast('.', "").lowercase()]

    fun isAudioFile(fileName: String): Boolean = mimeOf(fileName) != null

    /** 隐藏文件（. 开头）与常见半成品后缀不参与扫描。 */
    fun isIgnoredName(fileName: String): Boolean {
        if (fileName.isEmpty() || fileName.startsWith(".")) return true
        val lower = fileName.lowercase()
        return lower.endsWith(".tmp") || lower.endsWith(".part") ||
            lower.endsWith(".crdownload") || lower.endsWith(".pending")
    }

    /** 是否属于「开启后新产生的录音文件」（不看大小）：扫描阶段先纳入待定，
     *  录制中的文件会持续变大，等大小稳定且达到下限才真正上传。 */
    fun isTrackable(fileName: String, lastModified: Long, enabledAt: Long, now: Long): Boolean {
        if (enabledAt <= 0L) return false
        if (isIgnoredName(fileName) || !isAudioFile(fileName)) return false
        // mtime 允许 5 分钟时钟偏差（文件系统时间与系统时间偶尔不同步）
        if (lastModified > now + 5L * 60 * 1000) return false
        return lastModified >= enabledAt
    }

    /** 是否是开启后新产生、已足够大、扩展名受支持的录音。 */
    fun isCandidate(fileName: String, size: Long, lastModified: Long,
                    enabledAt: Long, now: Long): Boolean {
        if (!isTrackable(fileName, lastModified, enabledAt, now)) return false
        return size >= MIN_SIZE_BYTES
    }

    /** 已处理索引键：路径 + 大小 + mtime，覆盖/改名后视为新文件。 */
    fun seenKey(path: String, size: Long, lastModified: Long): String =
        "$path|$size|$lastModified"

    data class SeenEntry(val ok: Boolean, val attempts: Int, val updatedAt: Long)

    /** 索引文本：每行 `key\tok(0/1)\tattempts\tupdatedAt`，保持插入顺序（LinkedHashMap）。 */
    fun parseSeen(text: String): LinkedHashMap<String, SeenEntry> {
        val map = LinkedHashMap<String, SeenEntry>()
        for (line in text.lineSequence()) {
            if (line.isBlank()) continue
            val parts = line.split('\t')
            if (parts.size < 4) continue
            val attempts = parts[2].toIntOrNull() ?: continue
            val ts = parts[3].toLongOrNull() ?: continue
            map[parts[0]] = SeenEntry(ok = parts[1] == "1", attempts = attempts, updatedAt = ts)
        }
        return map
    }

    fun serializeSeen(map: Map<String, SeenEntry>): String =
        map.entries.joinToString("\n") { (key, e) ->
            "$key\t${if (e.ok) 1 else 0}\t${e.attempts}\t${e.updatedAt}"
        }

    /** 写入并淘汰最早条目；同键覆盖排到最末。 */
    fun putSeen(map: LinkedHashMap<String, SeenEntry>, key: String, entry: SeenEntry):
            LinkedHashMap<String, SeenEntry> {
        val next = LinkedHashMap(map)
        next.remove(key)
        next[key] = entry
        while (next.size > MAX_SEEN) {
            next.remove(next.keys.first())
        }
        return next
    }

    /** 该文件当前是否应当处理：没见过 → 处理；成功过 → 跳过；失败过 → 限次限间隔重试。 */
    fun shouldProcess(entry: SeenEntry?, now: Long): Boolean = when {
        entry == null -> true
        entry.ok -> false
        entry.attempts >= MAX_ATTEMPTS -> false
        else -> now - entry.updatedAt >= RETRY_GAP_MS
    }

    /** 首次看到的时间已过静置窗口 → 视为写入完成，可上传。 */
    fun isStable(firstSeenAt: Long, now: Long, settleMs: Long = SETTLE_MS): Boolean =
        now - firstSeenAt >= settleMs

    /** 去掉被父目录覆盖的子目录，避免同一文件被扫描两次。输入路径需已规范化。 */
    fun dedupeNestedDirs(dirs: List<String>): List<String> {
        val sorted = dirs.map { it.trimEnd('/') }
            .filter { it.isNotEmpty() }
            .distinct()
            .sortedBy { it.length }
        val out = ArrayList<String>()
        for (dir in sorted) {
            if (out.any { dir == it || dir.startsWith("$it/") }) continue
            out.add(dir)
        }
        return out
    }
}