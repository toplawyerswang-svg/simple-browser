package com.trae.reminder

import android.Manifest
import android.app.AlarmManager
import android.app.TimePickerDialog
import android.content.DialogInterface
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.switchmaterial.SwitchMaterial
import com.trae.reminder.data.ApiClient
import com.trae.reminder.data.ReportQueue
import com.trae.reminder.data.Reminder
import com.trae.reminder.data.ReminderStore
import com.trae.reminder.logic.AlarmScheduler
import com.trae.reminder.logic.OccurrenceCalc
import com.trae.reminder.logic.QuietConfig
import com.trae.reminder.logic.QuietHours
import com.trae.reminder.logic.SyncScheduler
import java.text.SimpleDateFormat
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var btnStopRing: Button
    private lateinit var tvSyncStatus: TextView
    private lateinit var tvLastSync: TextView
    private lateinit var tvEmpty: TextView
    private lateinit var listView: ListView
    private var items: List<Reminder> = emptyList()
    private val adapter = ReminderAdapter()
    private val timeFmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
    private var suppressQuietSwitch = false

    companion object {
        private val DAY_NAMES = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Channels.ensure(this)
        setContentView(R.layout.activity_main)
        tvSyncStatus = findViewById(R.id.tvSyncStatus)
        tvLastSync = findViewById(R.id.tvLastSync)
        tvEmpty = findViewById(R.id.tvEmpty)
        listView = findViewById(R.id.listReminders)
        listView.adapter = adapter
        findViewById<Button>(R.id.btnSync).setOnClickListener { sync() }
        btnStopRing = findViewById(R.id.btnStopRing)
        btnStopRing.setOnClickListener {
            Ringer.stop()
            btnStopRing.visibility = View.GONE
        }

        requestNeededPermissions()
        setupExactAlarmWarning()
        setupQuietSection()
        SyncScheduler.schedule(this)
        StatusService.start(this)
        sync()
    }

    override fun onResume() {
        super.onResume()
        btnStopRing.visibility = if (Ringer.ringing) View.VISIBLE else View.GONE
        StatusService.start(this)
        updateQuietSummary()
        refreshList()
    }

    override fun onDestroy() {
        super.onDestroy()
        StatusService.stop(this)
    }

    private fun requestNeededPermissions() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    private fun setupExactAlarmWarning() {
        val warn = findViewById<TextView>(R.id.tvExactAlarmWarn)
        val am = getSystemService(ALARM_SERVICE) as AlarmManager
        if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) {
            warn.visibility = View.VISIBLE
            warn.setOnClickListener {
                runCatching {
                    startActivity(
                        Intent(
                            Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                            Uri.parse("package:$packageName")
                        )
                    )
                }
            }
        } else {
            warn.visibility = View.GONE
        }
    }

    private fun sync() {
        tvSyncStatus.text = "同步中…"
        Thread {
            val result = runCatching { ApiClient.fetchReminders() }
            runOnUiThread {
                result.onSuccess {
                    ReminderStore.save(this, it)
                    ReminderStore.setLastSync(this, timeFmt.format(Date()))
                    AlarmScheduler.rescheduleAll(this)
                    QuietHours.catchUpIfNeeded(this)
                    QuietHours.scheduleCatchUp(this)
                    Thread {
                        val reports = it.map { r -> ReportQueue.received(this, r.id) }
                        ReportQueue.flush(this, reports)
                    }.start()
                    tvSyncStatus.text = getString(R.string.sync_ok, it.size)
                    StatusService.start(this)
                }.onFailure {
                    tvSyncStatus.text = getString(R.string.sync_fail, it.message ?: "未知错误")
                }
                refreshList()
            }
        }.start()
    }

    private fun refreshList() {
        items = ReminderStore.load(this).sortedBy { it.time }
        adapter.notifyDataSetChanged()
        listView.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE
        tvEmpty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        val last = ReminderStore.lastSync(this)
        tvLastSync.text = getString(R.string.last_sync, last.ifEmpty { "从未" })
    }

    private fun setupQuietSection() {
        findViewById<View>(R.id.layoutQuiet).setOnClickListener { showQuietDialog() }
        findViewById<SwitchMaterial>(R.id.switchQuiet).setOnCheckedChangeListener { _, checked ->
            if (suppressQuietSwitch) return@setOnCheckedChangeListener
            QuietHours.applyConfig(this, QuietHours.config(this).copy(enabled = checked))
            updateQuietSummary()
        }
        QuietHours.catchUpIfNeeded(this)
        QuietHours.scheduleCatchUp(this)
        updateQuietSummary()
    }

    private fun updateQuietSummary() {
        val c = QuietHours.config(this)
        val sw = findViewById<SwitchMaterial>(R.id.switchQuiet)
        suppressQuietSwitch = true
        sw.isChecked = c.enabled
        suppressQuietSwitch = false
        val tv = findViewById<TextView>(R.id.tvQuietSummary)
        if (!c.valid) {
            tv.text = getString(R.string.quiet_summary_off)
            return
        }
        val dayText = when {
            c.days.size == 7 -> "每天"
            c.days == setOf(1, 2, 3, 4, 5) -> "工作日"
            else -> c.days.sorted().joinToString("、") { DAY_NAMES[it - 1] }
        }
        val startStr = c.start.toString()
        val endStr = c.end.toString()
        val range = if (c.end.isAfter(c.start)) "$startStr–$endStr"
        else getString(R.string.quiet_next_day_fmt, startStr, endStr)
        tv.text = getString(R.string.quiet_summary_on_fmt, dayText, range)
    }

    private fun showQuietDialog() {
        val cfg = QuietHours.config(this)
        val view = layoutInflater.inflate(R.layout.dialog_quiet_hours, null)
        val swEnabled = view.findViewById<SwitchMaterial>(R.id.switchQuietEnabled)
        val chipIds = listOf(R.id.chipD1, R.id.chipD2, R.id.chipD3, R.id.chipD4, R.id.chipD5, R.id.chipD6, R.id.chipD7)
        val chips = chipIds.map { view.findViewById<MaterialButton>(it) }
        val btnStart = view.findViewById<MaterialButton>(R.id.btnQuietStart)
        val btnEnd = view.findViewById<MaterialButton>(R.id.btnQuietEnd)
        val tvPreview = view.findViewById<TextView>(R.id.tvQuietPreview)
        var start = cfg.start
        var end = cfg.end
        val selected = BooleanArray(7) { (it + 1) in cfg.days }
        swEnabled.isChecked = cfg.enabled

        fun dayText(): String? {
            val days = (0..6).filter { selected[it] }.map { it + 1 }
            return when {
                days.isEmpty() -> null
                days.size == 7 -> "每天"
                days == listOf(1, 2, 3, 4, 5) -> "工作日"
                else -> days.joinToString("、") { DAY_NAMES[it - 1] }
            }
        }

        fun refreshChips() {
            chips.forEachIndexed { i, b ->
                b.isChecked = selected[i]
                b.backgroundTintList = ColorStateList.valueOf(
                    getColor(if (selected[i]) R.color.purple_main else R.color.chip_normal_bg)
                )
                b.setTextColor(getColor(if (selected[i]) R.color.white else R.color.purple_deep))
            }
        }

        fun refreshPreview() {
            tvPreview.text = if (!swEnabled.isChecked) {
                "已关闭：所有提醒照常响铃"
            } else {
                val days = dayText() ?: "未选生效日"
                val range = if (start == end) "时间未设置" else
                    (if (end.isAfter(start)) "$start–$end" else "$start–次日$end")
                "${days} $range 提醒静音，结束后自动补响"
            }
        }

        fun refreshTimes() {
            btnStart.text = start.toString()
            btnEnd.text = end.toString()
        }

        chips.forEachIndexed { i, b ->
            b.setOnClickListener { selected[i] = !selected[i]; refreshChips(); refreshPreview() }
        }
        swEnabled.setOnCheckedChangeListener { _, _ -> refreshPreview() }
        btnStart.setOnClickListener {
            TimePickerDialog(this, { _, h, m -> start = LocalTime.of(h, m); refreshTimes(); refreshPreview() },
                start.hour, start.minute, true).show()
        }
        btnEnd.setOnClickListener {
            TimePickerDialog(this, { _, h, m -> end = LocalTime.of(h, m); refreshTimes(); refreshPreview() },
                end.hour, end.minute, true).show()
        }
        refreshChips(); refreshTimes(); refreshPreview()

        val dlg = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.quiet_title)
            .setView(view)
            .setPositiveButton(R.string.quiet_save, null)
            .setNegativeButton(R.string.quiet_cancel, null)
            .create()
        dlg.setOnShowListener {
            dlg.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                val days = (0..6).filter { selected[it] }.map { it + 1 }.toSet()
                if (start == end) {
                    Toast.makeText(this, R.string.quiet_invalid_time, Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                if (days.isEmpty()) {
                    Toast.makeText(this, R.string.quiet_invalid_days, Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                QuietHours.applyConfig(this, QuietConfig(swEnabled.isChecked, days, start, end))
                updateQuietSummary()
                dlg.dismiss()
            }
        }
        dlg.show()
    }

    private fun repeatLabel(r: Reminder): String = when (r.repeat) {
        "once" -> "单次"
        "weekly" -> "每周"
        "monthly" -> "每月"
        "yearly" -> "每年"
        "every_n_days" -> "每隔 ${r.intervalDays} 天"
        else -> r.repeat
    }

    private fun nextLabel(r: Reminder): String {
        val next = runCatching {
            OccurrenceCalc.nextOccurrence(r.time, r.repeat, r.intervalDays, LocalDateTime.now())
        }.getOrNull()
        return next?.toString()?.replace('T', ' ') ?: "无（已过期或已停用）"
    }

    private inner class ReminderAdapter : BaseAdapter() {
        override fun getCount(): Int = items.size
        override fun getItem(position: Int): Reminder = items[position]
        override fun getItemId(position: Int): Long = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val v = convertView ?: layoutInflater.inflate(R.layout.item_reminder, parent, false)
            val r = getItem(position)
            v.findViewById<TextView>(R.id.tvTitle).text = r.title
            v.findViewById<TextView>(R.id.tvTime).text = "${r.time}（${repeatLabel(r)}）"
            v.findViewById<TextView>(R.id.tvNext).text = "下次：${nextLabel(r)}"
            return v
        }
    }
}
