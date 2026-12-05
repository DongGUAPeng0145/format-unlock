package com.formatunlock.app.ui

import android.content.res.ColorStateList
import android.graphics.drawable.ColorDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import com.formatunlock.app.R
import com.formatunlock.app.task.TaskHub
import com.formatunlock.app.util.OutputSink

/**
 * 单个任务卡片（对应 item_task.xml）。
 * 每张卡片只持有自己那几个控件，刷新是 O(1) 的，不需要 RecyclerView。
 *
 * v6.0：所有动画改走 [Motion]，颜色改走 [ThemeEngine]。
 */
class TaskRow private constructor(val root: View) {

    private val icon: ImageView = root.findViewById(R.id.iv_icon)
    private val dot: View = root.findViewById(R.id.v_state_dot)
    private val name: TextView = root.findViewById(R.id.tv_name)
    private val status: TextView = root.findViewById(R.id.tv_status)
    private val percent: TextView = root.findViewById(R.id.tv_percent)
    private val progress: ProgressBar = root.findViewById(R.id.progress)
    private val remove: View = root.findViewById(R.id.btn_remove)

    var boundId: Long = -1
        private set

    private var pulsing = false
    private var lastState: TaskHub.State? = null

    init {
        Motion.attachPress(remove, 0.9f)
    }

    fun bind(t: TaskHub.Task, onRemove: (TaskHub.Task) -> Unit) {
        boundId = t.id
        val ctx = root.context
        name.text = t.displayName
        icon.setImageResource(iconOf(t.kind))

        val color = when (t.state) {
            TaskHub.State.WAITING -> ThemeEngine.textDim(ctx)
            TaskHub.State.RUNNING -> ThemeEngine.primary(ctx)
            TaskHub.State.OK -> ThemeEngine.success(ctx)
            TaskHub.State.ERROR -> ThemeEngine.error(ctx)
            TaskHub.State.CANCELED -> ThemeEngine.textDim(ctx)
        }
        val text = when (t.state) {
            TaskHub.State.WAITING -> ctx.getString(R.string.waiting)
            TaskHub.State.RUNNING -> t.message.ifBlank { ctx.getString(R.string.status_running) }
            TaskHub.State.OK -> ctx.getString(R.string.saved_to, OutputSink.dirLabel(ctx))
            TaskHub.State.ERROR -> t.message.ifBlank { ctx.getString(R.string.status_error) }
            TaskHub.State.CANCELED -> ctx.getString(R.string.status_canceled)
        }

        // 状态文字：只在状态变了的时候做交叉淡入，避免每次进度回调都闪一下
        if (lastState != t.state) {
            val prev = lastState
            lastState = t.state
            if (prev == null) {
                status.text = text
                status.setTextColor(color)
            } else {
                Motion.crossFade(status, status, duration = Motion.D_FAST) {
                    status.text = text
                    status.setTextColor(color)
                }
            }
        } else {
            status.text = text
            status.setTextColor(color)
        }

        // 左侧状态竖条：和状态文字同色，运行中做呼吸，一眼能看出哪条在跑
        dot.background = ColorDrawable(color)
        updatePulse(t.state == TaskHub.State.RUNNING)

        val running = t.state == TaskHub.State.RUNNING
        Motion.toggle(progress, running)
        Motion.toggle(percent, running)
        if (running) {
            Motion.progress(progress, t.progress)
            val next = "${t.progress}%"
            if (percent.text != next) percent.text = next
        }

        icon.imageTintList = ColorStateList.valueOf(color)

        remove.setOnClickListener { onRemove(t) }

        // 失败时点状态文字看详细日志
        status.setOnClickListener {
            if (t.state == TaskHub.State.ERROR && t.detail.isNotBlank()) {
                Toast.makeText(ctx, t.detail, Toast.LENGTH_LONG).show()
            }
        }

        // 刚变完成/失败时弹一下，给一点反馈
        if (t.isFinished) Motion.bump(root, peak = 1.015f, duration = 200L)
    }

    /** 入场动画：淡入 + 上浮。 */
    fun enter(delay: Long) {
        Motion.enter(root, delay, Chips.dpFloat(root.context, 10f))
    }

    /** 退场动画：淡出 + 收窄，然后回调。 */
    fun exit(onDone: () -> Unit) {
        Motion.exitThen(root, onDone)
    }

    /** 运行中让状态竖条呼吸，停止时收回原样。 */
    private fun updatePulse(on: Boolean) {
        if (on == pulsing) return
        pulsing = on
        if (on) {
            // Motion.breathe 自己会清 tag_pressed，这里不要再手动 setTag
            Motion.breathe(dot, lo = 0.28f, period = 1240L)
        } else {
            Motion.stopBreathe(dot)
        }
    }

    companion object {
        fun inflate(parent: ViewGroup): TaskRow {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_task, parent, false)
            ThemeEngine.apply(v)
            return TaskRow(v)
        }

        fun iconOf(kind: TaskHub.Kind): Int = when (kind) {
            TaskHub.Kind.UNLOCK -> R.drawable.ic_music
            TaskHub.Kind.IMAGE -> R.drawable.ic_image
            TaskHub.Kind.AUDIO -> R.drawable.ic_audio
            TaskHub.Kind.VIDEO -> R.drawable.ic_video
            TaskHub.Kind.OCR -> R.drawable.ic_scan_doc
        }
    }
}
