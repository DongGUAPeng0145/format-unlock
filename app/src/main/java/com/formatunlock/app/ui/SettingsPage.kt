package com.formatunlock.app.ui

import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.formatunlock.app.R
import com.formatunlock.app.util.OutputSink
import com.formatunlock.app.util.Prefs

/**
 * 设置页：六套皮肤切换 + 输出目录 + 并发线程 + 自动扫描开关 + 关于。
 *
 * ## 换肤怎么生效
 * 点皮肤卡 → [Skin.set] 写进 SP → [TabHost.requestSkinChange] 让宿主 Activity
 * `recreate()`。设置页本身**不** recreate，避免「recreate 自己 → onResume 再检测
 * → 再 recreate」的死循环（v6 的 ThemeActivity 踩过这个坑）。
 *
 * ## 皮肤卡上的预览
 * 每张卡左侧画四个色块（主色 / 强调 / 面板 / 背景），直接取 [Skin.swatch]，
 * 不依赖当前主题，所以即使当前是深色皮肤也能看到浅色皮肤的预览。
 */
class SettingsPage(host: TabHost) : TabPage(host) {

    override val titleRes: Int = R.string.nav_settings

    private lateinit var dirLabel: TextView
    private lateinit var threadsNum: TextView
    private lateinit var autoScanSwitch: TextView
    private lateinit var minSizeLabel: TextView
    private val skinCards = ArrayList<LinearLayout>()
    private val skinMarks = ArrayList<TextView>()

    override fun onCreateView(parent: ViewGroup): View {
        val scroll = android.widget.ScrollView(ctx).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val col = Widgets.column(ctx, 16f)
        scroll.addView(
            col,
            android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
            ),
        )

        col.addView(Widgets.text(ctx, Painter.TEXT_DISPLAY, 26f, ctx.getString(R.string.set_title), 1))
        col.addView(hintText(ctx.getString(R.string.set_sub)))

        // ── 皮肤 ───────────────────────────────────────────
        col.addView(sectionTitle(ctx.getString(R.string.skin_section_title)))
        col.addView(hintText(ctx.getString(R.string.skin_section_desc)))
        val skinWrap = Widgets.column(ctx)
        skinCards.clear()
        skinMarks.clear()
        Skin.all().forEach { skin ->
            val cardView = skinCard(skin)
            skinCards.add(cardView)
            skinWrap.addView(cardView)
        }
        col.addView(skinWrap)

        // ── 输出目录 ───────────────────────────────────────
        col.addView(sectionTitle(ctx.getString(R.string.set_output_title)))
        val dirCard = card()
        dirCard.addView(Widgets.text(ctx, Painter.TEXT_MUTE, 12f, ctx.getString(R.string.set_output_desc), 2))
        dirLabel = Widgets.text(ctx, Painter.TEXT_BODY, 13f, "", 2)
        Widgets.marginVerticalDp(dirLabel, 8f, 10f)
        dirCard.addView(dirLabel)
        val dirRow = Widgets.row(ctx)
        val btnPick = Widgets.button(ctx, Painter.BTN_SOFT, ctx.getString(R.string.choose_dir), 13f, 40f) {
            host.pickOutputDir()
        }
        btnPick.layoutParams = LinearLayout.LayoutParams(0, dp(40f), 1f)
        dirRow.addView(btnPick)
        dirRow.addView(Widgets.gapH(ctx, 10f))
        val btnReset = Widgets.button(ctx, Painter.BTN_GHOST, ctx.getString(R.string.reset_dir), 13f, 40f) {
            host.resetOutputDir()
        }
        btnReset.layoutParams = LinearLayout.LayoutParams(0, dp(40f), 1f)
        dirRow.addView(btnReset)
        dirCard.addView(dirRow)
        col.addView(dirCard)

        // ── 并发线程 ───────────────────────────────────────
        col.addView(sectionTitle(ctx.getString(R.string.set_threads_title)))
        val thCard = card()
        thCard.addView(
            Widgets.text(
                ctx, Painter.TEXT_MUTE, 12f,
                ctx.getString(R.string.set_threads_desc, Prefs.maxConcurrency()), 2,
            ),
        )
        val thRow = Widgets.row(ctx)
        Widgets.marginVerticalDp(thRow, 10f, 0f)
        val minus = Widgets.iconButton(ctx, R.drawable.ic_minus, 40f, 18f) { stepThreads(-1) }
        thRow.addView(minus)
        val numWrap = Widgets.column(ctx)
        numWrap.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        numWrap.gravity = android.view.Gravity.CENTER
        threadsNum = Widgets.num(ctx, 24f, "0", Painter.TEXT_DISPLAY)
        threadsNum.gravity = android.view.Gravity.CENTER
        numWrap.addView(threadsNum)
        thRow.addView(numWrap)
        val plus = Widgets.iconButton(ctx, R.drawable.ic_plus, 40f, 18f) { stepThreads(1) }
        thRow.addView(plus)
        thCard.addView(thRow)
        col.addView(thCard)

        // ── 自动扫描 ───────────────────────────────────────
        col.addView(sectionTitle(ctx.getString(R.string.locked_scan_title)))
        val scanCard = card()
        val autoRow = Widgets.row(ctx)
        val autoCol = Widgets.column(ctx)
        autoCol.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        autoCol.addView(Widgets.text(ctx, Painter.TEXT_TITLE, 13f, ctx.getString(R.string.locked_auto_scan), 1))
        val autoDesc = Widgets.text(ctx, Painter.TEXT_MUTE, 12f, ctx.getString(R.string.locked_auto_scan_desc), 2)
        Widgets.marginVerticalDp(autoDesc, 3f, 0f)
        autoCol.addView(autoDesc)
        autoRow.addView(autoCol)
        autoScanSwitch = Widgets.button(ctx, Painter.BTN_SOFT, "", 12f, 34f) {
            val now = !Prefs.autoScanLocked(ctx)
            Prefs.setAutoScanLocked(ctx, now)
            refreshAutoScan()
            Anim.bump(autoScanSwitch)
        }
        autoScanSwitch.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(34f))
        autoRow.addView(autoScanSwitch)
        scanCard.addView(autoRow)

        minSizeLabel = Widgets.text(ctx, Painter.TEXT_MUTE, 12f, "", 2)
        Widgets.marginVerticalDp(minSizeLabel, 12f, 8f)
        scanCard.addView(minSizeLabel)
        val sizeRow = Widgets.row(ctx)
        listOf(0, 16, 128, 512).forEach { kb ->
            val chip = Widgets.chip(ctx, if (kb == 0) "0" else "$kb", kb) {
                Prefs.setScanMinSizeKb(ctx, kb)
                refreshMinSize()
            }
            sizeRow.addView(chip)
        }
        scanCard.addView(sizeRow)
        col.addView(scanCard)

        // ── 关于 ───────────────────────────────────────────
        col.addView(sectionTitle(ctx.getString(R.string.set_about_title)))
        col.addView(
            entry(R.drawable.ic_file, R.string.set_licenses, R.string.set_licenses_desc) {
                host.openTool(TabPage.ToolKind.LICENSES)
            },
        )
        val version = Widgets.text(ctx, Painter.TEXT_MUTE, 12f, versionText(), 2)
        Widgets.marginVerticalDp(version, 4f, 16f)
        col.addView(version)

        refreshDir()
        refreshThreads()
        refreshAutoScan()
        refreshMinSize()
        markCurrentSkin()
        return scroll
    }

    // ── 皮肤卡 ──────────────────────────────────────────────

    private fun skinCard(skin: Skin): LinearLayout {
        val panel = Widgets.panel(ctx, Painter.PANEL, 14f)
        panel.orientation = LinearLayout.HORIZONTAL
        panel.gravity = android.view.Gravity.CENTER_VERTICAL
        panel.isClickable = true
        panel.isFocusable = true
        panel.setTag(R.id.tag_theme_id, skin.id)

        // 色块预览（不跟随当前主题）
        val swatches = Widgets.row(ctx)
        skin.swatch.forEach { c ->
            val block = View(ctx)
            val s = dp(22f)
            block.layoutParams = LinearLayout.LayoutParams(s, s)
            block.background = Painter.pill(ctx, c, 5f)
            Widgets.margin(block, 0, 0, dp(4f), 0)
            swatches.addView(block)
        }
        panel.addView(swatches)

        val col = Widgets.column(ctx)
        col.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        Widgets.margin(col, dp(12f), 0, 0, 0)
        col.addView(Widgets.text(ctx, Painter.TEXT_TITLE, 14f, ctx.getString(skin.titleRes), 1))
        val d = Widgets.text(ctx, Painter.TEXT_MUTE, 12f, ctx.getString(skin.descRes), 2)
        Widgets.marginVerticalDp(d, 3f, 0f)
        col.addView(d)
        panel.addView(col)

        val mark = Widgets.badge(ctx, ctx.getString(R.string.skin_current), Tokens.KIND_OK)
        skinMarks.add(mark)
        panel.addView(mark)

        Anim.attachPress(panel)
        panel.setOnClickListener {
            val current = Skin.current(ctx)
            if (current.id == skin.id) return@setOnClickListener
            Skin.set(ctx, skin)
            host.requestSkinChange()
        }
        Widgets.marginVerticalDp(panel, 0f, 10f)
        return panel
    }

    private fun markCurrentSkin() {
        val current = Skin.current(ctx).id
        skinCards.forEachIndexed { i, card ->
            val id = card.getTag(R.id.tag_theme_id) as? String
            skinMarks.getOrNull(i)?.visibility = if (id == current) View.VISIBLE else View.INVISIBLE
            card.alpha = if (id == current) 1f else 0.92f
        }
    }

    // ── 各项刷新 ────────────────────────────────────────────

    fun refreshDir() {
        if (!::dirLabel.isInitialized) return
        dirLabel.text = OutputSink.dirLabel(ctx)
    }

    private fun refreshThreads() {
        if (!::threadsNum.isInitialized) return
        threadsNum.text = Prefs.concurrency(ctx).toString()
    }

    private fun stepThreads(delta: Int) {
        val next = (Prefs.concurrency(ctx) + delta).coerceIn(1, Prefs.maxConcurrency())
        if (next == Prefs.concurrency(ctx)) return
        Prefs.setConcurrency(ctx, next)
        com.formatunlock.app.task.TaskHub.refreshPool(ctx)
        refreshThreads()
        Anim.bump(threadsNum, 1.25f, 200L)
        toast(ctx.getString(R.string.threads_set, next))
    }

    private fun refreshAutoScan() {
        if (!::autoScanSwitch.isInitialized) return
        val on = Prefs.autoScanLocked(ctx)
        autoScanSwitch.text = if (on) ctx.getString(R.string.dialog_yes) else ctx.getString(R.string.dialog_no)
        autoScanSwitch.tag = if (on) Painter.BTN_PRIMARY else Painter.BTN_SOFT
        Painter.applyTo(autoScanSwitch)
    }

    private fun refreshMinSize() {
        if (!::minSizeLabel.isInitialized) return
        minSizeLabel.text = ctx.getString(R.string.locked_min_size, Prefs.scanMinSizeKb(ctx))
    }

    private fun versionText(): String {
        val v = runCatching {
            ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName
        }.getOrNull() ?: "?"
        return ctx.getString(R.string.set_version, v)
    }

    private fun entry(iconRes: Int, titleRes: Int, descRes: Int, onClick: () -> Unit): View {
        val panel = Widgets.panel(ctx, Painter.PANEL, 14f)
        panel.orientation = LinearLayout.HORIZONTAL
        panel.gravity = android.view.Gravity.CENTER_VERTICAL
        panel.isClickable = true
        panel.isFocusable = true
        panel.addView(Widgets.iconTile(ctx, iconRes, 40f, 20f, tk.primarySoft))
        val col = Widgets.column(ctx)
        col.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        Widgets.margin(col, dp(12f), 0, 0, 0)
        col.addView(Widgets.text(ctx, Painter.TEXT_TITLE, 14f, ctx.getString(titleRes), 1))
        val d = Widgets.text(ctx, Painter.TEXT_MUTE, 12f, ctx.getString(descRes), 2)
        Widgets.marginVerticalDp(d, 3f, 0f)
        col.addView(d)
        panel.addView(col)
        panel.addView(Widgets.icon(ctx, R.drawable.ic_chevron_right, 18f, Painter.ICON))
        Anim.attachPress(panel)
        panel.setOnClickListener { onClick() }
        Widgets.marginVerticalDp(panel, 0f, 10f)
        return panel
    }

    override fun onShown() {
        refreshDir()
        refreshThreads()
        markCurrentSkin()
    }
}
