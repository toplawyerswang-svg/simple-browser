package com.trae.simplebrowser

import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.trae.simplebrowser.core.FolderPicker

/** 归入资料夹的共用流程：设置页两个列表（长按单条 / 多选批量）、识别结果详情页、
 *  夹内批量移动与聊天分享页共用。
 *  服务端 move 语义：一条记录最多归属一个夹，已在夹中的重复移入会被跳过。
 *  onDone 在成功移入后回调（调用方借此刷新列表/退出多选），回调发生在 UI 线程。 */
object FolderAddFlow {

    /** 单条移入：列出已有文件夹 +「＋新建」项，选中即移入。
     *  copy=false 移动语义（默认），copy=true 复制语义（保留其他夹归属）。 */
    fun moveSingle(activity: AppCompatActivity, kind: String, ref: String, title: String,
                   copy: Boolean = false, onDone: () -> Unit = {}) {
        moveBatch(activity, listOf(kind to ref),
            dialogTitle = activity.getString(R.string.folder_add_to, title),
            copy = copy, onDone = onDone)
    }

    /** 直接移入/拷贝到指定资料夹（不弹选夹框；智能归档/一键采纳用）。
     *  copy=false 移动语义，copy=true 追加语义（保留其他夹归属）。 */
    fun moveTo(activity: AppCompatActivity, folderId: String, folderName: String,
               payload: List<Pair<String, String>>, copy: Boolean = false,
               onDone: () -> Unit = {}) {
        if (payload.isEmpty() || folderId.isEmpty()) return
        addBatch(activity, folderId, folderName, payload, onDone, {}, copy)
    }

    /** 拷贝到（可一次多选多个夹）：从选夹弹窗勾选多个目标，全部用 copy=true 追加；
     *  与 moveBatch 的搬家语义分开，调用方在入口上明确区分「移入」「拷贝到」。 */
    fun copyToBatch(activity: AppCompatActivity, payload: List<Pair<String, String>>,
                    dialogTitle: String? = null, onSettle: (() -> Unit)? = null,
                    onDone: () -> Unit = {}) {
        if (payload.isEmpty()) return
        var settled = false
        fun settle() {
            if (!settled) {
                settled = true
                activity.runOnUiThread { onSettle?.invoke() }
            }
        }
        Thread {
            try {
                val list = AsrClient.listFolders(activity)
                activity.runOnUiThread {
                    if (dead(activity)) return@runOnUiThread
                    val title = dialogTitle
                        ?: activity.getString(R.string.folder_copy_to_title, payload.size)
                    showCopyPicker(activity, list, title, payload, onDone, ::settle)
                }
            } catch (e: Exception) {
                showError(activity, e)
                settle()
            }
        }.start()
    }

    /** 多选目标夹弹窗（支持关键词搜索；勾选状态跨搜索结果保留）。 */
    private fun showCopyPicker(activity: AppCompatActivity,
                               folders: List<AsrClient.FolderInfo>,
                               title: String,
                               payload: List<Pair<String, String>>,
                               onDone: () -> Unit, settle: () -> Unit) {
        val rowH = dp(activity, 52)
        var dialog: AlertDialog? = null
        val selected = LinkedHashSet<String>()
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 20), dp(activity, 4), dp(activity, 20), dp(activity, 2))
        }
        val listBox = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val scroller = ScrollView(activity).apply { addView(listBox); isFillViewport = false }
        val hasFolders = folders.isNotEmpty()

        // F-52 同款动态高度：内容高 / 静态上限 / 键盘弹出后的可用高三者取小
        var contentH = 0
        var capH = 0
        fun applyListHeight() {
            if (contentH <= 0) return
            val lp = scroller.layoutParams as? LinearLayout.LayoutParams ?: return
            var avail = Int.MAX_VALUE
            val decor = dialog?.window?.decorView
            if (decor != null && decor.height > 0 && root.height > 0) {
                val others = root.height - (lp.height ?: 0)
                val panel = decor.findViewById<View>(androidx.appcompat.R.id.parentPanel)
                val chrome = panel?.let { it.height - root.height }?.takeIf { it > 0 }
                    ?: dp(activity, 150)
                avail = (decor.height - chrome - others).coerceAtLeast(dp(activity, 120))
            }
            val target = minOf(contentH, capH, avail)
            if (lp.height != target) {
                lp.height = target
                scroller.requestLayout()
            }
        }

        fun rowLabel(f: AsrClient.FolderInfo): String = buildString {
            append(f.name)
            append("（").append(f.itemCount).append("/50）")
            if (f.yj != null) append(" · 研究部")
        }

        fun render(query: String) {
            val matched = FolderPicker.filter(folders, query) { it.name }
            listBox.removeAllViews()
            if (matched.isEmpty()) {
                listBox.addView(TextView(activity).apply {
                    text = activity.getString(
                        if (hasFolders) R.string.folder_search_no_match
                        else R.string.folder_copy_no_folders)
                    textSize = 13f
                    gravity = Gravity.CENTER
                    setTextColor(secondaryColor(activity))
                }, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(activity, 96)))
            } else {
                matched.forEach { f ->
                    listBox.addView(CheckBox(activity).apply {
                        text = rowLabel(f)
                        textSize = 14f
                        isChecked = f.folderId in selected
                        setPadding(dp(activity, 4), dp(activity, 6), dp(activity, 4), dp(activity, 6))
                        setOnCheckedChangeListener { _, checked ->
                            if (checked) selected.add(f.folderId) else selected.remove(f.folderId)
                            dialog?.getButton(AlertDialog.BUTTON_POSITIVE)?.text =
                                activity.getString(R.string.folder_copy_to_selected, selected.size)
                        }
                    }, LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, rowH))
                }
            }
            contentH = if (matched.isEmpty()) dp(activity, 96) else matched.size * rowH
            capH = minOf(dp(activity, 340),
                activity.resources.displayMetrics.heightPixels - dp(activity, 430))
                .coerceAtLeast(dp(activity, 120))
            applyListHeight()
        }

        if (hasFolders) {
            val search = EditText(activity).apply {
                hint = activity.getString(R.string.folder_search_hint)
                setSingleLine(true)
                textSize = 14f
                inputType = InputType.TYPE_CLASS_TEXT
                imeOptions = EditorInfo.IME_ACTION_SEARCH
                setPadding(dp(activity, 4), dp(activity, 8), dp(activity, 4), dp(activity, 8))
            }
            search.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) =
                    render(s?.toString().orEmpty())
            })
            root.addView(search, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        root.addView(scroller, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(activity, 0)))

        dialog = AlertDialog.Builder(activity)
            .setTitle(title)
            .setView(root)
            .setNegativeButton(android.R.string.cancel) { _, _ -> settle() }
            .setPositiveButton(activity.getString(R.string.folder_copy_to_selected, 0), null)
            .create()
        dialog.setOnShowListener {
            dialog?.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            dialog?.getButton(AlertDialog.BUTTON_POSITIVE)?.isEnabled = hasFolders
        }
        dialog.show()
        if (hasFolders) {
            render("")
            dialog.window?.decorView?.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                applyListHeight()
            }
        }
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
            if (selected.isEmpty()) {
                Toast.makeText(activity, R.string.folder_copy_select_empty, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val targets = folders.filter { it.folderId in selected }
            dialog.dismiss()
            copyToFolders(activity, targets, payload, onDone, settle)
        }
    }

    /** 逐夹追加（copy=true）；汇总 added 条次与失败条次。 */
    private fun copyToFolders(activity: AppCompatActivity,
                              folders: List<AsrClient.FolderInfo>,
                              payload: List<Pair<String, String>>,
                              onDone: () -> Unit, settle: () -> Unit) {
        Thread {
            var added = 0
            var failed = 0
            for (f in folders) {
                try {
                    val (a, _, fail) = AsrClient.folderAddItems(activity, f.folderId, payload, true)
                    added += a
                    failed += fail
                } catch (e: Exception) {
                    failed += payload.size
                }
            }
            activity.runOnUiThread {
                if (dead(activity)) return@runOnUiThread
                Toast.makeText(activity,
                    activity.getString(R.string.folder_copy_multi_result,
                        folders.size, added, failed), Toast.LENGTH_LONG).show()
                if (added > 0) onDone()
                settle()
            }
        }.start()
    }
     /** 批量移入：payload 为 (kind, ref) 列表；copy=false 服务端逐条 move（一条记录只归属
     *  一个夹），copy=true 复制语义（保留其他夹归属）。
     *  onSettle 只触发一次且无论取消/失败/成功都会走到（收尾用，如转存流程弹结果），
     *  与 onDone（仅移入成功后刷新调用方）互补；均在 UI 线程回调。
     *  注意 onDone 保持在参数末位——既有调用方用尾随 lambda 传它。 */
    fun moveBatch(activity: AppCompatActivity, payload: List<Pair<String, String>>,
                  dialogTitle: String? = null, onSettle: (() -> Unit)? = null,
                  copy: Boolean = false, onDone: () -> Unit = {}) {
        var settled = false
        fun settle() {
            if (!settled) {
                settled = true
                activity.runOnUiThread { onSettle?.invoke() }
            }
        }
        Thread {
            try {
                val list = AsrClient.listFolders(activity)
                activity.runOnUiThread {
                    if (dead(activity)) return@runOnUiThread
                    val title = dialogTitle
                        ?: activity.getString(if (copy) R.string.folder_copy_selected
                                              else R.string.folder_move_selected, payload.size)
                    showPicker(activity, list, title, payload, onDone, ::settle, copy)
                }
            } catch (e: Exception) {
                showError(activity, e)
                settle()
            }
        }.start()
    }

    /**
     * 选夹弹窗（2026-11-26 加关键词搜索；F-52 修键盘下搜索结果滚不动）：搜索框 +「＋ 新建文件夹」
     * 常驻行 + 可滚动的文件夹列表。
     * - 搜索只过滤已有文件夹，「新建」永远可点（搜不到可当场建一个）；
     * - 没有文件夹时不出搜索框（只剩新建入口，搜也没意义）；
     * - 列表高度 = min(内容高, 静态上限, 动态可用高)，随弹窗每轮布局重算。纯静态高度（F-50 原版）
     *   在「结果少到 h=内容高（没有滚动范围）+ 键盘弹出压小弹窗可见高度」时，下半段结果被键盘
     *   盖住且滚不动；动态项保证结果要么整体可见、要么滚得到底，取消按钮也不再被键盘压住。
     */
    private fun showPicker(activity: AppCompatActivity,
                           folders: List<AsrClient.FolderInfo>,
                           title: String,
                           payload: List<Pair<String, String>>,
                           onDone: () -> Unit, settle: () -> Unit, copy: Boolean) {
        val rowH = dp(activity, 50)
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 20), dp(activity, 4), dp(activity, 20), dp(activity, 2))
        }
        var dialog: AlertDialog? = null
        val hasFolders = folders.isNotEmpty()

        val listBox = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val scroller = ScrollView(activity).apply {
            addView(listBox)
            isFillViewport = false
        }

        // render 只算两个「理想高度」，最终高度统一在 applyListHeight 落（Kotlin 局部函数可捕获 var）
        // contentH = 列表内容高；capH = 静态上限（屏高预留键盘/标题/按钮后的口径，键盘不开时生效）
        var contentH = 0
        var capH = 0
        fun applyListHeight() {
            if (contentH <= 0) return
            val lp = scroller.layoutParams as? LinearLayout.LayoutParams ?: return
            // 动态可用高 = 弹窗当前可见高（decor，键盘弹出被 ADJUST_RESIZE 压小）
            //             − 标题/按钮栏实测高 − root 内除列表外的固定部分实测高。
            // 首轮布局未完成时（decor/root 高还是 0）跳过，等布局回调再收。
            var avail = Int.MAX_VALUE
            val decor = dialog?.window?.decorView
            if (decor != null && decor.height > 0 && root.height > 0) {
                val others = root.height - (lp.height ?: 0)
                val panel = decor.findViewById<View>(androidx.appcompat.R.id.parentPanel)
                val chrome = panel?.let { it.height - root.height }?.takeIf { it > 0 }
                    ?: dp(activity, 150)   // 实测不到标题/按钮高时按经验值预留，宁小勿裁
                avail = (decor.height - chrome - others).coerceAtLeast(dp(activity, 120))
            }
            val target = minOf(contentH, capH, avail)
            if (lp.height != target) {
                lp.height = target
                scroller.requestLayout()
            }
        }

        fun render(query: String) {
            val matched = FolderPicker.filter(folders, query) { it.name }
            listBox.removeAllViews()
            if (matched.isEmpty()) {
                listBox.addView(TextView(activity).apply {
                    text = activity.getString(R.string.folder_search_no_match)
                    textSize = 12.5f
                    gravity = Gravity.CENTER
                    setTextColor(secondaryColor(activity))
                    setLineSpacing(dp(activity, 3).toFloat(), 1f)
                }, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(activity, 96)))
            } else {
                matched.forEach { f ->
                    listBox.addView(pickerRow(activity).apply {
                        text = f.name
                        setOnClickListener {
                            dialog?.dismiss()
                            addBatch(activity, f.folderId, f.name, payload, onDone, settle, copy)
                        }
                    }, LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, rowH))
                }
            }
            contentH = if (matched.isEmpty()) dp(activity, 96) else matched.size * rowH
            capH = minOf(dp(activity, 320),
                activity.resources.displayMetrics.heightPixels - dp(activity, 430))
                .coerceAtLeast(dp(activity, 120))
            applyListHeight()
        }

        if (hasFolders) {
            val search = EditText(activity).apply {
                hint = activity.getString(R.string.folder_search_hint)
                setSingleLine(true)
                textSize = 14f
                inputType = InputType.TYPE_CLASS_TEXT
                imeOptions = EditorInfo.IME_ACTION_SEARCH
                setPadding(dp(activity, 4), dp(activity, 8), dp(activity, 4), dp(activity, 8))
            }
            search.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) =
                    render(s?.toString().orEmpty())
            })
            root.addView(search, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }

        // 「＋ 新建文件夹」常驻：不参与关键词过滤，任何搜索词下都能当场新建
        root.addView(pickerRow(activity).apply {
            text = activity.getString(R.string.folder_new_and_add)
            setOnClickListener {
                dialog?.dismiss()
                promptNewAndMove(activity, payload, onDone, settle, copy)
            }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, rowH))

        if (hasFolders) {
            root.addView(scroller, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(activity, 0)))
        }

        dialog = AlertDialog.Builder(activity)
            .setTitle(title)
            .setView(root)
            .setNegativeButton(android.R.string.cancel) { _, _ -> settle() }
            .create()
        // 键盘弹出时窗口跟着缩，列表在剩余空间里滚动（不设会把列表/取消按钮压在键盘下）
        dialog.setOnShowListener {
            dialog?.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        dialog.show()
        if (hasFolders) {
            render("")
            // 键盘弹出/收起都会改变弹窗可见高度：监听 decor 每轮布局，把列表高度
            // 收到当前可用范围里（高度没变时 applyListHeight 直接跳过，不会循环）
            dialog.window?.decorView?.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                applyListHeight()
            }
        }
    }

    /** 弹窗列表行：统一 16sp/50dp/水波纹，文字色跟随主题（深色模式不隐形） */
    private fun pickerRow(activity: AppCompatActivity): TextView = TextView(activity).apply {
        textSize = 16f
        gravity = Gravity.CENTER_VERTICAL
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
        setPadding(dp(activity, 12), 0, dp(activity, 12), 0)
        background = selectableItemBackground(activity)
        isClickable = true
        isFocusable = true
    }

    private fun dp(activity: AppCompatActivity, v: Int): Int =
        (v * activity.resources.displayMetrics.density).toInt()

    /** 主题里的次要文字色（无匹配提示用；跟随系统深浅色） */
    private fun secondaryColor(activity: AppCompatActivity): Int {
        val tv = TypedValue()
        if (activity.theme.resolveAttribute(android.R.attr.textColorSecondary, tv, true)) {
            if (tv.resourceId != 0) return ContextCompat.getColor(activity, tv.resourceId)
            if (tv.type >= TypedValue.TYPE_FIRST_COLOR_INT) return tv.data
        }
        return android.graphics.Color.GRAY
    }

    /** 点按水波纹背景（与对话框条目一致）；取不到时不设背景也能点 */
    private fun selectableItemBackground(activity: AppCompatActivity) =
        android.util.TypedValue().let { tv ->
            activity.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
            if (tv.resourceId != 0) ContextCompat.getDrawable(activity, tv.resourceId) else null
        }

    /** 新建文件夹后立即移入。 */
    private fun promptNewAndMove(activity: AppCompatActivity,
                                 payload: List<Pair<String, String>>, onDone: () -> Unit,
                                 settle: () -> Unit, copy: Boolean = false) {
        val input = EditText(activity).apply {
            hint = activity.getString(R.string.folder_name_hint)
            setSingleLine(true)
        }
        AlertDialog.Builder(activity)
            .setTitle(R.string.folder_create_title)
            .setView(input)
            .setNegativeButton(android.R.string.cancel) { _, _ -> settle() }
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val name = input.text.toString().trim()
                if (name.isEmpty()) return@setPositiveButton
                Thread {
                    try {
                        val fid = AsrClient.createFolder(activity, name)
                        activity.runOnUiThread {
                            if (dead(activity)) return@runOnUiThread
                            addBatch(activity, fid, name, payload, onDone, settle, copy)
                        }
                    } catch (e: Exception) {
                        showError(activity, e)
                        settle()
                    }
                }.start()
            }
            .show()
    }

    /** 统一走批量接口移入（单条即 1 项批量）：一次请求拿到新增/跳过/失败计数，提示口径一致。 */
    private fun addBatch(activity: AppCompatActivity, folderId: String, folderName: String,
                         payload: List<Pair<String, String>>, onDone: () -> Unit,
                         settle: () -> Unit, copy: Boolean = false) {
        Thread {
            try {
                val (added, skipped, failed) =
                    AsrClient.folderAddItems(activity, folderId, payload, copy)
                activity.runOnUiThread {
                    if (dead(activity)) return@runOnUiThread
                    var msg = activity.getString(
                        if (copy) R.string.folder_batch_copied else R.string.folder_batch_added,
                        folderName, added)
                    if (skipped > 0) msg += activity.getString(R.string.folder_batch_skipped, skipped)
                    if (failed > 0) msg += activity.getString(R.string.folder_batch_failed, failed)
                    Toast.makeText(activity, msg, Toast.LENGTH_LONG).show()
                    onDone()
                    settle()
                }
            } catch (e: Exception) {
                showError(activity, e)
                settle()
            }
        }.start()
    }

    private fun showError(activity: AppCompatActivity, e: Exception) {
        activity.runOnUiThread {
            if (!dead(activity)) {
                Toast.makeText(activity,
                    activity.getString(R.string.asr_failed_prefix) + (e.message ?: e.toString()),
                    Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun dead(activity: AppCompatActivity) = activity.isFinishing || activity.isDestroyed
}