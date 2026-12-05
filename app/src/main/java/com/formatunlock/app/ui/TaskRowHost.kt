package com.formatunlock.app.ui

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.formatunlock.app.R
import com.formatunlock.app.task.TaskHub

/**
 * 任务队列行：文件名 + 状态徽标 + 进度条 + 取消 / 移除按钮。
 *
 * 四种状态（排队 / 运行 / 成功 / 失败 / 已取消）用 [Tokens.KIND_*] 语义色区分，
 * 运行中的行左侧圆点做呼吸灯（[Anim.breathe]）。
 *
 * ## 为什么行内不放「打开输出」按钮
 * 成功后的产物统一在「输出管理」页处理（打开 / 分享 / 重命名 / 删除），
 * 队列行只负责看进度与清理，避免一行里塞四个按钮在小屏上挤成一团。
 */
class TaskRowHost(private val ctx: Context) {

    class Holder(
        root: View,
        val dot: View,
        val name: TextView,
        val status: TextView,
        val percent: TextView,
        val bar: android.widget.ProgressBar,
        val action: LinearLayout,
        val actionIcon: android.widget.ImageView,
    ) : RowAdapter.RowHolder(root)

    fun createRow(parent: ViewGroup): Holder {
        val row = Widgets.panel(ctx, Painter.PANEL, 12f)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        Widgets.marginVerticalDp(row, 0f, 8f)

        val dot = Widgets.dot(ctx, Tokens.KIND_IDLE, 8f)
        row.addView(dot)

        val col = Widgets.column(ctx)
        col.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        Widgets.margin(col, ctx.let { Tokens(it).dpInt(12f) }, 0, Tokens(ctx).dpInt(8f), 0)
        val name = Widgets.text(ctx, Painter.TEXT_BODY, 13f, "", 1)
        col.addView(name)

        val statusRow = Widgets.row(ctx)
        Widgets.marginVerticalDp(statusRow, 4f, 0f)
        val status = Widgets.text(ctx, Painter.TEXT_MUTE, 11f, "", 1)
        statusRow.addView(status)
        statusRow.addView(Widgets.gapH(ctx, 6f))
        val percent = Widgets.num(ctx, 11f, "", Painter.TEXT_MONO)
        statusRow.addView(percent)
        col.addView(statusRow)

        val bar = Widgets.progress(ctx, thin = true)
        Widgets.marginVerticalDp(bar, 6f, 0f)
        col.addView(bar)
        row.addView(col)

        val action = Widgets.iconButton(ctx, R.drawable.ic_close, 34f, 16f) { }
        row.addView(action)
        val actionIcon = (action.getChildAt(0) as? android.widget.ImageView) ?: android.widget.ImageView(ctx).also {
            action.removeAllViews()
            action.addView(
                it,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
        }

        return Holder(row, dot, name, status, percent, bar, action, actionIcon)
    }

    fun bind(holder: Holder, task: TaskHub.Task, onAction: (TaskHub.Task) -> Unit) {
        holder.name.text = task.displayName
        val kind = kindOf(task.state)
        holder.dot.background = Painter.pill(ctx, Tokens(ctx).semantic(kind), 999f)
        holder.status.text = statusLabel(task)
        holder.percent.text = if (task.state == TaskHub.State.RUNNING) "${task.progress}%" else ""

        if (task.state == TaskHub.State.RUNNING) {
            Anim.breathe(holder.dot, 0.3f, 800L)
        } else {
            Anim.stopBreathe(holder.dot)
            holder.dot.alpha = 1f
        }

        holder.bar.visibility = if (task.state == TaskHub.State.RUNNING) View.VISIBLE else View.GONE
        if (task.state == TaskHub.State.RUNNING) {
            Anim.progress(holder.bar, task.progress, 200L)
        } else {
            holder.bar.progress = if (task.state == TaskHub.State.OK) 100 else 0
        }

        val finished = task.isFinished
        holder.actionIcon.setImageResource(if (finished) R.drawable.ic_delete else R.drawable.ic_close)
        holder.action.setOnClickListener { onAction(task) }
    }

    fun kindOf(state: TaskHub.State): Int = when (state) {
        TaskHub.State.WAITING -> Tokens.KIND_IDLE
        TaskHub.State.RUNNING -> Tokens.KIND_RUNNING
        TaskHub.State.OK -> Tokens.KIND_OK
        TaskHub.State.ERROR -> Tokens.KIND_ERROR
        TaskHub.State.CANCELED -> Tokens.KIND_WARN
    }

    private fun statusLabel(task: TaskHub.Task): String = when (task.state) {
        TaskHub.State.WAITING -> ctx.getString(R.string.waiting)
        TaskHub.State.RUNNING -> task.message.ifBlank { ctx.getString(R.string.status_running) }
        TaskHub.State.OK -> task.detail.ifBlank { ctx.getString(R.string.status_ok) }
        TaskHub.State.ERROR -> task.message.ifBlank { ctx.getString(R.string.status_error) }
        TaskHub.State.CANCELED -> ctx.getString(R.string.status_canceled)
    }

    /** 队列适配器：数据源就是 [TaskHub.tasks] 的快照。 */
    class QueueAdapter(
        private val ctx: Context,
        private val onAction: (TaskHub.Task) -> Unit,
    ) : RowAdapter<TaskHub.Task, Holder>() {

        private val host = TaskRowHost(ctx)

        override fun createRow(parent: ViewGroup, viewType: Int): Holder = host.createRow(parent)

        override fun bindRow(holder: Holder, item: TaskHub.Task, position: Int) {
            host.bind(holder, item, onAction)
        }
    }
}
