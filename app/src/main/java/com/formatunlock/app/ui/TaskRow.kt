package com.formatunlock.app.ui

import android.animation.ObjectAnimator
import android.graphics.drawable.ColorDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.formatunlock.app.R
import com.formatunlock.app.task.TaskHub
import com.formatunlock.app.util.OutputSink

/**
 * 单个任务卡片（对应 item_task.xml）。
 * 每张卡片只持有自己那几个控件，刷新是 O(1) 的，不需要 RecyclerView。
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

    fun bind(t: TaskHub.Task, onRemove: (TaskHub.Task) -> Unit) {
        boundId = t.id
        val ctx = root.context
        name.text = t.displayName
        icon.setImageResource(iconOf(t.kind))

        val (text, colorRes) = when (t.state) {
            TaskHub.State.WAITING -> ctx.getString(R.string.waiting) to R.color.text_secondary
            TaskHub.State.RUNNING ->
                t.message.ifBlank { ctx.getString(R.string.status_running) } to R.color.primary
            TaskHub.State.OK -> ctx.getString(R.string.saved_to, OutputSink.dirLabel(ctx)) to R.color.success
            TaskHub.State.ERROR ->
                t.message.ifBlank { ctx.getString(R.string.status_error) } to R.color.error
            TaskHub.State.CANCELED -> ctx.getString(R.string.status_canceled) to R.color.text_secondary
        }
        status.text = text
        status.setTextColor(ContextCompat.getColor(ctx, colorRes))

        // 左侧状态竖条：和状态文字同色，运行中做呼吸，一眼能看出哪条在跑
        val dotColor = ContextCompat.getColor(ctx, colorRes)
        dot.background = ColorDrawable(dotColor)
        updatePulse(t.state == TaskHub.State.RUNNING)

        val running = t.state == TaskHub.State.RUNNING
        val showBar = running
        progress.visibility = if (showBar) View.VISIBLE else View.GONE
        percent.visibility = if (running) View.VISIBLE else View.GONE
        if (showBar) {
            if (progress.progress != t.progress) {
                ObjectAnimator.ofInt(progress, "progress", progress.progress, t.progress)
                    .setDuration(260L).start()
            }
            percent.text = "${t.progress}%"
        }

        icon.imageTintList = android.content.res.ColorStateList.valueOf(
            ContextCompat.getColor(
                ctx,
                when (t.state) {
                    TaskHub.State.OK -> R.color.success
                    TaskHub.State.ERROR -> R.color.error
                    TaskHub.State.RUNNING -> R.color.primary
                    else -> R.color.text_secondary
                }
            )
        )

        remove.setOnClickListener { onRemove(t) }

        // 失败时点状态文字看详细日志
        status.setOnClickListener {
            if (t.state == TaskHub.State.ERROR && t.detail.isNotBlank()) {
                Toast.makeText(ctx, t.detail, Toast.LENGTH_LONG).show()
            }
        }

        // 刚变完成/失败时弹一下，给一点反馈
        if (t.isFinished) {
            root.animate().cancel()
            root.scaleX = 0.985f
            root.scaleY = 0.985f
            root.animate().scaleX(1f).scaleY(1f).setDuration(200L)
                .setInterpolator(DecelerateInterpolator()).start()
        }
    }

    /** 入场动画：淡入 + 上浮。 */
    fun enter(delay: Long) {
        root.alpha = 0f
        root.translationY = Chips.dpFloat(root.context, 10f)
        root.animate().alpha(1f).translationY(0f)
            .setStartDelay(delay).setDuration(220L)
            .setInterpolator(DecelerateInterpolator()).start()
    }

    /** 运行中让状态竖条呼吸，停止时收回原样。 */
    private fun updatePulse(on: Boolean) {
        if (on == pulsing) return
        pulsing = on
        dot.animate().cancel()
        if (on) {
            dot.alpha = 1f
            dot.animate().alpha(0.28f).setDuration(620L)
                .setInterpolator(DecelerateInterpolator())
                .withEndAction(rebindPulse).start()
        } else {
            dot.alpha = 1f
        }
    }

    private val rebindPulse: Runnable = object : Runnable {
        override fun run() {
            if (!pulsing) return
            dot.animate().alpha(1f).setDuration(620L)
                .withEndAction(this).start()
        }
    }

    companion object {
        fun inflate(parent: ViewGroup): TaskRow {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_task, parent, false)
            return TaskRow(v)
        }

        fun iconOf(kind: TaskHub.Kind): Int = when (kind) {
            TaskHub.Kind.UNLOCK -> R.drawable.ic_music
            TaskHub.Kind.IMAGE -> R.drawable.ic_image
            TaskHub.Kind.AUDIO -> R.drawable.ic_audio
            TaskHub.Kind.VIDEO -> R.drawable.ic_video
        }
    }
}
