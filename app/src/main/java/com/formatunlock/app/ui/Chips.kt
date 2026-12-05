package com.formatunlock.app.ui

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.TransitionDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.formatunlock.app.R

/**
 * 选择胶囊（Chip）：输出格式 / 质量 / 码率 / 分辨率共用。
 *
 * v6.0 改动：
 *  - 形状/颜色全部走 [ThemeEngine]，四套主题下自动变成切角或圆角；
 *  - **选中态不再占用 `android:tag`** —— `android:tag` 现在是 ThemeEngine 的角色标记，
 *    选中态改存 `R.id.tag_chip_selected`，下标存 `R.id.tag_chip_index`；
 *  - 入场动画交给 [Motion]，不再自己拼 animate()。
 *
 * 保留的硬规则（v5 的教训）：
 *  - 入场**必须先 addView 再启动动画**；
 *  - 动画被打断时必须把 alpha 复位为 1；
 *  - 绝不给 background 设 `backgroundTintList = TRANSPARENT`（会把实色填充抹掉）。
 */
object Chips {

    private const val H_INSET = 15
    private const val V_INSET = 8

    fun idleDrawable(ctx: Context): Drawable = ThemeEngine.shape(
        ctx,
        fill = ThemeEngine.chipBg(ctx),
        strokeColor = ThemeEngine.chipStroke(ctx),
        stroke = ThemeEngine.strokeWidth(ctx),
        corner = ThemeEngine.chipRadius(ctx),
        chamfer = ThemeEngine.chipCut(ctx)
    )

    fun activeDrawable(ctx: Context): Drawable = ThemeEngine.shape(
        ctx,
        fill = ThemeEngine.primary(ctx),
        strokeColor = ThemeEngine.primary(ctx),
        stroke = ThemeEngine.strokeWidth(ctx),
        corner = ThemeEngine.chipRadius(ctx),
        chamfer = ThemeEngine.chipCut(ctx)
    )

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
        // 角色标记给 ThemeEngine（字体/字号随主题缩放）
        tag = "chip_idle"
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
            chip.setTag(R.id.tag_chip_index, i)
            applyState(chip, i == selected, animate = false)
            chip.setOnClickListener {
                if (selectRow(container, i)) {
                    scrollToChip(container, i)
                    onSelect(i)
                }
            }
            Motion.attachPress(chip)
            // 先挂上树，再启动入场动画：即使动画被打断，Motion 也会把 alpha 复位
            chip.alpha = 1f
            container.addView(chip)
            Motion.enter(chip, (i * 20L).coerceAtMost(200L), dpFloat(context, 5f))
        }
    }

    /** 选中第 index 项，返回是否有变化。 */
    fun selectRow(container: LinearLayout, index: Int): Boolean {
        var changed = false
        for (i in 0 until container.childCount) {
            val chip = container.getChildAt(i) as? TextView ?: continue
            val want = i == index
            if ((chip.getTag(R.id.tag_chip_selected) as? Boolean ?: false) == want) continue
            applyState(chip, want, animate = true)
            changed = true
        }
        return changed
    }

    fun applyState(chip: TextView, selected: Boolean, animate: Boolean) {
        val ctx = chip.context
        chip.setTag(R.id.tag_chip_selected, selected)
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
        // 不要再给 background 上 tint：那会把 GradientDrawable / ChamferDrawable 的实色
        // 一起抹掉，结果整排胶囊看起来都是"没底"，选中项也高亮不出来。
        chip.setTextColor(if (selected) ThemeEngine.chipTextOn(ctx) else ThemeEngine.chipText(ctx))
        chip.setTypeface(
            Typeface.create(
                if (selected) "sans-serif-medium" else "sans-serif",
                if (selected) Typeface.BOLD else Typeface.NORMAL
            )
        )
        chip.elevation = 0f
        chip.stateListAnimator = null
        if (animate) {
            // ⚠️ 先停按压动画再 bump：attachPress 用 ViewPropertyAnimator 改 scaleX/scaleY，
            // bump 用 ObjectAnimator 改同一属性。旧实现 bump 只走 cancel(view)，
            // 手指按住时点选 → 按压动画被 cancel 且不复位，chip 永久停在 0.955。
            Motion.cancelAll(chip)
            Motion.ensureVisible(chip)
            Motion.bump(chip, peak = 1.06f, duration = 200L)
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
