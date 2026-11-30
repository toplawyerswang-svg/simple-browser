package com.trae.simplebrowser.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** DouyinLink 纯函数测试（F-53）：链接提取/域名判定/直链挑选/去重键/标题清洗。 */
class DouyinLinkTest {

    @Test
    fun extract_share_url_from_douyin_share_text() {
        val text = "7.87 Kfx:/ 复制打开抖音，看看【某某的作品】全公司最老实的女员工" +
            "https://v.douyin.com/sdtGOFrpz3M/ 复制此链接，打开抖音搜索，直接观看视频！"
        assertEquals("https://v.douyin.com/sdtGOFrpz3M/", DouyinLink.extractShareUrl(text))
    }

    @Test
    fun extract_no_link_returns_null() {
        assertNull(DouyinLink.extractShareUrl("这是一段没有链接的文本"))
        assertNull(DouyinLink.extractShareUrl("https://example.com/abc"))
    }

    @Test
    fun extract_supports_iesdouyin_and_video_page() {
        // 链接含 query 属于链接本体，应整体保留（正则按可见 ASCII 连续段截断）
        assertEquals("https://www.iesdouyin.com/share/video/7658157163897949466/?region=CN&mid=1",
            DouyinLink.extractShareUrl("看看 https://www.iesdouyin.com/share/video/7658157163897949466/?region=CN&mid=1 结束"))
        assertEquals("https://www.douyin.com/video/7551013562999754010",
            DouyinLink.extractShareUrl("https://www.douyin.com/video/7551013562999754010"))
    }

    @Test
    fun is_douyin_url_domain_gate() {
        assertTrue(DouyinLink.isDouyinUrl("https://v.douyin.com/abc"))
        assertTrue(DouyinLink.isDouyinUrl("https://www.douyin.com/video/123"))
        assertTrue(DouyinLink.isDouyinUrl("https://www.iesdouyin.com/share/video/123/"))
        assertFalse(DouyinLink.isDouyinUrl("https://evil.com/video/123"))
        assertFalse(DouyinLink.isDouyinUrl("https://douyin.com.evil.com/abc"))
        assertFalse(DouyinLink.isDouyinUrl("not a url"))
    }

    @Test
    fun pick_media_prefers_audio_track() {
        val audio = "https://v26-web.douyinvod.com/x/media-audio-und-mp4a/?a=1"
        val video = "https://v26-web.douyinvod.com/x/media-video-avc1/?a=1"
        assertEquals(audio, DouyinLink.pickMediaUrl(listOf(video, audio)))
        assertEquals(audio, DouyinLink.pickMediaUrl(listOf(audio, video)))
    }

    @Test
    fun pick_media_never_selects_dash_video_only() {
        val video = "https://v26-web.douyinvod.com/x/media-video-avc1/?a=1"
        assertNull(DouyinLink.pickMediaUrl(listOf(video)))
    }

    @Test
    fun pick_media_hybrid_stream_fallback() {
        val hybrid = "https://v26-web.douyinvod.com/x/video/tos/cn/abc/?a=1"
        assertEquals(hybrid, DouyinLink.pickMediaUrl(listOf(hybrid)))
        assertNull(DouyinLink.pickMediaUrl(listOf("https://evil.com/x.mp4")))
    }

    @Test
    fun dedup_key_uses_aweme_id_not_signed_media_url() {
        assertEquals("dy:7551013562999754010",
            DouyinLink.dedupKey("https://www.douyin.com/video/7551013562999754010?x=1"))
        // 同一视频不同链接形态同键（aweme id 为真实 17 位长度）
        assertEquals(
            DouyinLink.dedupKey("https://www.douyin.com/video/7658157163897949466"),
            DouyinLink.dedupKey("https://www.iesdouyin.com/share/video/7658157163897949466/?region=CN"))
        // 短链退化：非空稳定
        val k1 = DouyinLink.dedupKey("https://v.douyin.com/abc/")
        assertTrue(k1.startsWith("dyurl:"))
        assertEquals(k1, DouyinLink.dedupKey("https://v.douyin.com/abc/"))
    }

    @Test
    fun clean_title_strips_suffix_and_caps_length() {
        assertEquals("全公司最老实的女员工",
            DouyinLink.cleanTitle("全公司最老实的女员工 - 抖音"))
        assertEquals("测试视频", DouyinLink.cleanTitle("测试视频 - 手机版"))
        assertEquals("抖音视频", DouyinLink.cleanTitle(""))
        assertEquals("抖音视频", DouyinLink.cleanTitle("douyin.com"))
        assertEquals(80, DouyinLink.cleanTitle("长".repeat(200)).length)
    }
    @Test
    fun pick_fresh_only_accepts_candidates_within_window() {
        val audio = "https://v26-web.douyinvod.com/x/media-audio/?a=1"
        val video = "https://v26-web.douyinvod.com/x/media-video-avc1/?a=1"
        val now = 1000_000L
        val window = 90_000L
        // 新鲜音频直接选中
        assertEquals(audio, DouyinLink.pickMediaUrlFresh(
            listOf(audio to now), now, window))
        // 过期签名一律不选（提交后服务端下载必失败）
        assertNull(DouyinLink.pickMediaUrlFresh(
            listOf(audio to now - window - 1), now, window))
        // 过期音频 + 新鲜混合流 → 选新鲜混合流，宁缺毋滥
        val hybrid = "https://v26-web.douyinvod.com/x/video/tos/cn/abc/?a=1"
        assertEquals(hybrid, DouyinLink.pickMediaUrlFresh(
            listOf(audio to now - window - 1, hybrid to now - 10), now, window))
        // 新鲜视频轨（无音轨）+ 过期音频 → 过期音频被滤掉后只剩视频轨 → 拒选
        assertNull(DouyinLink.pickMediaUrlFresh(
            listOf(audio to now - window - 1, video to now), now, window))
        // 空候选
        assertNull(DouyinLink.pickMediaUrlFresh(emptyList(), now, window))
    }
}
