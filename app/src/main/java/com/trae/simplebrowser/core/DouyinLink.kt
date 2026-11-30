package com.trae.simplebrowser.core

import java.security.MessageDigest

/**
 * 抖音链接识别与直链挑选（纯字符串运算，可 JVM 单元测试）。
 *
 * F-53 设计要点（2026-11-30 ECS 探针实证）：
 * - 服务端已不解析分享短链（share 页纯 SSR 壳，正则通道失效），直链由轻舟 WebView
 *   渲染抖音页面时从网络层嗅探获得；
 * - 抖音网页版是 DASH 分轨流：音频轨 URL 带 media-audio、视频轨带 media-video（纯画面
 *   无音轨，转写不可用），因此选链时音频轨最优先，无 media 标记的混合流次之，
 *   media-video 一律不选（提交必失败，宁可提示重试）；
 * - 直链 URL 含时效签名（数小时过期），嗅探到须立即提交；
 * - 去重键必须取页面 URL 的 aweme_id：直链签名每次不同，不能作键。
 */
object DouyinLink {

    /** 分享文本里的抖音链接（短链/页面链都认） */
    private val LINK_REGEX = Regex(
        "https?://(?:(?:www\\.|v\\.)?(?:douyin|iesdouyin)\\.com|www\\.iesdouyin\\.com)/[!-~]+",
        RegexOption.IGNORE_CASE
    )

    /** 页面 URL 里的视频 id（/video/<id>、/share/video/<id>、note/<id>） */
    private val AWEME_ID_REGEX = Regex("/(?:video|note)/(\\d{6,})")

    /** 是否抖音站内链接（分享入口/网页菜单入口的门） */
    fun isDouyinUrl(url: String): Boolean {
        val host = runCatching { java.net.URI(url).host?.lowercase() }.getOrNull() ?: return false
        return host == "douyin.com" || host == "v.douyin.com" ||
            host.endsWith(".douyin.com") || host.endsWith(".iesdouyin.com")
    }

    /** 从分享文本提取第一条抖音链接；无则 null */
    fun extractShareUrl(text: String): String? =
        LINK_REGEX.findAll(text).firstOrNull()?.value?.trimEnd(',', '，', ')', '）')

    /** 页面 URL 里的视频 id；短链没有 id 返回 null（解析后才知道） */
    fun awemeIdOf(url: String): String? =
        AWEME_ID_REGEX.find(url)?.groupValues?.get(1)

    /** URL 是否抖音视频 CDN 直链 */
    fun isDouyinMediaUrl(url: String): Boolean {
        val host = runCatching { java.net.URI(url).host?.lowercase() }.getOrNull() ?: return false
        return host == "douyinvod.com" || host.endsWith(".douyinvod.com")
    }

    /**
     * 从嗅探到的 URL 列表（任意顺序）挑选可转写的直链：
     * DASH 音频轨 > 无 media 标记的混合流；media-video（纯画面）不选。同优先级取先出现的。
     */
    fun pickMediaUrl(urls: Iterable<String>): String? {
        var hybrid: String? = null
        for (u in urls) {
            if (!isDouyinMediaUrl(u)) continue
            val path = u.substringBefore('?')
            if (path.contains("media-audio")) return u
            if (!path.contains("media-video") && hybrid == null) hybrid = u
        }
        return hybrid
    }

    /**
     * 从带时间戳的候选（url → 最近活跃 uptimeMillis）挑可转写直链，只认 windowMs 内
     * 出现的新鲜签名：直链带时效签名，过期候选提交后服务端下载必失败，宁可当场重嗅探。
     */
    fun pickMediaUrlFresh(entries: List<Pair<String, Long>>, nowMs: Long, windowMs: Long): String? =
        pickMediaUrl(entries.filter { nowMs - it.second <= windowMs }.map { it.first })

    /** 去重键：优先 aweme_id（同视频任何链接形态同一键），短链退化用链接本身哈希 */
    fun dedupKey(pageUrl: String): String {
        val id = awemeIdOf(pageUrl)
        if (id != null) return "dy:$id"
        val d = MessageDigest.getInstance("SHA-256")
            .digest(pageUrl.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return "dyurl:" + d.take(20)
    }

    /** 页面标题清洗：去「 - 抖音」「 - 手机版」等尾缀、折叠空白、限长 */
    fun cleanTitle(raw: String?, fallback: String = "抖音视频"): String {
        var t = raw.orEmpty()
            .replace(Regex("\\s*[-–—|]\\s*抖音(网页版|手机版)?$"), "")
            .replace(Regex("\\s*[-–—|]\\s*手机版$"), "")
            .replace(Regex("[\\p{Cntrl}]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        // 页面加载中的 title 常是纯链接形态（douyin.com/video/...），不算有效标题
        if (t.isEmpty() || t == "抖音" || t.lowercase().contains("douyin.com")) t = fallback
        return t.take(80)
    }
}
