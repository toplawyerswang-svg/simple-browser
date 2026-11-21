package com.trae.reminder

import android.Manifest
import android.app.AlarmManager
import android.app.TimePickerDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.switchmaterial.SwitchMaterial
import com.google.android.material.tabs.TabLayout
import com.google.android.material.textfield.TextInputEditText
import com.trae.reminder.data.ApiClient
import com.trae.reminder.data.ApiException
import com.trae.reminder.data.Reminder
import com.trae.reminder.data.ReminderStore
import com.trae.reminder.data.SyncEngine
import com.trae.reminder.logic.AlarmScheduler
import com.trae.reminder.logic.AppUpdater
import com.trae.reminder.logic.DndManager
import com.trae.reminder.logic.QuietConfig
import com.trae.reminder.logic.QuietHours
import com.trae.reminder.logic.ReminderQuery
import com.trae.reminder.logic.ReminderState
import com.trae.reminder.logic.SyncScheduler
import com.trae.reminder.logic.TimeText
import java.time.Duration
import java.time.LocalDateTime
import java.time.LocalTime
import java.io.File
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class MainActivity : AppCompatActivity() {

    private lateinit var btnStopRing: Button
    private lateinit var btnSync: MaterialButton
    private lateinit var btnCleanHistory: MaterialButton
    private lateinit var tvStatus: TextView
    private lateinit var tvEmpty: TextView
    private lateinit var tvFooterInfo: TextView
    private lateinit var listReminders: ListView
    private lateinit var listHistory: ListView
    private lateinit var tabs: TabLayout
    private lateinit var inputSearch: TextInputEditText

    private val activeAdapter = ReminderAdapter()
    private val historyAdapter = ReminderAdapter()
    private var allItems: List<Reminder> = emptyList()
    private var activeItems: List<Reminder> = emptyList()
    private var historyItems: List<Reminder> = emptyList()
    private var query = ""
    private var syncInFlight = false
    private var suppressQuietSwitch = false
    private var suppressWatchSwitch = false
    private var suppressDndSwitch = false
    private var refreshReceiverRegistered = false
    private var updateChecking = false
    private var pendingUpdateFile: File? = null

    /** 从「安装未知应用」授权页返回后继续未完成的安装 */
    private val installPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        tryInstallPendingUpdate()
    }

    private val refreshReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            loadFromStore()
        }
    }

    companion object {
        private val DAY_NAMES = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
        private const val RESUME_SYNC_MINUTES = 2L
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Channels.ensure(this)
        setContentView(R.layout.activity_main)
        bindViews()
        setupTabs()
        setupSearch()
        setupExactAlarmWarning()
        setupQuietSection()
        setupWatchSection()
        setupDndSection()
        setupUpdateSection()
        requestNeededPermissions()
        SyncScheduler.schedule(this)
        StatusService.start(this)
        loadFromStore()
        sync()
    }

    override fun onStart() {
        super.onStart()
        if (!refreshReceiverRegistered) {
            ContextCompat.registerReceiver(
                this,
                refreshReceiver,
                IntentFilter(StatusService.ACTION_REMINDERS_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            refreshReceiverRegistered = true
        }
    }

    override fun onResume() {
        super.onResume()
        btnStopRing.visibility = if (Ringer.ringing) View.VISIBLE else View.GONE
        StatusService.start(this)
        updateQuietSummary()
        updateWatchSummary()
        updateDndSummary()
        loadFromStore()
        if (!syncInFlight && shouldSyncOnResume()) sync(notify = false)
    }

    override fun onStop() {
        super.onStop()
        if (refreshReceiverRegistered) {
            runCatching { unregisterReceiver(refreshReceiver) }
            refreshReceiverRegistered = false
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        // 实时监听服务需要跨页面常驻，不再随 Activity 销毁而停止
    }

    private fun bindViews() {
        tvStatus = findViewById(R.id.tvStatus)
        tvEmpty = findViewById(R.id.tvEmpty)
        tvFooterInfo = findViewById(R.id.tvFooterInfo)
        listReminders = findViewById(R.id.listReminders)
        listHistory = findViewById(R.id.listHistory)
        tabs = findViewById(R.id.tabs)
        inputSearch = findViewById(R.id.inputSearch)
        btnSync = findViewById(R.id.btnSync)
        btnCleanHistory = findViewById(R.id.btnCleanHistory)
        btnStopRing = findViewById(R.id.btnStopRing)

        listReminders.adapter = activeAdapter
        listHistory.adapter = historyAdapter
        listReminders.setOnItemClickListener { _, _, position, _ ->
            activeItems.getOrNull(position)?.let { showDetail(it) }
        }
        listHistory.setOnItemClickListener { _, _, position, _ ->
            historyItems.getOrNull(position)?.let { showDetail(it) }
        }
        listReminders.setOnItemLongClickListener { _, _, position, _ ->
            activeItems.getOrNull(position)?.let { confirmDelete(it) }
            true
        }
        listHistory.setOnItemLongClickListener { _, _, position, _ ->
            historyItems.getOrNull(position)?.let { confirmDelete(it) }
            true
        }
        btnSync.setOnClickListener { sync() }
        btnCleanHistory.setOnClickListener { showCleanupDialog() }
        btnStopRing.setOnClickListener {
            Ringer.stop()
            btnStopRing.visibility = View.GONE
        }
    }

    private fun setupTabs() {
        tabs.removeAllTabs()
        tabs.addTab(tabs.newTab().setText(R.string.tab_active))
        tabs.addTab(tabs.newTab().setText(R.string.tab_history))
        tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) = refreshChrome()
            override fun onTabUnselected(tab: TabLayout.Tab) {}
            override fun onTabReselected(tab: TabLayout.Tab) {}
        })
    }

    private fun setupSearch() {
        inputSearch.doAfterTextChanged { text ->
            val next = text?.toString()?.trim().orEmpty()
            if (next != query) {
                query = next
                refreshLists()
            }
        }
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

    // ---------------------------------------------------------------- 数据与同步

    private fun shouldSyncOnResume(): Boolean {
        val last = ReminderQuery.parseTime(ReminderStore.lastSync(this))
        if (last == null) return true
        return last.isBefore(LocalDateTime.now().minusMinutes(RESUME_SYNC_MINUTES))
    }

    private fun sync(notify: Boolean = true) {
        if (syncInFlight) return
        syncInFlight = true
        btnSync.isEnabled = false
        btnSync.text = getString(R.string.syncing)
        tvStatus.text = getString(R.string.syncing_status)
        Thread {
            val result = SyncEngine.sync(this)
            runOnUiThread {
                syncInFlight = false
                btnSync.isEnabled = true
                btnSync.text = getString(R.string.sync_now)
                result.onSuccess { items ->
                    loadFromStore()
                    StatusService.start(this)
                    if (notify) toast(getString(R.string.sync_ok, items.size))
                }.onFailure {
                    val msg = ApiClient.friendlyMessage(it)
                    tvStatus.text = getString(R.string.sync_fail, msg)
                    toast(getString(R.string.sync_fail, msg))
                }
            }
        }.start()
    }

    private fun loadFromStore() {
        allItems = ReminderStore.load(this)
        refreshLists()
    }

    private fun refreshLists() {
        val now = LocalDateTime.now()
        val activeTotal = ReminderQuery.active(allItems)
        val historyTotal = ReminderQuery.history(allItems)
        activeItems = activeTotal.filter { ReminderQuery.matches(it, query) }
        historyItems = historyTotal.filter { ReminderQuery.matches(it, query) }

        activeAdapter.submit(activeItems, now)
        historyAdapter.submit(historyItems, now)
        tabs.getTabAt(0)?.text = getString(R.string.tab_active_fmt, activeItems.size)
        tabs.getTabAt(1)?.text = getString(R.string.tab_history_fmt, historyItems.size)
        tvStatus.text = getString(
            R.string.status_line_fmt,
            ReminderStore.lastSync(this).ifEmpty { "从未" },
            activeTotal.size,
            historyTotal.size
        )
        refreshChrome()
    }

    private fun refreshChrome() {
        val tabIndex = tabs.selectedTabPosition.coerceAtLeast(0)
        val currentEmpty = if (tabIndex == 0) activeItems.isEmpty() else historyItems.isEmpty()

        listReminders.visibility = if (tabIndex == 0) View.VISIBLE else View.GONE
        listHistory.visibility = if (tabIndex == 1) View.VISIBLE else View.GONE
        tvEmpty.visibility = if (currentEmpty) View.VISIBLE else View.GONE
        if (currentEmpty) {
            tvEmpty.text = when {
                query.isNotEmpty() -> getString(R.string.empty_search)
                tabIndex == 0 -> getString(R.string.empty_active)
                else -> getString(R.string.empty_history)
            }
        }

        val historyTotal = ReminderQuery.ended(allItems).size
        tvFooterInfo.text = when {
            query.isNotEmpty() ->
                getString(R.string.footer_search_fmt, if (tabIndex == 0) activeItems.size else historyItems.size)
            tabIndex == 0 -> getString(R.string.footer_active_fmt, activeItems.size)
            else -> getString(R.string.footer_history_fmt, historyTotal)
        }
        btnCleanHistory.visibility =
            if (tabIndex == 1 && historyTotal > 0) View.VISIBLE else View.GONE
    }

    // ---------------------------------------------------------------- 列表渲染

    private inner class ReminderAdapter : BaseAdapter() {
        private var data: List<Reminder> = emptyList()
        private var now: LocalDateTime = LocalDateTime.now()

        fun submit(items: List<Reminder>, now: LocalDateTime) {
            data = items
            this.now = now
            notifyDataSetChanged()
        }

        override fun getCount(): Int = data.size

        override fun getItem(position: Int): Reminder = data[position]

        override fun getItemId(position: Int): Long = data[position].id.hashCode().toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val v = convertView ?: layoutInflater.inflate(R.layout.item_reminder, parent, false)
            val r = data[position]
            v.findViewById<TextView>(R.id.tvTitle).text = r.title
            v.findViewById<TextView>(R.id.tvTime).text = getString(
                R.string.item_time_fmt,
                TimeText.short(r.time, now),
                ReminderQuery.repeatLabel(r)
            )
            v.findViewById<TextView>(R.id.tvMeta).text = metaText(r, now)
            bindBadge(v.findViewById(R.id.tvBadge), r)
            return v
        }
    }

    private fun metaText(r: Reminder, now: LocalDateTime): String {
        val base = when (ReminderQuery.state(r)) {
            ReminderState.ACTIVE -> {
                val next = ReminderQuery.parseTime(r.nextTriggerAt)
                if (next == null) {
                    getString(R.string.item_next_fmt, "—", "—")
                } else {
                    getString(R.string.item_next_fmt, TimeText.short(next, now), TimeText.relative(next, now))
                }
            }

            ReminderState.PAUSED -> getString(R.string.item_paused)
            ReminderState.EXPIRED -> getString(R.string.item_expired)
        }
        return if (r.report.executedCount > 0) {
            base + getString(R.string.item_report_suffix_fmt, r.report.executedCount)
        } else {
            base
        }
    }

    private fun bindBadge(tv: TextView, r: Reminder) {
        val (bg, fg, label) = when (ReminderQuery.state(r)) {
            ReminderState.ACTIVE ->
                Triple(R.color.badge_active_bg, R.color.badge_active_text, "进行中")
            ReminderState.PAUSED ->
                Triple(R.color.badge_paused_bg, R.color.badge_paused_text, "已停用")
            ReminderState.EXPIRED ->
                Triple(R.color.badge_expired_bg, R.color.badge_expired_text, "已过期")
        }
        tv.text = label
        tv.setTextColor(getColor(fg))
        tv.backgroundTintList = ColorStateList.valueOf(getColor(bg))
    }

    // ---------------------------------------------------------------- 详情 / 暂停 / 删除

    private fun showDetail(r: Reminder) {
        val now = LocalDateTime.now()
        val view = layoutInflater.inflate(R.layout.dialog_reminder, null)
        val state = ReminderQuery.state(r)
        view.findViewById<TextView>(R.id.tvDetailTitle).text = r.title
        bindBadge(view.findViewById(R.id.tvDetailBadge), r)
        view.findViewById<TextView>(R.id.tvDetailTime).text = getString(
            R.string.detail_time_fmt, r.time, ReminderQuery.repeatLabel(r)
        )
        view.findViewById<TextView>(R.id.tvDetailNext).text = when (state) {
            ReminderState.ACTIVE -> {
                val next = ReminderQuery.parseTime(r.nextTriggerAt)
                if (next == null) {
                    getString(R.string.detail_next_paused)
                } else {
                    getString(
                        R.string.detail_next_fmt,
                        TimeText.short(next, now),
                        TimeText.relative(next, now)
                    )
                }
            }

            ReminderState.PAUSED -> getString(R.string.detail_next_paused)
            ReminderState.EXPIRED -> getString(R.string.detail_next_expired)
        }
        val report = buildString {
            append(
                if (r.report.executedCount > 0) {
                    getString(
                        R.string.detail_report_fmt,
                        r.report.executedCount,
                        TimeText.short(r.report.lastExecutedAt, now)
                    )
                } else {
                    getString(R.string.detail_report_none)
                }
            )
            append('\n')
            append(
                if (r.report.received) getString(R.string.detail_received)
                else getString(R.string.detail_not_received)
            )
            if (!r.createdAt.isNullOrBlank()) {
                append('\n')
                append("创建于 ${TimeText.short(r.createdAt, now)}")
            }
        }
        view.findViewById<TextView>(R.id.tvDetailReport).text = report
        view.findViewById<TextView>(R.id.tvDetailId).text = getString(R.string.detail_id_fmt, r.id)

        val dlg = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.detail_title)
            .setView(view)
            .setNegativeButton(R.string.close, null)
            .setNeutralButton(if (r.enabled) R.string.pause_reminder else R.string.resume_reminder, null)
            .setPositiveButton(R.string.delete, null)
            .create()
        dlg.setOnShowListener {
            dlg.getButton(DialogInterface.BUTTON_POSITIVE).setTextColor(getColor(R.color.danger))
            val neutral = dlg.getButton(DialogInterface.BUTTON_NEUTRAL)
            // 已过期，或已停用且原定时间已过的一次性提醒，恢复也不会再触发
            val onceExpired = r.repeat == "once" &&
                (ReminderQuery.parseTime(r.time)?.isAfter(now) != true)
            if (state == ReminderState.EXPIRED || (state == ReminderState.PAUSED && onceExpired)) {
                neutral.visibility = View.GONE
            }
            dlg.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                dlg.dismiss()
                confirmDelete(r)
            }
            neutral.setOnClickListener {
                dlg.dismiss()
                setEnabled(r, !r.enabled)
            }
        }
        dlg.show()
    }

    private fun setEnabled(r: Reminder, enabled: Boolean) {
        val app = applicationContext
        Thread {
            val result = runCatching { ApiClient.setEnabled(r.id, enabled) }
            runOnUiThread {
                result.onSuccess { updated ->
                    ReminderStore.replace(app, updated)
                    if (updated.enabled) {
                        AlarmScheduler.rescheduleOne(app, updated)
                    } else {
                        AlarmScheduler.cancel(app, updated.id)
                    }
                    loadFromStore()
                    StatusService.start(app)
                    toast(getString(if (enabled) R.string.resumed_toast else R.string.paused_toast))
                }.onFailure {
                    toast(getString(R.string.op_failed_fmt, ApiClient.friendlyMessage(it)))
                }
            }
        }.start()
    }

    private fun confirmDelete(r: Reminder) {
        val summary = getString(
            R.string.item_time_fmt, r.time, ReminderQuery.repeatLabel(r)
        )
        val dlg = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.delete_title)
            .setMessage(getString(R.string.delete_message_fmt, r.title, summary))
            .setNegativeButton(R.string.cancel_action, null)
            .setPositiveButton(R.string.delete) { _, _ -> startDelete(listOf(r)) }
            .create()
        dlg.setOnShowListener {
            dlg.getButton(DialogInterface.BUTTON_POSITIVE).setTextColor(getColor(R.color.danger))
        }
        dlg.show()
    }

    private fun showCleanupDialog() {
        val now = LocalDateTime.now()
        val expired = ReminderQuery.expired(allItems)
        val old = ReminderQuery.expiredBefore(allItems, now.minusDays(30))
        val ended = ReminderQuery.ended(allItems)
        if (ended.isEmpty()) {
            toast(getString(R.string.cleanup_none))
            return
        }
        val view = layoutInflater.inflate(R.layout.dialog_cleanup, null)
        val radioGroup = view.findViewById<RadioGroup>(R.id.radioCleanup)
        val optExpired = view.findViewById<RadioButton>(R.id.optExpired)
        val optOld = view.findViewById<RadioButton>(R.id.optOld)
        val optAll = view.findViewById<RadioButton>(R.id.optAll)
        view.findViewById<TextView>(R.id.tvCleanupWarning).text = getString(R.string.cleanup_warning)
        optExpired.text = getString(R.string.cleanup_opt_expired_fmt, expired.size)
        optOld.text = getString(R.string.cleanup_opt_old_fmt, old.size)
        optAll.text = getString(R.string.cleanup_opt_all_fmt, ended.size)
        optExpired.isEnabled = expired.isNotEmpty()
        optOld.isEnabled = old.isNotEmpty()
        optAll.isEnabled = ended.isNotEmpty()
        when {
            expired.isNotEmpty() -> optExpired.isChecked = true
            old.isNotEmpty() -> optOld.isChecked = true
            else -> optAll.isChecked = true
        }

        val dlg = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.cleanup_title)
            .setView(view)
            .setNegativeButton(R.string.cancel_action, null)
            .setPositiveButton(R.string.delete, null)
            .create()
        dlg.setOnShowListener {
            val positive = dlg.getButton(DialogInterface.BUTTON_POSITIVE)
            positive.setTextColor(getColor(R.color.danger))
            fun targets(): List<Reminder> = when {
                optOld.isChecked -> old
                optAll.isChecked -> ended
                else -> expired
            }

            fun refreshPositive() {
                val count = targets().size
                positive.isEnabled = count > 0
                positive.text = if (count > 0) getString(R.string.delete_count_fmt, count)
                else getString(R.string.delete)
            }

            radioGroup.setOnCheckedChangeListener { _, _ -> refreshPositive() }
            refreshPositive()
            positive.setOnClickListener {
                val selected = targets()
                if (selected.isEmpty()) return@setOnClickListener
                dlg.dismiss()
                startDelete(selected)
            }
        }
        dlg.show()
    }

    /** 批量删除：并发 4 路请求服务器，界面显示进度并可随时停止 */
    private fun startDelete(items: List<Reminder>) {
        if (items.isEmpty()) return
        val app = applicationContext
        val total = items.size
        val view = layoutInflater.inflate(R.layout.dialog_delete_progress, null)
        val tvProgress = view.findViewById<TextView>(R.id.tvDeleteProgress)
        val bar = view.findViewById<ProgressBar>(R.id.progressDelete)
        bar.max = total
        bar.progress = 0
        tvProgress.text = getString(R.string.delete_progress_fmt, 0, total)

        val stopped = AtomicBoolean(false)
        val dlg = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.delete_progress_title)
            .setView(view)
            .setNegativeButton(R.string.stop, null)
            .setCancelable(false)
            .create()
        dlg.setOnShowListener {
            dlg.getButton(DialogInterface.BUTTON_NEGATIVE).setOnClickListener {
                stopped.set(true)
                it.isEnabled = false
                tvProgress.text = getString(R.string.stopping)
            }
        }
        dlg.show()

        val successes = Collections.synchronizedList(ArrayList<String>())
        val failed = AtomicInteger()
        val processed = AtomicInteger()
        val pool = Executors.newFixedThreadPool(4)
        items.forEach { r ->
            pool.execute {
                if (stopped.get()) return@execute
                val result = runCatching { ApiClient.deleteReminder(r.id) }
                // 404 说明服务端已不存在该提醒，同样视为删除成功
                val ok = result.isSuccess || (result.exceptionOrNull() as? ApiException)?.httpCode == 404
                if (ok) successes.add(r.id) else failed.incrementAndGet()
                val done = processed.incrementAndGet()
                if (done % 3 == 0 || done == total) {
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) {
                            bar.progress = done
                            tvProgress.text = getString(R.string.delete_progress_fmt, done, total)
                        }
                    }
                }
            }
        }
        pool.shutdown()
        Thread {
            pool.awaitTermination(30, TimeUnit.MINUTES)
            val deleted = successes.toList()
            if (deleted.isNotEmpty()) {
                ReminderStore.removeAll(app, deleted)
                AlarmScheduler.cancelMany(app, deleted)
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (dlg.isShowing) dlg.dismiss()
                loadFromStore()
                StatusService.start(app)
                toast(
                    when {
                        stopped.get() -> getString(R.string.delete_stopped_fmt, deleted.size, total)
                        failed.get() > 0 -> getString(R.string.delete_partial_fmt, deleted.size, failed.get())
                        else -> getString(R.string.delete_done_fmt, deleted.size)
                    }
                )
            }
        }.start()
    }

    // ---------------------------------------------------------------- 每日自动屏蔽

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

    private fun setupWatchSection() {
        findViewById<SwitchMaterial>(R.id.switchWatch).setOnCheckedChangeListener { _, checked ->
            if (suppressWatchSwitch) return@setOnCheckedChangeListener
            ReminderStore.setWatchEnabled(this, checked)
            if (checked) {
                StatusService.start(this)
                maybePromptBattery()
            } else {
                StatusService.stop(this)
            }
            updateWatchSummary()
        }
        findViewById<View>(R.id.layoutWatch).setOnClickListener {
            if (!ReminderStore.watchEnabled(this)) {
                toast("实时监听已关闭：打开开关后提醒可秒级送达")
                return@setOnClickListener
            }
            if (!isIgnoringBatteryOptimizations()) {
                requestIgnoreBatteryOptimizations()
            } else {
                toast("已允许后台运行；荣耀/华为手机建议在“应用启动管理”中允许自启动")
            }
        }
        updateWatchSummary()
    }

    private fun updateWatchSummary() {
        val enabled = ReminderStore.watchEnabled(this)
        val sw = findViewById<SwitchMaterial>(R.id.switchWatch)
        suppressWatchSwitch = true
        sw.isChecked = enabled
        suppressWatchSwitch = false
        findViewById<TextView>(R.id.tvWatchSummary).text = when {
            !enabled -> getString(R.string.watch_off)
            isIgnoringBatteryOptimizations() -> getString(R.string.watch_on)
            else -> getString(R.string.watch_on_need_battery)
        }
    }

    private fun isIgnoringBatteryOptimizations(): Boolean {
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(packageName)
    }

    private fun requestIgnoreBatteryOptimizations() {
        runCatching {
            startActivity(
                Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:$packageName")
                )
            )
        }.onFailure {
            runCatching { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
        }
    }

    private fun maybePromptBattery() {
        if (isIgnoringBatteryOptimizations()) return
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.watch_battery_title)
            .setMessage(R.string.watch_battery_message)
            .setPositiveButton(R.string.watch_battery_go) { _, _ -> requestIgnoreBatteryOptimizations() }
            .setNegativeButton(R.string.cancel_action, null)
            .show()
    }

    // ---------------------------------------------------------------- 免打扰

    private fun setupDndSection() {
        findViewById<SwitchMaterial>(R.id.switchDnd).setOnCheckedChangeListener { _, checked ->
            if (suppressDndSwitch) return@setOnCheckedChangeListener
            if (checked) {
                DndManager.enable(this)
            } else {
                DndManager.disable(this, manual = true)
            }
            updateDndSummary()
        }
        findViewById<View>(R.id.layoutDnd).setOnClickListener { showDndDialog() }
        // 重挂可能丢失的自动退出闹钟；已过点时闹钟立即触发，走正常退出 + 补响
        DndManager.scheduleExit(this)
        updateDndSummary()
    }

    private fun updateDndSummary() {
        val sw = findViewById<SwitchMaterial>(R.id.switchDnd)
        suppressDndSwitch = true
        sw.isChecked = DndManager.isActive(this)
        suppressDndSwitch = false
        val tv = findViewById<TextView>(R.id.tvDndSummary)
        val until = DndManager.activeUntil(this)
        tv.text = if (until == null) {
            getString(R.string.dnd_summary_off_fmt, DndManager.hours(this))
        } else {
            val remain = Duration.between(LocalDateTime.now(), until)
            val remainText = if (remain.toHours() > 0) {
                "${remain.toHours()} 小时 ${remain.toMinutes() % 60} 分"
            } else {
                "${remain.toMinutes()} 分钟"
            }
            getString(R.string.dnd_summary_on_fmt, until.toLocalTime().toString(), remainText)
        }
    }

    private fun showDndDialog() {
        val view = layoutInflater.inflate(R.layout.dialog_dnd, null)
        val input = view.findViewById<TextInputEditText>(R.id.inputDndHours)
        val tvPreview = view.findViewById<TextView>(R.id.tvDndPreview)
        input.setText(DndManager.hours(this).toString())

        fun refreshPreview() {
            val until = DndManager.activeUntil(this)
            tvPreview.text = if (until != null) {
                getString(R.string.dnd_preview_on_fmt, until.toLocalTime().toString())
            } else {
                val h = input.text?.toString()?.trim()?.toLongOrNull() ?: DndManager.hours(this)
                getString(R.string.dnd_preview_off_fmt, h)
            }
        }
        input.doAfterTextChanged { refreshPreview() }
        refreshPreview()

        val dlg = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.dnd_dialog_title)
            .setView(view)
            .setPositiveButton(R.string.dnd_save, null)
            .setNegativeButton(R.string.dnd_cancel, null)
            .create()
        dlg.setOnShowListener {
            dlg.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                val h = input.text?.toString()?.trim()?.toLongOrNull()
                if (h == null || h < DndManager.MIN_HOURS || h > DndManager.MAX_HOURS) {
                    Toast.makeText(
                        this,
                        getString(R.string.dnd_invalid_hours, DndManager.MIN_HOURS, DndManager.MAX_HOURS),
                        Toast.LENGTH_SHORT
                    ).show()
                    return@setOnClickListener
                }
                DndManager.setHours(this, h)
                updateDndSummary()
                dlg.dismiss()
            }
        }
        dlg.show()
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

    // ---------------------------------------------------------------- APP 自更新

    private fun setupUpdateSection() {
        val (_, name) = AppUpdater.installedVersion(this)
        findViewById<TextView>(R.id.tvUpdateSummary).text =
            getString(R.string.update_summary_fmt, name)
        findViewById<View>(R.id.layoutUpdate).setOnClickListener { checkForUpdate() }
    }

    private fun checkForUpdate() {
        if (updateChecking) return
        updateChecking = true
        findViewById<TextView>(R.id.tvUpdateSummary).text = getString(R.string.update_checking)
        Thread {
            val result = runCatching { ApiClient.fetchUpdateManifest() }
            runOnUiThread {
                updateChecking = false
                val (_, currentName) = AppUpdater.installedVersion(this)
                findViewById<TextView>(R.id.tvUpdateSummary).text =
                    getString(R.string.update_summary_fmt, currentName)
                val e = result.exceptionOrNull()
                if (e != null) {
                    toast(ApiClient.friendlyMessage(e))
                    return@runOnUiThread
                }
                val info = AppUpdater.parseManifest(result.getOrNull())
                if (info == null) {
                    toast(getString(R.string.update_none_published))
                    return@runOnUiThread
                }
                val (code, _) = AppUpdater.installedVersion(this)
                if (!AppUpdater.isUpdateAvailable(info, code)) {
                    toast(getString(R.string.update_latest_fmt, currentName))
                    return@runOnUiThread
                }
                showUpdateDialog(info)
            }
        }.start()
    }

    private fun showUpdateDialog(info: AppUpdater.UpdateInfo) {
        findViewById<TextView>(R.id.tvUpdateSummary).text =
            getString(R.string.update_found_fmt, info.versionName)
        val (_, currentName) = AppUpdater.installedVersion(this)
        val msg = buildString {
            append(getString(R.string.update_dialog_versions_fmt, currentName, info.versionName))
            append('\n')
            append(getString(R.string.update_dialog_size_fmt, formatMb(info.size)))
            if (info.notes.isNotBlank()) {
                append("\n\n")
                append(info.notes)
            }
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.update_available_title_fmt, info.versionName))
            .setMessage(msg)
            .setPositiveButton(R.string.update_download) { _, _ -> downloadUpdate(info) }
            .setNegativeButton(R.string.update_later, null)
            .show()
    }

    private fun downloadUpdate(info: AppUpdater.UpdateInfo) {
        val view = layoutInflater.inflate(R.layout.dialog_update_progress, null)
        val pb = view.findViewById<ProgressBar>(R.id.pbUpdate)
        val tvPct = view.findViewById<TextView>(R.id.tvUpdatePct)
        val dlg = MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.update_download_progress_fmt, 0))
            .setView(view)
            .setCancelable(false)
            .create()
        dlg.show()
        Thread {
            val result = runCatching {
                AppUpdater.downloadApk(this@MainActivity, info) { pct ->
                    runOnUiThread {
                        dlg.setTitle(getString(R.string.update_download_progress_fmt, pct))
                        pb.progress = pct
                        tvPct.text = getString(R.string.update_download_progress_fmt, pct)
                    }
                }
            }
            runOnUiThread {
                result.fold(
                    onSuccess = { file ->
                        dlg.dismiss()
                        if (AppUpdater.verify(file, info.sha256)) {
                            pendingUpdateFile = file
                            tryInstallPendingUpdate()
                        } else {
                            toast(getString(R.string.update_verify_fail))
                        }
                    },
                    onFailure = { e ->
                        runCatching { dlg.dismiss() }
                        toast(getString(R.string.update_download_fail_fmt, ApiClient.friendlyMessage(e)))
                    }
                )
            }
        }.start()
    }

    private fun tryInstallPendingUpdate() {
        val file = pendingUpdateFile ?: return
        if (Build.VERSION.SDK_INT >= 26 && !packageManager.canRequestPackageInstalls()) {
            MaterialAlertDialogBuilder(this)
                .setMessage(R.string.update_need_install_permission)
                .setPositiveButton(R.string.update_go_settings) { _, _ ->
                    installPermissionLauncher.launch(
                        Intent(
                            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:$packageName")
                        )
                    )
                }
                .setNegativeButton(R.string.cancel_action, null)
                .show()
            return
        }
        pendingUpdateFile = null
        runCatching { startActivity(AppUpdater.installIntent(this, file)) }
            .onFailure { toast(getString(R.string.op_failed_fmt, it.message ?: "无法启动安装")) }
    }

    private fun formatMb(bytes: Long): String {
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 1) String.format("%.1f MB", mb) else "${bytes / 1024} KB"
    }

    // ---------------------------------------------------------------- 工具

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}