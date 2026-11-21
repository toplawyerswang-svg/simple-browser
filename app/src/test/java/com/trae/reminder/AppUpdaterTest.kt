package com.trae.reminder

import com.trae.reminder.logic.AppUpdater
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AppUpdaterTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun manifest(
        code: Long = 6,
        name: String = "1.4.0",
        sha: String = "a".repeat(64),
        size: Long = 6572249,
        url: String = "/api/reminder/app/apk",
        notes: String = "修复若干问题",
    ): JSONObject = JSONObject()
        .put("versionCode", code)
        .put("versionName", name)
        .put("sha256", sha)
        .put("size", size)
        .put("url", url)
        .put("notes", notes)

    // ---- parseManifest：合法清单 ----

    @Test
    fun parseManifest_valid() {
        val info = AppUpdater.parseManifest(manifest())
        assertEquals(6L, info?.versionCode)
        assertEquals("1.4.0", info?.versionName)
        assertEquals("a".repeat(64), info?.sha256)
        assertEquals(6572249L, info?.size)
        assertEquals("/api/reminder/app/apk", info?.path)
        assertEquals("修复若干问题", info?.notes)
    }

    @Test
    fun parseManifest_nullOrMissingFields() {
        assertNull(AppUpdater.parseManifest(null))
        assertNull(AppUpdater.parseManifest(JSONObject()))
        assertNull(AppUpdater.parseManifest(manifest(code = 0)))
        assertNull(AppUpdater.parseManifest(manifest(code = -1)))
        assertNull(AppUpdater.parseManifest(manifest(name = "  ")))
        assertNull(AppUpdater.parseManifest(manifest(size = 0)))
        // 非法下载路径：防清单被改后引到外部地址
        assertNull(AppUpdater.parseManifest(manifest(url = "http://evil.example/apk")))
        assertNull(AppUpdater.parseManifest(manifest(url = "/api/reminder/app/other")))
        // sha256 必须是 64 位十六进制
        assertNull(AppUpdater.parseManifest(manifest(sha = "short")))
        assertNull(AppUpdater.parseManifest(manifest(sha = "z".repeat(64))))
    }

    // ---- isUpdateAvailable：只认 versionCode ----

    @Test
    fun isUpdateAvailable_byVersionCode() {
        val info = AppUpdater.parseManifest(manifest(code = 6))
        assertTrue(AppUpdater.isUpdateAvailable(info, 5L))
        assertFalse(AppUpdater.isUpdateAvailable(info, 6L))
        assertFalse(AppUpdater.isUpdateAvailable(info, 7L))
        assertFalse(AppUpdater.isUpdateAvailable(null, 5L))
    }

    // ---- sha256 校验 ----

    @Test
    fun sha256Hex_knownVector() {
        val f = tmp.newFile("sample.bin")
        f.writeBytes("abc".toByteArray())
        // sha256("abc") 标准测试向量
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            AppUpdater.sha256Hex(f)
        )
    }

    @Test
    fun verify_passesAndDeletesOnMismatch() {
        val good = tmp.newFile("good.bin")
        good.writeBytes("abc".toByteArray())
        assertTrue(AppUpdater.verify(good, "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad".uppercase()))
        assertTrue(good.exists())

        val bad = tmp.newFile("bad.bin")
        bad.writeBytes("abd".toByteArray())
        assertFalse(AppUpdater.verify(bad, "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"))
        // 校验不过时文件应被删除，防止损坏包被误装
        assertFalse(bad.exists())
    }
}
