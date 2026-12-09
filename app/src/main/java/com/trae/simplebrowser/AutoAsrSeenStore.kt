package com.trae.simplebrowser

import android.content.Context
import android.util.Log
import com.trae.simplebrowser.core.AutoAsrRules
import java.io.File

/** 自动转写已处理索引的持久层：filesDir 下 TSV，读写加锁（照 AsrDupStore 模式）。
 *  扫描线程与处理线程都会访问，锁只保证不写坏文件。 */
object AutoAsrSeenStore {
    private const val TAG = "AutoAsrSeen"
    private const val FILE_NAME = "auto_asr_seen.tsv"
    private val lock = Any()

    fun load(context: Context): LinkedHashMap<String, AutoAsrRules.SeenEntry> = synchronized(lock) {
        AutoAsrRules.parseSeen(read(context))
    }

    fun find(context: Context, key: String): AutoAsrRules.SeenEntry? = synchronized(lock) {
        AutoAsrRules.parseSeen(read(context))[key]
    }

    fun mark(context: Context, key: String, ok: Boolean, attempts: Int) {
        synchronized(lock) {
            val map = AutoAsrRules.putSeen(
                AutoAsrRules.parseSeen(read(context)), key,
                AutoAsrRules.SeenEntry(ok, attempts, System.currentTimeMillis())
            )
            runCatching {
                File(context.filesDir, FILE_NAME)
                    .writeText(AutoAsrRules.serializeSeen(map), Charsets.UTF_8)
            }.onFailure { Log.w(TAG, "seen index write failed", it) }
        }
    }

    /** 清空已处理索引（不会删除录音文件；之后仅处理新产生的录音）。 */
    fun reset(context: Context) {
        synchronized(lock) {
            runCatching { File(context.filesDir, FILE_NAME).delete() }
                .onFailure { Log.w(TAG, "seen index reset failed", it) }
        }
    }

    private fun read(context: Context): String =
        runCatching { File(context.filesDir, FILE_NAME).readText() }.getOrDefault("")
}