package com.trae.simplebrowser.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartFilingTest {

    private fun folder(id: String, name: String, conf: Double) =
        SmartFiling.Target("folder", id, name, conf, "理由")

    private fun newFolder(name: String, conf: Double) =
        SmartFiling.Target("new", "", name, conf, "新建")

    @Test
    fun labelsAndPercent() {
        assertEquals("建议移入「张三案」 · 86%",
            SmartFiling.chip(folder("f1", "张三案", 0.864)))
        assertEquals("建议新建「李四」并移入 · 55%",
            SmartFiling.chip(newFolder("李四", 0.55)))
        assertEquals(93, SmartFiling.percent(0.93))
        assertEquals(100, SmartFiling.percent(1.7))
        assertEquals(0, SmartFiling.percent(-0.2))
    }

    @Test
    fun pendingCountOnlyTasksWithTargets() {
        val tasks = listOf(
            SmartFiling.Task("a", "a", listOf(folder("f1", "A", 0.8))),
            SmartFiling.Task("b", "b", emptyList()),
            SmartFiling.Task("c", "c", listOf(newFolder("C", 0.6)))
        )
        assertEquals(2, SmartFiling.pendingCount(tasks))
    }

    @Test
    fun selectTopConfidentUsesTopOnlyAndThreshold() {
        val tasks = listOf(
            SmartFiling.Task("a", "a", listOf(
                folder("f1", "低", 0.60), folder("f2", "高", 0.90))),
            SmartFiling.Task("b", "b", listOf(folder("f1", "A", 0.80))),
            SmartFiling.Task("c", "c", listOf(newFolder("C", 0.95)))
        )
        val picked = SmartFiling.selectTopConfident(tasks)
        assertEquals(2, picked.size)
        assertEquals("f2", picked[0].target.folderId)
        assertEquals("C", picked[1].target.name)
        assertEquals("new", picked[1].target.kind)
    }

    @Test
    fun groupExistingDedupesStable() {
        val choices = listOf(
            SmartFiling.Choice("t1", folder("f1", "A", 0.9)),
            SmartFiling.Choice("t1", folder("f1", "A", 0.9)),
            SmartFiling.Choice("t2", folder("f1", "A", 0.8)),
            SmartFiling.Choice("t3", folder("f2", "B", 0.7)),
            SmartFiling.Choice("t4", newFolder("新夹", 0.6))
        )
        val groups = SmartFiling.groupExisting(choices)
        assertEquals(listOf("f1", "f2"), groups.keys.toList())
        assertEquals(listOf("t1", "t2"), groups["f1"])
        assertEquals(listOf("t3"), groups["f2"])
    }

    @Test
    fun groupNewMergesCaseInsensitive() {
        val choices = listOf(
            SmartFiling.Choice("t1", newFolder("新客户", 0.7)),
            SmartFiling.Choice("t2", newFolder("新客户", 0.6)),
            SmartFiling.Choice("t3", newFolder("NewCase", 0.5)),
            SmartFiling.Choice("t4", newFolder("newcase", 0.4))
        )
        val groups = SmartFiling.groupNew(choices)
        assertEquals(2, groups.size)
        assertEquals(listOf("t1", "t2"), groups["新客户"])
        assertEquals(listOf("t3", "t4"), groups["NewCase"])
    }

    @Test
    fun chunkHonorsFolderLimit() {
        val ids = (0 until 101).map { "t$it" }
        val chunks = SmartFiling.chunk(ids)
        assertEquals(3, chunks.size)
        assertEquals(50, chunks[0].size)
        assertEquals(50, chunks[1].size)
        assertEquals(1, chunks[2].size)
        assertTrue(SmartFiling.chunk(emptyList()).isEmpty())
    }

    @Test
    fun folderNameNormalization() {
        assertEquals("张三案", SmartFiling.normalizeFolderName("  张三案 \n"))
        assertNull(SmartFiling.normalizeFolderName("   "))
        assertEquals(100, SmartFiling.normalizeFolderName("x".repeat(120))!!.length)
        assertEquals("现有案", SmartFiling.resolveFolderName("现有案", listOf("现有案")))
        assertEquals("新名字", SmartFiling.resolveFolderName(" 新名字 ", listOf("别的")))
        assertEquals("Existing", SmartFiling.resolveFolderName("existing", listOf("Existing")))
        assertNull(SmartFiling.resolveFolderName(" ", listOf("Existing")))
    }
}