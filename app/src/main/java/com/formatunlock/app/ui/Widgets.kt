package com.formatunlock.app.ui

import com.formatunlock.app.R

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView

/**
 * v7.0 组件工厂：把「圆角卡片 + 标题 + 副标题 + 图标」这类重复结构
 * 收成几个函数，页面代码只描述语义，不写尺寸与颜色。
 *
 * ## 为什么用代码生成而不是 include 布局
 *  - 组件要能被 [Painter.apply] 正确上色，就必须带 `android:tag` 角色；
 *    `include` 进来的布局无法在父布局里覆盖子 View 的 tag。
 *  - 运行时列表项（任务行、扫描结果行、输出文件行）本来就得代码创建，
 *    用 XML + findViewById 反而多一层样板。
 *
 * 所有函数返回的 View 都**已经打好角色 tag 并上过皮肤**，
 * 调用方无需再调 [Painter.apply]（递归 apply 时再跑一遍也无害，幂等）。
 */
object Widgets {

    /** 竖向线性容器（默认透明背景、零内边距）。 */
    fun column(ctx: Context, paddingDp: Float = 0f): LinearLayout =
        LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            if (paddingDp > 0f) {
                val p = Tokens(ctx).dpInt(paddingDp)
                setPadding(p, p, p, p)
            }
        }

    /** 横向线性容器。 */
    fun row(
        ctx: Context,
        paddingDp: Float = 0f,
        gravity: Int = Gravity.CENTER_VERTICAL,
    ): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        this.gravity = gravity
        if (paddingDp > 0f) {
            val p = Tokens(ctx).dpInt(paddingDp)
            setPadding(p, p, p, p)
        }
    }

    /** 给子 View 设外边距（px）。 */
    fun margin(view: View, l: Int, t: Int, r: Int, b: Int) {
        val lp = marginParams(view)
        lp.setMargins(l, t, r, b)
        view.layoutParams = lp
    }

    /**
     * 取（或造一个**类型正确**的）MarginLayoutParams。
     *
     * 之前这里直接塞裸 [ViewGroup.MarginLayoutParams]，而 LinearLayout.addView 见到
     * 非 LinearLayout.LayoutParams 会走 generateLayoutParams 转换，`weight`/`gravity`
     * 在那一跳里全部归零。现在改成让父容器自己生成，类型与父容器匹配。
     */
    private fun marginParams(view: View): ViewGroup.MarginLayoutParams {
        (view.layoutParams as? ViewGroup.MarginLayoutParams)?.let { return it }
        val cur = view.layoutParams
        val w = cur?.width ?: ViewGroup.LayoutParams.MATCH_PARENT
        val h = cur?.height ?: ViewGroup.LayoutParams.WRAP_CONTENT
        // ViewGroup.generateLayoutParams 是 protected，只能按父容器类型手工构造。
        return when (view.parent) {
            is LinearLayout -> LinearLayout.LayoutParams(w, h)
            is FrameLayout -> FrameLayout.LayoutParams(w, h)
            is RelativeLayout -> RelativeLayout.LayoutParams(w, h)
            else -> ViewGroup.MarginLayoutParams(w, h)
        }
    }

    /** 通用外边距（dp，四边相同）。 */
    fun marginDp(view: View, dp: Float) {
        val p = Tokens(view.context).dpInt(dp)
        margin(view, p, p, p, p)
    }

    /** 上下外边距（dp）。 */
    fun marginVerticalDp(view: View, top: Float, bottom: Float = top) {
        val tk = Tokens(view.context)
        val lp = marginParams(view)
        lp.topMargin = tk.dpInt(top)
        lp.bottomMargin = tk.dpInt(bottom)
        view.layoutParams = lp
    }

    /** 文字。role 为 [Painter] 的 TEXT_* 常量。 */
    fun text(
        ctx: Context,
        role: Int,
        sizeSp: Float,
        content: CharSequence = "",
        lines: Int = 0,
    ): TextView = TextView(ctx).apply {
        tag = role
        text = content
        setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, sizeSp)
        includeFontPadding = false
        if (lines > 0) {
            maxLines = lines
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        Painter.applyTo(this)
    }

    /** 等宽数字（统计 / 进度百分比）。 */
    fun num(ctx: Context, sizeSp: Float, content: CharSequence = "0", role: Int = Painter.TEXT_MONO): TextView =
        text(ctx, role, sizeSp, content)

    /** 图标（24dp vector，用 setColorFilter 上色）。 */
    fun icon(ctx: Context, resId: Int, sizeDp: Float = 20f, role: Int = Painter.ICON): ImageView =
        ImageView(ctx).apply {
            tag = role
            setImageResource(resId)
            val s = Tokens(ctx).dpInt(sizeDp)
            layoutParams = ViewGroup.LayoutParams(s, s)
            scaleType = ImageView.ScaleType.FIT_CENTER
            Painter.applyTo(this)
        }

    /** 卡片容器。 */
    fun panel(ctx: Context, role: Int = Painter.PANEL, paddingDp: Float = 14f): LinearLayout =
        column(ctx, paddingDp).apply {
            tag = role
            Painter.applyTo(this)
        }

    /** 1px 分隔线。 */
    fun divider(ctx: Context, heightDp: Float = 1f): View = View(ctx).apply {
        tag = Painter.DIVIDER
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            Tokens(ctx).dpInt(heightDp),
        )
        Painter.applyTo(this)
    }

    /** 间距占位。 */
    fun gap(ctx: Context, heightDp: Float): View = View(ctx).apply {
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            Tokens(ctx).dpInt(heightDp),
        )
    }

    /** 横向间距占位。 */
    fun gapH(ctx: Context, widthDp: Float): View = View(ctx).apply {
        layoutParams = LinearLayout.LayoutParams(
            Tokens(ctx).dpInt(widthDp),
            LinearLayout.LayoutParams.MATCH_PARENT,
        )
    }

    /** 按钮（TextView 实现，带按压反馈）。 */
    fun button(
        ctx: Context,
        role: Int,
        label: CharSequence,
        sizeSp: Float = 14f,
        heightDp: Float = 44f,
        onClick: () -> Unit,
    ): TextView = TextView(ctx).apply {
        tag = role
        text = label
        setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, sizeSp)
        includeFontPadding = false
        gravity = Gravity.CENTER
        isClickable = true
        isFocusable = true
        val h = Tokens(ctx).dpInt(heightDp)
        val px = Tokens(ctx).dpInt(16f)
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            h,
        )
        setPadding(px, 0, px, 0)
        Anim.attachPress(this)
        setOnClickListener { onClick() }
        Painter.applyTo(this)
    }

    /** 图标按钮（方形）。 */
    fun iconButton(
        ctx: Context,
        resId: Int,
        sizeDp: Float = 40f,
        iconDp: Float = 18f,
        role: Int = Painter.BTN_ICON,
        onClick: () -> Unit,
    ): LinearLayout = LinearLayout(ctx).apply {
        tag = role
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        isClickable = true
        isFocusable = true
        val s = Tokens(ctx).dpInt(sizeDp)
        layoutParams = LinearLayout.LayoutParams(s, s)
        addView(icon(ctx, resId, iconDp, Painter.ICON))
        Anim.attachPress(this)
        setOnClickListener { onClick() }
        Painter.applyTo(this)
    }

    /**
     * 胶囊选项（单选组 / 多选组都用它）。
     *
     * 选中态直接写在 `view.tag`（[Painter.CHIP] / [Painter.CHIP_ON]），
     * 所以整树重新上皮肤时状态不会丢。
     */
    fun chip(
        ctx: Context,
        label: CharSequence,
        index: Int,
        selected: Boolean = false,
        onClick: (Int) -> Unit,
    ): TextView = TextView(ctx).apply {
        tag = if (selected) Painter.CHIP_ON else Painter.CHIP
        setTag(R.id.tag_chip_index, index)
        text = label
        setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13f)
        includeFontPadding = false
        gravity = Gravity.CENTER
        isClickable = true
        isFocusable = true
        val tk = Tokens(ctx)
        setPadding(tk.dpInt(14f), tk.dpInt(8f), tk.dpInt(14f), tk.dpInt(8f))
        Anim.attachPress(this)
        setOnClickListener { onClick(index) }
        Painter.applyTo(this)
    }

    /**
     * 胶囊组：横向自动换行（[FlowLayout]）。
     * 单选：再点已选中的不取消（始终有一个选中项）。
     */
    fun chipGroup(
        ctx: Context,
        labels: List<CharSequence>,
        selectedIndex: Int,
        onSelect: (Int) -> Unit,
    ): View {
        val flow = FlowLayout(ctx)
        val chips = ArrayList<TextView>(labels.size)
        labels.forEachIndexed { i, label ->
            val c = chip(ctx, label, i, i == selectedIndex) { idx ->
                chips.forEachIndexed { j, v ->
                    Painter.setChipSelected(v, j == idx)
                }
                onSelect(idx)
            }
            chips.add(c)
            flow.addView(c)
        }
        return flow
    }

    /** 语义徽标（状态标签）。 */
    fun badge(ctx: Context, label: CharSequence, kind: Int = Tokens.KIND_IDLE): TextView =
        TextView(ctx).apply {
            tag = Painter.BADGE
            setTag(R.id.tag_kind, kind)
            text = label
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 11f)
            includeFontPadding = false
            gravity = Gravity.CENTER
            val tk = Tokens(ctx)
            setPadding(tk.dpInt(8f), tk.dpInt(3f), tk.dpInt(8f), tk.dpInt(3f))
            Painter.applyTo(this)
        }

    /** 进度条。 */
    fun progress(ctx: Context, thin: Boolean = false): android.widget.ProgressBar =
        android.widget.ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal).apply {
            tag = if (thin) Painter.PROGRESS_THIN else Painter.PROGRESS
            isIndeterminate = false
            max = 100
            progress = 0
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                Tokens(ctx).dpInt(if (thin) 3f else 6f),
            )
            Painter.applyTo(this)
        }

    /** 圆点（状态指示）。 */
    fun dot(ctx: Context, kind: Int = Tokens.KIND_IDLE, sizeDp: Float = 8f): View = View(ctx).apply {
        val s = Tokens(ctx).dpInt(sizeDp)
        layoutParams = LinearLayout.LayoutParams(s, s)
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Tokens(ctx).semantic(kind))
        }
    }

    /** 头像块：带背景色的圆角图标（统计卡 / 工具入口用）。 */
    fun iconTile(
        ctx: Context,
        resId: Int,
        tileDp: Float = 36f,
        iconDp: Float = 18f,
        bg: Int = Color.TRANSPARENT,
        role: Int = Painter.ICON_BRAND,
    ): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        val s = Tokens(ctx).dpInt(tileDp)
        layoutParams = LinearLayout.LayoutParams(s, s)
        if (bg != Color.TRANSPARENT) {
            background = Painter.pill(ctx, bg, Tokens(ctx).radiusSm / Tokens(ctx).dp(1f))
        }
        addView(icon(ctx, resId, iconDp, role))
    }
}
