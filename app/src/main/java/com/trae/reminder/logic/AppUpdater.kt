package com.trae.reminder.logic

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.trae.reminder.ApiConfig
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * APP 自更新：读取服务端版本清单、下载安装包并校验完整性。
 * 拉起系统安装器的动作由界面层负责（需要处理「安装未知应用」授权）。
 * 清单/安装包均走与提醒同步相同的 BASE_URL + X-Api-Key 通道。
 */
object AppUpdater {

    /** 解析后的更新清单 */
    data class UpdateInfo(
        val versionCode: Long,
        val versionName: String,
        val sha256: String,
        val size: Long,
        val path: String,
        val notes: String,
    )

    /**
     * 解析服务端清单 data 节点；字段缺失或非法返回 null（视为无更新信息）。
     * 只接受指向本服务 APK 端点的路径，防止清单被篡改后把下载引到别处。
     */
    fun parseManifest(data: JSONObject?): UpdateInfo? {
        data ?: return null
        val code = data.optLong("versionCode", -1L)
        if (code <= 0) return null
        val name = data.optString("versionName").trim()
        if (name.isEmpty()) return null
        val sha = data.optString("sha256").trim().lowercase()
        if (!sha.matches(Regex("[0-9a-f]{64}"))) return null
        val size = data.optLong("size", -1L)
        if (size <= 0) return null
        val path = data.optString("url").trim()
        if (path != "/api/reminder/app/apk") return null
        return UpdateInfo(code, name, sha, size, path, data.optString("notes").trim())
    }

    /** 是否存在可升级的新版本（以 versionCode 比较，不依赖版本名格式） */
    fun isUpdateAvailable(info: UpdateInfo?, installedCode: Long): Boolean =
        info != null && info.versionCode > installedCode

    /** 当前已安装的 (versionCode, versionName) */
    fun installedVersion(context: Context): Pair<Long, String> {
        val pm = context.packageManager
        val info = pm.getPackageInfo(context.packageName, 0)
        return Pair(info.longVersionCode, info.versionName.orEmpty())
    }

    /**
     * 下载更新包到应用缓存目录 update/（阻塞式，调用方自选线程）。
     * 下载前清理旧残留；完成后校验字节数与清单一致，不一致抛 IO 异常。
     */
    fun downloadApk(context: Context, info: UpdateInfo, onProgress: (Int) -> Unit): File {
        val dir = File(context.cacheDir, "update").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val out = File(dir, "update-${info.versionName}.apk")
        val conn = URL("${ApiConfig.BASE_URL}${info.path}").openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "GET"
            conn.connectTimeout = 10_000
            conn.readTimeout = 120_000
            conn.setRequestProperty("X-Api-Key", ApiConfig.API_KEY)
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IOException("服务器返回 HTTP $code")
            }
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: info.size
            conn.inputStream.use { input ->
                out.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    var lastPct = -1
                    while (true) {
                        val r = input.read(buf)
                        if (r < 0) break
                        output.write(buf, 0, r)
                        done += r
                        if (total > 0) {
                            val pct = (done * 100 / total).toInt()
                            if (pct != lastPct) {
                                lastPct = pct
                                onProgress(pct)
                            }
                        }
                    }
                }
            }
            if (out.length() != info.size) {
                out.delete()
                throw IOException("下载不完整（${out.length()}/${info.size} 字节）")
            }
            return out
        } finally {
            conn.disconnect()
        }
    }

    /** 校验文件 sha256 与清单一致；不一致时删除文件，防止损坏包被误装 */
    fun verify(file: File, expectedSha256: String): Boolean {
        val actual = sha256Hex(file)
        if (!actual.equals(expectedSha256, ignoreCase = true)) {
            file.delete()
            return false
        }
        return true
    }

    fun sha256Hex(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val r = input.read(buf)
                if (r < 0) break
                md.update(buf, 0, r)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** 构造拉起系统安装器的 Intent（安装包在 cacheDir/update/，经 FileProvider 授权读取） */
    fun installIntent(context: Context, file: File): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        return Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}
