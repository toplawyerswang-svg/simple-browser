package com.trae.simplebrowser.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoAsrRulesTest {

    private val enabledAt = 1_000_000L

    @Test
    fun audioExtensionsRecognizedCaseInsensitive() {
        assertTrue(AutoAsrRules.isAudioFile("通话-张三-202612091747.m4a"))
        assertTrue(AutoAsrRules.isAudioFile("录音机-20261209-1900.M4A"))
        assertTrue(AutoAsrRules.isAudioFile("a.amr"))
        assertFalse(AutoAsrRules.isAudioFile("a.txt"))
        assertFalse(AutoAsrRules.isAudioFile("noext"))
        assertEquals("audio/mp4", AutoAsrRules.mimeOf("x.m4a"))
        assertEquals("audio/amr", AutoAsrRules.mimeOf("x.AMR"))
    }

    @Test
    fun ignoredNamesSkipped() {
        assertTrue(AutoAsrRules.isIgnoredName(".hidden.m4a"))
        assertTrue(AutoAsrRules.isIgnoredName("rec.tmp"))
        assertTrue(AutoAsrRules.isIgnoredName("rec.part"))
        assertTrue(AutoAsrRules.isIgnoredName("rec.crdownload"))
        assertFalse(AutoAsrRules.isIgnoredName("通话-张三.m4a"))
    }

    @Test
    fun candidateRequiresNewEnoughAndBigEnough() {
        val now = enabledAt + 60_000
        assertTrue(AutoAsrRules.isCandidate("通话-张三.m4a", 20_000, enabledAt + 1_000, enabledAt, now))
        // 开启前的历史录音不处理
        assertFalse(AutoAsrRules.isCandidate("通话-旧.m4a", 20_000, enabledAt - 1, enabledAt, now))
        // 太小（刚创建/空文件）不处理
        assertFalse(AutoAsrRules.isCandidate("通话-小.m4a", 1024, enabledAt + 1_000, enabledAt, now))
        // 非音频不处理
        assertFalse(AutoAsrRules.isCandidate("笔记.txt", 20_000, enabledAt + 1_000, enabledAt, now))
        // 未配置开启时间时保守不处理
        assertFalse(AutoAsrRules.isCandidate("通话-张三.m4a", 20_000, enabledAt + 1_000, 0, now))
    }

    @Test
    fun trackableIncludesSmallInProgressFiles() {
        val now = enabledAt + 60_000
        // 刚开始录、还很小：先纳入待定（等变大且稳定再上传）
        assertTrue(AutoAsrRules.isTrackable("通话-张三.m4a", enabledAt + 1, enabledAt, now))
        assertFalse(AutoAsrRules.isCandidate("通话-张三.m4a", 1024, enabledAt + 1, enabledAt, now))
        // 开启前的历史录音仍不跟踪
        assertFalse(AutoAsrRules.isTrackable("通话-旧.m4a", enabledAt - 1, enabledAt, now))
    }

    @Test
    fun futureMtimeBeyondSkewRejected() {
        val now = enabledAt + 60_000
        // 允许 5 分钟内的时钟偏差
        assertTrue(AutoAsrRules.isCandidate("a.m4a", 20_000, now + 60_000, enabledAt, now))
        // 超过 5 分钟视为异常时间戳
        assertFalse(AutoAsrRules.isCandidate("a.m4a", 20_000, now + 10 * 60_000, enabledAt, now))
    }

    @Test
    fun seenKeyChangesWhenFileOverwritten() {
        assertEquals("p|1|2", AutoAsrRules.seenKey("p", 1, 2))
        assertTrue(AutoAsrRules.seenKey("p", 1, 2) != AutoAsrRules.seenKey("p", 1, 3))
    }

    @Test
    fun parseSerializeRoundTrip() {
        val map = AutoAsrRules.parseSeen("k1\t1\t0\t100\nk2\t0\t2\t200\n\nbadline")
        assertEquals(2, map.size)
        assertTrue(map["k1"]!!.ok)
        assertFalse(map["k2"]!!.ok)
        assertEquals(2, map["k2"]!!.attempts)
        val text = AutoAsrRules.serializeSeen(map)
        val again = AutoAsrRules.parseSeen(text)
        assertEquals(map, again)
    }

    @Test
    fun putSeenEvictsOldest() {
        var map = LinkedHashMap<String, AutoAsrRules.SeenEntry>()
        for (i in 0 until AutoAsrRules.MAX_SEEN + 5) {
            map = AutoAsrRules.putSeen(map, "k$i", AutoAsrRules.SeenEntry(true, 0, i.toLong()))
        }
        assertEquals(AutoAsrRules.MAX_SEEN, map.size)
        assertFalse(map.containsKey("k0"))
        assertTrue(map.containsKey("k${AutoAsrRules.MAX_SEEN + 4}"))
    }

    @Test
    fun shouldProcessHonorsSuccessFailureAndRetryGap() {
        val now = 10_000_000L
        assertTrue(AutoAsrRules.shouldProcess(null, now))
        assertFalse(AutoAsrRules.shouldProcess(AutoAsrRules.SeenEntry(true, 0, now), now))
        // 失败后 5 分钟内不重试
        assertFalse(AutoAsrRules.shouldProcess(
            AutoAsrRules.SeenEntry(false, 1, now - 60_000), now))
        // 超过重试间隔可重试
        assertTrue(AutoAsrRules.shouldProcess(
            AutoAsrRules.SeenEntry(false, 1, now - AutoAsrRules.RETRY_GAP_MS), now))
        // 达到上限不再重试
        assertFalse(AutoAsrRules.shouldProcess(
            AutoAsrRules.SeenEntry(false, AutoAsrRules.MAX_ATTEMPTS,
                now - 10 * AutoAsrRules.RETRY_GAP_MS), now))
    }

    @Test
    fun stabilityWindow() {
        assertFalse(AutoAsrRules.isStable(1_000, 1_000))
        assertTrue(AutoAsrRules.isStable(1_000, 1_000 + AutoAsrRules.SETTLE_MS))
    }

    @Test
    fun dedupeNestedDirsKeepsParents() {
        val dirs = listOf(
            "/storage/emulated/0/Sounds",
            "/storage/emulated/0/Sounds/CallRecord",
            "/storage/emulated/0/Recordings",
            "/storage/emulated/0/Sounds/",
            "/storage/emulated/0/Recordings/CallRecord"
        )
        assertEquals(
            listOf("/storage/emulated/0/Sounds", "/storage/emulated/0/Recordings"),
            AutoAsrRules.dedupeNestedDirs(dirs)
        )
    }
}