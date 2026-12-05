package com.formatunlock.app.ui

import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.formatunlock.app.R
import com.formatunlock.app.task.TaskHub
import com.formatunlock.app.util.LockedScanner

/**
 * 首页：**自动扫描加密歌曲** + 任务总览 + 快捷入口。
 *
 * ## 页面职责
 *  - 启动即扫：进入首页时如果还没有结果，宿主 [TabHost.requestLockedScan] 会在后台线程
 *    跑 [LockedScanner.scan]，扫完通过 [onScanFinished] 回填列表；
 *  - 结果列表支持多选（新增项默认选中），「全部解密」/「解密所选」一键入队；
 *  - 四格统计取自 [TaskHub.globalStats]；
 *  - 快捷入口跳到预设页 / 输出管理页。
 *
 * ## 为什么列表用 RecyclerView 而不是 ScrollView 套 LinearLayout
 * 扫描结果可能有上千条，全量 inflate 会明显卡顿甚至 OOM
 * （本机内存上限是硬约束）。RecyclerView 嵌在 ScrollView 里，
 * 关掉嵌套滚动并把高度设为 WRAP_CONTENT，行会被按需创建。
 */
class HomePage(host: TabHost) : TabPage(host) {

    override val titleRes: Int = R.string.nav_home

    private lateinit var scanStatus: TextView
    private lateinit var scanCount: TextView
    private lateinit var scanSize: TextView
    private lateinit var scanBar: android.widget.ProgressBar
    private lateinit var btnRescan: TextView
    private lateinit var btnDecrypt: TextView
    private lateinit var btnSelectAll: TextView
    private lateinit var emptyBox: LinearLayout
    private lateinit var listView: RecyclerView
    private lateinit var adapter: LockedAdapter

    private lateinit var statTotal: TextView
    private lateinit var statRunning: TextView
    private lateinit var statOk: TextView
    private lateinit var statFail: TextView

    private val selected = LinkedHashSet<String>()

    /**
     * 视图建好之前收到的扫描回调先存这里，等 [onCreateView] 跑完再回放。
     *
     * 宿主 `onCreate` 会在 `setContentView` 之后、ViewPager2 首次 layout 之前同步调
     * [onScanStarted] / [onScanFinished]，那时本页的 15 个 lateinit 字段都还没赋值。
     */
    private var pendingStarted: Boolean = false
    private var pendingResult: LockedScanner.Result? = null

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

        // ── 标题区 ─────────────────────────────────────────
        col.addView(Widgets.text(ctx, Painter.TEXT_DISPLAY, 26f, ctx.getString(R.string.home_title), 1))
        col.addView(hintText(ctx.getString(R.string.home_sub)))

        // ── 扫描卡 ─────────────────────────────────────────
        val scanCard = card()
        val head = Widgets.row(ctx)
        val headLeft = Widgets.column(ctx)
        headLeft.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        headLeft.addView(Widgets.text(ctx, Painter.TEXT_TITLE, 14f, ctx.getString(R.string.locked_scan_title), 1))
        scanStatus = Widgets.text(ctx, Painter.TEXT_MUTE, 12f, ctx.getString(R.string.locked_scan_hint), 2)
        Widgets.marginVerticalDp(scanStatus, 3f, 0f)
        headLeft.addView(scanStatus)
        head.addView(headLeft)
        btnRescan = Widgets.button(ctx, Painter.BTN_GHOST, ctx.getString(R.string.locked_rescan), 12f, 32f) {
            host.requestLockedScan(true)
        }
        btnRescan.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(32f))
        head.addView(btnRescan)
        scanCard.addView(head)

        scanBar = Widgets.progress(ctx, thin = true)
        Widgets.marginVerticalDp(scanBar, 10f, 0f)
        scanCard.addView(scanBar)

        val numRow = Widgets.row(ctx)
        Widgets.marginVerticalDp(numRow, 10f, 0f)
        scanCount = Widgets.num(ctx, 22f, "0", Painter.TEXT_DISPLAY)
        numRow.addView(scanCount)
        scanSize = Widgets.text(ctx, Painter.TEXT_MUTE, 12f, "", 1)
        Widgets.margin(scanSize, dp(8f), 0, 0, 0)
        numRow.addView(scanSize)
        scanCard.addView(numRow)

        // ── 操作行 ─────────────────────────────────────────
        val actRow = Widgets.row(ctx)
        Widgets.marginVerticalDp(actRow, 12f, 0f)
        btnSelectAll = Widgets.button(ctx, Painter.BTN_SOFT, ctx.getString(R.string.locked_select_all), 13f, 40f) {
            toggleSelectAll()
        }
        btnSelectAll.layoutParams = LinearLayout.LayoutParams(0, dp(40f), 1f)
        actRow.addView(btnSelectAll)
        actRow.addView(Widgets.gapH(ctx, 10f))
        btnDecrypt = Widgets.button(ctx, Painter.BTN_PRIMARY, ctx.getString(R.string.locked_decrypt_all), 13f, 40f) {
            decryptSelection()
        }
        btnDecrypt.layoutParams = LinearLayout.LayoutParams(0, dp(40f), 1.4f)
        actRow.addView(btnDecrypt)
        scanCard.addView(actRow)
        col.addView(scanCard)

        // ── 空态 ───────────────────────────────────────────
        emptyBox = Widgets.panel(ctx, Painter.PANEL_FLAT, 20f)
        emptyBox.addView(
            Widgets.text(ctx, Painter.TEXT_SUB, 14f, ctx.getString(R.string.locked_scan_empty), 1).apply {
                gravity = android.view.Gravity.CENTER
            },
        )
        val emptyHint = Widgets.text(ctx, Painter.TEXT_MUTE, 12f, ctx.getString(R.string.locked_scan_empty_hint), 3)
        emptyHint.gravity = android.view.Gravity.CENTER
        Widgets.marginVerticalDp(emptyHint, 6f, 0f)
        emptyBox.addView(emptyHint)
        Widgets.marginVerticalDp(emptyBox, 0f, 12f)
        col.addView(emptyBox)

        // ── 结果列表 ───────────────────────────────────────
        // 用局部变量而不是 this@HomePage.adapter：这里读的是刚赋值的 lateinit 字段，
        // 一旦 apply{} 被上移一行就会 UninitializedPropertyAccessException。
        val lockedAdapter = LockedAdapter { uri, checked ->
            if (checked) selected.add(uri) else selected.remove(uri)
            refreshButtons()
        }
        adapter = lockedAdapter
        listView = RecyclerView(ctx).apply {
            layoutManager = LinearLayoutManager(ctx)
            adapter = lockedAdapter
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            isNestedScrollingEnabled = false
        }
        listView.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
        Widgets.marginVerticalDp(listView, 0f, 4f)
        col.addView(listView)

        // ── 任务总览 ───────────────────────────────────────
        col.addView(sectionTitle(ctx.getString(R.string.home_stat_title)))
        val statCard = card()
        val statRow = Widgets.row(ctx)
        statTotal = statCell(statRow, ctx.getString(R.string.stat_total))
        statRunning = statCell(statRow, ctx.getString(R.string.stat_running))
        statOk = statCell(statRow, ctx.getString(R.string.stat_ok))
        statFail = statCell(statRow, ctx.getString(R.string.stat_fail))
        statCard.addView(statRow)
        col.addView(statCard)

        // ── 快捷入口 ───────────────────────────────────────
        col.addView(sectionTitle(ctx.getString(R.string.home_quick_title)))
        col.addView(quickEntry(R.drawable.ic_swap, R.string.quick_convert, R.string.quick_convert_desc) {
            host.openTool(TabPage.ToolKind.PRESETS)
        })
        col.addView(quickEntry(R.drawable.ic_folder, R.string.quick_tools, R.string.quick_tools_desc) {
            host.openTool(TabPage.ToolKind.OUTPUTS)
        })

        refreshButtons()
        replayPending()
        return scroll
    }

    /** 把视图建好之前攒下的扫描回调补播一遍。 */
    private fun replayPending() {
        if (pendingStarted) {
            pendingStarted = false
            scanBar.isIndeterminate = true
            scanStatus.text = ctx.getString(R.string.locked_scan_hint)
            btnRescan.isEnabled = false
        }
        val result = pendingResult ?: return
        pendingResult = null
        applyScanResult(result)
    }

    private fun statCell(row: LinearLayout, label: CharSequence): TextView {
        val cell = Widgets.column(ctx)
        cell.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        cell.gravity = android.view.Gravity.CENTER
        val num = Widgets.num(ctx, 20f, "0", Painter.TEXT_DISPLAY)
        num.gravity = android.view.Gravity.CENTER
        cell.addView(num)
        val lab = Widgets.text(ctx, Painter.TEXT_MUTE, 11f, label, 1)
        lab.gravity = android.view.Gravity.CENTER
        Widgets.marginVerticalDp(lab, 4f, 0f)
        cell.addView(lab)
        row.addView(cell)
        return num
    }

    private fun quickEntry(iconRes: Int, titleRes: Int, descRes: Int, onClick: () -> Unit): View {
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

    // ── 扫描回调（由宿主在主线程调） ────────────────────────

    /** 扫描开始。 */
    fun onScanStarted() {
        if (!isCreated) {
            pendingStarted = true
            return
        }
        scanBar.isIndeterminate = true
        scanStatus.text = ctx.getString(R.string.locked_scan_hint)
        btnRescan.isEnabled = false
    }

    /** 扫描进度（已检查的文件行数）。 */
    fun onScanProgress(scanned: Int) {
        if (!isCreated) return
        scanStatus.text = ctx.getString(R.string.locked_scanning, scanned)
    }

    /** 扫描结束。 */
    fun onScanFinished(result: LockedScanner.Result) {
        if (!isCreated) {
            pendingResult = result
            return
        }
        applyScanResult(result)
    }

    private fun applyScanResult(result: LockedScanner.Result) {
        scanBar.isIndeterminate = false
        btnRescan.isEnabled = true
        if (result.error != null) {
            scanStatus.text = ctx.getString(R.string.locked_scan_failed, result.error)
            adapter.replaceAll(emptyList())
            emptyBox.visibility = View.VISIBLE
            listView.visibility = View.GONE
            scanCount.text = "0"
            scanSize.text = ""
            selected.clear()
            refreshButtons()
            return
        }
        scanStatus.text = ctx.getString(
            R.string.locked_scan_done,
            result.scanned,
            formatElapsed(result.elapsedMs),
        )
        adapter.replaceAll(result.items)
        val hasItems = result.items.isNotEmpty()
        emptyBox.visibility = if (hasItems) View.GONE else View.VISIBLE
        listView.visibility = if (hasItems) View.VISIBLE else View.GONE
        scanCount.text = result.count.toString()
        scanSize.text = if (hasItems) {
            ctx.getString(R.string.locked_total_size, LockedScanner.humanSize(result.totalBytes))
        } else {
            ""
        }
        selected.clear()
        result.items.forEach { if (it.isNew) selected.add(it.uri.toString()) }
        refreshButtons()
    }

    private fun formatElapsed(ms: Long): String =
        if (ms < 1000L) "${ms}ms" else String.format(java.util.Locale.US, "%.1fs", ms / 1000f)

    // ── 交互 ────────────────────────────────────────────────

    private fun toggleSelectAll() {
        val all = adapter.items()
        if (all.isEmpty()) return
        if (selected.size == all.size) {
            selected.clear()
        } else {
            selected.clear()
            all.forEach { selected.add(it.uri.toString()) }
        }
        adapter.refresh()
        refreshButtons()
    }

    private fun decryptSelection() {
        val items = adapter.items()
        if (items.isEmpty()) {
            toast(ctx.getString(R.string.locked_scan_empty))
            return
        }
        val picked = if (selected.isEmpty()) {
            items
        } else {
            items.filter { selected.contains(it.uri.toString()) }
        }
        if (picked.isEmpty()) {
            toast(ctx.getString(R.string.locked_scan_empty))
            return
        }
        host.decryptLocked(picked.map { it.uri })
        Anim.bump(btnDecrypt)
    }

    private fun refreshButtons() {
        // 这几个字段在 onCreateView 里先后赋值；建到一半抛错时可能只到一半，
        // 逐个确认，免得「刷新按钮」本身变成二次崩溃点。
        if (!::adapter.isInitialized || !::btnSelectAll.isInitialized ||
            !::btnDecrypt.isInitialized
        ) {
            return
        }
        val total = adapter.items().size
        btnSelectAll.text = when {
            total > 0 && selected.size == total -> ctx.getString(R.string.locked_unselect_all)
            else -> ctx.getString(R.string.locked_select_all)
        }
        btnDecrypt.text = if (selected.isEmpty()) {
            ctx.getString(R.string.locked_decrypt_all)
        } else {
            ctx.getString(R.string.locked_decrypt_selected)
        }
        btnDecrypt.isEnabled = total > 0
        btnDecrypt.alpha = if (total > 0) 1f else 0.5f
    }

    override fun onShown() {
        refreshStats()
    }

    override fun refresh() {
        refreshStats()
    }

    private fun refreshStats() {
        if (!::statTotal.isInitialized) return
        val s = TaskHub.globalStats()
        setNum(statTotal, s.total)
        setNum(statRunning, s.running)
        setNum(statOk, s.ok)
        setNum(statFail, s.error)
    }

    private fun setNum(tv: TextView, value: Int) {
        val text = value.toString()
        if (tv.text.toString() == text) return
        tv.text = text
        Anim.bump(tv, 1.16f, 160L)
    }

    // ── 列表适配器 ──────────────────────────────────────────

    /** 加密音频行的视图持有者。独立成类，避免内嵌类里的 `class Holder` 冲突。 */
    private class LockedHolder(
        root: View,
        val check: TextView,
        val name: TextView,
        val meta: TextView,
        val scheme: TextView,
        val badge: TextView,
    ) : RowAdapter.RowHolder(root)

    private inner class LockedAdapter(
        private val onCheck: (String, Boolean) -> Unit,
    ) : RowAdapter<LockedScanner.Item, LockedHolder>() {

        override fun createRow(parent: ViewGroup, viewType: Int): LockedHolder {
            val row = Widgets.panel(ctx, Painter.PANEL, 12f)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = android.view.Gravity.CENTER_VERTICAL
            Widgets.marginVerticalDp(row, 0f, 8f)

            val check = Widgets.text(ctx, Painter.TEXT_ON_PRIMARY, 12f, "", 1).apply {
                gravity = android.view.Gravity.CENTER
                val s = dp(22f)
                layoutParams = LinearLayout.LayoutParams(s, s)
                tag = Painter.BTN_PRIMARY
                Painter.applyTo(this)
            }
            row.addView(check)

            val col = Widgets.column(ctx)
            col.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            Widgets.margin(col, dp(12f), 0, dp(8f), 0)
            val name = Widgets.text(ctx, Painter.TEXT_BODY, 13f, "", 1)
            col.addView(name)
            val meta = Widgets.text(ctx, Painter.TEXT_MUTE, 11f, "", 1)
            Widgets.marginVerticalDp(meta, 3f, 0f)
            col.addView(meta)
            row.addView(col)

            val right = Widgets.column(ctx)
            right.gravity = android.view.Gravity.END
            val scheme = Widgets.badge(ctx, "", Tokens.KIND_INFO)
            right.addView(scheme)
            val badge = Widgets.badge(ctx, ctx.getString(R.string.locked_new_badge), Tokens.KIND_WARN)
            Widgets.marginVerticalDp(badge, 4f, 0f)
            right.addView(badge)
            row.addView(right)

            row.isClickable = true
            row.isFocusable = true
            Anim.attachPress(row)
            row.setOnClickListener {
                val uri = row.getTag(R.id.tag_payload) as? String ?: return@setOnClickListener
                val now = !selected.contains(uri)
                if (now) selected.add(uri) else selected.remove(uri)
                applyCheck(check, now)
                onCheck(uri, now)
            }
            return LockedHolder(row, check, name, meta, scheme, badge)
        }

        override fun bindRow(holder: LockedHolder, item: LockedScanner.Item, position: Int) {
            holder.name.text = item.name
            holder.meta.text = "${LockedScanner.humanSize(item.size)}  ·  ${item.folder}"
            holder.scheme.text = schemeLabel(item.scheme)
            holder.badge.visibility = if (item.isNew) View.VISIBLE else View.GONE
            holder.root.setTag(R.id.tag_payload, item.uri.toString())
            applyCheck(holder.check, selected.contains(item.uri.toString()))
        }

        private fun applyCheck(check: TextView, checked: Boolean) {
            check.text = if (checked) "✓" else ""
            check.alpha = if (checked) 1f else 0.45f
        }

        private fun schemeLabel(scheme: LockedScanner.Scheme): String = when (scheme) {
            LockedScanner.Scheme.NCM -> ctx.getString(R.string.locked_scheme_ncm)
            LockedScanner.Scheme.KGM -> ctx.getString(R.string.locked_scheme_kgm)
            LockedScanner.Scheme.VPR -> ctx.getString(R.string.locked_scheme_vpr)
            LockedScanner.Scheme.QMC -> ctx.getString(R.string.locked_scheme_qmc)
            LockedScanner.Scheme.UNKNOWN -> ctx.getString(R.string.locked_scheme_unknown)
        }
    }
}
