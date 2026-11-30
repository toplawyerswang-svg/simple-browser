package com.trae.simplebrowser.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** FolderDeepLink 纯函数测试（F-54）：分享页唤起原生资料夹的深链构建与解析。 */
class FolderDeepLinkTest {

    @Test
    fun build_plain_and_share() {
        assertEquals("lightboat://asr/folder/ab12cd3401",
            FolderDeepLink.build("ab12cd3401", false))
        assertEquals("lightboat://asr/folder/ab12cd3401?share=1",
            FolderDeepLink.build("ab12cd3401", true))
    }

    @Test
    fun parse_round_trip() {
        val t = FolderDeepLink.parse(FolderDeepLink.build("ab12cd3401", true))
        assertEquals("ab12cd3401", t?.folderId)
        assertTrue(t?.autoShare == true)
        val plain = FolderDeepLink.parse(FolderDeepLink.build("ab12cd3401"))
        assertFalse(plain?.autoShare == true)
    }

    @Test
    fun parse_is_case_insensitive_for_scheme_host_and_path() {
        val t = FolderDeepLink.parse("LightBoat://ASR/Folder/AB12CD3401")
        assertEquals("ab12cd3401", t?.folderId)
    }

    @Test
    fun parse_rejects_other_scheme_and_host() {
        assertNull(FolderDeepLink.parse("https://asr/folder/ab12cd3401"))
        assertNull(FolderDeepLink.parse("lightboat://other/folder/ab12cd3401"))
        assertNull(FolderDeepLink.parse("lightboat://asr/folders/ab12cd3401"))
        assertNull(FolderDeepLink.parse("lightboat://asr/folder"))
    }

    @Test
    fun parse_rejects_missing_or_bad_id() {
        assertNull(FolderDeepLink.parse("lightboat://asr/folder/"))
        assertNull(FolderDeepLink.parse("lightboat://asr/folder/xyz12345"))
        assertNull(FolderDeepLink.parse("lightboat://asr/folder/ab12cd3401/extra"))
        assertNull(FolderDeepLink.parse("lightboat://asr"))
        assertNull(FolderDeepLink.parse(""))
        assertNull(FolderDeepLink.parse(null))
    }

    @Test
    fun parse_tolerates_extra_query_but_only_share_1_enables_auto_share() {
        val t = FolderDeepLink.parse("lightboat://asr/folder/ab12cd3401?from=chat&share=1")
        assertTrue(t?.autoShare == true)
        assertFalse(FolderDeepLink.parse("lightboat://asr/folder/ab12cd3401?share=0")?.autoShare == true)
        assertFalse(FolderDeepLink.parse("lightboat://asr/folder/ab12cd3401?share=true")?.autoShare == true)
        assertFalse(FolderDeepLink.parse("lightboat://asr/folder/ab12cd3401?share")?.autoShare == true)
    }

    @Test
    fun parse_trims_surrounding_whitespace() {
        assertEquals("ab12cd3401",
            FolderDeepLink.parse("  lightboat://asr/folder/ab12cd3401 \n")?.folderId)
    }
}