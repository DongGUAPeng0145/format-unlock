package com.formatunlock.app.ui

import com.formatunlock.app.R

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

/**
 * v7.0 页面脚手架：所有 Activity 的外壳（状态栏留白、标题栏、返回键、内容区）。
 *
 * ## 为什么全用代码建视图
 * v7.0 抛弃了全部旧 XML 布局。新设计系统的形状 / 字体 / 颜色都靠
 * [Painter] 运行时按角色 tag 绘制，XML 里已经没什么可表达的了；
 * 用 [Widgets] 代码建视图能保证「所有控件都用同一套组件」，不会出现
 * 某个页面漏写一个属性导致皮肤不一致。
 *
 * ## 皮肤怎么生效
 * [Skin.applyTo] 必须在 `super.onCreate` **之前**调（`setTheme` 只影响
 * 之后 inflate / 创建的 View）。之后 [Painter.apply] 递归整树按 tag 上色。
 *
 * ## 子类要实现什么
 *  - 覆写 [titleText] / [subText] / [showBack] / [scrollable] 描述外壳；
 *  - 覆写 [onCreateContent]，往 [content] 里加视图。
 */
abstract class BaseActivity : AppCompatActivity() {

    protected val tk: Tokens by lazy { Tokens(this) }

    /** 整个页面根（背景已上色）。 */
    protected lateinit var root: LinearLayout
        private set

    /** 内容区：子类往这里 addView。 */
    protected lateinit var content: LinearLayout
        private set

    private var bodyScroll: ScrollView? = null
    private var titleView: TextView? = null
    private var subView: TextView? = null
    private var headerView: LinearLayout? = null
    private var statusSpacer: View? = null
    private var navSpacer: View? = null
    private var floatingHost: FrameLayout? = null

    /** 标题。 */
    protected open val titleText: CharSequence = ""

    /** 副标题（空则不显示）。 */
    protected open val subText: CharSequence = ""

    /** 是否显示返回键。 */
    protected open val showBack: Boolean = true

    /** 内容区是否可滚动。 */
    protected open val scrollable: Boolean = true

    /** 内容区左右内边距（dp）。 */
    protected open val contentPaddingDp: Float = 16f

    final override fun onCreate(savedInstanceState: Bundle?) {
        // setTheme 必须在 super.onCreate 之前
        Skin.applyTo(this)
        super.onCreate(savedInstanceState)
        buildScaffold()
        onCreateContent(savedInstanceState)
        Painter.apply(root)
        Anim.settleOnLayout(root)
    }

    /** 子类在这里往 [content] 加视图。 */
    protected abstract fun onCreateContent(savedInstanceState: Bundle?)

    // ── 脚手架 ──────────────────────────────────────────────

    private fun buildScaffold() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            setBackgroundColor(tk.bg)
        }

        // 状态栏留白
        statusSpacer = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
            )
        }
        root.addView(statusSpacer)

        // 标题栏
        if (titleText.isNotEmpty()) {
            headerView = buildHeader()
            root.addView(headerView)
        }

        // 内容区
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = tk.dpInt(contentPaddingDp)
            setPadding(p, p, p, p)
        }
        if (scrollable) {
            bodyScroll = ScrollView(this).apply {
                isVerticalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    0,
                    1f,
                )
                addView(
                    content,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                    ),
                )
            }
            root.addView(bodyScroll)
        } else {
            content.layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f,
            )
            root.addView(content)
        }

        // 导航栏留白
        navSpacer = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
            )
        }
        root.addView(navSpacer)

        // 悬浮层（底部操作条 / 空态）
        floatingHost = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }
        root.addView(floatingHost)

        setContentView(root)
        applyInsets()
    }

    private fun buildHeader(): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val p = tk.dpInt(16f)
            setPadding(p, tk.dpInt(10f), p, tk.dpInt(12f))
        }
        if (showBack) {
            val back = Widgets.iconButton(this, R.drawable.ic_chevron_right, 40f, 20f) { finish() }
            // 图标是向右箭头，旋转 180° 当返回键用
            (back.getChildAt(0) as? View)?.rotation = 180f
            row.addView(back)
            row.addView(Widgets.gapH(this, 8f))
        }
        val col = Widgets.column(this)
        col.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        val title = Widgets.text(this, Painter.TEXT_DISPLAY, 20f, titleText, 1)
        titleView = title
        col.addView(title)
        if (subText.isNotEmpty()) {
            val sub = Widgets.text(this, Painter.TEXT_MUTE, 12f, subText, 2)
            subView = sub
            Widgets.marginVerticalDp(sub, 3f, 0f)
            col.addView(sub)
        }
        row.addView(col)
        val wrap = Widgets.column(this)
        wrap.addView(row)
        wrap.addView(Widgets.divider(this))
        return wrap
    }

    private fun applyInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
            )
            statusSpacer?.layoutParams?.height = bars.top
            statusSpacer?.requestLayout()
            val bottom = bars.bottom
            if (bottom > 0) {
                navSpacer?.layoutParams?.height = bottom
                navSpacer?.requestLayout()
            }
            insets
        }
        ViewCompat.requestApplyInsets(root)
    }

    // ── 工具方法 ────────────────────────────────────────────

    /** 改标题（动态页面用）。 */
    protected fun setTitleText(value: CharSequence) {
        titleView?.text = value
    }

    /** 改副标题。 */
    protected fun setSubText(value: CharSequence) {
        subView?.text = value
    }

    /** 往悬浮层加东西（底部固定操作条）。 */
    protected fun addFloating(view: View) {
        floatingHost?.addView(view)
    }

    /** 短提示。 */
    protected fun toast(message: CharSequence) {
        if (message.isEmpty()) return
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    /** 长提示。 */
    protected fun longToast(message: CharSequence) {
        if (message.isEmpty()) return
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    /** 弹一个确认对话框。 */
    protected fun confirm(
        title: CharSequence,
        message: CharSequence,
        positive: CharSequence = getString(R.string.common_ok),
        onYes: () -> Unit,
    ) {
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(message)
            .setNegativeButton(R.string.common_cancel, null)
            .setPositiveButton(positive) { _, _ -> onYes() }
            .show()
    }

    /** 内容区顶部的分节标题。 */
    protected fun sectionTitle(text: CharSequence): TextView {
        val tv = Widgets.text(this, Painter.TEXT_TITLE, 13f, text, 1)
        Widgets.marginVerticalDp(tv, 6f, 8f)
        return tv
    }

    /** 内容区的一行说明文字。 */
    protected fun hintText(text: CharSequence): TextView {
        val tv = Widgets.text(this, Painter.TEXT_MUTE, 12f, text, 3)
        Widgets.marginVerticalDp(tv, 0f, 10f)
        return tv
    }

    /** 一个纵向卡片（已带内边距），返回容器。 */
    protected fun card(paddingDp: Float = 14f, role: Int = Painter.PANEL): LinearLayout {
        val panel = Widgets.panel(this, role, paddingDp)
        Widgets.marginVerticalDp(panel, 0f, 12f)
        return panel
    }
}
