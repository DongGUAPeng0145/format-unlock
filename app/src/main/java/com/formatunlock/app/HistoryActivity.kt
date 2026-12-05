package com.formatunlock.app

import com.formatunlock.app.R

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.formatunlock.app.ui.BaseActivity
import com.formatunlock.app.ui.Painter
import com.formatunlock.app.ui.RowAdapter
import com.formatunlock.app.ui.Widgets
import com.formatunlock.app.util.HistoryStore
import com.formatunlock.app.util.Pages
import java.util.Calendar
import java.util.Locale

/**
 * v7.0 任务历史：按天分组列出每一次任务的终态。
 *
 * ## 为什么没有「重新加入队列」
 * 历史只记了文件名，没有保留原始 Uri —— 时间一长 SAF 授权也未必还在，
 * 拿不到文件就没有可执行的重做入口。这里只提供统计与清空。
 */
class HistoryActivity : BaseActivity() {

    override val titleText: CharSequence get() = getString(R.string.history_title)

    override val scrollable: Boolean = false

    private lateinit var summary: TextView
    private lateinit var emptyBox: View
    private lateinit var listView: RecyclerView
    private lateinit var adapter: HistoryAdapter

    override fun onCreateContent(savedInstanceState: Bundle?) {
        content.addView(hintText(getString(R.string.history_desc)))

        summary = Widgets.text(this, Painter.TEXT_MONO, 12f, "", 2)
        Widgets.marginVerticalDp(summary, 0f, 10f)
        content.addView(summary)

        val clear = Widgets.button(this, Painter.BTN_GHOST, getString(R.string.history_clear), 13f, 36f) {
            confirm(getString(R.string.dialog_clear_title), getString(R.string.dialog_clear_msg)) {
                HistoryStore.clear(this)
                toast(getString(R.string.history_cleared))
                reload()
            }
        }
        content.addView(clear)

        emptyBox = Widgets.text(this, Painter.TEXT_MUTE, 13f, getString(R.string.history_empty), 2).apply {
            gravity = Gravity.CENTER
            setPadding(0, tk.dpInt(48f), 0, tk.dpInt(48f))
        }
        content.addView(emptyBox)

        listView = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@HistoryActivity)
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        adapter = HistoryAdapter()
        listView.adapter = adapter
        content.addView(listView)

        reload()
    }

    private fun reload() {
        val all = HistoryStore.list(this)
        val ok = all.count { it.ok }
        summary.text = getString(R.string.history_summary, ok, all.size - ok, all.size)
        summary.visibility = if (all.isEmpty()) View.GONE else View.VISIBLE

        val today = dayKey(System.currentTimeMillis())
        val yesterday = dayKey(System.currentTimeMillis() - 86_400_000L)
        val rows = ArrayList<Row>()
        var lastGroup = ""
        all.forEach { item ->
            val group = when (HistoryStore.dayKey(item.time)) {
                today -> getString(R.string.history_group_today)
                yesterday -> getString(R.string.history_group_yesterday)
                else -> getString(R.string.history_group_earlier)
            }
            if (group != lastGroup) {
                rows.add(Row.Header(group))
                lastGroup = group
            }
            rows.add(Row.Item(item))
        }

        adapter.replaceAll(rows)
        emptyBox.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
        listView.visibility = if (rows.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun dayKey(time: Long): String {
        val cal = Calendar.getInstance().apply { timeInMillis = time }
        return String.format(
            Locale.US,
            "%04d%02d%02d",
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH),
        )
    }

    private fun pageLabel(page: Int): String = when (page) {
        Pages.IMAGE -> getString(R.string.presets_kind_image)
        Pages.AUDIO -> getString(R.string.presets_kind_audio)
        Pages.VIDEO -> getString(R.string.presets_kind_video)
        Pages.OCR -> getString(R.string.tab_ocr)
        else -> getString(R.string.tab_unlock)
    }

    private fun timeLabel(time: Long): String {
        val cal = Calendar.getInstance().apply { timeInMillis = time }
        return String.format(
            Locale.US,
            "%02d:%02d",
            cal.get(Calendar.HOUR_OF_DAY),
            cal.get(Calendar.MINUTE),
        )
    }

    // ── 列表 ────────────────────────────────────────────────

    private sealed class Row {
        data class Header(val title: String) : Row()
        data class Item(val entry: HistoryStore.Item) : Row()
    }

    private inner class HistoryAdapter : RowAdapter<Row, HistoryAdapter.Holder>() {

        inner class Holder(
            root: View,
            val title: TextView,
            val sub: TextView?,
        ) : RowAdapter.RowHolder(root)

        override fun getItemViewType(position: Int): Int =
            if (items()[position] is Row.Header) 0 else 1

        override fun createRow(parent: ViewGroup, viewType: Int): Holder {
            if (viewType == 0) {
                val head = Widgets.text(this@HistoryActivity, Painter.TEXT_TITLE, 12f, "", 1)
                Widgets.marginVerticalDp(head, 12f, 6f)
                return Holder(head, head, null)
            }
            val panel = Widgets.panel(this@HistoryActivity, Painter.PANEL, 12f)
            Widgets.marginVerticalDp(panel, 0f, 8f)
            val title = Widgets.text(this@HistoryActivity, Painter.TEXT_BODY, 13f, "", 2)
            val sub = Widgets.text(this@HistoryActivity, Painter.TEXT_MUTE, 11.5f, "", 2)
            Widgets.marginVerticalDp(sub, 4f, 0f)
            panel.addView(title)
            panel.addView(sub)
            return Holder(panel, title, sub)
        }

        override fun bindRow(holder: Holder, item: Row, position: Int) {
            when (item) {
                is Row.Header -> holder.title.text = item.title
                is Row.Item -> {
                    val e = item.entry
                    holder.title.text = e.name
                    holder.sub?.text = buildString {
                        append(if (e.ok) getString(R.string.stat_ok) else getString(R.string.stat_fail))
                        append(" · ")
                        append(pageLabel(e.page))
                        if (e.outName.isNotBlank()) {
                            append(" → ")
                            append(e.outName)
                        }
                        if (e.message.isNotBlank()) {
                            append(" · ")
                            append(e.message)
                        }
                        append(" · ")
                        append(timeLabel(e.time))
                    }
                }
            }
        }
    }
}
