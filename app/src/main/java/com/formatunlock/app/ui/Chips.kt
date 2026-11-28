package com.formatunlock.app.ui

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.TransitionDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.formatunlock.app.R

/**
 * 选择胶囊（Chip）：输出格式 / 质量 / 码率 / 分辨率共用。
 *
 * v5.0 起改用标准 GradientDrawable 圆角矩形（不再自绘），
 * 并且**入场动画在 addView 之后再启动**，避免视图在极端时序下停在 alpha=0。
 */
object Chips {

    private const val H_INSET = 15
    private const val V_INSET = 8
    private const val CORNER_DP = 3f

    private fun idleDrawable(ctx: Context): Drawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dpFloat(ctx, CORNER_DP)
        setColor(ContextCompat.getColor(ctx, R.color.chip_bg))
        setStroke(dp(ctx, 1), ContextCompat.getColor(ctx, R.color.chip_stroke))
    }

    private fun activeDrawable(ctx: Context): Drawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dpFloat(ctx, CORNER_DP)
        setColor(ContextCompat.getColor(ctx, R.color.primary))
        setStroke(dp(ctx, 1), ContextCompat.getColor(ctx, R.color.primary))
    }

    fun create(context: Context, text: String): TextView = TextView(context).apply {
        this.text = text
        gravity = Gravity.CENTER
        includeFontPadding = false
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setPadding(dp(context, H_INSET), dp(context, V_INSET), dp(context, H_INSET), dp(context, V_INSET))
        isClickable = true
        isFocusable = true
        stateListAnimator = null
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { marginEnd = dp(context, 8) }
        applyState(this, false, animate = false)
    }

    /** 重建一行胶囊。 */
    fun build(
        context: Context,
        container: LinearLayout,
        labels: List<String>,
        selected: Int,
        onSelect: (Int) -> Unit
    ) {
        container.removeAllViews()
        labels.forEachIndexed { i, label ->
            val chip = create(context, label)
            applyState(chip, i == selected, animate = false)
            chip.setOnClickListener {
                if (selectRow(container, i)) {
                    scrollToChip(container, i)
                    onSelect(i)
                }
            }
            // 先挂上树，再启动入场动画：即使动画被打断，alpha 也会被复位为 1
            chip.alpha = 1f
            container.addView(chip)
            runCatching {
                chip.translationY = dpFloat(context, 5f)
                chip.animate().translationY(0f)
                    .setStartDelay((i * 20).toLong())
                    .setDuration(160L)
                    .setInterpolator(DecelerateInterpolator())
                    .withEndAction { chip.alpha = 1f }
                    .start()
            }
        }
    }

    /** 选中第 index 项，返回是否有变化。 */
    fun selectRow(container: LinearLayout, index: Int): Boolean {
        var changed = false
        for (i in 0 until container.childCount) {
            val chip = container.getChildAt(i) as? TextView ?: continue
            val want = i == index
            if ((chip.tag as? Boolean ?: false) == want) continue
            applyState(chip, want, animate = true)
            changed = true
        }
        return changed
    }

    fun applyState(chip: TextView, selected: Boolean, animate: Boolean) {
        val ctx = chip.context
        chip.tag = selected
        val target: Drawable = if (selected) activeDrawable(ctx) else idleDrawable(ctx)

        if (animate && chip.background != null) {
            val from = chip.background.constantState?.newDrawable()?.mutate() ?: chip.background
            val fade = TransitionDrawable(arrayOf(from, target)).apply {
                isCrossFadeEnabled = true
                startTransition(150)
            }
            chip.background = fade
        } else {
            chip.background = target
        }
        // 不要再给 background 上 tint：那会把 GradientDrawable 的实色一起抹掉，
        // 结果整排胶囊看起来都是"没底"，选中项也高亮不出来。
        chip.setTextColor(
            ContextCompat.getColor(ctx, if (selected) R.color.on_accent else R.color.text_secondary)
        )
        chip.setTypeface(
            Typeface.create(
                if (selected) "sans-serif-medium" else "sans-serif",
                if (selected) Typeface.BOLD else Typeface.NORMAL
            )
        )
        chip.elevation = 0f
        chip.stateListAnimator = null
        if (animate) {
            chip.animate().cancel()
            chip.scaleX = 0.94f
            chip.scaleY = 0.94f
            chip.animate().scaleX(1f).scaleY(1f).setDuration(200L)
                .setInterpolator(DecelerateInterpolator()).start()
        }
    }

    /** 让某个容器（HorizontalScrollView 的内层）滚动到可见位置。 */
    fun scrollToChip(container: LinearLayout, index: Int) {
        val chip = container.getChildAt(index) ?: return
        val parent = container.parent
        if (parent is android.widget.HorizontalScrollView) {
            val target = (chip.left - dp(container.context, 16)).coerceAtLeast(0)
            parent.smoothScrollTo(target, 0)
        }
    }

    fun dp(context: Context, v: Int): Int =
        (context.resources.displayMetrics.density * v + 0.5f).toInt()

    fun dpFloat(context: Context, v: Float): Float = context.resources.displayMetrics.density * v
}
