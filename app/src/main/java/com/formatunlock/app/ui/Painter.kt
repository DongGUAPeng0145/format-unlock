package com.formatunlock.app.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ClipDrawable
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
import com.formatunlock.app.R

/**
 * v7.0 皮肤绘制器（Painter）：递归整棵 View 树，按控件的 android:tag 角色上色 / 定形。
 *
 * ## 为什么不把形状写在 XML 的 drawable 里
 * 6 套皮肤要共用同一份布局。形状（圆角 / 切角 / 描边粗细）放进 XML 就意味着
 * 换肤必须换 background 资源；用「tag 角色 + 运行时绘制」后，
 * 布局文件里一个 background 都不用写，换肤只换一个 style。
 *
 * ## 设计原则（全部来自 v4 ~ v6 的教训）
 *  1. **绝不重写 onMeasure / onLayout**。本类只设 background / textColor / typeface，
 *     尺寸永远由控件与布局自己决定 —— 画错顶多不好看，不会布局塌掉。
 *     （v4 的自绘 LinearLayout 就是把界面搞到「不可用」的元凶。）
 *  2. **绝不设 backgroundTintList**。v5.1 的「选中高亮消失」根因就是
 *     `chip.backgroundTintList = ColorStateList.valueOf(TRANSPARENT)`
 *     把实色填充 + 描边一起抹成透明。永久禁止。
 *  3. **所有取值都走 [Tokens]，带 fallback**。主题缺 attr 也不崩。
 *  4. 角色 id 存在 `view.tag`（无 key）；动画 / 状态类 tag 才用带 key 的重载，
 *     两者不共用命名空间。
 *
 * 角色 tag 定义在 res/values/ids.xml，命名必须与本文件的 ROLE 常量一致。
 */
object Painter {

    // ── 角色常量（与 res/values/ids.xml 一一对应）────────────
    //
    // 这里必须是 val，不能是 const val。
    // R.id.* 在 AGP 8+ 下不是编译期常量（nonFinalResIds 默认开启），
    // const val 引用它时声明侧只生成 static final 字段、不生成 getter，
    // 而跨文件调用侧按 const 语义生成 invokevirtual getXXX()，
    // 于是运行时必然抛 NoSuchMethodError（首次启动即崩）。
    // 改回 val 后两侧一致：声明侧生成 getter，调用侧 invokevirtual 命中。
    val PANEL = R.id.tag_panel
    val PANEL_ALT = R.id.tag_panel_alt
    val PANEL_DEEP = R.id.tag_panel_deep
    val PANEL_FLAT = R.id.tag_panel_flat
    val PANEL_ACCENT = R.id.tag_panel_accent
    val HERO = R.id.tag_hero
    val DIVIDER = R.id.tag_divider
    val SCRIM = R.id.tag_scrim

    val BTN_PRIMARY = R.id.tag_btn_primary
    val BTN_GHOST = R.id.tag_btn_ghost
    val BTN_SOFT = R.id.tag_btn_soft
    val BTN_DANGER = R.id.tag_btn_danger
    val BTN_ICON = R.id.tag_btn_icon

    val CHIP = R.id.tag_chip
    val CHIP_ON = R.id.tag_chip_on

    val TEXT_DISPLAY = R.id.tag_text_display
    val TEXT_TITLE = R.id.tag_text_title
    val TEXT_BODY = R.id.tag_text_body
    val TEXT_SUB = R.id.tag_text_sub
    val TEXT_MUTE = R.id.tag_text_mute
    val TEXT_MONO = R.id.tag_text_mono
    val TEXT_BRAND = R.id.tag_text_brand
    val TEXT_ON_PRIMARY = R.id.tag_text_on_primary
    val TEXT_SUCCESS = R.id.tag_text_success
    val TEXT_ERROR = R.id.tag_text_error
    val TEXT_WARNING = R.id.tag_text_warning
    val TEXT_INFO = R.id.tag_text_info
    val TEXT_RUNNING = R.id.tag_text_running

    val ICON = R.id.tag_icon
    val ICON_BRAND = R.id.tag_icon_brand
    val ICON_ON_PRIMARY = R.id.tag_icon_on_primary
    val ICON_ERROR = R.id.tag_icon_error

    /** 语义徽标：底色 / 描边 / 文字颜色由 [R.id.tag_kind] 决定。 */
    val BADGE = R.id.tag_badge

    val PROGRESS = R.id.tag_progress
    val PROGRESS_THIN = R.id.tag_progress_thin

    // ── 入口 ────────────────────────────────────────────────

    /** 给整棵树上皮肤。root 本身也会被处理。 */
    fun apply(root: View) {
        applyTo(root)
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                apply(root.getChildAt(i))
            }
        }
    }

    /** 给单个 View 上皮肤（按 tag 分派）。无角色 tag 则不动。 */
    fun applyTo(view: View) {
        val role = view.tag as? Int ?: return
        val tk = Tokens(view.context)
        when (role) {
            PANEL -> shapePanel(view, tk)
            PANEL_ALT -> shapePanelAlt(view, tk)
            PANEL_DEEP -> shapePanelDeep(view, tk)
            PANEL_FLAT -> shapePanelFlat(view, tk)
            PANEL_ACCENT -> shapePanelAccent(view, tk)
            HERO -> shapeHero(view, tk)
            DIVIDER -> view.setBackgroundColor(tk.divider)
            SCRIM -> view.setBackgroundColor(tk.overlay)

            BTN_PRIMARY -> shapeBtnPrimary(view, tk)
            BTN_GHOST -> shapeBtnGhost(view, tk)
            BTN_SOFT -> shapeBtnSoft(view, tk)
            BTN_DANGER -> shapeBtnDanger(view, tk)
            BTN_ICON -> shapeBtnIcon(view, tk)

            CHIP -> shapeChip(view, tk, selected = false)
            CHIP_ON -> shapeChip(view, tk, selected = true)

            TEXT_DISPLAY -> text(view, tk.text, tk.fontDisplay)
            TEXT_TITLE -> text(view, tk.text, tk.fontDisplay)
            TEXT_BODY -> text(view, tk.textSub, tk.fontText)
            TEXT_SUB -> text(view, tk.textSub, tk.fontText)
            TEXT_MUTE -> text(view, tk.textMute, tk.fontText)
            TEXT_MONO -> text(view, tk.text, tk.fontMono)
            TEXT_BRAND -> text(view, tk.primary, tk.fontDisplay)
            TEXT_ON_PRIMARY -> text(view, tk.onPrimary, tk.fontDisplay)
            TEXT_SUCCESS -> text(view, tk.success, tk.fontText)
            TEXT_ERROR -> text(view, tk.error, tk.fontText)
            TEXT_WARNING -> text(view, tk.warning, tk.fontText)
            TEXT_INFO -> text(view, tk.info, tk.fontText)
            TEXT_RUNNING -> text(view, tk.running, tk.fontText)

            ICON -> tint(view, tk.textSub)
            ICON_BRAND -> tint(view, tk.primary)
            ICON_ON_PRIMARY -> tint(view, tk.onPrimary)
            ICON_ERROR -> tint(view, tk.error)

            BADGE -> shapeBadge(view, tk)

            PROGRESS -> progress(view, tk, thin = false)
            PROGRESS_THIN -> progress(view, tk, thin = true)
            else -> Unit
        }
    }

    // ── 容器 ────────────────────────────────────────────────

    private fun shapePanel(view: View, tk: Tokens) {
        install(
            view,
            ShapeDrawable.Builder()
                .fill(tk.panel)
                .stroke(tk.line, tk.stroke)
                .radius(tk.radius)
                .cut(tk.cut)
                .marker(if (tk.cut > 0f) tk.lineStrong else Color.TRANSPARENT, tk.dp(9f))
                .build(),
            tk.ripple,
        )
    }

    private fun shapePanelAlt(view: View, tk: Tokens) {
        install(
            view,
            ShapeDrawable.Builder()
                .fill(tk.panelAlt)
                .stroke(tk.lineDim, tk.stroke)
                .radius(tk.radiusSm)
                .cut(tk.cut * 0.6f)
                .build(),
            tk.ripple,
        )
    }

    private fun shapePanelDeep(view: View, tk: Tokens) {
        install(
            view,
            ShapeDrawable.Builder()
                .fill(tk.panelDeep)
                .stroke(tk.lineDim, tk.stroke)
                .radius(tk.radiusSm)
                .cut(tk.cut * 0.6f)
                .build(),
            tk.ripple,
        )
    }

    private fun shapePanelFlat(view: View, tk: Tokens) {
        install(
            view,
            ShapeDrawable.Builder()
                .fill(tk.panel)
                .radius(tk.radius)
                .cut(tk.cut)
                .build(),
            tk.ripple,
        )
    }

    private fun shapePanelAccent(view: View, tk: Tokens) {
        install(
            view,
            ShapeDrawable.Builder()
                .fill(tk.primarySoft)
                .stroke(tk.primary, tk.stroke)
                .radius(tk.radius)
                .cut(tk.cut)
                .build(),
            tk.ripple,
        )
    }

    private fun shapeHero(view: View, tk: Tokens) {
        install(
            view,
            ShapeDrawable.Builder()
                .fill(tk.heroBg)
                .stroke(tk.lineDim, tk.stroke)
                .radius(tk.radius)
                .cutDiagonal(tk.cut.coerceAtLeast(tk.dp(14f)))
                .build(),
            tk.ripple,
        )
    }

    // ── 按钮 ────────────────────────────────────────────────

    private fun shapeBtnPrimary(view: View, tk: Tokens) {
        install(
            view,
            ShapeDrawable.Builder()
                .fill(tk.primary)
                .radius(tk.radiusSm)
                .cut(tk.cut * 0.6f)
                .build(),
            withAlpha(tk.onPrimary, 0.22f),
        )
        if (view is TextView) {
            view.setTextColor(tk.onPrimary)
            view.typeface = tk.fontDisplay
        }
    }

    private fun shapeBtnGhost(view: View, tk: Tokens) {
        install(
            view,
            ShapeDrawable.Builder()
                .noFill()
                .stroke(tk.lineStrong, tk.stroke)
                .radius(tk.radiusSm)
                .cut(tk.cut * 0.6f)
                .build(),
            tk.ripple,
        )
        if (view is TextView) view.setTextColor(tk.textSub)
    }

    private fun shapeBtnSoft(view: View, tk: Tokens) {
        install(
            view,
            ShapeDrawable.Builder()
                .fill(tk.primarySoft)
                .stroke(tk.primary, tk.stroke)
                .radius(tk.radiusSm)
                .cut(tk.cut * 0.6f)
                .build(),
            tk.ripple,
        )
        if (view is TextView) {
            view.setTextColor(tk.primary)
            view.typeface = tk.fontDisplay
        }
    }

    private fun shapeBtnDanger(view: View, tk: Tokens) {
        install(
            view,
            ShapeDrawable.Builder()
                .fill(tk.errorBg)
                .stroke(tk.error, tk.stroke)
                .radius(tk.radiusSm)
                .cut(tk.cut * 0.6f)
                .build(),
            tk.ripple,
        )
        if (view is TextView) view.setTextColor(tk.error)
    }

    private fun shapeBtnIcon(view: View, tk: Tokens) {
        install(
            view,
            ShapeDrawable.Builder()
                .fill(tk.panelAlt)
                .stroke(tk.line, tk.stroke)
                .radius(tk.radiusSm)
                .cut(tk.cut * 0.5f)
                .build(),
            tk.ripple,
        )
    }

    // ── 胶囊 ────────────────────────────────────────────────

    /**
     * 胶囊的选中 / 未选中两态。
     *
     * ⚠ 永久规则：**绝不给 background 设 backgroundTintList**。
     * v5.1 的「选中高亮消失」根因就是 tint 把实色填充 + 描边一起抹成透明。
     */
    fun shapeChip(view: View, tk: Tokens, selected: Boolean) {
        val shape = if (selected) {
            ShapeDrawable.Builder()
                .fill(tk.chipOnBg)
                .stroke(tk.chipOnBg, tk.stroke)
                .radius(tk.radiusSm)
                .cut(tk.cut * 0.5f)
                .build()
        } else {
            ShapeDrawable.Builder()
                .fill(tk.chipBg)
                .stroke(tk.line, tk.stroke)
                .radius(tk.radiusSm)
                .cut(tk.cut * 0.5f)
                .build()
        }
        install(view, shape, if (selected) withAlpha(tk.chipOnText, 0.22f) else tk.ripple)
        if (view is TextView) {
            view.setTextColor(if (selected) tk.chipOnText else tk.chipText)
            view.typeface = if (selected) tk.fontDisplay else tk.fontText
        }
    }

    /**
     * 胶囊在两态之间切换。
     *
     * 选中态直接写在 `view.tag` 的角色 id 上（CHIP / CHIP_ON），
     * 这样 [applyTo] 任何时候重跑都能得到正确结果，不依赖额外状态。
     */
    fun setChipSelected(view: View, selected: Boolean) {
        view.tag = if (selected) CHIP_ON else CHIP
        applyTo(view)
    }

    fun isChipSelected(view: View): Boolean = view.tag == CHIP_ON

    // ── 语义徽标 ────────────────────────────────────────────

    /**
     * 语义徽标（状态标签）。
     *
     * 颜色由 [R.id.tag_kind] 决定；没设 kind 时退化成中性徽标。
     * 用 [setBadgeKind] 切换语义，不要直接改 tag —— 否则 [applyTo] 重跑时颜色会丢。
     */
    private fun shapeBadge(view: View, tk: Tokens) {
        val kind = view.getTag(R.id.tag_kind) as? Int ?: Tokens.KIND_IDLE
        val fg = tk.semantic(kind)
        val bg = tk.semanticBg(kind)
        install(
            view,
            ShapeDrawable.Builder()
                .fill(bg)
                .stroke(withAlpha(fg, 0.55f), tk.stroke)
                .radius(tk.radiusSm)
                .cut(tk.cut * 0.5f)
                .build(),
            withAlpha(fg, 0.18f),
        )
        if (view is TextView) {
            view.setTextColor(fg)
            view.typeface = tk.fontDisplay
            applyFontScale(view, tk)
        }
    }

    /** 切换徽标语义（IDLE / RUNNING / OK / ERROR / WARN / INFO）。 */
    fun setBadgeKind(view: View, kind: Int) {
        view.setTag(R.id.tag_kind, kind)
        if (view.tag == BADGE) applyTo(view)
    }

    fun badgeKind(view: View): Int = view.getTag(R.id.tag_kind) as? Int ?: Tokens.KIND_IDLE

    // ── 文字 ────────────────────────────────────────────────

    private fun text(view: View, color: Int, typeface: Typeface?) {
        if (view !is TextView) return
        view.setTextColor(color)
        if (typeface != null) view.typeface = typeface
        applyFontScale(view, Tokens(view.context))
    }

    /**
     * 字号倍率换肤。
     *
     * 原始字号存在 [R.id.tag_base_size]，每次都从原始值重算，
     * 因此在 1.02 倍与 1.00 倍皮肤之间来回切换不会累积漂移
     * （v6 的实现只在 base 为 null 时记录，切回来就回不去了）。
     */
    private fun applyFontScale(tv: TextView, tk: Tokens) {
        val base = tv.getTag(R.id.tag_base_size) as? Float ?: tv.textSize.also {
            tv.setTag(R.id.tag_base_size, it)
        }
        val scale = tk.fontScale
        val target = if (scale == 1f) base else base * scale
        if (kotlin.math.abs(tv.textSize - target) > 0.5f) {
            tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, target)
        }
    }

    // ── 图标 ────────────────────────────────────────────────

    private fun tint(view: View, color: Int) {
        if (view is ImageView) view.setColorFilter(color)
        else if (view is TextView) view.setTextColor(color)
    }

    // ── 进度条 ──────────────────────────────────────────────

    private fun progress(view: View, tk: Tokens, thin: Boolean) {
        if (view !is ProgressBar) return
        val h = if (thin) tk.dpInt(3f) else tk.dpInt(6f)
        val track = ShapeDrawable.Builder()
            .fill(tk.panelDeep)
            .stroke(tk.lineDim, tk.stroke)
            .radius(h / 2f)
            .build()
        val bar = ShapeDrawable.Builder()
            .fill(tk.primary)
            .radius(h / 2f)
            .build()
        view.progressDrawable = LayerDrawable(
            arrayOf(track, ClipDrawable(bar, Gravity.START, ClipDrawable.HORIZONTAL)),
        ).apply {
            setId(0, android.R.id.background)
            setId(1, android.R.id.progress)
        }
        // 不能置 null：ProgressBar 在 isIndeterminate=true 时只画 indeterminateDrawable，
        // 为 null 就会出现「扫描中」配一条死掉的空进度条（v7.0.x 的既存缺陷）。
        view.indeterminateDrawable = ShapeDrawable.Builder()
            .fill(withAlpha(tk.primary, 0.75f))
            .radius(h / 2f)
            .build()
    }

    // ── 背景安装 ────────────────────────────────────────────

    /**
     * 把形状装到控件上，需要水波纹时包一层 [RippleDrawable]。
     *
     * 每次都从**裸形状**重新构造 RippleDrawable（裸形状存在 [R.id.tag_base_shape]），
     * 而不是「已是 RippleDrawable 就跳过」—— 否则第二次改形状（例如胶囊切换选中态）
     * 会被外层旧 Ripple 挡住，看起来像没生效。
     *
     * ⚠ 这里只换 background，**绝不碰 backgroundTintList**。
     */
    private fun install(view: View, shape: android.graphics.drawable.Drawable, rippleColor: Int) {
        view.setTag(R.id.tag_base_shape, shape)
        view.background = if (rippleColor != Color.TRANSPARENT) {
            RippleDrawable(ColorStateList.valueOf(rippleColor), shape, null)
        } else {
            shape
        }
    }

    private fun withAlpha(color: Int, alpha: Float): Int = Color.argb(
        (Color.alpha(color) * alpha).toInt().coerceIn(0, 255),
        Color.red(color),
        Color.green(color),
        Color.blue(color),
    )

    // ── 便捷：给动态创建的控件打角色 ─────────────────────────

    /** 代码生成的控件用这个打角色，语义与 XML 的 android:tag 完全一致。 */
    fun tag(view: View, role: Int) {
        view.tag = role
    }

    /** 一次性：打角色 + 上皮肤。 */
    fun tagAndApply(view: View, role: Int) {
        view.tag = role
        applyTo(view)
    }

    /** 圆角背景（给动态创建的进度条 / 徽标用）。 */
    fun pill(ctx: Context, color: Int, radiusDp: Float = 999f): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = Tokens(ctx).dp(radiusDp)
            setColor(color)
        }
}
