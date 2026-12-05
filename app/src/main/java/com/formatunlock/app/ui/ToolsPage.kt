package com.formatunlock.app.ui

import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import com.formatunlock.app.R

/**
 * 工具页：八个人口（文件扫描 / 输出管理 / 转换预设 / 任务历史 /
 * 媒体信息 / 哈希校验 / 重复检测 / 开源许可）。
 *
 * 全部一级可见、点一下就进对应的 [BaseActivity] 子页；工具页本身只做导航，
 * 不承载业务状态。
 */
class ToolsPage(host: TabHost) : TabPage(host) {

    override val titleRes: Int = R.string.nav_tools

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

        col.addView(Widgets.text(ctx, Painter.TEXT_DISPLAY, 26f, ctx.getString(R.string.tools_title), 1))
        col.addView(hintText(ctx.getString(R.string.tools_sub)))

        col.addView(
            entry(R.drawable.ic_scan_doc, R.string.scan_title, R.string.scan_desc, TabPage.ToolKind.SCAN),
        )
        col.addView(
            entry(R.drawable.ic_folder_open, R.string.outputs_title, R.string.outputs_desc, TabPage.ToolKind.OUTPUTS),
        )
        col.addView(
            entry(R.drawable.ic_sort, R.string.presets_title, R.string.presets_desc, TabPage.ToolKind.PRESETS),
        )
        col.addView(
            entry(R.drawable.ic_clock, R.string.history_title, R.string.history_desc, TabPage.ToolKind.HISTORY),
        )
        col.addView(
            entry(R.drawable.ic_info, R.string.info_title, R.string.info_desc, TabPage.ToolKind.INFO),
        )
        col.addView(
            entry(R.drawable.ic_hash, R.string.hash_title, R.string.hash_desc, TabPage.ToolKind.HASH),
        )
        col.addView(
            entry(R.drawable.ic_duplicate, R.string.dup_title, R.string.dup_desc, TabPage.ToolKind.DUPLICATE),
        )
        col.addView(
            entry(R.drawable.ic_file, R.string.licenses_title, R.string.licenses_intro, TabPage.ToolKind.LICENSES),
        )
        return scroll
    }

    private fun entry(iconRes: Int, titleRes: Int, descRes: Int, kind: TabPage.ToolKind): View {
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
        panel.setOnClickListener { host.openTool(kind) }
        Widgets.marginVerticalDp(panel, 0f, 10f)
        return panel
    }
}
