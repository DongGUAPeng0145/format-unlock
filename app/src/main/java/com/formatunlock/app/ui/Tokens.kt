package com.formatunlock.app.ui

import android.content.Context
import android.content.res.Resources
import android.graphics.Typeface
import android.util.TypedValue
import androidx.annotation.AttrRes
import androidx.annotation.ColorInt
import androidx.core.content.res.ResourcesCompat
import com.formatunlock.app.R

/**
 * v7.0 设计令牌读取器。
 *
 * 所有颜色 / 尺寸 / 字体都从当前窗口主题的 th* attr 里读，
 * 因此**任何皮肤都不需要在代码里写死颜色** —— 换肤只是换一个 style。
 *
 * 读取用 [Resources.Theme.resolveAttribute] + [TypedValue]，失败时回退到安全值，
 * 绝不抛异常（v4 时代就是靠「万一主题缺 attr 就崩」把界面搞成不可用的）。
 */
class Tokens(private val ctx: Context) {

    private val theme: Resources.Theme = ctx.theme

    @ColorInt
    fun color(@AttrRes attr: Int, @ColorInt fallback: Int = 0xFF808080.toInt()): Int {
        val v = TypedValue()
        return if (theme.resolveAttribute(attr, v, true)) {
            if (v.resourceId != 0) ctx.resources.getColor(v.resourceId, theme) else v.data
        } else {
            fallback
        }
    }

    fun dimen(@AttrRes attr: Int, fallbackDp: Float = 0f): Float {
        val v = TypedValue()
        if (!theme.resolveAttribute(attr, v, true)) return dp(fallbackDp)
        return when (v.type) {
            TypedValue.TYPE_DIMENSION -> v.getDimension(ctx.resources.displayMetrics)
            TypedValue.TYPE_FLOAT -> v.getFloat() * ctx.resources.displayMetrics.density
            else -> dp(fallbackDp)
        }
    }

    fun float(@AttrRes attr: Int, fallback: Float = 1f): Float {
        val v = TypedValue()
        if (!theme.resolveAttribute(attr, v, true)) return fallback
        return if (v.type == TypedValue.TYPE_FLOAT) v.getFloat() else fallback
    }

    fun font(@AttrRes attr: Int, fallback: Int = R.font.akn_text): Typeface? {
        val v = TypedValue()
        if (!theme.resolveAttribute(attr, v, true) || v.resourceId == 0) {
            return safeFont(fallback)
        }
        return safeFont(v.resourceId)
    }

    private fun safeFont(resId: Int): Typeface? = runCatching {
        ResourcesCompat.getFont(ctx, resId)
    }.getOrNull()

    fun dp(value: Float): Float = value * ctx.resources.displayMetrics.density

    fun dpInt(value: Float): Int = (dp(value) + 0.5f).toInt()

    // ── 语义化便捷读取 ───────────────────────────────────────
    val bg get() = color(R.attr.thBg)
    val bgElev get() = color(R.attr.thBgElev)
    val panel get() = color(R.attr.thPanel)
    val panelAlt get() = color(R.attr.thPanelAlt)
    val panelDeep get() = color(R.attr.thPanelDeep)
    val heroBg get() = color(R.attr.thHeroBg)
    val overlay get() = color(R.attr.thOverlay)

    val primary get() = color(R.attr.thPrimary)
    val onPrimary get() = color(R.attr.thOnPrimary)
    val primarySoft get() = color(R.attr.thPrimarySoft)
    val primaryDim get() = color(R.attr.thPrimaryDim)
    val accent get() = color(R.attr.thAccent)
    val onAccent get() = color(R.attr.thOnAccent)

    val text get() = color(R.attr.thText)
    val textSub get() = color(R.attr.thTextSub)
    val textMute get() = color(R.attr.thTextMute)
    val textDim get() = color(R.attr.thTextDim)

    val line get() = color(R.attr.thLine)
    val lineStrong get() = color(R.attr.thLineStrong)
    val lineDim get() = color(R.attr.thLineDim)
    val divider get() = color(R.attr.thDivider)

    val success get() = color(R.attr.thSuccess)
    val successBg get() = color(R.attr.thSuccessBg)
    val warning get() = color(R.attr.thWarning)
    val warningBg get() = color(R.attr.thWarningBg)
    val error get() = color(R.attr.thError)
    val errorBg get() = color(R.attr.thErrorBg)
    val info get() = color(R.attr.thInfo)
    val infoBg get() = color(R.attr.thInfoBg)
    val running get() = color(R.attr.thRunning)
    val runningBg get() = color(R.attr.thRunningBg)

    val chipBg get() = color(R.attr.thChipBg)
    val chipText get() = color(R.attr.thChipText)
    val chipOnBg get() = color(R.attr.thChipOnBg)
    val chipOnText get() = color(R.attr.thChipOnText)

    val navBg get() = color(R.attr.thNavBg)
    val navOn get() = color(R.attr.thNavOn)
    val navOff get() = color(R.attr.thNavOff)

    val ripple get() = color(R.attr.thRipple)
    val shadow get() = color(R.attr.thShadow)

    // ── 形状 / 字体 ──────────────────────────────────────────
    val radius get() = dimen(R.attr.thRadius, 14f)
    val radiusSm get() = dimen(R.attr.thRadiusSm, 8f)
    val cut get() = dimen(R.attr.thCut, 0f)
    val stroke get() = dimen(R.attr.thStroke, 1f)
    val fontDisplay get() = font(R.attr.thFontDisplay, R.font.akn_display)
    val fontText get() = font(R.attr.thFontText)
    val fontMono get() = font(R.attr.thFontMono, R.font.akn_mono)
    val fontScale get() = float(R.attr.thFontScale, 1f)

    /** 按语义名取色，供状态徽标 / 进度条等动态场景使用。 */
    @ColorInt
    fun semantic(kind: Int): Int = when (kind) {
        KIND_OK -> success
        KIND_ERROR -> error
        KIND_WARN -> warning
        KIND_INFO -> info
        KIND_RUNNING -> running
        else -> textMute
    }

    @ColorInt
    fun semanticBg(kind: Int): Int = when (kind) {
        KIND_OK -> successBg
        KIND_ERROR -> errorBg
        KIND_WARN -> warningBg
        KIND_INFO -> infoBg
        KIND_RUNNING -> runningBg
        else -> panelAlt
    }

    companion object {
        const val KIND_IDLE = 0
        const val KIND_RUNNING = 1
        const val KIND_OK = 2
        const val KIND_ERROR = 3
        const val KIND_WARN = 4
        const val KIND_INFO = 5
    }
}
