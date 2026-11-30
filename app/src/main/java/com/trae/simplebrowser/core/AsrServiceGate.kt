package com.trae.simplebrowser.core

/**
 * AsrProcessingService 前台服务门禁（纯函数，无 Android 依赖，可 JVM 单测）。
 *
 * 三类消费者——音视频转写（uris+opts）、微信聊天记录转存（uris+wxchat，无 opts）、
 * 抖音直链（douyin，无 uris/opts）。拒绝即 stopSelf；但 startForegroundService
 * 启动的请求若被拒，未 startForeground 会在 5 秒后被系统杀进程
 * （2026-11-30 事故：改写门禁弄丢 wxchat 豁免所致），故判定必须与三类消费者
 * 一一对应，不可只按新入口口径改写。
 */
object AsrServiceGate {
    fun allow(urisEmpty: Boolean, isDouyin: Boolean, isWxChat: Boolean,
              optsBlank: Boolean): Boolean {
        if (urisEmpty && !isDouyin) return false
        if (!isDouyin && !isWxChat && optsBlank) return false
        return true
    }
}
