package com.trae.simplebrowser

import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.trae.simplebrowser.core.SmartFiling
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 智能归档审核页（F-58）：按录音列出服务端候选夹/新建建议，勾选多个后一次追加。
 * 只处理未归档录音；采纳一律 copy=true（保留其他夹归属），不自动建夹、不自动移动。
 */
class SmartArchiveActivity : AppCompatActivity() {

    private data class Candidate(
        val target: SmartFiling.Target,
        var checked: Boolean,
        var editedName: String
    )

    private data class Row(
        val id: String,
        val title: String,
        val meta: String,
        val candidates: MutableList<Candidate>
    )

    private lateinit var container: LinearLayout
    private lateinit var statusView: TextView
    private lateinit var analyzeButton: Button
    private lateinit var acceptButton: Button

    private var folders: List<AsrClient.FolderInfo> = emptyList()
    private var rows: List<Row> = emptyList()
    private val handler = Handler(Looper.getMainLooper())
    private var loading = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_smart_archive)
        container = findViewById(R.id.smart_container)
        statusView = findViewById(R.id.smart_status)
        analyzeButton = findViewById(R.id.smart_analyze)
        acceptButton = findViewById(R.id.smart_accept)

        findViewById<Button>(R.id.smart_refresh).setOnClickListener { loadData() }
        analyzeButton.setOnClickListener { analyzeBacklog() }
        findViewById<Button>(R.id.smart_select_high).setOnClickListener { selectHighConfidence() }
        findViewById<Button>(R.id.smart_ignore).setOnClickListener { ignoreSelected() }
        acceptButton.setOnClickListener { acceptSelected() }
        loadData()
    }

    private fun loadData() {
        if (loading) return
        loading = true
        statusView.text = getString(R.string.smart_loading)
        Thread {
            try {
                val folderList = AsrClient.listFolders(this)
                val filed = folderList.flatMap { f -> f.items }
                    .filter { it.first == "task" }
                    .map { it.second }
                    .toSet()
                val arr = AsrClient.listTasks(this)
                val parsed = ArrayList<Row>()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("task_id")
                    if (id.isEmpty() || id == "null" || id in filed) continue
                    if (o.optString("status") != "SUCCEEDED") continue
                    val suggestion = o.optJSONObject("folder_suggestion") ?: continue
                    if (suggestion.optString("state") != "ready") continue
                    val targetArr = suggestion.optJSONArray("suggestions") ?: continue
                    val targets = ArrayList<SmartFiling.Target>()
                    for (j in 0 until targetArr.length()) {
                        val t = targetArr.optJSONObject(j) ?: continue
                        val name = t.optString("name").trim()
                        val folderId = t.optString("folder_id")
                        val kind = t.optString("kind", "folder")
                        if (name.isEmpty()) continue
                        if (kind != "new" && folderId.isEmpty()) continue
                        targets.add(SmartFiling.Target(kind, folderId, name,
                            t.optDouble("confidence", 0.0), t.optString("reason")))
                    }
                    if (targets.isEmpty()) continue
                    val topIndex = targets.indices.maxByOrNull { targets[it].confidence } ?: 0
                    val candidates = targets.mapIndexed { idx, target ->
                        Candidate(target, idx == topIndex && target.confidence >= 0.5,
                            target.name)
                    }.toMutableList()
                    parsed.add(Row(
                        id = id,
                        title = o.optString("name", "未命名录音"),
                        meta = metaText(o.optLong("created_at"), o.optLong("duration_ms")),
                        candidates = candidates
                    ))
                }
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    folders = folderList
                    rows = parsed
                    loading = false
                    render()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    loading = false
                    statusView.text = getString(R.string.asr_failed_prefix) +
                        (e.message ?: e.toString())
                }
            }
        }.start()
    }

    private fun metaText(createdAt: Long, durationMs: Long): String {
        val sec = (durationMs / 1000).toInt()
        val dur = if (sec > 0) {
            if (sec >= 60) "${sec / 60}分${sec % 60}秒" else "${sec}秒"
        } else ""
        val date = if (createdAt > 0) {
            SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())
                .format(Date(createdAt * 1000))
        } else ""
        return listOf(dur, date).filter { it.isNotBlank() }.joinToString(" · ")
    }

    private fun render() {
        container.removeAllViews()
        if (rows.isEmpty()) {
            statusView.text = ""
            container.addView(TextView(this).apply {
                text = getString(R.string.smart_empty)
                textSize = 14f
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#8A8A8A"))
                setPadding(0, dp(60), 0, dp(60))
            })
            updateAcceptButton()
            return
        }
        for (row in rows) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(Color.WHITE)
                setPadding(dp(14), dp(12), dp(14), dp(10))
            }
            card.addView(TextView(this).apply {
                text = row.title
                textSize = 15f
                setTextColor(Color.parseColor("#212121"))
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                maxLines = 2
            })
            if (row.meta.isNotBlank()) {
                card.addView(TextView(this).apply {
                    text = row.meta
                    textSize = 12f
                    setTextColor(Color.parseColor("#8A8A8A"))
                    setPadding(0, dp(3), 0, dp(6))
                })
            }
            row.candidates.forEach { candidate ->
                val check = CheckBox(this).apply {
                    text = candidateLabel(candidate)
                    textSize = 13f
                    isChecked = candidate.checked
                    setTextColor(Color.parseColor("#1565C0"))
                    setOnCheckedChangeListener { _, checked ->
                        candidate.checked = checked
                        updateAcceptButton()
                    }
                }
                card.addView(check)
                if (candidate.target.kind == "new") {
                    val input = EditText(this).apply {
                        setText(candidate.editedName)
                        hint = getString(R.string.smart_new_folder_hint)
                        textSize = 13f
                        inputType = InputType.TYPE_CLASS_TEXT
                        setPadding(dp(8), 0, dp(8), dp(4))
                    }
                    input.addTextChangedListener(object : TextWatcher {
                        override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                        override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                        override fun afterTextChanged(s: Editable?) {
                            candidate.editedName = s?.toString().orEmpty()
                        }
                    })
                    card.addView(input)
                }
            }
            val top = row.candidates.maxByOrNull { it.target.confidence }
            if (top != null && top.target.reason.isNotBlank()) {
                card.addView(TextView(this).apply {
                    text = getString(R.string.smart_reason, top.target.reason)
                    textSize = 11f
                    setTextColor(Color.parseColor("#8A8A8A"))
                    setPadding(0, dp(4), 0, dp(2))
                })
            }
            val reset = TextView(this).apply {
                text = getString(R.string.smart_reset)
                textSize = 12f
                setTextColor(Color.parseColor("#1565C0"))
                setPadding(0, dp(8), 0, dp(2))
                setOnClickListener { resetSuggestion(row.id) }
            }
            card.addView(reset)
            container.addView(card, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(8)
            })
        }
        statusView.text = getString(R.string.smart_status_fmt, rows.size,
            rows.sumOf { it.candidates.size })
        updateAcceptButton()
    }

    private fun candidateLabel(candidate: Candidate): String {
        val percent = SmartFiling.percent(candidate.target.confidence)
        return if (candidate.target.kind == "new") {
            getString(R.string.smart_target_new,
                candidate.editedName.ifBlank { candidate.target.name }, percent)
        } else {
            getString(R.string.smart_target_folder, candidate.target.name, percent)
        }
    }

    private fun updateAcceptButton() {
        val n = rows.sumOf { row -> row.candidates.count { it.checked } }
        acceptButton.text = getString(R.string.smart_accept, n)
        acceptButton.alpha = if (n > 0) 1f else 0.5f
    }

    private fun selectHighConfidence() {
        for (row in rows) {
            val top = row.candidates.maxByOrNull { it.target.confidence }
            for (c in row.candidates) {
                c.checked = (c === top && c.target.confidence >= 0.85)
            }
        }
        render()
    }

    private fun selectedChoices(): List<SmartFiling.Choice> {
        val out = ArrayList<SmartFiling.Choice>()
        for (row in rows) {
            for (c in row.candidates) {
                if (!c.checked) continue
                val name = if (c.target.kind == "new") {
                    SmartFiling.normalizeFolderName(c.editedName) ?: c.target.name
                } else c.target.name
                out.add(SmartFiling.Choice(row.id, c.target.copy(name = name)))
            }
        }
        return out
    }

    private fun acceptSelected() {
        val choices = selectedChoices()
        if (choices.isEmpty()) {
            Toast.makeText(this, R.string.smart_no_selection, Toast.LENGTH_SHORT).show()
            return
        }
        val existing = SmartFiling.groupExisting(choices)
        val newGroups = SmartFiling.groupNew(choices)
        val folderIds = folders.map { it.folderId }.toSet()
        if (existing.keys.any { it !in folderIds }) {
            Toast.makeText(this, R.string.smart_folder_missing, Toast.LENGTH_LONG).show()
            loadData()
            return
        }
        acceptButton.isEnabled = false
        statusView.text = getString(R.string.smart_loading)
        val names = folders.map { it.name }
        Thread {
            var added = 0
            var failed = 0
            for ((fid, taskIds) in existing) {
                for (chunk in SmartFiling.chunk(taskIds)) {
                    try {
                        val r = AsrClient.folderAddItems(this, fid,
                            chunk.map { "task" to it }, copy = true)
                        added += r.first
                        failed += r.third
                    } catch (e: Exception) {
                        failed += chunk.size
                    }
                }
            }
            for ((name, taskIds) in newGroups) {
                val canonical = SmartFiling.resolveFolderName(name, names) ?: continue
                val existingFolder = folders.firstOrNull {
                    it.name.equals(canonical, ignoreCase = true)
                }
                val fid = existingFolder?.folderId ?: try {
                    AsrClient.createFolder(this, canonical)
                } catch (e: Exception) {
                    failed += taskIds.size
                    null
                } ?: continue
                for (chunk in SmartFiling.chunk(taskIds)) {
                    try {
                        val r = AsrClient.folderAddItems(this, fid,
                            chunk.map { "task" to it }, copy = true)
                        added += r.first
                        failed += r.third
                    } catch (e: Exception) {
                        failed += chunk.size
                    }
                }
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                acceptButton.isEnabled = true
                Toast.makeText(this,
                    getString(R.string.smart_accept_done, added, failed),
                    Toast.LENGTH_LONG).show()
                loadData()
            }
        }.start()
    }

    private fun ignoreSelected() {
        val taskIds = rows.filter { row -> row.candidates.any { it.checked } }.map { it.id }
        if (taskIds.isEmpty()) {
            Toast.makeText(this, R.string.smart_no_selection, Toast.LENGTH_SHORT).show()
            return
        }
        Thread {
            var done = 0
            for (tid in taskIds) {
                try {
                    AsrClient.dismissFolderSuggestion(this, tid)
                    done++
                } catch (_: Exception) {
                }
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                Toast.makeText(this, getString(R.string.smart_ignore_done, done),
                    Toast.LENGTH_SHORT).show()
                loadData()
            }
        }.start()
    }

    private fun resetSuggestion(taskId: String) {
        Thread {
            try {
                AsrClient.resetFolderSuggestion(this, taskId)
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        Toast.makeText(this, R.string.smart_reset_done, Toast.LENGTH_SHORT).show()
                        loadData()
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        Toast.makeText(this, e.message ?: e.toString(), Toast.LENGTH_LONG).show()
                    }
                }
            }
        }.start()
    }

    private fun analyzeBacklog() {
        analyzeButton.isEnabled = false
        statusView.text = getString(R.string.smart_analyzing)
        Thread {
            try {
                val (scheduled, _) = AsrClient.requestFolderSuggestions(this,
                    taskIds = null, maxTasks = 20, refresh = false)
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    analyzeButton.isEnabled = true
                    if (scheduled > 0) {
                        statusView.text = getString(R.string.smart_analyze_done, scheduled)
                        scheduleReloads(4)
                    } else {
                        statusView.text = getString(R.string.smart_analyze_none)
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    analyzeButton.isEnabled = true
                    statusView.text = getString(R.string.asr_failed_prefix) +
                        (e.message ?: e.toString())
                }
            }
        }.start()
    }

    private fun scheduleReloads(times: Int) {
        if (times <= 0) return
        handler.postDelayed({
            if (!isFinishing && !isDestroyed) {
                loadData()
                scheduleReloads(times - 1)
            }
        }, 5_000L)
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    companion object {
        const val EXTRA_FOCUS_TASK = "focus_task_id"
    }
}