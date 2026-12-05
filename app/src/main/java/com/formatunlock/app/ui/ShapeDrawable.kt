package com.formatunlock.app.ui

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import androidx.annotation.ColorInt
import kotlin.math.min

/**
 * v7.0 形状绘制器：**纯 Drawable**，只负责画，不参与测量布局。
 *
 * 与 v4 / v6 被删掉的「自绘 LinearLayout」本质不同 —— 那个类重写 onMeasure，
 * 任何一处算错都会让整屏布局塌掉且没有报错（v5 界面不可用的根因就落在这里）。
 * 本类只是 background，尺寸永远由控件自己决定，形状画错顶多不好看，不会布局错乱。
 *
 * 支持两种形态，由皮肤决定：
 *   · 圆角矩形（现代 / 星穹铁道）
 *   · 切角矩形（绝区零 / 武陵 / 莱茵 / 罗德岛），四个角可独立指定切多深
 *
 * 另支持「角标」（右上角一个小三角 / 短横线）与「虚线描边」，用来给
 * 不同皮肤一点结构感差异，而不是只换颜色。
 */
class ShapeDrawable private constructor(
    @ColorInt private val fill: Int,
    @ColorInt private val strokeColor: Int,
    private val strokeWidth: Float,
    private val radius: Float,
    private val cutTL: Float,
    private val cutTR: Float,
    private val cutBR: Float,
    private val cutBL: Float,
    private val dashed: Boolean,
    @ColorInt private val markerColor: Int,
    private val markerSize: Float,
) : Drawable() {

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = fill
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = strokeColor
        strokeWidth = this@ShapeDrawable.strokeWidth
        strokeJoin = Paint.Join.MITER
        if (dashed) {
            pathEffect = DashPathEffect(floatArrayOf(strokeWidth * 4f, strokeWidth * 3f), 0f)
        }
    }
    private val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = markerColor
        strokeWidth = this@ShapeDrawable.strokeWidth
        strokeCap = Paint.Cap.SQUARE
    }

    private val path = Path()
    private val rect = RectF()

    override fun draw(canvas: Canvas) {
        val b: Rect = bounds
        if (b.isEmpty) return
        // 内缩半个描边，保证描边完整落在 bounds 内（不裁切）
        val inset = if (strokeWidth > 0f) strokeWidth / 2f else 0f
        rect.set(
            b.left + inset,
            b.top + inset,
            b.right - inset,
            b.bottom - inset,
        )
        if (rect.width() <= 0f || rect.height() <= 0f) return

        buildPath(rect)

        if (fill != TRANSPARENT) canvas.drawPath(path, fillPaint)
        if (strokeWidth > 0f && strokeColor != TRANSPARENT) canvas.drawPath(path, strokePaint)
        if (markerSize > 0f && markerColor != TRANSPARENT) drawMarkers(canvas, rect)
    }

    private fun buildPath(r: RectF) {
        path.reset()
        val maxCut = min(r.width(), r.height()) / 2f
        val tl = cutTL.coerceIn(0f, maxCut)
        val tr = cutTR.coerceIn(0f, maxCut)
        val br = cutBR.coerceIn(0f, maxCut)
        val bl = cutBL.coerceIn(0f, maxCut)

        if (tl <= 0f && tr <= 0f && br <= 0f && bl <= 0f) {
            val rad = radius.coerceAtMost(maxCut)
            path.addRoundRect(r, rad, rad, Path.Direction.CW)
            return
        }

        // 切角形态：逐边走，切角处走直线
        val rad = radius.coerceAtMost(maxCut * 0.6f)
        path.moveTo(r.left + maxOf(tl, rad), r.top)
        path.lineTo(r.right - maxOf(tr, rad), r.top)
        if (tr > 0f) {
            path.lineTo(r.right, r.top + tr)
        } else if (rad > 0f) {
            path.quadTo(r.right, r.top, r.right, r.top + rad)
        }
        path.lineTo(r.right, r.bottom - maxOf(br, rad))
        if (br > 0f) {
            path.lineTo(r.right - br, r.bottom)
        } else if (rad > 0f) {
            path.quadTo(r.right, r.bottom, r.right - rad, r.bottom)
        }
        path.lineTo(r.left + maxOf(bl, rad), r.bottom)
        if (bl > 0f) {
            path.lineTo(r.left, r.bottom - bl)
        } else if (rad > 0f) {
            path.quadTo(r.left, r.bottom, r.left, r.bottom - rad)
        }
        path.lineTo(r.left, r.top + maxOf(tl, rad))
        if (tl > 0f) {
            path.lineTo(r.left + tl, r.top)
        } else if (rad > 0f) {
            path.quadTo(r.left, r.top, r.left + rad, r.top)
        }
        path.close()
    }

    /** 角标：右上角一条斜短线 + 左下角一条横短线，给切角皮肤一点「终端感」。 */
    private fun drawMarkers(canvas: Canvas, r: RectF) {
        val s = markerSize
        if (s <= 0f) return
        val pad = strokeWidth * 2.5f
        // 右上角：沿切角方向的短线
        canvas.drawLine(r.right - s - pad, r.top + pad, r.right - pad, r.top + s + pad, markerPaint)
        // 左下角：短横线
        canvas.drawLine(r.left + pad, r.bottom - pad, r.left + s + pad, r.bottom - pad, markerPaint)
    }

    override fun setAlpha(alpha: Int) {
        fillPaint.alpha = alpha
        strokePaint.alpha = alpha
        markerPaint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        fillPaint.colorFilter = colorFilter
        strokePaint.colorFilter = colorFilter
        markerPaint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Drawable", ReplaceWith("PixelFormat.TRANSLUCENT"))
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    override fun setBounds(left: Int, top: Int, right: Int, bottom: Int) {
        super.setBounds(left, top, right, bottom)
        path.reset()
    }

    // ── Builder ──────────────────────────────────────────────
    class Builder {
        @ColorInt private var fill: Int = TRANSPARENT
        @ColorInt private var strokeColor: Int = TRANSPARENT
        private var strokeWidth: Float = 0f
        private var radius: Float = 0f
        private var cutTL = 0f
        private var cutTR = 0f
        private var cutBR = 0f
        private var cutBL = 0f
        private var dashed = false
        @ColorInt private var markerColor: Int = TRANSPARENT
        private var markerSize = 0f

        fun fill(@ColorInt c: Int) = apply { fill = c }
        fun noFill() = apply { fill = TRANSPARENT }
        fun stroke(@ColorInt c: Int, width: Float) = apply { strokeColor = c; strokeWidth = width }
        fun radius(r: Float) = apply { radius = r }
        /** 四个角统一切角。 */
        fun cut(c: Float) = apply { cutTL = c; cutTR = c; cutBR = c; cutBL = c }
        fun cut(tl: Float, tr: Float, br: Float, bl: Float) = apply {
            cutTL = tl; cutTR = tr; cutBR = br; cutBL = bl
        }
        /** 只有右上 + 左下切角（现代风的对角切）。 */
        fun cutDiagonal(c: Float) = apply { cutTL = 0f; cutTR = c; cutBR = 0f; cutBL = c }
        fun dashed() = apply { dashed = true }
        fun marker(@ColorInt c: Int, size: Float) = apply { markerColor = c; markerSize = size }

        fun build(): ShapeDrawable = ShapeDrawable(
            fill, strokeColor, strokeWidth, radius,
            cutTL, cutTR, cutBR, cutBL, dashed, markerColor, markerSize,
        )
    }

    companion object {
        private const val TRANSPARENT = 0
    }
}
