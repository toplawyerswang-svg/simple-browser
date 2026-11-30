package com.trae.simplebrowser

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 独立「视频文案提取」页（F-53）：粘贴抖音分享文本/链接提交提取；
 *  下方是本人最近的抖音提取任务（服务端按 source=douyin 过滤），点击进入结果页。 */
class DouyinExtractActivity : AppCompatActivity() {

    private data class DouyinTask(
        val id: String, val name: String, val status: String,
        val stage: String, val createdAt: Long, val durationMs: Long)

    private lateinit var input: EditText
    private lateinit var btnExtract: Button
    private lateinit var btnClipboard: Button
    private lateinit var listView: ListView
    private lateinit var emptyView: TextView
    private val tasks = ArrayList<DouyinTask>()
    private val rowLabels = ArrayList<String>()
    private lateinit var adapter: android.widget.BaseAdapter
    /** 提取在后台跑，列表每 5 秒自动刷新跟踪任务出现/进度；页面停下即停刷新。 */
    private val refreshHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val refreshTask = object : Runnable {
        override fun run() {
            refreshList()
            refreshHandler.postDelayed(this, 5000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_douyin_extract)
        findViewById<TextView>(R.id.douyin_back).setOnClickListener { finish() }
        input = findViewById(R.id.douyin_input)
        btnExtract = findViewById(R.id.douyin_btn_extract)
        listView = findViewById(R.id.douyin_recent_list)
        emptyView = findViewById(R.id.douyin_recent_empty)
        adapter = object : android.widget.BaseAdapter() {
            override fun getCount() = tasks.size
            override fun getItem(position: Int) = tasks[position]
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: android.view.ViewGroup): View {
                val v = convertView ?: layoutInflater.inflate(R.layout.item_douyin_task, parent, false)
                v.findViewById<TextView>(R.id.douyin_task_name).text = tasks[position].name
                v.findViewById<TextView>(R.id.douyin_task_meta).text = rowLabels[position]
                return v
            }
        }
        listView.adapter = adapter
        btnExtract.setOnClickListener { onExtractClicked(input.text.toString()) }
        btnClipboard = findViewById(R.id.douyin_btn_clipboard)
        btnClipboard.setOnClickListener {
            val cm = getSystemService(CLIPBOARD_SERVICE) as? android.content.ClipboardManager
            val text = runCatching {
                cm?.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()
            }.getOrNull().orEmpty()
            if (text.isBlank()) {
                Toast.makeText(this, R.string.douyin_clip_empty, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            onExtractClicked(text)
        }
        listView.setOnItemClickListener { _, _, which, _ ->
            if (which in tasks.indices) openTask(tasks[which])
        }
    }

    override fun onResume() {
        super.onResume()
        refreshList()
        refreshHandler.removeCallbacks(refreshTask)
        refreshHandler.postDelayed(refreshTask, 5000)
    }

    override fun onPause() {
        refreshHandler.removeCallbacks(refreshTask)
        super.onPause()
    }

    override fun onDestroy() {
        DouyinFlow.onHostDestroyed(this)  // 隐身嗅探层挂在本页 decorView 上，随宿主销毁
        super.onDestroy()
    }

    /** 提交提取：识别链接后原地后台提取（不跳浏览器、不外放），列表会自动刷新出任务。 */
    private fun onExtractClicked(text: String) {
        val content = text.trim()
        if (content.isEmpty()) {
            Toast.makeText(this, R.string.douyin_err_no_link, Toast.LENGTH_SHORT).show()
            return
        }
        AsrAuth.ensureVerified(this) {
            if (DouyinFlow.offerFromExtractPage(this, content)) {
                Toast.makeText(this, R.string.douyin_bg_toast, Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, R.string.douyin_err_no_link, Toast.LENGTH_SHORT).show()
            }
        }
    }

    /** 刷新最近抖音任务：服务端 listTasks 已带 source 字段，只取 douyin。 */
    private fun refreshList() {
        Thread {
            val parsed = ArrayList<DouyinTask>()
            try {
                val arr = AsrClient.listTasks(this)
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    if (o.optString("source") != "douyin") continue
                    parsed.add(DouyinTask(
                        id = o.optString("task_id"),
                        name = o.optString("name", "抖音视频"),
                        status = o.optString("status"),
                        stage = o.optString("stage"),
                        createdAt = o.optLong("created_at"),
                        durationMs = o.optLong("duration_ms", -1)))
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (!isFinishing) Toast.makeText(this,
                        getString(R.string.asr_failed_prefix) + (e.message ?: e.toString()),
                        Toast.LENGTH_SHORT).show()
                }
                return@Thread
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                tasks.clear()
                tasks.addAll(parsed)
                rowLabels.clear()
                val fmt = SimpleDateFormat("M月d日 HH:mm", Locale.CHINA)
                for (t in tasks) {
                    val meta = when (t.status) {
                        "SUCCEEDED" -> {
                            val dur = if (t.durationMs > 0)
                                getString(R.string.douyin_meta_duration,
                                    fmtMs(t.durationMs)) else ""
                            listOf(getString(R.string.douyin_meta_done), dur,
                                fmt.format(Date(t.createdAt * 1000)))
                                .filter { it.isNotEmpty() }.joinToString(" · ")
                        }
                        "FAILED" -> getString(R.string.douyin_meta_failed)
                        else -> getString(R.string.douyin_meta_running,
                            t.stage.ifEmpty { "处理中" })
                    }
                    rowLabels.add(meta)
                }
                adapter.notifyDataSetChanged()
                emptyView.visibility = if (tasks.isEmpty()) View.VISIBLE else View.GONE
                listView.visibility = if (tasks.isEmpty()) View.GONE else View.VISIBLE
            }
        }.start()
    }

    /** 点列表项：成功任务拉结果落盘进结果页；进行中/失败给对应提示（同设置页节奏）。 */
    private fun openTask(t: DouyinTask) {
        Thread {
            try {
                val task = AsrClient.getTask(this, t.id)
                val status = task.optString("status")
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    when (status) {
                        "SUCCEEDED" -> {
                            val resultFile = File(cacheDir, "asr_result_${t.id}.json")
                            resultFile.writeText(task.getJSONObject("result").toString(), Charsets.UTF_8)
                            val it = Intent(this, AsrResultActivity::class.java)
                                .putExtra("result_path", resultFile.absolutePath)
                                .putExtra("filename", t.name)
                                .putExtra("task_id", t.id)
                                .putExtra("source", "douyin")
                            val opts = task.optJSONObject("options")
                            if (opts != null) {
                                it.putExtra("opt_timestamps", opts.optBoolean("timestamps"))
                                    .putExtra("opt_diarize", opts.optBoolean("diarize"))
                                    .putExtra("opt_mandarin", opts.optBoolean("dialect2mandarin"))
                            }
                            startActivity(it)
                        }
                        "FAILED" -> Toast.makeText(this,
                            getString(R.string.asr_failed_prefix) +
                                task.optString("error", "提取失败"), Toast.LENGTH_LONG).show()
                        else -> Toast.makeText(this,
                            getString(R.string.douyin_meta_running,
                                task.optString("stage", "处理中")), Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (e: AsrAuthException) {
                runOnUiThread {
                    if (!isFinishing) AsrAuth.promptTokenInput(this) { refreshList() }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) Toast.makeText(this,
                        getString(R.string.asr_failed_prefix) + (e.message ?: e.toString()),
                        Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    private fun fmtMs(ms: Long): String {
        val totalSec = ms / 1000
        val h = totalSec / 3600
        val m = (totalSec % 3600) / 60
        val s = totalSec % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
    }
}
