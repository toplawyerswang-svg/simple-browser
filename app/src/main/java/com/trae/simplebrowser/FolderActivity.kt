package com.trae.simplebrowser

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.BaseAdapter
import android.widget.ListView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.trae.simplebrowser.core.FolderDeepLink
import com.trae.simplebrowser.core.KickoffHistory
import com.trae.simplebrowser.core.YjKickoffText
import com.trae.simplebrowser.databinding.ActivityFolderBinding
import java.io.File
import java.util.Locale

/**
 * 资料夹管理页：录音转写与微信聊天记录的跨类分组，支持聚合分享（目录+逐条查看）。
 * 列表态（全部文件夹）↔ 详情态（成员管理）在同一 Activity 内切换，BACK 逐级返回；
 * 数据实时拉服务端，本地不落盘（与设置页两个列表同一数据源）。
 */
class FolderActivity : AppCompatActivity() {

    private lateinit var binding: ActivityFolderBinding
    private var firstResume = true
    private var folders: List<AsrClient.FolderInfo> = emptyList()
    private var detail: AsrClient.FolderDetail? = null
    private val adapter = FolderAdapter()

    // 详情态多选模式：selected 存 "kind:ref"（失效条目不可选）；BACK 先退多选
    private var selectMode = false
    private val selected = LinkedHashSet<String>()

    // 列表态关键词搜索（按文件夹名过滤，本地实时）
    private var folderQuery = ""

    private fun folderFiltered(): List<AsrClient.FolderInfo> =
        if (folderQuery.isBlank()) folders
        else folders.filter { it.name.contains(folderQuery, ignoreCase = true) }

    private var previewWebView: WebView? = null

    // 研究部绑定状态（详情态顶部信息条 + 「⋯」菜单弹窗）：
    // yjStatusFolderId 标记当前缓存属于哪个资料夹，切夹/刷新时丢弃过期状态
    private var yjStatus: AsrClient.YanjiubuStatus? = null
    private var yjStatusFolderId: String? = null
    private var yjPolling = false

    private val ttlValues = intArrayOf(1, 24, 72, 168, 720)
    private val opensValues = intArrayOf(1, 5, 10, 0)

    // 深链直达（分享页「进入资料夹 / 分享资料夹」）：带 fid 打开时跳过列表直接进详情；
    // autoShare=进详情数据加载完成后再弹原生「有效期/打开次数」分享参数框（只弹一次）
    private var pendingFolderId: String? = null
    private var pendingAutoShare = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityFolderBinding.inflate(layoutInflater)
        setContentView(binding.root)
        // 深链直达：分享页带 fid 打开，列表加载后直接进详情（详情数据回来后再决定是否弹分享框）
        pendingFolderId = intent?.getStringExtra(EXTRA_FOLDER_ID)?.takeIf { it.isNotBlank() }
        pendingAutoShare = intent?.getBooleanExtra(EXTRA_AUTO_SHARE, false) == true
        binding.btnBack.setOnClickListener {
            if (detail != null) exitDetail() else finish()
        }
        binding.btnNew.setOnClickListener {
            if (detail == null) promptCreateFolder() else showAddItemsPicker()
        }
        binding.btnShare.setOnClickListener { promptShareOptions() }
        binding.btnMore.setOnClickListener { showDetailMenu() }
        binding.btnSelectAll.setOnClickListener { selectAllAlive(true) }
        binding.btnSelectInvert.setOnClickListener { invertAlive() }
        binding.btnSelectMove.setOnClickListener { batchMoveOrCopy(copy = false) }
        binding.btnSelectCopy.setOnClickListener { batchMoveOrCopy(copy = true) }
        binding.btnSelectRemove.setOnClickListener { batchRemoveSelected() }
        binding.folderList.adapter = adapter
        binding.folderList.setOnItemClickListener { _, _, pos, _ ->
            if (detail == null) {
                folderFiltered().getOrNull(pos)?.let(::openFolder)
            } else {
                val e = detail?.entries?.getOrNull(pos) ?: return@setOnItemClickListener
                if (selectMode) toggleSelect(e) else openEntry(e)
            }
        }
        binding.folderList.setOnItemLongClickListener { _, _, pos, _ ->
            if (detail == null) {
                folderFiltered().getOrNull(pos)?.let(::showFolderMenu)
            } else {
                val e = detail?.entries?.getOrNull(pos)
                if (e != null) {
                    if (!selectMode) enterSelectMode(e) else toggleSelect(e)
                }
            }
            true
        }
        binding.folderSearchInput.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                folderQuery = s?.toString().orEmpty()
                if (detail == null) {
                    adapter.notifyDataSetChanged()
                    renderFolderEmpty()
                }
            }
        })
        loadList()
    }

    /** 从智能归档/结果页返回时刷新可见层（夹列表或详情），避免成员/新建夹不同步。 */
    override fun onResume() {
        super.onResume()
        if (firstResume) {
            firstResume = false
            return
        }
        if (detail == null) loadList() else loadDetail()
    }

    override fun onBackPressed() {
        if (previewVisible()) {
            closePreview()
            return
        }
        if (selectMode) {
            exitSelectMode()
            return
        }
        if (detail != null) {
            exitDetail()
            return
        }
        super.onBackPressed()
    }

    // ---------- 列表态 / 详情态切换与数据加载

    private fun loadList() {
        applyChrome()
        Thread {
            try {
                val list = AsrClient.listFolders(this)
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    folders = list
                    adapter.notifyDataSetChanged()
                    renderFolderEmpty()
                    openPendingFolder()
                }
            } catch (e: Exception) {
                uiError(e)
            }
        }.start()
    }

    /** 列表态空态：无文件夹给引导文案；有数据但搜索无匹配给换词提示。 */
    private fun renderFolderEmpty() {
        val visible = folderFiltered().isEmpty()
        binding.folderList.visibility = if (visible) View.GONE else View.VISIBLE
        binding.folderEmptyHint.visibility = if (visible) View.VISIBLE else View.GONE
        binding.folderEmptyHint.text = when {
            folders.isEmpty() -> getString(R.string.folder_list_empty)
            else -> getString(R.string.search_no_match, folderQuery)
        }
    }

    private fun loadDetail() {
        applyChrome()
        val d = detail ?: return
        Thread {
            try {
                val fresh = AsrClient.folderDetail(this, d.folderId)
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    detail = fresh
                    if (selectMode) {
                        // 刷新后夹内条目可能已变：清掉已不在本夹/已失效的选择，标题回计数
                        val keys = fresh.entries.filter { it.alive }.map { entryKey(it) }.toSet()
                        selected.retainAll(keys)
                    }
                    applyChrome()
                    adapter.notifyDataSetChanged()
                    val empty = fresh.entries.isEmpty()
                    binding.folderList.visibility = if (empty) View.GONE else View.VISIBLE
                    binding.folderEmptyHint.visibility = if (empty) View.VISIBLE else View.GONE
                    binding.folderEmptyHint.text = getString(R.string.folder_detail_empty)
                    // 深链带 share=1：详情数据到位后再弹原生分享参数框（可选有效期/打开次数）
                    if (pendingAutoShare) {
                        pendingAutoShare = false
                        promptShareOptions()
                    }
                }
            } catch (e: Exception) {
                uiError(e)
            }
        }.start()
    }

    /** 深链直达：在已加载的文件夹列表里定位目标夹并进详情；找不到给明确提示，停留在列表。 */
    private fun openPendingFolder() {
        val fid = pendingFolderId ?: return
        pendingFolderId = null
        val f = folders.firstOrNull { it.folderId.equals(fid, ignoreCase = true) }
        if (f == null) {
            pendingAutoShare = false
            toast(R.string.folder_not_found)
            return
        }
        openFolder(f)
    }

    // ---------- 研究部绑定（详情态信息条 + 「⋯」菜单弹窗 + 一键建档）

    private fun yjChannelLabel(channel: String?): String = when (channel) {
        "coze" -> "扣子"
        "openclaw" -> "OpenClaw"
        "none" -> "仅平台档案"
        else -> "未知通道"
    }

    /** 扣子网关归属的人话（2026-12-22 双网关）；缺失/未知按服务端缺省 main 口径显示。 */
    private fun yjGatewayLabel(gateway: String?): String = when (gateway) {
        "team" -> "企业账号"
        else -> "个人账号"
    }

    /** Agent 标签 = 通道（扣子通道再带网关账号；openclaw/none 无网关概念）。 */
    private fun yjAgentTag(channel: String?, gateway: String?): String {
        val ch = yjChannelLabel(channel)
        return if (channel == "coze") "$ch·${yjGatewayLabel(gateway)}" else ch
    }

    private fun yjStatusText(): String {
        val d = detail ?: return ""
        val s = yjStatus
        if (s == null || yjStatusFolderId != d.folderId) return getString(R.string.yj_status_checking)
        if (!s.configured) return getString(R.string.yj_status_unconfigured)
        if (s.platformError != null) return getString(R.string.yj_status_unknown)
        val b = s.binding
        if (!s.bound || b == null) return getString(R.string.yj_status_unbound)
        val agent = b.agentName
        return if (agent.isNullOrBlank()) {
            getString(R.string.yj_status_bound_no_agent, b.yjFolderName)
        } else {
            getString(R.string.yj_status_bound, b.yjFolderName, agent, yjAgentTag(b.agentChannel, b.agentGateway))
        }
    }

    private fun renderYjStatus() {
        if (detail == null) {
            binding.tvYjStatus.visibility = View.GONE
            return
        }
        binding.tvYjStatus.visibility = View.VISIBLE
        binding.tvYjStatus.text = yjStatusText()
        binding.tvYjStatus.setTextColor(
            if (yjStatus?.platformError != null) 0xFFB26A00.toInt() else 0xFF5F6368.toInt()
        )
    }

    private fun loadYanjiubuStatus() {
        val d = detail ?: return
        Thread {
            try {
                val st = AsrClient.folderYanjiubuStatus(this, d.folderId)
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    if (detail?.folderId != d.folderId) return@runOnUiThread
                    yjStatus = st
                    yjStatusFolderId = d.folderId
                    renderYjStatus()
                }
            } catch (e: Exception) {
                // 状态查询失败不打断资料夹使用：信息条置为「状态未知」，操作入口仍可点（重试）
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    if (detail?.folderId != d.folderId) return@runOnUiThread
                    yjStatus = AsrClient.YanjiubuStatus(
                        configured = true, bound = false, binding = null,
                        platformError = errText(e), error = null
                    )
                    renderYjStatus()
                }
            }
        }.start()
    }

    private fun showYjMessage(title: String, message: String) {
        AlertDialog.Builder(this).setTitle(title).setMessage(message)
            .setPositiveButton(android.R.string.ok, null).show()
    }

    /** 「⋯」→「研究部绑定…」：查最新状态后分流（已绑定看详情 / 未绑定走一键确认）。 */
    private fun showYanjiubuDialog() {
        val d = detail ?: return
        val loading = AlertDialog.Builder(this)
            .setTitle(R.string.yj_bound_title)
            .setMessage(R.string.yj_loading)
            .setCancelable(false)
            .show()
        Thread {
            try {
                val st = AsrClient.folderYanjiubuStatus(this, d.folderId)
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    loading.dismiss()
                    yjStatus = st
                    yjStatusFolderId = d.folderId
                    renderYjStatus()
                    when {
                        !st.configured -> showYjMessage(
                            getString(R.string.yj_bound_title),
                            st.error ?: getString(R.string.yj_status_unconfigured)
                        )
                        st.platformError != null -> AlertDialog.Builder(this)
                            .setTitle(R.string.yj_bound_title)
                            .setMessage(getString(R.string.yj_query_failed, st.platformError))
                            .setPositiveButton(R.string.yj_retry) { _, _ -> showYanjiubuDialog() }
                            .setNegativeButton(android.R.string.cancel, null)
                            .show()
                        st.bound && st.binding != null -> showYjBoundDialog(st.binding)
                        else -> confirmBindYanjiubu()
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    loading.dismiss()
                    uiError(e)
                }
            }
        }.start()
    }

    private fun showYjBoundDialog(b: AsrClient.YanjiubuBinding) {
        val agent = if (b.agentName.isNullOrBlank()) {
            getString(R.string.yj_agent_none)
        } else {
            "${b.agentName}（${yjAgentTag(b.agentChannel, b.agentGateway)}）"
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.yj_bound_title)
            .setMessage(getString(R.string.yj_bound_msg, b.yjFolderName, agent))
            .setPositiveButton(R.string.yj_open_site) { _, _ -> openYanjiubuSite() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun openYanjiubuSite() {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://yanjiubu.orientlaw.cn/reports")))
        } catch (e: Exception) {
            toast(R.string.yj_site_unavailable)
        }
    }

    /**
     * 绑定确认弹窗：说明 + 开场文字输入框 + 报告交付约定（2026-11-24 增补输入框；2026-11-25 增补三项约定；
     * 2026-12-23 报告所有人固定项由两位扩为四位：王伟江、梁诗婉、徐文天、乔真，即用户口径的共享对象；
     * 默认只勾王伟江、梁诗婉，徐文天/乔真按需勾选）。
     * 用户在输入框下方勾的选择（是否上传报告 / 是否附信源形态 / 报告所有人）最终并入开场文字，
     * 一起发给文件夹专属 Agent——研究部平台零改动，Agent 用已装的递交技能按这段要求执行。
     */
    private fun confirmBindYanjiubu() {
        val d = detail ?: return
        val px = { v: Int -> dp(v) }
        val pal = palette()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(20), px(10), px(20), 0)
        }
        container.addView(TextView(this).apply {
            text = getString(R.string.yj_confirm_msg, d.name)
            textSize = 13.5f
            setTextColor(pal.sub)
        })
        // 标签行：左「开场文字（可不填）」 + 右「历史版本 N ›」（存过才显示）
        val labelRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(0, px(14), 0, px(4))
        }
        labelRow.addView(TextView(this).apply {
            text = getString(R.string.yj_initial_title)
            textSize = 14f
            setTextColor(pal.text)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        val input = EditText(this).apply {
            hint = getString(R.string.yj_initial_hint)
            textSize = 14f
            gravity = android.view.Gravity.TOP or android.view.Gravity.START
            minLines = 3
            maxLines = 6
            setTextColor(pal.text)
            setHintTextColor(pal.sub)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        // 历史版本入口（放 input 之后建：点击时要把选中的文案回填到 input）
        val pill = TextView(this).apply {
            textSize = 12.5f
            setTextColor(pal.accent)
            setPadding(px(10), px(4), px(10), px(4))
            background = rounded(pal.accentSoft, 999, pal.accentStroke, 1)
            visibility = View.GONE
            setOnClickListener { showKickoffHistory(input) }
        }
        labelRow.addView(pill)
        container.addView(labelRow)
        container.addView(input)
        fun refreshPill() {
            val n = KickoffHistoryStore.load(this).size
            if (n > 0) {
                pill.text = getString(R.string.yj_history_pill, n)
                pill.visibility = View.VISIBLE
            } else {
                pill.visibility = View.GONE
            }
        }
        refreshPill()

        // ---------- Agent 网关（2026-12-22 双网关）：新建专属 Agent 落在哪个扣子账号 ----------
        // 仅新建生效；复用既有 Agent 时网关跟人走（绑定后状态里如实显示实际账号）。
        var selectedGateway = "main"
        val gwChipMain = TextView(this)
        val gwChipTeam = TextView(this)
        fun styleGatewayChip(chip: TextView, selected: Boolean, label: String) {
            chip.text = label
            chip.textSize = 13f
            chip.setPadding(px(14), px(6), px(14), px(6))
            chip.setTextColor(if (selected) pal.accent else pal.sub)
            chip.background = rounded(
                if (selected) pal.accentSoft else pal.card, 999,
                if (selected) pal.accentStroke else pal.stroke, 1)
        }
        fun refreshGatewayChips() {
            styleGatewayChip(gwChipMain, selectedGateway == "main", getString(R.string.yj_gateway_personal))
            styleGatewayChip(gwChipTeam, selectedGateway == "team", getString(R.string.yj_gateway_enterprise))
        }
        gwChipMain.setOnClickListener { selectedGateway = "main"; refreshGatewayChips() }
        gwChipTeam.setOnClickListener { selectedGateway = "team"; refreshGatewayChips() }
        container.addView(TextView(this).apply {
            text = getString(R.string.yj_gateway_section)
            textSize = 13f
            setTextColor(pal.text)
            setPadding(0, px(14), 0, px(4))
        })
        val gwRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        gwRow.addView(gwChipMain)
        gwRow.addView(gwChipTeam)
        container.addView(gwRow)
        container.addView(TextView(this).apply {
            text = getString(R.string.yj_gateway_note)
            textSize = 12f
            setTextColor(pal.sub)
            setPadding(0, px(4), 0, 0)
        })
        refreshGatewayChips()

        // ---------- 报告交付约定（可留默认；不勾「上传」时后两项自动失效） ----------
        container.addView(TextView(this).apply {
            text = getString(R.string.yj_report_section)
            textSize = 13f
            setTextColor(pal.text)
            setPadding(0, px(14), 0, px(2))
        })
        val cbUpload = CheckBox(this).apply {
            text = getString(R.string.yj_report_upload)
            textSize = 13.5f
            isChecked = true
            setTextColor(pal.text)
        }
        val cbEvidence = CheckBox(this).apply {
            text = getString(R.string.yj_report_evidence)
            textSize = 13.5f
            isChecked = true
            setTextColor(pal.text)
        }
        // 报告所有人固定勾选（2026-12-23 共享对象共四位：王伟江、梁诗婉、徐文天、乔真）：
        // 默认只勾王伟江、梁诗婉（用户拍板），徐文天/乔真按需勾选；
        // 标签独占一行 + 两列网格——一行并排四个 CheckBox 在窄屏必被截断；2×2 每项等宽、点按热区不变
        val ownerLabel = TextView(this).apply {
            text = getString(R.string.yj_report_owners)
            textSize = 13.5f
            setTextColor(pal.text)
            setPadding(0, px(8), 0, 0)
        }
        val ownerBoxes = YjKickoffText.OWNER_OPTIONS.map { name ->
            CheckBox(this).apply {
                text = name
                textSize = 13.5f
                isChecked = name in YjKickoffText.DEFAULT_OWNERS
                setTextColor(pal.text)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
        }
        val ownersGrid = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        for (row in ownerBoxes.chunked(2)) {
            val rowView = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
            }
            for (cb in row) rowView.addView(cb)
            ownersGrid.addView(rowView)
        }
        val extraOwner = EditText(this).apply {
            hint = getString(R.string.yj_report_owner_extra_hint)
            textSize = 13.5f
            setSingleLine(true)
            setTextColor(pal.text)
            setHintTextColor(pal.sub)
            inputType = android.text.InputType.TYPE_CLASS_TEXT
        }
        container.addView(cbUpload)
        container.addView(cbEvidence)
        container.addView(ownerLabel)
        container.addView(ownersGrid)
        container.addView(extraOwner)

        val counter = TextView(this).apply {
            textSize = 12f
            setTextColor(pal.sub)
            setPadding(0, px(6), 0, 0)
        }
        // 计数口径 = 最终要发出去的总字数（自由文字 + 约定段），避免「看着没超、实际超了」
        fun requirement(): YjKickoffText.ReportRequirement = YjKickoffText.ReportRequirement(
            upload = cbUpload.isChecked,
            evidenceBacked = cbEvidence.isChecked,
            owners = YjKickoffText.mergeOwners(
                ownerBoxes.filter { it.isChecked }.map { it.text.toString() },
                extraOwner.text)
        )
        fun composedText(): String? = YjKickoffText.compose(input.text.toString(), requirement())
        fun renderCounter() {
            val free = input.text.toString().trim().length
            val total = composedText()?.length ?: -1
            counter.text = getString(
                R.string.yj_initial_counter,
                if (total >= 0) total else free,
                AsrClient.YJ_INITIAL_MESSAGE_MAX_CHARS)
            counter.setTextColor(
                if (total < 0) 0xFFD93025.toInt() else pal.sub)
        }
        renderCounter()
        container.addView(counter)
        container.addView(TextView(this).apply {
            text = getString(R.string.yj_initial_note)
            textSize = 12f
            setTextColor(pal.sub)
            setPadding(0, px(8), 0, 0)
        })
        input.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) = renderCounter()
        })
        extraOwner.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) = renderCounter()
        })
        // 不上传报告时，形态与所有人没有意义：置灰并取消勾选，避免发出自相矛盾的约定
        fun syncUploadDependents() {
            val on = cbUpload.isChecked
            // 逐个子控件禁用 + 置灰（旧写法只给父容器设 alpha 视觉变淡；isEnabled 不向子控件传递，子复选框仍可点）
            val dependents: List<View> = listOf(cbEvidence, ownerLabel, extraOwner) + ownerBoxes
            for (v in dependents) {
                v.isEnabled = on
                v.alpha = if (on) 1f else 0.45f
            }
            if (!on) {
                cbEvidence.isChecked = false
                for (cb in ownerBoxes) cb.isChecked = false
            }
            renderCounter()
        }
        cbUpload.setOnCheckedChangeListener { _, _ -> syncUploadDependents() }
        for (cb in listOf(cbEvidence) + ownerBoxes) {
            cb.setOnCheckedChangeListener { _, _ -> renderCounter() }
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.yj_confirm_title)
            .setView(android.widget.ScrollView(this).apply {
                addView(container)
                setPadding(0, 0, 0, 0)
                isFillViewport = false
            })
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.yj_confirm_ok, null)
            .create()
        // 超长不静默截断、也不直接关窗：提示后留在输入框里让用户自己删
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val composed = composedText()
                if (composed == null) {
                    val free = input.text.toString().trim().length
                    val len = free + YjKickoffText.composeRequirement(requirement()).length + 2
                    toast(getString(
                        R.string.yj_kickoff_too_long, len, AsrClient.YJ_INITIAL_MESSAGE_MAX_CHARS))
                    return@setOnClickListener
                }
                // 点「开始绑定」时把这版文案存到本机（空文案不存）——下次可在「历史版本」里选用
                val req = requirement()
                KickoffHistoryStore.upsert(
                    this, input.text.toString(), System.currentTimeMillis(),
                    req.upload, req.evidenceBacked, req.owners)
                refreshPill()
                dialog.dismiss()
                startYanjiubuBind(d.folderId, composed, selectedGateway)
            }
        }
        dialog.show()
    }

    // ---------- 开场文案历史版本（存本机 + 关键词搜索选用，2026-11-25）

    /** 跟随系统深/浅色的一小组颜色（弹窗与历史面板共用） */
    private class Palette(
        val sheet: Int, val card: Int, val stroke: Int,
        val text: Int, val sub: Int,
        val accent: Int, val accentSoft: Int, val accentStroke: Int
    )

    private fun isNightMode(): Boolean =
        (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES

    private fun themeColor(attr: Int, fallback: Int): Int {
        val tv = android.util.TypedValue()
        if (!theme.resolveAttribute(attr, tv, true)) return fallback
        return when {
            tv.resourceId != 0 -> androidx.core.content.ContextCompat.getColor(this, tv.resourceId)
            tv.type >= android.util.TypedValue.TYPE_FIRST_COLOR_INT -> tv.data
            else -> fallback
        }
    }

    private fun palette(): Palette {
        val night = isNightMode()
        val accent = themeColor(androidx.appcompat.R.attr.colorPrimary, 0xFF6200EE.toInt())
        return Palette(
            sheet = if (night) 0xFF1E1E22.toInt() else 0xFFFFFFFF.toInt(),
            card = if (night) 0xFF26262B.toInt() else 0xFFF5F5F7.toInt(),
            stroke = if (night) 0xFF34343A.toInt() else 0xFFE3E3E8.toInt(),
            text = if (night) 0xFFECECF1.toInt() else 0xFF1A1A1C.toInt(),
            sub = if (night) 0xFF8A8A92.toInt() else 0xFF6B6B72.toInt(),
            accent = accent,
            accentSoft = (accent and 0x00FFFFFF) or 0x1F000000,
            accentStroke = (accent and 0x00FFFFFF) or 0x4D000000
        )
    }

    private fun rounded(bg: Int, radiusDp: Int, stroke: Int? = null, strokeDp: Int = 1) =
        android.graphics.drawable.GradientDrawable().apply {
            setColor(bg)
            cornerRadius = dp(radiusDp).toFloat()
            if (stroke != null) setStroke(dp(strokeDp), stroke)
        }

    /** 时间标签：今天显示「今天 HH:mm」，其余「MM-dd HH:mm」 */
    private fun historyTimeLabel(ts: Long): String {
        val cal = java.util.Calendar.getInstance()
        val now = java.util.Calendar.getInstance()
        cal.timeInMillis = ts
        val sameDay = cal.get(java.util.Calendar.YEAR) == now.get(java.util.Calendar.YEAR) &&
            cal.get(java.util.Calendar.DAY_OF_YEAR) == now.get(java.util.Calendar.DAY_OF_YEAR)
        val fmt = java.text.SimpleDateFormat(if (sameDay) "HH:mm" else "MM-dd HH:mm", java.util.Locale.CHINA)
        val body = fmt.format(java.util.Date(ts))
        return if (sameDay) getString(R.string.yj_history_today, body) else body
    }

    /**
     * 历史版本抽屉：搜关键词筛选 + 点「使用」回填 + 单条删除。
     * **没输入关键词时列出全部历史**（用户 2026-11-25 明确要求）；输入后按正文多关键词 AND 过滤。
     * 只回填文字，报告交付约定保持弹窗里当前勾选（用户拍板）。
     */
    private fun showKickoffHistory(input: EditText) {
        val pal = palette()
        val loaded = KickoffHistoryStore.load(this)
        if (loaded.isEmpty()) {
            toast(getString(R.string.yj_history_empty))
            return
        }
        // 可变副本：删除/使用时原地更新，抽屉列表随之重绘
        val all = ArrayList(loaded)
        val px = { v: Int -> dp(v) }
        val sheet = com.google.android.material.bottomsheet.BottomSheetDialog(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(16), px(10), px(16), px(14))
            background = rounded(pal.sheet, 26)
        }
        // 抽屉把手
        root.addView(View(this).apply {
            background = rounded(pal.stroke, 2)
            layoutParams = LinearLayout.LayoutParams(px(38), px(4)).apply {
                gravity = android.view.Gravity.CENTER_HORIZONTAL
                topMargin = px(2)
                bottomMargin = px(12)
            }
        })
        val headRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        headRow.addView(TextView(this).apply {
            text = getString(R.string.yj_history_title)
            textSize = 17f
            setTextColor(pal.text)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        val countLabel = TextView(this).apply {
            text = getString(R.string.yj_history_count, all.size)
            textSize = 12f
            setTextColor(pal.sub)
        }
        headRow.addView(countLabel)
        root.addView(headRow)

        val search = EditText(this).apply {
            hint = getString(R.string.yj_history_search_hint)
            textSize = 13.5f
            setSingleLine(true)
            setTextColor(pal.text)
            setHintTextColor(pal.sub)
            setPadding(px(12), px(10), px(12), px(10))
            background = rounded(pal.card, 12, pal.stroke, 1)
            inputType = android.text.InputType.TYPE_CLASS_TEXT
        }
        root.addView(search, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = px(12)
        })
        val hintLine = TextView(this).apply {
            textSize = 11.5f
            setTextColor(pal.sub)
            setPadding(px(2), px(8), 0, 0)
        }
        root.addView(hintLine)

        val listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroller = android.widget.ScrollView(this).apply {
            addView(listBox)
            isFillViewport = false
        }
        // 列表高度自适配（抽屉根布局是 wrap_content，不能用 weight=1，否则高度会塌成 0）
        val listH = minOf(dp(340), resources.displayMetrics.heightPixels - dp(320))
            .coerceAtLeast(dp(180))
        root.addView(scroller, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, listH).apply { topMargin = px(4) })

        // render / reload 互相调用：先占位再赋值
        var render: () -> Unit = {}
        fun reload() {
            val fresh = KickoffHistoryStore.load(this)
            all.clear()
            all.addAll(fresh)
            countLabel.text = getString(R.string.yj_history_count, fresh.size)
            if (fresh.isEmpty()) {
                sheet.dismiss()
                return
            }
            render()
        }
        render = {
            val q = search.text.toString()
            val items = KickoffHistory.filter(all, q)
            hintLine.text = if (q.isBlank()) {
                getString(R.string.yj_history_hint_all, all.size)
            } else {
                getString(R.string.yj_history_hint_filtered, items.size)
            }
            listBox.removeAllViews()
            if (items.isEmpty()) {
                listBox.addView(TextView(this).apply {
                    text = getString(R.string.yj_history_no_match, q.trim())
                    textSize = 12.5f
                    setTextColor(pal.sub)
                    gravity = android.view.Gravity.CENTER
                    setPadding(0, px(28), 0, px(28))
                })
            } else {
                for (v in items) {
                    listBox.addView(historyRow(v, pal, px, onUse = { picked ->
                        KickoffHistoryStore.markUsed(this, picked.id, System.currentTimeMillis())
                        input.setText(picked.text)
                        input.setSelection(input.text.length)
                        sheet.dismiss()
                        toast(getString(R.string.yj_history_used))
                    }, onDelete = { reload() }))
                }
            }
        }

        search.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) = render()
        })

        root.addView(TextView(this).apply {
            text = getString(R.string.yj_history_footer, KickoffHistory.MAX_VERSIONS)
            textSize = 11.5f
            setTextColor(pal.sub)
            setPadding(0, px(10), 0, 0)
            setLineSpacing(px(3).toFloat(), 1f)
        })

        sheet.setContentView(root)
        // 抽屉自身背景置透明，露出上面的圆角卡片
        (sheet.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet))?.setBackgroundColor(
            android.graphics.Color.TRANSPARENT)
        sheet.show()
        render()
    }

    /** 单条历史卡片：摘要两行 + 时间/字数/形态/所有人 + 使用 + 删除 */
    private fun historyRow(
        v: com.trae.simplebrowser.core.KickoffVersion,
        pal: Palette,
        px: (Int) -> Int,
        onUse: (com.trae.simplebrowser.core.KickoffVersion) -> Unit,
        onDelete: () -> Unit
    ): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(12), px(10), px(12), px(10))
            background = rounded(pal.card, 14, pal.stroke, 1)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = px(9) }
        }
        card.addView(TextView(this).apply {
            text = com.trae.simplebrowser.core.KickoffHistory.summary(v.text)
            textSize = 13f
            setTextColor(pal.text)
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setLineSpacing(px(2).toFloat(), 1f)
        })
        // 元信息：时间 · 字数 · 形态 · 所有人（保存当时的快照，仅供参考）
        val meta = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        fun tagView(t: String): TextView = TextView(this).apply {
            text = t
            textSize = 11f
            setTextColor(pal.sub)
            setPadding(px(5), px(1), px(5), px(1))
            background = rounded(android.graphics.Color.TRANSPARENT, 6, pal.stroke, 1)
            setMarginsCompat(px(7), 0, 0, 0)
        }
        meta.addView(TextView(this).apply {
            text = historyTimeLabel(v.savedAt) + " · " +
                getString(R.string.yj_history_chars,
                    com.trae.simplebrowser.core.KickoffHistory.charCount(v.text))
            textSize = 11.5f
            setTextColor(pal.sub)
        })
        if (v.upload) {
            meta.addView(tagView(if (v.evidenceBacked) getString(R.string.yj_history_tag_evidence)
            else getString(R.string.yj_history_tag_plain)))
            if (v.owners.isNotEmpty()) meta.addView(tagView(v.owners.joinToString("、")))
        } else {
            meta.addView(tagView(getString(R.string.yj_history_tag_noupload)))
        }
        card.addView(meta, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = px(7) })

        val foot = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        foot.addView(TextView(this).apply {
            text = getString(R.string.yj_history_use)
            textSize = 12.5f
            setTextColor(pal.accent)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(px(12), px(5), px(12), px(5))
            background = rounded(pal.accentSoft, 9, pal.accentStroke, 1)
            setOnClickListener { onUse(v) }
        })
        foot.addView(View(this), LinearLayout.LayoutParams(0, 0, 1f))
        foot.addView(TextView(this).apply {
            text = getString(R.string.yj_history_delete)
            textSize = 12f
            setTextColor(pal.sub)
            setPadding(px(10), px(5), px(6), px(5))
            setOnClickListener {
                KickoffHistoryStore.remove(this@FolderActivity, v.id)
                toast(getString(R.string.yj_history_deleted))
                onDelete()
            }
        })
        card.addView(foot, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = px(8) })
        return card
    }

    private fun View.setMarginsCompat(l: Int, t: Int, r: Int, b: Int) {
        val lp = layoutParams as? LinearLayout.LayoutParams ?: return
        lp.setMargins(l, t, r, b)
        layoutParams = lp
    }

    private fun startYanjiubuBind(folderId: String, initialMessage: String? = null, gateway: String = "main") {
        val progress = AlertDialog.Builder(this)
            .setTitle(R.string.yj_confirm_title)
            .setMessage(R.string.yj_binding_step)
            .setCancelable(false)
            .show()
        Thread {
            try {
                val r = AsrClient.bindFolderYanjiubu(this, folderId, initialMessage, gateway)
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    progress.setMessage(getString(R.string.yj_agent_creating))
                    // 服务端确认排入投递才承诺「会自动发」；未确认就如实提示（可能是旧服务端）
                    pollYanjiubuBind(folderId, progress, initialMessage, r.initialMessageScheduled)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    progress.dismiss()
                    AlertDialog.Builder(this)
                        .setTitle(R.string.yj_bind_failed_title)
                        .setMessage(getString(R.string.yj_bind_failed, errText(e)))
                        .setPositiveButton(R.string.yj_retry) { _, _ ->
                            startYanjiubuBind(folderId, initialMessage, gateway)
                        }
                        .setNegativeButton(android.R.string.cancel, null)
                        .show()
                }
            }
        }.start()
    }

    /** 绑定已落库、Agent 后台创建中：3 秒一轮最多 90 秒；到点未就绪如实提示「后台创建中」。 */
    private fun pollYanjiubuBind(
        folderId: String,
        progress: AlertDialog,
        initialMessage: String? = null,
        kickoffScheduled: Boolean = false
    ) {
        if (yjPolling) {
            progress.dismiss()
            return
        }
        yjPolling = true
        // 用户填了开场文字就如实交代它的去向（研究部后台排队发送，不在本次轮询窗口内出结果）
        val kickoffNote = when {
            initialMessage.isNullOrBlank() -> ""
            kickoffScheduled -> getString(R.string.yj_kickoff_scheduled, initialMessage.length)
            else -> getString(R.string.yj_kickoff_unconfirmed)
        }
        Thread {
            val deadline = System.currentTimeMillis() + 90_000
            var last: AsrClient.YanjiubuStatus? = null
            try {
                while (System.currentTimeMillis() < deadline) {
                    try {
                        val st = AsrClient.folderYanjiubuStatus(this, folderId)
                        last = st
                        if (st.bound) {
                            runOnUiThread {
                                if (!isFinishing && !isDestroyed && detail?.folderId == folderId) {
                                    yjStatus = st
                                    yjStatusFolderId = folderId
                                    renderYjStatus()
                                }
                            }
                            if (st.binding?.agentName != null) break
                        }
                    } catch (_: Exception) {
                        // 创建期间偶发失败继续轮询（不把一次网络抖动当结果）
                    }
                    Thread.sleep(3000)
                }
            } finally {
                yjPolling = false
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                progress.dismiss()
                val b = last?.binding
                val name = b?.yjFolderName ?: detail?.name ?: ""
                val agent = b?.agentName
                when {
                    !agent.isNullOrBlank() -> showYjMessage(
                        getString(R.string.yj_bound_title),
                        getString(R.string.yj_bind_done_agent, name, agent) + kickoffNote
                    )
                    b != null -> showYjMessage(
                        getString(R.string.yj_bound_title),
                        getString(R.string.yj_agent_creating_done, name) + kickoffNote
                    )
                    else -> showYjMessage(
                        getString(R.string.yj_bound_title),
                        getString(R.string.yj_bind_unconfirmed, name) + kickoffNote
                    )
                }
                loadYanjiubuStatus()
                refreshFoldersQuiet()
            }
        }.start()
    }

    /** 后台刷新列表（徽标），不打断当前详情页。 */
    private fun refreshFoldersQuiet() {
        Thread {
            try {
                val list = AsrClient.listFolders(this)
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    folders = list
                    if (detail == null) {
                        adapter.notifyDataSetChanged()
                        renderFolderEmpty()
                    }
                }
            } catch (_: Exception) {
            }
        }.start()
    }

    private fun applyChrome() {
        val d = detail
        if (d == null) {
            binding.tvTitle.text = getString(R.string.folder_title)
            binding.btnNew.text = getString(R.string.folder_new)
            binding.btnNew.visibility = View.VISIBLE
            binding.btnShare.visibility = View.GONE
            binding.btnMore.visibility = View.GONE
            binding.folderSearchInput.visibility = View.VISIBLE
            binding.folderEmptyHint.text = getString(R.string.folder_list_empty)
            binding.selectTopBar.visibility = View.GONE
            binding.selectBottomBar.visibility = View.GONE
            binding.tvYjStatus.visibility = View.GONE
        } else if (selectMode) {
            // 多选态：标题换计数，隐藏右上动作，露出 全选/反选 与底部批量条
            val alive = d.entries.count { it.alive }
            binding.tvTitle.text = getString(R.string.folder_select_title, selected.size, alive)
            binding.btnNew.visibility = View.GONE
            binding.btnShare.visibility = View.GONE
            binding.btnMore.visibility = View.GONE
            binding.folderSearchInput.visibility = View.GONE
            binding.selectTopBar.visibility = View.VISIBLE
            binding.selectBottomBar.visibility = View.VISIBLE
            binding.tvYjStatus.visibility = View.GONE
        } else {
            binding.tvTitle.text = d.name
            // 详情态：在夹内向里添加外面的录音/聊天记录（多选）
            binding.btnNew.text = getString(R.string.folder_add_items)
            binding.btnNew.visibility = View.VISIBLE
            binding.btnShare.visibility = View.VISIBLE
            binding.btnMore.visibility = View.VISIBLE
            binding.folderSearchInput.visibility = View.GONE
            binding.selectTopBar.visibility = View.GONE
            binding.selectBottomBar.visibility = View.GONE
            // 研究部绑定信息条：已绑定常显；未绑定/未知也给一行提示（点「⋯」操作）
            binding.tvYjStatus.visibility = View.VISIBLE
            renderYjStatus()
        }
    }

    private fun openFolder(f: AsrClient.FolderInfo) {
        detail = AsrClient.FolderDetail(f.folderId, f.name, emptyList())
        // 列表摘要里已有绑定信息就先渲染，详情/状态接口返回后再刷新（避免信息条闪烁空白）
        yjStatusFolderId = f.folderId
        yjStatus = f.yj?.let {
            AsrClient.YanjiubuStatus(configured = true, bound = true, binding = it, platformError = null, error = null)
        }
        loadYanjiubuStatus()
        loadDetail()
    }

    private fun exitDetail() {
        exitSelectMode()
        detail = null
        yjStatus = null
        yjStatusFolderId = null
        loadList()
    }

    private inner class FolderAdapter : BaseAdapter() {
        override fun getCount(): Int =
            if (detail == null) folderFiltered().size else (detail?.entries?.size ?: 0)

        override fun getItem(position: Int): Any =
            if (detail == null) folderFiltered()[position] else detail!!.entries[position]

        override fun getItemId(position: Int): Long = position.toLong()

        override fun getViewTypeCount(): Int = 2

        override fun getItemViewType(position: Int): Int = if (detail == null) 0 else 1

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            if (detail == null) {
                val v = convertView ?: LayoutInflater.from(this@FolderActivity)
                    .inflate(R.layout.folder_list_item, parent, false)
                val f = folderFiltered()[position]
                v.findViewById<TextView>(R.id.item_name).text = f.name
                v.findViewById<TextView>(R.id.item_meta).text =
                    getString(R.string.folder_item_count, f.itemCount)
                // 研究部徽标：仅已绑定显示（未配置/未绑定都不打扰列表观感）
                v.findViewById<TextView>(R.id.item_yj).visibility =
                    if (f.yj != null) View.VISIBLE else View.GONE
                return v
            }
            val v = convertView ?: LayoutInflater.from(this@FolderActivity)
                .inflate(R.layout.folder_entry_item, parent, false)
            val e = detail!!.entries[position]
            v.findViewById<TextView>(R.id.item_icon).text =
                if (e.kind == "task") "🎙" else "💬"
            v.findViewById<TextView>(R.id.item_name).text = e.title
            val meta = v.findViewById<TextView>(R.id.item_meta)
            if (e.alive) {
                meta.text = e.meta
                meta.setTextColor(0xFF8A8A8A.toInt())
            } else {
                meta.text = e.error ?: getString(R.string.folder_item_dead)
                meta.setTextColor(0xFFD32F2F.toInt())
            }
            // 多选模式露出勾选框；失效条目不可选（置灰）。CheckBox 自身不接管点击，
            // 点击一律走行监听，勾选状态由 adapter 统一重绘
            val check = v.findViewById<CheckBox>(R.id.entry_check)
            check.visibility = if (selectMode) View.VISIBLE else View.GONE
            check.isClickable = false
            check.isFocusable = false
            check.isEnabled = e.alive
            check.isChecked = e.alive && entryKey(e) in selected
            return v
        }
    }

    // ---------- 详情态多选：全选/反选 + 批量 移出本夹/移动到/复制到 ----------

    private fun entryKey(e: AsrClient.FolderEntry) = "${e.kind}:${e.ref}"

    /** 长按条目进入多选（该条预选）。 */
    private fun enterSelectMode(e: AsrClient.FolderEntry) {
        selectMode = true
        selected.clear()
        if (e.alive) selected.add(entryKey(e))
        applyChrome()
        adapter.notifyDataSetChanged()
    }

    private fun exitSelectMode() {
        if (!selectMode) return
        selectMode = false
        selected.clear()
        applyChrome()
        adapter.notifyDataSetChanged()
    }

    private fun toggleSelect(e: AsrClient.FolderEntry) {
        if (!e.alive) return  // 失效条目（记录已过期/删除）无处可去，不可选
        val k = entryKey(e)
        if (!selected.add(k)) selected.remove(k)
        applyChrome()
        adapter.notifyDataSetChanged()
    }

    private fun selectAllAlive(checkAll: Boolean) {
        val d = detail ?: return
        if (checkAll) {
            d.entries.filter { it.alive }.forEach { selected.add(entryKey(it)) }
        } else {
            selected.clear()
        }
        applyChrome()
        adapter.notifyDataSetChanged()
    }

    /** 反选：只翻有效条目，失效条目保持不选。 */
    private fun invertAlive() {
        val d = detail ?: return
        d.entries.filter { it.alive }.forEach {
            val k = entryKey(it)
            if (!selected.add(k)) selected.remove(k)
        }
        applyChrome()
        adapter.notifyDataSetChanged()
    }

    private fun selectedPayload(): List<Pair<String, String>> =
        (detail?.entries ?: emptyList())
            .filter { it.alive && entryKey(it) in selected }
            .map { it.kind to it.ref }

    /** 批量移动/复制到其他文件夹：目标选择复用 FolderAddFlow（含＋新建文件夹）。
     *  无论移入/取消/失败都退出多选并刷新——移动会改变本夹内容，刷新保一致。 */
    private fun batchMoveOrCopy(copy: Boolean) {
        val payload = selectedPayload()
        if (payload.isEmpty()) {
            toast(R.string.folder_select_empty)
            return
        }
        FolderAddFlow.moveBatch(this, payload,
            dialogTitle = getString(
                if (copy) R.string.folder_copy_selected else R.string.folder_move_selected,
                payload.size),
            copy = copy,
            onSettle = {
                exitSelectMode()
                loadDetail()
            })
    }

    /** 批量移出本夹（逐条调 remove 接口；记录本体不受影响）。 */
    private fun batchRemoveSelected() {
        val fid = detail?.folderId ?: return
        val payload = selectedPayload()
        if (payload.isEmpty()) {
            toast(R.string.folder_select_empty)
            return
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.folder_remove_title)
            .setMessage(getString(R.string.folder_batch_remove_confirm, payload.size))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                Thread {
                    var removed = 0
                    var failed = 0
                    for ((kind, ref) in payload) {
                        try {
                            AsrClient.folderRemoveItem(this, fid, kind, ref)
                            removed++
                        } catch (e: Exception) {
                            failed++
                        }
                    }
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        var msg = getString(R.string.folder_batch_removed, removed)
                        if (failed > 0) msg += getString(R.string.folder_batch_failed, failed)
                        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                        exitSelectMode()
                        loadDetail()
                    }
                }.start()
            }
            .show()
    }

    // ---------- 文件夹内添加：挑外面的录音/聊天记录（多选） ----------

    /** 挑选行：header 非空为分组标题行；否则为可勾选条目。 */
    private data class PickRow(
        val header: String?,
        val kind: String,
        val ref: String,
        val name: String,
        val meta: String
    )

    private fun pickKey(r: PickRow) = "${r.kind}:${r.ref}"

    /** 打开挑选面板：列出未归入任何资料夹的转写完成录音 + 有效聊天记录（根目录条目），
     *  勾选后批量加入；已归档条目不出现——一条记录只归属一个文件夹。 */
    private fun showAddItemsPicker() {
        val d = detail ?: return
        Thread {
            try {
                val folders = AsrClient.listFolders(this)
                val filed = folders.flatMap { it.items }.toSet()
                val tasks = AsrClient.listTasks(this)
                val shares = AsrClient.listWxChatShares(this)
                val asrRows = ArrayList<PickRow>()
                for (i in 0 until tasks.length()) {
                    val o = tasks.optJSONObject(i) ?: continue
                    val id = o.optString("task_id")
                    // 无 id 条目直接跳过（optString 对 JSON null 返回字面 "null" 串，isEmpty 拦不住）
                    if (id.isEmpty() || id == "null" || o.optString("status") != "SUCCEEDED") continue
                    if (("task" to id) in filed) continue  // 已归档（含本夹）：不可再挑
                    val sec = o.optLong("duration_ms") / 1000
                    val meta = buildString {
                        append(if (o.optBoolean("is_video")) getString(R.string.folder_pick_video)
                               else getString(R.string.folder_pick_audio))
                        if (sec > 0) append(" · %d分%02d秒".format(sec / 60, sec % 60))
                    }
                    asrRows.add(PickRow(null, "task", id,
                        o.optString("name", "未命名录音"), meta))
                }
                val wxRows = ArrayList<PickRow>()
                for (i in 0 until shares.length()) {
                    val o = shares.optJSONObject(i) ?: continue
                    val sid = o.optString("share_id")
                    if (sid.isEmpty() || ("wxchat" to sid) in filed) continue
                    wxRows.add(PickRow(null, "wxchat", sid,
                        o.optString("title", "聊天记录"),
                        getString(R.string.folder_pick_msg_count, o.optInt("message_count", 0))))
                }
                val rows = ArrayList<PickRow>()
                if (asrRows.isNotEmpty()) {
                    rows.add(PickRow(getString(R.string.folder_pick_section_asr), "", "", "", ""))
                    rows.addAll(asrRows)
                }
                if (wxRows.isNotEmpty()) {
                    rows.add(PickRow(getString(R.string.folder_pick_section_wx), "", "", "", ""))
                    rows.addAll(wxRows)
                }
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    if (rows.isEmpty()) {
                        toast(R.string.folder_pick_empty)
                        return@runOnUiThread
                    }
                    showPickDialog(d, rows)
                }
            } catch (e: Exception) {
                uiError(e)
            }
        }.start()
    }

    private fun showPickDialog(d: AsrClient.FolderDetail, rows: List<PickRow>) {
        val checked = LinkedHashSet<String>()
        val listView = ListView(this)
        listView.divider = null
        val adapter = object : BaseAdapter() {
            override fun getCount(): Int = rows.size
            override fun getItem(position: Int): Any = rows[position]
            override fun getItemId(position: Int): Long = position.toLong()
            override fun getViewTypeCount(): Int = 2
            override fun getItemViewType(position: Int): Int =
                if (rows[position].header != null) 0 else 1
            override fun isEnabled(position: Int): Boolean = rows[position].header == null

            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val row = rows[position]
                if (row.header != null) {
                    val tv = convertView as? TextView ?: TextView(this@FolderActivity).apply {
                        setPadding(dp(20), dp(12), dp(20), dp(4))
                        setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12f)
                        setTextColor(0xFF8A8A8A.toInt())
                    }
                    tv.text = row.header
                    return tv
                }
                val v = convertView ?: LayoutInflater.from(this@FolderActivity)
                    .inflate(R.layout.folder_pick_item, parent, false)
                v.findViewById<TextView>(R.id.pick_icon).text =
                    if (row.kind == "task") "🎙" else "💬"
                v.findViewById<TextView>(R.id.pick_name).text = row.name
                v.findViewById<TextView>(R.id.pick_meta).text = row.meta
                v.findViewById<CheckBox>(R.id.pick_check).isChecked = pickKey(row) in checked
                return v
            }
        }
        listView.adapter = adapter
        listView.setOnItemClickListener { _, _, position, _ ->
            val row = rows[position]
            if (row.header != null) return@setOnItemClickListener
            val k = pickKey(row)
            if (!checked.add(k)) checked.remove(k)
            adapter.notifyDataSetChanged()
        }
        val container = FrameLayout(this)
        container.addView(listView, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, dp(380)))
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.folder_add_picker_title, d.name))
            .setView(container)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                if (checked.isEmpty()) {
                    toast(R.string.folder_select_empty)
                    return@setPositiveButton
                }
                val payload = rows.filter { it.header == null && pickKey(it) in checked }
                    .map { it.kind to it.ref }
                addPickedItems(d.folderId, payload)
            }
            .show()
    }

    private fun addPickedItems(folderId: String, payload: List<Pair<String, String>>) {
        Thread {
            try {
                val (added, skipped, failed) = AsrClient.folderAddItems(this, folderId, payload)
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    var msg = getString(R.string.folder_pick_added, added)
                    if (skipped > 0) msg += getString(R.string.folder_batch_skipped, skipped)
                    if (failed > 0) msg += getString(R.string.folder_batch_failed, failed)
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                    if (detail?.folderId == folderId) loadDetail() else loadList()
                }
            } catch (e: Exception) {
                uiError(e)
            }
        }.start()
    }

    // ---------- 成员打开 / 移出

    private fun openEntry(e: AsrClient.FolderEntry) {
        if (!e.alive) {
            Toast.makeText(this, e.error ?: getString(R.string.folder_item_dead),
                Toast.LENGTH_SHORT).show()
            return
        }
        if (e.kind == "task") openTask(e.ref, e.title) else showPreview(e.url)
    }

    /** 录音条目：拉取任务结果写入缓存后进结果页（与设置页 openTask 同路径）。 */
    private fun openTask(taskId: String, name: String) {
        Thread {
            try {
                val task = AsrClient.getTask(this, taskId)
                val status = task.optString("status")
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    when (status) {
                        "SUCCEEDED" -> {
                            val resultFile = File(cacheDir, "asr_result_$taskId.json")
                            resultFile.writeText(
                                task.getJSONObject("result").toString(), Charsets.UTF_8)
                            val it = Intent(this, AsrResultActivity::class.java)
                                .putExtra("result_path", resultFile.absolutePath)
                                .putExtra("filename", name)
                                .putExtra("task_id", taskId)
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
                                task.optString("error", "识别失败"), Toast.LENGTH_LONG).show()
                        else -> Toast.makeText(this,
                            getString(R.string.asr_task_running,
                                task.optString("stage", "处理中")), Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (e: Exception) {
                uiError(e)
            }
        }.start()
    }

    // ---------- 新建 / 重命名 / 删除文件夹

    private fun promptCreateFolder() {
        promptFolderName(getString(R.string.folder_create_title), null) { name ->
            Thread {
                try {
                    AsrClient.createFolder(this, name)
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        toast(R.string.folder_created)
                        loadList()
                    }
                } catch (e: Exception) {
                    uiError(e)
                }
            }.start()
        }
    }

    private fun promptRenameFolder(f: AsrClient.FolderInfo) {
        promptFolderName(getString(R.string.folder_rename_title), f.name) { name ->
            Thread {
                try {
                    AsrClient.renameFolder(this, f.folderId, name)
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        toast(R.string.folder_renamed)
                        if (detail?.folderId == f.folderId) {
                            detail = detail?.copy(name = name)
                        }
                        loadList()
                    }
                } catch (e: Exception) {
                    uiError(e)
                }
            }.start()
        }
    }

    private fun promptFolderName(title: String, initial: String?, onOk: (String) -> Unit) {
        val input = EditText(this).apply {
            hint = getString(R.string.folder_name_hint)
            setSingleLine(true)
            initial?.let { setText(it) }
        }
        AlertDialog.Builder(this)
            .setTitle(title)
            .setView(input)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val name = input.text.toString().trim()
                if (name.isNotEmpty()) onOk(name)
            }
            .show()
    }

    private fun confirmDeleteFolder(f: AsrClient.FolderInfo) {
        AlertDialog.Builder(this)
            .setTitle(R.string.folder_delete_title)
            .setMessage(getString(R.string.folder_delete_confirm, f.name))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.asr_delete_ok) { _, _ ->
                Thread {
                    try {
                        AsrClient.deleteFolder(this, f.folderId)
                        runOnUiThread {
                            if (isFinishing || isDestroyed) return@runOnUiThread
                            toast(R.string.folder_deleted)
                            if (detail?.folderId == f.folderId) exitDetail() else loadList()
                        }
                    } catch (e: Exception) {
                        uiError(e)
                    }
                }.start()
            }
            .show()
    }

    private fun showFolderMenu(f: AsrClient.FolderInfo) {
        AlertDialog.Builder(this)
            .setTitle(f.name)
            .setItems(arrayOf(
                getString(R.string.folder_open),
                getString(R.string.wxchat_item_rename),
                getString(R.string.asr_delete_ok))) { _, which ->
                when (which) {
                    0 -> openFolder(f)
                    1 -> promptRenameFolder(f)
                    2 -> confirmDeleteFolder(f)
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showDetailMenu() {
        val d = detail ?: return
        AlertDialog.Builder(this)
            .setTitle(d.name)
            .setItems(arrayOf(
                getString(R.string.yj_menu_entry),
                getString(R.string.wxchat_item_rename),
                getString(R.string.folder_delete_title))) { _, which ->
                when (which) {
                    0 -> showYanjiubuDialog()
                    1 -> promptRenameFolder(AsrClient.FolderInfo(
                        d.folderId, d.name, d.entries.size, d.entries.count { it.alive }, 0L))
                    2 -> confirmDeleteFolder(AsrClient.FolderInfo(
                        d.folderId, d.name, d.entries.size, d.entries.count { it.alive }, 0L))
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // ---------- 文件夹聚合分享

    private fun promptShareOptions() {
        val d = detail ?: return
        if (d.entries.none { it.alive }) {
            toast(R.string.folder_empty_share)
            return
        }
        val dp = resources.displayMetrics.density
        fun px(v: Int) = (v * dp).toInt()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(20), px(10), px(20), 0)
        }
        container.addView(TextView(this).apply {
            text = getString(R.string.folder_share_options_msg)
            textSize = 13f
            setTextColor(0xFF666666.toInt())
        })
        container.addView(TextView(this).apply {
            text = getString(R.string.folder_share_ttl)
            textSize = 13f
            setPadding(0, px(12), 0, px(4))
        })
        val ttl = Spinner(this)
        ttl.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item,
            arrayOf("1小时", "24小时", "3天", "7天", "30天"))
        // 默认值 = 上次分享时选择的参数（与录音分享要求页共用同一份记忆）
        ttl.setSelection(ttlValues.indexOf(AppPrefs.getShareValidityHours(this))
            .let { if (it >= 0) it else 1 })
        container.addView(ttl)
        container.addView(TextView(this).apply {
            text = getString(R.string.folder_share_opens)
            textSize = 13f
            setPadding(0, px(12), 0, px(4))
        })
        val opens = Spinner(this)
        opens.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item,
            arrayOf("1次", "5次", "10次", "不限"))
        opens.setSelection(opensValues.indexOf(AppPrefs.getShareMaxOpens(this))
            .let { if (it >= 0) it else 1 })
        container.addView(opens)
        AlertDialog.Builder(this)
            .setTitle(R.string.folder_share_title)
            .setView(container)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.asr_share_create) { _, _ ->
                val hours = ttlValues[ttl.selectedItemPosition]
                val maxOpens = opensValues[opens.selectedItemPosition]
                AppPrefs.setShareDefaults(this, hours, maxOpens)
                generateShare(d.folderId, d.name, hours, maxOpens)
            }
            .show()
    }

    private fun generateShare(folderId: String, name: String, hours: Int, opens: Int) {
        Thread {
            try {
                val info = AsrClient.createFolderShare(this, folderId, hours, opens)
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    val opensText = if (info.maxOpens == 0) "不限打开次数"
                    else "可打开${info.maxOpens}次"
                    val expireText = java.text.SimpleDateFormat("MM-dd HH:mm", Locale.CHINA)
                        .format(java.util.Date(System.currentTimeMillis() +
                            info.validityHours * 3600_000L))
                    val shareText = getString(R.string.folder_share_text, name, info.url, info.pwd) +
                        "\n有效至 $expireText（$opensText）"
                    AlertDialog.Builder(this)
                        .setTitle(R.string.folder_share_done_title)
                        .setMessage(getString(R.string.folder_share_msg, info.url, info.pwd))
                        .setNegativeButton(android.R.string.cancel, null)
                        .setNeutralButton(R.string.asr_btn_copy_link) { _, _ ->
                            val cm = getSystemService(Context.CLIPBOARD_SERVICE)
                                as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("share", shareText))
                            toast(R.string.asr_share_copied)
                        }
                        .setPositiveButton(R.string.asr_btn_share) { _, _ ->
                            val send = Intent(Intent.ACTION_SEND)
                                .setType("text/plain")
                                .putExtra(Intent.EXTRA_TEXT, shareText)
                            startActivity(Intent.createChooser(
                                send, getString(R.string.asr_btn_share)))
                        }
                        .show()
                }
            } catch (e: Exception) {
                uiError(e)
            }
        }.start()
    }

    // ---------- 条目页内预览（WebView overlay，BACK 关闭）

    @SuppressLint("SetJavaScriptEnabled")
    private fun showPreview(url: String) {
        val container = binding.previewContainer
        val wv = previewWebView ?: WebView(this).also { wv ->
            wv.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                useWideViewPort = true
                loadWithOverviewMode = true
            }
            wv.webViewClient = WebViewClient()
            wv.setDownloadListener { dlUrl, _, _, _, _ ->
                runCatching {
                    val req = android.app.DownloadManager.Request(android.net.Uri.parse(dlUrl))
                        .setTitle(getString(R.string.wxchat_download_title))
                        .setNotificationVisibility(
                            android.app.DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    (getSystemService(Context.DOWNLOAD_SERVICE)
                        as android.app.DownloadManager).enqueue(req)
                    toast(R.string.wxchat_download_started)
                }.onFailure {
                    startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(dlUrl)))
                }
            }
            previewWebView = wv
            container.addView(wv, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        }
        wv.loadUrl(url)
        container.visibility = View.VISIBLE
    }

    private fun closePreview() {
        binding.previewContainer.visibility = View.GONE
        previewWebView?.apply {
            (parent as? FrameLayout)?.removeView(this)
            destroy()
        }
        previewWebView = null
    }

    private fun previewVisible(): Boolean =
        binding.previewContainer.visibility == View.VISIBLE

    // ---------- 小工具

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun toast(resId: Int) {
        Toast.makeText(this, resId, Toast.LENGTH_SHORT).show()
    }

    private fun toast(text: String) {
        Toast.makeText(this, text, Toast.LENGTH_LONG).show()
    }

    private fun errText(e: Exception): String =
        if (e is AsrAuthException) getString(R.string.asr_token_invalid)
        else (e.message ?: e.toString())

    private fun uiError(e: Exception) {
        runOnUiThread {
            if (!isFinishing && !isDestroyed) {
                Toast.makeText(this, errText(e), Toast.LENGTH_LONG).show()
            }
        }
    }

    companion object {
        private const val EXTRA_FOLDER_ID = "extra_folder_id"
        private const val EXTRA_AUTO_SHARE = "extra_auto_share"

        /** 分享页深链打开：直接进指定资料夹；autoShare=true 时详情加载完弹原生分享参数框。 */
        fun intent(context: Context, folderId: String, autoShare: Boolean): Intent =
            Intent(context, FolderActivity::class.java)
                .putExtra(EXTRA_FOLDER_ID, folderId)
                .putExtra(EXTRA_AUTO_SHARE, autoShare)
    }
}
