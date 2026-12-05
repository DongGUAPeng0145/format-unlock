package com.formatunlock.app.ui

import android.content.Context
import android.view.View
import android.view.ViewGroup
import kotlin.math.max

/**
 * v7.0 自动换行容器（胶囊组用）。
 *
 * ## 为什么不用 FlexboxLayout
 * `com.google.android.flexbox:flexbox` 不在本地 Gradle 缓存里，
 * 联网拉依赖会让离线构建失败；自己实现一个只测 + 只布局的容器成本很低。
 *
 * ## 铁律：不重写测量语义
 * 与 v4 被删掉的自绘容器不同，本类**只负责把子 View 排到正确的 x/y**，
 * 每个子 View 的尺寸完全由它自己的 onMeasure 决定。
 * 即使这里的换行算错，最坏结果是胶囊挤成一行或重叠，
 * **不会**导致父布局塌掉、不可点击。
 */
class FlowLayout(ctx: Context) : ViewGroup(ctx) {

    var horizontalGap: Int = Tokens(ctx).dpInt(8f)
    var verticalGap: Int = Tokens(ctx).dpInt(8f)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val mode = MeasureSpec.getMode(widthMeasureSpec)
        // 只有宽度受限（EXACTLY / AT_MOST）时才换行；UNSPECIFIED 下宽度无界，一律单行。
        // 旧实现的真正缺陷只在 UNSPECIFIED：maxW = Int.MAX_VALUE，paddingLeft + maxW 会整数溢出成负数，
        // 导致「除首个 child 外每个独占一行」。
        val wrapping = mode != MeasureSpec.UNSPECIFIED
        // x 是绝对坐标（初值 paddingLeft），右界也必须是绝对坐标：width - paddingRight。
        // 说明：旧式 `paddingLeft + maxW`（maxW = width - paddingLeft - paddingRight）代数上恒等于
        // width - paddingRight，paddingLeft 实际被抵消、并未重复计算；这里只是把该右界显式写出。
        val availW = (width - paddingRight).coerceAtLeast(0)

        var x = paddingLeft
        var y = paddingTop
        var lineH = 0

        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child.visibility == View.GONE) continue
            measureChildWithMargins(child, widthMeasureSpec, 0, heightMeasureSpec, 0)
            val lp = child.layoutParams as? MarginLayoutParams
                ?: MarginLayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).also { child.layoutParams = it }
            val cw = child.measuredWidth + lp.leftMargin + lp.rightMargin
            val ch = child.measuredHeight + lp.topMargin + lp.bottomMargin

            if (wrapping && x.toLong() + cw > availW.toLong() && x > paddingLeft) {
                x = paddingLeft
                y += lineH + verticalGap
                lineH = 0
            }
            x += cw + horizontalGap
            lineH = max(lineH, ch)
        }

        val contentH = y + lineH + paddingBottom
        setMeasuredDimension(
            resolveSize(width, widthMeasureSpec),
            resolveSize(contentH, heightMeasureSpec),
        )
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val width = r - l
        // onLayout 里没有 MeasureSpec，但已测量完毕，宽度必然受约束。
        // 与 onMeasure 同一右界（绝对坐标）：width - paddingRight，等价于旧的 paddingLeft + maxW。
        val availW = (width - paddingRight).coerceAtLeast(0)

        var x = paddingLeft
        var y = paddingTop
        var lineH = 0

        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child.visibility == View.GONE) continue
            val lp = child.layoutParams as? MarginLayoutParams
                ?: MarginLayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).also { child.layoutParams = it }
            val cw = child.measuredWidth + lp.leftMargin + lp.rightMargin
            val ch = child.measuredHeight + lp.topMargin + lp.bottomMargin

            if (x.toLong() + cw > availW.toLong() && x > paddingLeft) {
                x = paddingLeft
                y += lineH + verticalGap
                lineH = 0
            }
            val left = x + lp.leftMargin
            val top = y + lp.topMargin
            child.layout(left, top, left + child.measuredWidth, top + child.measuredHeight)
            x += cw + horizontalGap
            lineH = max(lineH, ch)
        }
    }

    override fun generateDefaultLayoutParams(): LayoutParams =
        MarginLayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)

    override fun generateLayoutParams(attrs: android.util.AttributeSet?): LayoutParams =
        MarginLayoutParams(context, attrs)

    override fun generateLayoutParams(p: LayoutParams?): LayoutParams =
        MarginLayoutParams(p ?: LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))

    override fun checkLayoutParams(p: LayoutParams?): Boolean = p is MarginLayoutParams
}
