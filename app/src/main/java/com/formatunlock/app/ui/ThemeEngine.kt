package com.formatunlock.app.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import com.formatunlock.app.R
import com.google.android.material.button.MaterialButton

/**
 * v6.0 主题引擎。
 *
 * 为什么需要它：
 *  - 布局文件只有一份，四套主题共用。**颜色**靠 `?attr/thXxx` 在 XML 里解决；
 *  - **形状**（切角 / 圆角 / 描边粗细）`<shape>` 表达不了切角，`<style>` 也表达不了
 *    「同一个控件在四套主题下形状不同」，所以统一在运行时用 [ChamferDrawable] /
 *    [GradientDrawable] 画；
 *  - **字体**同理：中文要回退系统字体、拉丁要换窄体，按「角色」在运行时挂 typeface。
 *
 * 用法：布局里给控件打 `android:tag="角色"`，然后：
 *  - Activity / Fragment：`setContentView` 之后调 [apply]（递归整棵树）；
 *  - 动态 addView 的控件（Chips / TaskRow / 扫描结果行）：各自调 [applyTo]。
 *
 * 角色清单：
 *   背景  panel / panel_deep / panel_row / surface / header / readout / icon_box /
 *         badge / stepper / bottom_bar / control_bar / chip_idle / chip_on
 *   色条  bar_primary / bar_accent / bar_line / bar_line_dim / bar_divider /
 *         bar_track / bar_success / bar_error / bar_text_mute / bar_text_dim / bar_scrim
 *   文本  title / subtitle / label / section / body / num / brand / status / hint / caption
 *   纯色 text / text_dim / text_mute / text_primary / text_accent / text_success /
 *         text_error / text_on_primary / text_on_hero / text_on_hero_dim
 *   图标 icon / icon_primary / icon_accent / icon_dim / icon_mute / icon_on_primary /
 *         icon_success / icon_error
 *   按钮 btn_primary / btn_ghost / btn_ghost_amber
 *   其它 progress
 */
object ThemeEngine {

    // ================================================================ 取值

    private fun resolve(context: Context, attrRes: Int): TypedValue? {
        val tv = TypedValue()
        return if (context.theme.resolveAttribute(attrRes, tv, true)) tv else null
    }

    fun color(context: Context, attrRes: Int): Int {
        val tv = resolve(context, attrRes) ?: return Color.TRANSPARENT
        if (tv.resourceId != 0) {
            runCatching { ContextCompat.getColor(context, tv.resourceId) }.getOrNull()?.let { return it }
        }
        return tv.data
    }

    fun dimen(context: Context, attrRes: Int, fallbackDp: Float): Float {
        val tv = resolve(context, attrRes) ?: return fallbackDp * context.resources.displayMetrics.density
        if (tv.type == TypedValue.TYPE_DIMENSION) {
            return TypedValue.complexToDimension(tv.data, context.resources.displayMetrics)
        }
        return fallbackDp * context.resources.displayMetrics.density
    }

    fun bool(context: Context, attrRes: Int, fallback: Boolean): Boolean {
        val tv = resolve(context, attrRes) ?: return fallback
        return tv.data != 0
    }

    fun float(context: Context, attrRes: Int, fallback: Float): Float {
        val tv = resolve(context, attrRes) ?: return fallback
        return if (tv.type == TypedValue.TYPE_FLOAT) tv.float else tv.data.toFloat()
    }

    // -------------------------------------------------------------- 便捷访问器

    fun primary(ctx: Context): Int = color(ctx, R.attr.thPrimary)
    fun primaryDark(ctx: Context): Int = color(ctx, R.attr.thPrimaryDark)
    fun primarySoft(ctx: Context): Int = color(ctx, R.attr.thPrimarySoft)
    fun onPrimary(ctx: Context): Int = color(ctx, R.attr.thOnPrimary)
    fun accent(ctx: Context): Int = color(ctx, R.attr.thAccent)
    fun text(ctx: Context): Int = color(ctx, R.attr.thText)
    fun textDim(ctx: Context): Int = color(ctx, R.attr.thTextDim)
    fun textMute(ctx: Context): Int = color(ctx, R.attr.thTextMute)
    fun onHero(ctx: Context): Int = color(ctx, R.attr.thOnHero)
    fun onHeroDim(ctx: Context): Int = color(ctx, R.attr.thOnHeroDim)
    fun success(ctx: Context): Int = color(ctx, R.attr.thSuccess)
    fun error(ctx: Context): Int = color(ctx, R.attr.thError)
    fun warning(ctx: Context): Int = color(ctx, R.attr.thWarning)
    fun line(ctx: Context): Int = color(ctx, R.attr.thLine)
    fun lineDim(ctx: Context): Int = color(ctx, R.attr.thLineDim)
    fun divider(ctx: Context): Int = color(ctx, R.attr.thDivider)
    fun panel(ctx: Context): Int = color(ctx, R.attr.thPanel)
    fun panelDeep(ctx: Context): Int = color(ctx, R.attr.thPanelDeep)
    fun panelRow(ctx: Context): Int = color(ctx, R.attr.thPanelRow)
    fun surface(ctx: Context): Int = color(ctx, R.attr.thSurface)
    fun bg(ctx: Context): Int = color(ctx, R.attr.thBg)
    fun bgDeep(ctx: Context): Int = color(ctx, R.attr.thBgDeep)
    fun track(ctx: Context): Int = color(ctx, R.attr.thTrack)
    fun chipBg(ctx: Context): Int = color(ctx, R.attr.thChipBg)
    fun chipStroke(ctx: Context): Int = color(ctx, R.attr.thChipStroke)
    fun chipText(ctx: Context): Int = color(ctx, R.attr.thChipText)
    fun chipTextOn(ctx: Context): Int = color(ctx, R.attr.thChipTextOn)
    fun ripple(ctx: Context): Int = color(ctx, R.attr.thRipple)
    fun rippleOnPrimary(ctx: Context): Int = color(ctx, R.attr.thRippleOnPrimary)

    fun radius(ctx: Context): Float = dimen(ctx, R.attr.thRadius, 0f)
    fun radiusSmall(ctx: Context): Float = dimen(ctx, R.attr.thRadiusSmall, 0f)
    fun cut(ctx: Context): Float = dimen(ctx, R.attr.thCut, 0f)
    fun cutSmall(ctx: Context): Float = dimen(ctx, R.attr.thCutSmall, 0f)
    fun strokeWidth(ctx: Context): Float = dimen(ctx, R.attr.thStroke, 1f)
    fun chipRadius(ctx: Context): Float = dimen(ctx, R.attr.thChipRadius, 3f)
    fun chipCut(ctx: Context): Float = dimen(ctx, R.attr.thChipCut, 0f)
    fun fontScale(ctx: Context): Float = float(ctx, R.attr.thFontScale, 1f)

    // ================================================================ 形状

    /**
     * 造一块面板背景。chamfer > 0 走切角，corner > 0 走圆角，两者都 0 就是直角。
     * 四套主题各给一组 (thRadius, thCut)，这里自动二选一。
     */
    fun shape(
        ctx: Context,
        fill: Int,
        strokeColor: Int = Color.TRANSPARENT,
        stroke: Float = 0f,
        corner: Float = 0f,
        chamfer: Float = 0f
    ): Drawable {
        if (chamfer > 0f) {
            return ChamferDrawable(fill, strokeColor, stroke, chamfer, 0f)
        }
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(fill)
            if (stroke > 0f && strokeColor != Color.TRANSPARENT) {
                setStroke(stroke.toInt().coerceAtLeast(1), strokeColor)
            }
            if (corner > 0f) {
                val c = corner
                cornerRadii = floatArrayOf(c, c, c, c, c, c, c, c)
            }
        }
    }

    private fun rippleDrawable(
        ctx: Context,
        idle: Drawable,
        mask: Drawable
    ): Drawable = RippleDrawable(ColorStateList.valueOf(ripple(ctx)), idle, mask)

    private fun headerDrawable(ctx: Context): Drawable =
        GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                color(ctx, R.attr.thHeaderStart),
                color(ctx, R.attr.thHeaderMid),
                color(ctx, R.attr.thHeaderEnd)
            )
        ).apply { shape = GradientDrawable.RECTANGLE }

    // ================================================================ 字体

    private val fontCache = HashMap<Int, Typeface>()

    fun font(ctx: Context, fontRes: Int): Typeface? {
        fontCache[fontRes]?.let { return it }
        val tf = runCatching { ResourcesCompat.getFont(ctx, fontRes) }.getOrNull()
        if (tf != null) fontCache[fontRes] = tf
        return tf
    }

    fun displayTypeface(ctx: Context): Typeface? {
        val base = font(ctx, R.font.akn_display) ?: return null
        val bold = bool(ctx, R.attr.thTitleBold, true)
        val italic = bool(ctx, R.attr.thTitleItalic, false)
        if (!bold && !italic) return base
        val style = (if (bold) Typeface.BOLD else 0) or (if (italic) Typeface.ITALIC else 0)
        return Typeface.create(base, style)
    }

    fun monoTypeface(ctx: Context): Typeface? = font(ctx, R.font.akn_mono_bold)
    fun textTypeface(ctx: Context): Typeface? = font(ctx, R.font.akn_text)

    // ================================================================ 应用

    /** 递归整棵子树。 */
    fun apply(root: View?) {
        if (root == null) return
        applyTo(root)
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) apply(root.getChildAt(i))
        }
    }

    /** 只处理一个 view（按 tag 判定角色；没有 tag 的不动）。 */
    fun applyTo(view: View) {
        val tag = view.tag as? String ?: return
        val ctx = view.context
        when (tag) {
            // ------------------------------------------------ 背景面板
            "panel" -> view.background = shape(
                ctx, panel(ctx), line(ctx), strokeWidth(ctx), radius(ctx), cut(ctx)
            )
            "panel_deep" -> view.background = shape(
                ctx, panelDeep(ctx), lineDim(ctx), strokeWidth(ctx), radius(ctx), cut(ctx)
            )
            "panel_row" -> view.background = shape(
                ctx, panelRow(ctx), divider(ctx), strokeWidth(ctx), radiusSmall(ctx), cutSmall(ctx)
            )
            "surface" -> view.background = shape(
                ctx, surface(ctx), Color.TRANSPARENT, 0f, radiusSmall(ctx), cutSmall(ctx)
            )
            "readout" -> view.background = shape(
                ctx, panelDeep(ctx), lineDim(ctx), strokeWidth(ctx), radiusSmall(ctx), cutSmall(ctx)
            )
            "icon_box" -> view.background = shape(
                ctx, primarySoft(ctx), primary(ctx), strokeWidth(ctx), radiusSmall(ctx), cutSmall(ctx)
            )
            "badge" -> view.background = shape(
                ctx, color(ctx, R.attr.thRunningBg), Color.TRANSPARENT, 0f, chipRadius(ctx), chipCut(ctx)
            )
            "header" -> view.background = headerDrawable(ctx)
            "bottom_bar" -> view.background = shape(ctx, bgDeep(ctx))
            "control_bar" -> view.background = shape(ctx, surface(ctx))
            "chip_idle" -> view.background = shape(
                ctx, chipBg(ctx), chipStroke(ctx), strokeWidth(ctx), chipRadius(ctx), chipCut(ctx)
            )
            "chip_on" -> view.background = shape(
                ctx, primary(ctx), primary(ctx), strokeWidth(ctx), chipRadius(ctx), chipCut(ctx)
            )
            "stepper" -> {
                val idle = shape(
                    ctx, surface(ctx), line(ctx), strokeWidth(ctx), radiusSmall(ctx), cutSmall(ctx)
                )
                val mask = shape(
                    ctx, Color.WHITE, Color.TRANSPARENT, 0f, radiusSmall(ctx), cutSmall(ctx)
                )
                view.background = rippleDrawable(ctx, idle, mask)
            }

            // ------------------------------------------------ 色条
            "bar_primary" -> view.background = shape(ctx, primary(ctx))
            "bar_primary_dark" -> view.background = shape(ctx, primaryDark(ctx))
            "bar_accent" -> view.background = shape(ctx, accent(ctx))
            "bar_line" -> view.background = shape(ctx, line(ctx))
            "bar_line_dim" -> view.background = shape(ctx, lineDim(ctx))
            "bar_divider" -> view.background = shape(ctx, divider(ctx))
            "bar_track" -> view.background = shape(ctx, track(ctx))
            "bar_success" -> view.background = shape(ctx, success(ctx))
            "bar_error" -> view.background = shape(ctx, error(ctx))
            "bar_text_mute" -> view.background = shape(ctx, textMute(ctx))
            "bar_text_dim" -> view.background = shape(ctx, textDim(ctx))
            "bar_scrim" -> view.background = shape(ctx, color(ctx, R.attr.thScrim))

            // ------------------------------------------------ 文本角色
            "title" -> text(view, ctx, displayTypeface(ctx), text(ctx), 0.03f)
            "subtitle" -> text(view, ctx, textTypeface(ctx), textDim(ctx), 0f)
            "label" -> text(view, ctx, monoTypeface(ctx), textMute(ctx), 0.16f)
            "section" -> text(view, ctx, displayTypeface(ctx), text(ctx), 0.05f)
            "body" -> text(view, ctx, textTypeface(ctx), textDim(ctx), 0f)
            "num" -> text(view, ctx, monoTypeface(ctx), text(ctx), 0.03f)
            "brand" -> text(view, ctx, monoTypeface(ctx), textDim(ctx), 0.2f)
            "status" -> text(view, ctx, monoTypeface(ctx), textDim(ctx), 0.12f)
            "hint" -> text(view, ctx, textTypeface(ctx), textMute(ctx), 0f)
            "caption" -> text(view, ctx, monoTypeface(ctx), textDim(ctx), 0.06f)

            // ------------------------------------------------ 纯色文本
            "text" -> tintText(view, text(ctx))
            "text_dim" -> tintText(view, textDim(ctx))
            "text_mute" -> tintText(view, textMute(ctx))
            "text_primary" -> tintText(view, primary(ctx))
            "text_accent" -> tintText(view, accent(ctx))
            "text_success" -> tintText(view, success(ctx))
            "text_error" -> tintText(view, error(ctx))
            "text_on_primary" -> tintText(view, onPrimary(ctx))
            "text_on_hero" -> tintText(view, onHero(ctx))
            "text_on_hero_dim" -> tintText(view, onHeroDim(ctx))

            // ------------------------------------------------ 图标
            "icon" -> tintIcon(view, text(ctx))
            "icon_primary" -> tintIcon(view, primary(ctx))
            "icon_accent" -> tintIcon(view, accent(ctx))
            "icon_dim" -> tintIcon(view, textDim(ctx))
            "icon_mute" -> tintIcon(view, textMute(ctx))
            "icon_on_primary" -> tintIcon(view, onPrimary(ctx))
            "icon_success" -> tintIcon(view, success(ctx))
            "icon_error" -> tintIcon(view, error(ctx))

            // ------------------------------------------------ 按钮
            "btn_primary" -> button(view, ctx, primary(ctx), onPrimary(ctx), Color.TRANSPARENT)
            "btn_ghost" -> button(view, ctx, surface(ctx), text(ctx), line(ctx))
            "btn_ghost_amber" -> button(view, ctx, primarySoft(ctx), primary(ctx), primary(ctx))

            // ------------------------------------------------ 进度
            "progress" -> progress(view, ctx)
        }
    }

    // ================================================================ 细节

    private fun text(view: View, ctx: Context, tf: Typeface?, color: Int, spacing: Float) {
        val tv = view as? TextView ?: return
        if (tf != null) tv.typeface = tf
        tv.setTextColor(color)
        tv.letterSpacing = spacing
        tv.includeFontPadding = false
        // 字号缩放：必须始终从「原始字号」重算，否则 1.2 倍主题切回 1.0 倍主题时
        // 字号回不去（只记录不还原 = 永久放大）。
        val base = tv.getTag(R.id.tag_base_size) as? Float ?: tv.textSize.also {
            tv.setTag(R.id.tag_base_size, it)
        }
        val target = base * fontScale(ctx)
        if (kotlin.math.abs(tv.textSize - target) > 0.5f) {
            tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, target)
        }
    }

    private fun tintText(view: View, color: Int) {
        (view as? TextView)?.setTextColor(color)
    }

    private fun tintIcon(view: View, color: Int) {
        (view as? ImageView)?.imageTintList = ColorStateList.valueOf(color)
    }

    private fun button(view: View, ctx: Context, fill: Int, textColor: Int, strokeColor: Int) {
        val stroke = if (strokeColor != Color.TRANSPARENT) strokeWidth(ctx) else 0f
        when (val b = view) {
            is MaterialButton -> {
                b.backgroundTintList = ColorStateList.valueOf(fill)
                b.setTextColor(textColor)
                b.iconTint = ColorStateList.valueOf(textColor)
                b.rippleColor = ColorStateList.valueOf(
                    if (fill == primary(ctx)) rippleOnPrimary(ctx) else ripple(ctx)
                )
                if (stroke > 0f) {
                    b.strokeColor = ColorStateList.valueOf(strokeColor)
                    b.strokeWidth = stroke.toInt().coerceAtLeast(1)
                } else {
                    b.strokeWidth = 0
                }
                b.cornerRadius = radiusSmall(ctx).toInt()
                b.elevation = 0f
                b.stateListAnimator = null
                displayTypeface(ctx)?.let { b.typeface = it }
            }

            // ⚠️ 5 个 v6.0 新 Activity 的 footer 按钮是普通 TextView（不是 MaterialButton），
            // 旧实现第一行 `as? MaterialButton ?: return` 会把它们全部丢掉 → 按钮没有
            // 任何主题底色/描边/文字色，等于没主题。这里补上等价处理。
            is TextView -> {
                val idle = shape(ctx, fill, strokeColor, stroke, radiusSmall(ctx), cutSmall(ctx))
                val mask = shape(ctx, Color.WHITE, Color.TRANSPARENT, 0f, radiusSmall(ctx), cutSmall(ctx))
                b.background = rippleDrawable(ctx, idle, mask)
                b.setTextColor(textColor)
                b.stateListAnimator = null
                displayTypeface(ctx)?.let { b.typeface = it }
            }
        }
    }

    private fun progress(view: View, ctx: Context) {
        val pb = view as? ProgressBar ?: return
        pb.progressDrawable = buildProgress(ctx)
        pb.indeterminateDrawable = buildProgress(ctx)
    }

    fun buildProgress(ctx: Context): Drawable {
        val trackLayer = shape(ctx, track(ctx))
        val fill = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(primaryDark(ctx), primary(ctx), primary(ctx))
        ).apply { shape = GradientDrawable.RECTANGLE }
        val clip = ClipDrawable(fill, Gravity.START, ClipDrawable.HORIZONTAL)
        return LayerDrawable(arrayOf(trackLayer, clip)).apply {
            setId(0, android.R.id.background)
            setId(1, android.R.id.progress)
        }
    }
}
