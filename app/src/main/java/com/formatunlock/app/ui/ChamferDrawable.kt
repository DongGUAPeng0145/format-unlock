package com.formatunlock.app.ui

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import kotlin.math.min

/**
 * 切角矩形 Drawable（明日方舟 / 终末地那种「斜切」面板）。
 *
 * 为什么不直接用 `<shape>`：GradientDrawable 只支持圆角，不支持切角。
 * 这里用一个纯 Drawable 实现 —— 它不参与测量、不参与布局、不覆盖背景，
 * 只负责在给定 bounds 里画一块切角填充 + 描边，因此不会像当年的
 * 自绘 LinearLayout 那样影响子 View 的排版。
 *
 * 切角方式：左上 + 右下斜切（方舟的经典样式）。
 * [cut] 为 0 时退化成普通矩形；[radius] > 0 时改用圆角。
 */
class ChamferDrawable(
    private var fillColor: Int = Color.TRANSPARENT,
    private var strokeColor: Int = Color.TRANSPARENT,
    private var strokeWidth: Float = 0f,
    private var cut: Float = 0f,
    private var radius: Float = 0f
) : Drawable() {

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val path = Path()
    private val rect = RectF()

    /**
     * Drawable 级别的透明度。必须单独存字段：`fillPaint.color = fillColor` 每次 draw 都会
     * 带着 fillColor 自己的 alpha 通道把 Paint.alpha 覆盖掉。
     */
    private var alpha: Int = 255

    fun setFill(color: Int) {
        fillColor = color
        invalidateSelf()
    }

    fun setStroke(color: Int, width: Float) {
        strokeColor = color
        strokeWidth = width
        invalidateSelf()
    }

    fun setCut(value: Float) {
        cut = value
        invalidateSelf()
    }

    override fun draw(canvas: Canvas) {
        val b: Rect = bounds
        if (b.isEmpty) return

        val inset = if (strokeWidth > 0f) strokeWidth / 2f else 0f
        rect.set(
            b.left + inset,
            b.top + inset,
            b.right - inset,
            b.bottom - inset
        )
        if (rect.width() <= 0f || rect.height() <= 0f) return

        path.reset()
        if (cut > 0f) {
            val c = min(cut, min(rect.width(), rect.height()) / 2.4f)
            // 左上斜切 + 右下斜切
            path.moveTo(rect.left + c, rect.top)
            path.lineTo(rect.right, rect.top)
            path.lineTo(rect.right, rect.bottom - c)
            path.lineTo(rect.right - c, rect.bottom)
            path.lineTo(rect.left, rect.bottom)
            path.lineTo(rect.left, rect.top + c)
            path.close()
        } else if (radius > 0f) {
            val r = min(radius, min(rect.width(), rect.height()) / 2f)
            path.addRoundRect(rect, r, r, Path.Direction.CW)
        } else {
            path.addRect(rect, Path.Direction.CW)
        }

        if (fillColor != Color.TRANSPARENT) {
            // ⚠️ 必须在赋值 color 之后再套 alpha：color 里自带 alpha 通道，
            // 先 setAlpha 再 color = fillColor 会把 alpha 整个覆盖回去，
            // 导致 setAlpha() 完全失效（依赖 Drawable alpha 的淡入淡出全部不动）。
            fillPaint.color = fillColor
            fillPaint.alpha = alpha
            canvas.drawPath(path, fillPaint)
        }
        if (strokeWidth > 0f && strokeColor != Color.TRANSPARENT) {
            strokePaint.color = strokeColor
            strokePaint.alpha = alpha
            strokePaint.strokeWidth = strokeWidth
            strokePaint.strokeJoin = Paint.Join.MITER
            canvas.drawPath(path, strokePaint)
        }
    }

    override fun setAlpha(alpha: Int) {
        this.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        fillPaint.colorFilter = colorFilter
        strokePaint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Drawable")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
