package com.trae.simplebrowser.core

import com.trae.simplebrowser.core.AsrServiceGate
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * AsrProcessingService 门禁纯函数测试（F-53 事故回归拦截）：
 * 三类消费者必须全部放行，错杀任何一类都会 stopSelf 未 startForeground，
 * 触发系统 FGS 5 秒超时直接杀进程（2026-11-30 微信转存真机崩溃事故）。
 */
class AsrServiceGateTest {

    @Test
    fun wxchat_without_opts_is_allowed() {
        // 微信聊天记录转存：uris 非空 + wxchat 标记，无 opts —— 事故场景回归
        assertTrue(AsrServiceGate.allow(
            urisEmpty = false, isDouyin = false, isWxChat = true, optsBlank = true))
    }

    @Test
    fun douyin_without_uris_or_opts_is_allowed() {
        // 抖音直链：无 uris 无 opts，仅 douyin 标记
        assertTrue(AsrServiceGate.allow(
            urisEmpty = true, isDouyin = true, isWxChat = false, optsBlank = true))
    }

    @Test
    fun asr_with_uris_and_opts_is_allowed() {
        // 常规音视频转写：uris + opts
        assertTrue(AsrServiceGate.allow(
            urisEmpty = false, isDouyin = false, isWxChat = false, optsBlank = false))
    }

    @Test
    fun asr_missing_opts_is_denied() {
        // 非法调用：uris 有但既非 wxchat 也非 douyin 且无 opts —— 照旧拒绝
        assertFalse(AsrServiceGate.allow(
            urisEmpty = false, isDouyin = false, isWxChat = false, optsBlank = true))
    }

    @Test
    fun empty_intent_is_denied() {
        // 空 intent（服务重启重建）—— 照旧拒绝
        assertFalse(AsrServiceGate.allow(
            urisEmpty = true, isDouyin = false, isWxChat = false, optsBlank = true))
    }
}
