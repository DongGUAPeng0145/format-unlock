package com.formatunlock.app

import com.formatunlock.app.R

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.formatunlock.app.ui.Anim
import com.formatunlock.app.ui.BaseActivity
import com.formatunlock.app.ui.Painter
import com.formatunlock.app.ui.RowAdapter
import com.formatunlock.app.ui.Widgets
import com.formatunlock.app.util.OutputRegistry
import com.formatunlock.app.util.Pages

/**
 * v7.0 输出文件管理：本次运行生成的文件，可打开 / 分享 / 重命名 / 删除。
 *
 * ## 为什么重命名要换 Uri
 * SAF 的 `DocumentsContract.renameDocument` 会返回**新的** document uri，
 * 旧 uri 立即失效。所以这里用 [OutputRegistry.replaceUri] 连 uri 一起换掉，
 * 只改显示名会让列表里的条目打不开。
 */
class OutputsActivity : BaseActivity() {

    override val titleText: CharSequence get() = getString(R.string.outputs_title)

    private lateinit var status: TextView
    private lateinit var emptyBox: View
    private lateinit var listView: RecyclerView
    private lateinit var adapter: OutputAdapter

    override val scrollable: Boolean = false

    override fun onCreateContent(savedInstanceState: Bundle?) {
        content.addView(hintText(getString(R.string.outputs_desc)))

        status = Widgets.text(this, Painter.TEXT_MONO, 12f, "", 2)
        Widgets.marginVerticalDp(status, 0f, 10f)
        content.addView(status)

        emptyBox = Widgets.text(this, Painter.TEXT_MUTE, 13f, getString(R.string.outputs_empty), 2).apply {
            gravity = android.view.Gravity.CENTER
            setPadding(0, tk.dpInt(48f), 0, tk.dpInt(48f))
        }
        content.addView(emptyBox)

        listView = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@OutputsActivity)
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        adapter = OutputAdapter()
        listView.adapter = adapter
        content.addView(listView)

        reload()
    }

    private fun reload() {
        val all = OutputRegistry.list(this)
        adapter.replaceAll(all)
        status.text = getString(R.string.outputs_count, all.size, OutputRegistry.humanSize(all.sumOf { it.size }))
        status.visibility = if (all.isEmpty()) View.GONE else View.VISIBLE
        emptyBox.visibility = if (all.isEmpty()) View.VISIBLE else View.GONE
        listView.visibility = if (all.isEmpty()) View.GONE else View.VISIBLE
    }

    // ── 操作 ────────────────────────────────────────────────

    private fun openEntry(entry: OutputRegistry.Entry) {
        val uri = runCatching { Uri.parse(entry.uri) }.getOrNull() ?: return
        val mime = contentResolver.getType(uri) ?: "*/*"
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { startActivity(intent) }
            .onFailure { toast(getString(R.string.outputs_open_failed)) }
    }

    private fun shareEntry(entry: OutputRegistry.Entry) {
        val uri = runCatching { Uri.parse(entry.uri) }.getOrNull() ?: return
        val mime = contentResolver.getType(uri) ?: "*/*"
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { startActivity(Intent.createChooser(intent, entry.name)) }
            .onFailure { toast(getString(R.string.outputs_open_failed)) }
    }

    private fun renameEntry(entry: OutputRegistry.Entry) {
        val input = Widgets.text(this, Painter.TEXT_BODY, 14f, entry.name, 1)
        val wrap = Widgets.column(this, 4f)
        wrap.addView(input)
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(R.string.outputs_rename_title)
            .setView(wrap)
            .setNegativeButton(R.string.common_cancel, null)
            .setPositiveButton(R.string.common_ok) { _, _ ->
                val want = input.text?.toString()?.trim().orEmpty()
                if (want.isEmpty() || want == entry.name) return@setPositiveButton
                doRename(entry, want)
            }
            .show()
    }

    private fun doRename(entry: OutputRegistry.Entry, want: String) {
        val uri = runCatching { Uri.parse(entry.uri) }.getOrNull() ?: return
        val renamed = runCatching {
            android.provider.DocumentsContract.renameDocument(contentResolver, uri, want)
        }.getOrNull()
        if (renamed != null) {
            OutputRegistry.replaceUri(this, entry.uri, renamed.toString(), want)
        } else {
            // MediaStore / 非 SAF 文件只能改登记表显示名
            OutputRegistry.rename(this, entry.uri, want)
        }
        toast(getString(R.string.outputs_renamed, want))
        reload()
    }

    private fun deleteEntry(entry: OutputRegistry.Entry) {
        confirm(getString(R.string.outputs_delete_confirm), getString(R.string.outputs_delete_msg, entry.name)) {
            val uri = runCatching { Uri.parse(entry.uri) }.getOrNull() ?: return@confirm
            val ok = runCatching {
                android.provider.DocumentsContract.deleteDocument(contentResolver, uri)
            }.getOrElse {
                runCatching { contentResolver.delete(uri, null, null) > 0 }.getOrDefault(false)
            }
            if (ok) {
                OutputRegistry.remove(this, entry.uri)
                toast(getString(R.string.outputs_deleted))
            } else {
                toast(getString(R.string.outputs_open_failed))
            }
            reload()
        }
    }

    // ── 列表 ────────────────────────────────────────────────

    private inner class OutputAdapter : RowAdapter<OutputRegistry.Entry, OutputAdapter.Holder>() {

        inner class Holder(
            root: View,
            val name: TextView,
            val meta: TextView,
            val open: View,
            val share: View,
            val rename: View,
            val delete: View,
        ) : RowAdapter.RowHolder(root)

        override fun createRow(parent: ViewGroup, viewType: Int): Holder {
            val panel = Widgets.panel(this@OutputsActivity, Painter.PANEL, 12f)
            Widgets.marginVerticalDp(panel, 0f, 8f)

            val name = Widgets.text(this@OutputsActivity, Painter.TEXT_BODY, 13f, "", 2)
            panel.addView(name)

            val meta = Widgets.text(this@OutputsActivity, Painter.TEXT_MUTE, 11.5f, "", 2)
            Widgets.marginVerticalDp(meta, 4f, 8f)
            panel.addView(meta)

            val actions = Widgets.row(this@OutputsActivity)
            // iconButton 的 onClick 必填；真正的点击处理在 bindRow 里按当前条目绑定，
            // 这里传空实现只是为了让 createRow 能返回可复用的行。
            val open = Widgets.iconButton(this@OutputsActivity, R.drawable.ic_play, 36f, 17f) {}
            val share = Widgets.iconButton(this@OutputsActivity, R.drawable.ic_download, 36f, 17f) {}
            val rename = Widgets.iconButton(this@OutputsActivity, R.drawable.ic_sort, 36f, 17f) {}
            val delete = Widgets.iconButton(this@OutputsActivity, R.drawable.ic_delete, 36f, 17f, Painter.BTN_DANGER) {}
            actions.addView(open)
            actions.addView(Widgets.gapH(this@OutputsActivity, 8f))
            actions.addView(share)
            actions.addView(Widgets.gapH(this@OutputsActivity, 8f))
            actions.addView(rename)
            actions.addView(Widgets.gapH(this@OutputsActivity, 8f))
            actions.addView(delete)
            panel.addView(actions)

            return Holder(panel, name, meta, open, share, rename, delete)
        }

        override fun bindRow(holder: Holder, item: OutputRegistry.Entry, position: Int) {
            holder.name.text = item.name
            holder.meta.text = buildString {
                append(OutputRegistry.humanSize(item.size))
                append(" · ")
                append(pageLabel(item.page))
                append(" · ")
                append(timeLabel(item.time))
            }
            holder.open.setOnClickListener { openEntry(item) }
            holder.share.setOnClickListener { shareEntry(item) }
            holder.rename.setOnClickListener { renameEntry(item) }
            holder.delete.setOnClickListener { deleteEntry(item) }
        }
    }

    private fun pageLabel(page: Int): String = when (page) {
        Pages.IMAGE -> getString(R.string.presets_kind_image)
        Pages.AUDIO -> getString(R.string.presets_kind_audio)
        Pages.VIDEO -> getString(R.string.presets_kind_video)
        Pages.OCR -> getString(R.string.tab_ocr)
        else -> getString(R.string.tab_unlock)
    }

    private fun timeLabel(time: Long): String {
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = time }
        return String.format(
            java.util.Locale.US,
            "%02d-%02d %02d:%02d",
            cal.get(java.util.Calendar.MONTH) + 1,
            cal.get(java.util.Calendar.DAY_OF_MONTH),
            cal.get(java.util.Calendar.HOUR_OF_DAY),
            cal.get(java.util.Calendar.MINUTE),
        )
    }
}
