package com.trae.simplebrowser.core

import java.net.URLDecoder
import java.net.URLEncoder

/**
 * 分享页 → 原生资料夹的深链（F-54）：`lightboat://asr/folder/<fid>[?share=1]`
 *
 * 聊天记录分享页的「进入资料夹 / 分享资料夹」不再走网页版阉割目录，而是用这个深链
 * 唤起 FolderActivity 的完整详情界面；`share=1` 表示进夹后直接弹出原生的
 * 「分享有效期 / 打开次数」参数框。仅供轻舟自己的 WebView 拦截（MainActivity /
 * SettingsActivity 预览），未在 Manifest 注册，外部应用无法用该 scheme 拉起。
 *
 * 纯字符串解析（不依赖 android.net.Uri），JVM 单测直跑。
 */
object FolderDeepLink {

    const val SCHEME = "lightboat"
    const val HOST = "asr"

    /** 与服务端资料夹 id 口径一致（`_folder_owned` 的 [0-9a-f]{6,32}）。 */
    private val FID_RE = Regex("^[0-9a-f]{6,32}$")

    data class Target(val folderId: String, val autoShare: Boolean)

    fun build(folderId: String, autoShare: Boolean = false): String {
        val base = "$SCHEME://$HOST/folder/" + URLEncoder.encode(folderId, "UTF-8")
        return if (autoShare) "$base?share=1" else base
    }

    /** 解析成功返回目标；非本 scheme/主机/路径或 id 非法一律 null（调用方按普通导航处理）。 */
    fun parse(url: String?): Target? {
        val raw = url?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val queryAt = raw.indexOf('?')
        val pathPart = if (queryAt >= 0) raw.substring(0, queryAt) else raw
        val query = if (queryAt >= 0) raw.substring(queryAt + 1) else ""
        val schemeAt = pathPart.indexOf("://")
        if (schemeAt <= 0) return null
        if (!pathPart.substring(0, schemeAt).equals(SCHEME, ignoreCase = true)) return null
        val afterScheme = pathPart.substring(schemeAt + 3)
        val hostEnd = afterScheme.indexOf('/')
        if (hostEnd <= 0) return null
        if (!afterScheme.substring(0, hostEnd).equals(HOST, ignoreCase = true)) return null
        val path = afterScheme.substring(hostEnd)
        val prefix = "/folder/"
        if (!path.startsWith(prefix, ignoreCase = true)) return null
        val encoded = path.substring(prefix.length)
        // 只允许单个路径段：多一层路径视为非法，避免把 /folder/x/y 当成有效深链
        if (encoded.isEmpty() || encoded.contains('/')) return null
        val fid = runCatching { URLDecoder.decode(encoded, "UTF-8") }.getOrNull() ?: return null
        if (!FID_RE.matches(fid.lowercase())) return null
        val autoShare = query.split('&').any { part ->
            val kv = part.split('=', limit = 2)
            kv[0].equals("share", ignoreCase = true) && kv.getOrNull(1) == "1"
        }
        return Target(fid.lowercase(), autoShare)
    }
}