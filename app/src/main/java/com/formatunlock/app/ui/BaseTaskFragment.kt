package com.formatunlock.app.ui

import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import com.formatunlock.app.MainActivity
import com.formatunlock.app.R
import com.formatunlock.app.task.TaskHub
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 四个页面共用的骨架：
 *  - 选文件（SAF 多选）→ 建任务（排队中）→ 开始 → 线程池并发执行；
 *  - 任务卡片列表、统计、取消、清空；
 *  - 所有 UI 更新都切回主线程，线程池只管干活。
 *
 * 子类只实现 [group] / [taskKind] / [mimeFilters] / [createRunner]。
 *
 * v6.0：
 *  - onViewCreated 里先 `ThemeEngine.apply(view)`，整页配色/形状/字体按当前主题绘制；
 *  - 可见性切换一律走 [Motion.toggle]（带淡入淡出），不再直接 setVisibility；
 *  - 移除一行走 [TaskRow.exit]，先收窄淡出再删 view；
 *  - 入场动画统一交给 [Motion]（先 addView 再播，动画被打断也会把 alpha 复位）。
 */
abstract class BaseTaskFragment(
    layoutRes: Int
) : Fragment(layoutRes), TaskHub.Listener {

    /** 这一页对应的 TaskHub 分组。 */
    protected abstract val group: String

    protected abstract val taskKind: TaskHub.Kind

    /** 给系统的 MIME 过滤，通配符表示不过滤。 */
    protected abstract fun mimeFilters(): Array<String>

    /**
     * 构造任务执行体。返回的 lambda 在 TaskHub 线程池里跑，
     * 通过持有的 task 参数调用 [TaskHub.progress] 汇报进度。
     */
    protected abstract fun createRunner(uri: Uri): (TaskHub.Task, TaskHub.AbortSignal) -> TaskHub.Outcome

    private val main = Handler(Looper.getMainLooper())
    private val rows = CopyOnWriteArrayList<TaskRow>()

    private lateinit var taskContainer: LinearLayout
    private lateinit var emptyState: View
    private lateinit var actionRow: View
    private lateinit var btnStart: MaterialButton
    private lateinit var btnClear: MaterialButton
    private var btnCancel: MaterialButton? = null
    private var queueHeader: View? = null
    private var queueCount: TextView? = null

    private val picker =
        registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            if (!uris.isNullOrEmpty()) onPicked(uris)
        }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        ThemeEngine.apply(view)

        taskContainer = view.findViewById(R.id.task_container)
        emptyState = view.findViewById(R.id.empty_state)
        actionRow = view.findViewById(R.id.action_row)
        btnStart = view.findViewById(R.id.btn_start)
        btnClear = view.findViewById(R.id.btn_clear)
        btnCancel = view.findViewById(R.id.btn_cancel)
        queueHeader = view.findViewById(R.id.queue_header)
        queueCount = view.findViewById(R.id.tv_queue_count)

        view.findViewById<View>(R.id.btn_pick).setOnClickListener { launchPicker() }
        btnStart.setOnClickListener { startAll() }
        btnClear.setOnClickListener { confirmClear() }
        btnCancel?.setOnClickListener { confirmCancel() }
        Motion.attachPress(view.findViewById(R.id.btn_pick))
        Motion.attachPress(btnStart)
        Motion.attachPress(btnClear)
        btnCancel?.let { Motion.attachPress(it) }

        TaskHub.addListener(this)
        rebuild()
    }

    override fun onDestroyView() {
        TaskHub.removeListener(this)
        rows.clear()
        super.onDestroyView()
    }

    private fun launchPicker() {
        runCatching { picker.launch(mimeFilters()) }
            .onFailure { toast(getString(R.string.toast_ffmpeg_missing)) }
    }

    /** 外部（扫描页）把一批 Uri 交给这一页建任务。 */
    fun enqueue(uris: List<Uri>) {
        if (!isAdded || uris.isEmpty()) return
        onPicked(uris)
    }

    /** 选完文件：立刻建任务（排队中），用户再点"开始"。 */
    private fun onPicked(uris: List<Uri>) {
        val runnerOf = uris.map { it to createRunner(it) }
        var added = 0
        runnerOf.forEach { (uri, runner) ->
            TaskHub.create(group, displayNameOf(uri), taskKind, runner)
            added++
        }
        if (added > 0) {
            toast(getString(R.string.toast_picked, added))
            rebuild()
            animateNewRows()
        }
    }

    /** 从 Uri 取展示名。 */
    protected open fun displayNameOf(uri: Uri): String {
        val fromProvider = runCatching {
            requireContext().contentResolver.query(uri, null, null, null, null)?.use { c ->
                val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && c.moveToFirst()) c.getString(idx) else null
            }
        }.getOrNull()
        return fromProvider?.takeIf { it.isNotBlank() } ?: (uri.lastPathSegment ?: "文件")
    }

    private fun startAll() {
        val waiting = TaskHub.tasks(group).count { it.state == TaskHub.State.WAITING }
        if (waiting == 0) {
            toast(getString(R.string.toast_no_pick_first))
            return
        }
        TaskHub.startGroup(requireContext(), group)
        toast(getString(R.string.toast_started, waiting))
        refreshActions()
    }

    private fun confirmCancel() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.dialog_cancel_title)
            .setMessage(R.string.dialog_cancel_msg)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.dialog_confirm) { _, _ ->
                TaskHub.cancelGroup(group)
                toast(getString(R.string.toast_canceled))
                refreshActions()
            }
            .show()
    }

    private fun confirmClear() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.dialog_clear_title)
            .setMessage(R.string.dialog_clear_msg)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.dialog_confirm) { _, _ ->
                TaskHub.clearGroup(group)
                toast(getString(R.string.toast_cleared))
                rebuild()
            }
            .show()
    }

    // -------------------------------------------------------------- 渲染

    /** 全量重建（选完文件 / 移除 / 清空后调用）。 */
    protected fun rebuild() {
        if (!isAdded) return
        val list = TaskHub.tasks(group)
        taskContainer.removeAllViews()
        rows.clear()
        list.forEach { t ->
            val row = TaskRow.inflate(taskContainer)
            row.bind(t) { removeTask(it) }
            taskContainer.addView(row.root)
            rows.add(row)
        }
        // 空态/操作栏用 fade=false 直接切，避免「刚 addView 完就播淡入」闪一下
        Motion.toggle(emptyState, list.isEmpty(), fade = false)
        Motion.toggle(actionRow, list.isNotEmpty(), fade = false)
        refreshActions()
    }

    private fun animateNewRows() {
        rows.forEachIndexed { i, r -> r.enter((i * 28).toLong().coerceAtMost(280L)) }
    }

    private fun removeTask(t: TaskHub.Task) {
        val idx = rows.indexOfFirst { it.boundId == t.id }
        TaskHub.remove(t)
        if (idx >= 0 && idx < rows.size) {
            val row = rows.removeAt(idx)
            if (rows.isEmpty()) {
                taskContainer.removeView(row.root)
                rebuild()
            } else {
                // 先收窄淡出，再从容器里摘掉
                row.exit {
                    if (!isAdded) return@exit
                    taskContainer.removeView(row.root)
                    refreshActions()
                }
            }
        } else {
            if (rows.isEmpty()) rebuild() else refreshActions()
        }
    }

    /** 只刷新底部按钮 / 空态 / 队列计数，不动列表内容。 */
    private fun refreshActions() {
        if (!isAdded) return
        val stats = TaskHub.stats(group)
        val hasRows = rows.isNotEmpty()
        Motion.toggle(emptyState, !hasRows)
        Motion.toggle(actionRow, hasRows)

        // 队列标题在空态时也留着，只是计数为 0，避免动画抖动
        Motion.toggle(queueHeader, hasRows || stats.waiting > 0)
        queueCount?.text = getString(R.string.hud_queue_count, stats.waiting)

        btnStart.isEnabled = stats.waiting > 0
        val nextText = if (stats.waiting > 0) {
            "${getString(R.string.start)}（${stats.waiting}）"
        } else getString(R.string.start)
        if (btnStart.text != nextText) btnStart.text = nextText
        Motion.toggle(btnClear, hasRows)
        btnCancel?.let { Motion.toggle(it, stats.waiting > 0 || stats.running > 0) }
        (activity as? MainActivity)?.refreshStats()
    }

    // -------------------------------------------------------- TaskHub 回调

    override fun onTaskChanged(task: TaskHub.Task) {
        if (task.group != group) return
        main.post {
            if (!isAdded) return@post
            rows.firstOrNull { it.boundId == task.id }?.bind(task) { removeTask(it) }
            refreshActions()
        }
    }

    override fun onQueueChanged(group: String) {
        if (group != this.group) return
        main.post {
            if (!isAdded) return@post
            // 任务数发生变化（新建/移除）时才重建列表，否则只刷按钮
            val ids = TaskHub.tasks(group).map { it.id }
            if (ids.size != rows.size || ids.zip(rows).any { (id, r) -> id != r.boundId }) rebuild()
            else refreshActions()
        }
    }

    protected fun toast(msg: String) {
        if (!isAdded) return
        main.post {
            android.widget.Toast.makeText(requireContext(), msg, android.widget.Toast.LENGTH_SHORT).show()
        }
    }
}
