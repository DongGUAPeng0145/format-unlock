package com.formatunlock.app

import com.formatunlock.app.R

import android.content.ClipData
import android.content.ClipboardManager
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.formatunlock.app.ui.Anim
import com.formatunlock.app.ui.BaseActivity
import com.formatunlock.app.ui.Painter
import com.formatunlock.app.ui.RowAdapter
import com.formatunlock.app.ui.Widgets
import com.formatunlock.app.util.PresetStore

/**
 * v7.0 转换预设：把常用的「格式 + 参数」组合存下来，一键套用到转换页。
 *
 * 保存的是**转换页当前**的选择，所以入口按钮只做一件事：
 * 向主界面要 `page / formatIndex / optionIndex` 再写入 [PresetStore]。
 */
class PresetsActivity : BaseActivity() {

    override val titleText: CharSequence get() = getString(R.string.presets_title)

    private lateinit var status: TextView
    private lateinit var emptyBox: View
    private lateinit var listView: RecyclerView
    private lateinit var adapter: PresetAdapter

    override val scrollable: Boolean = false

    override fun onCreateContent(savedInstanceState: Bundle?) {
        content.addView(hintText(getString(R.string.presets_desc)))

        val actions = Widgets.row(this)
        val save = Widgets.button(this, Painter.BTN_PRIMARY, getString(R.string.presets_save), 13f, 40f) {
            saveCurrent()
        }
        save.layoutParams = LinearLayout.LayoutParams(0, tk.dpInt(40f), 1f)
        actions.addView(save)
        actions.addView(Widgets.gapH(this, 8f))
        val clear = Widgets.button(this, Painter.BTN_GHOST, getString(R.string.presets_clear), 13f, 40f) {
            confirm(getString(R.string.presets_clear), getString(R.string.presets_clear_msg)) {
                PresetStore.clear(this)
                toast(getString(R.string.presets_cleared))
                reload()
            }
        }
        clear.layoutParams = LinearLayout.LayoutParams(0, tk.dpInt(40f), 1f)
        actions.addView(clear)
        Widgets.marginVerticalDp(actions, 0f, 10f)
        content.addView(actions)

        status = Widgets.text(this, Painter.TEXT_MUTE, 12f, "", 2)
        Widgets.marginVerticalDp(status, 0f, 8f)
        content.addView(status)

        emptyBox = Widgets.text(this, Painter.TEXT_MUTE, 13f, getString(R.string.presets_empty), 3).apply {
            gravity = android.view.Gravity.CENTER
            setPadding(0, tk.dpInt(48f), 0, tk.dpInt(48f))
        }
        content.addView(emptyBox)

        listView = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@PresetsActivity)
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        adapter = PresetAdapter()
        listView.adapter = adapter
        content.addView(listView)

        reload()
    }

    private fun reload() {
        val all = PresetStore.list(this)
        adapter.replaceAll(all)
        emptyBox.visibility = if (all.isEmpty()) View.VISIBLE else View.GONE
        listView.visibility = if (all.isEmpty()) View.GONE else View.VISIBLE
        status.visibility = if (all.isEmpty()) View.GONE else View.VISIBLE
        status.text = getString(R.string.history_total_count, all.size)
    }

    // ── 保存 ────────────────────────────────────────────────

    private fun saveCurrent() {
        val host = MainActivity.instance
        if (host == null) {
            toast(getString(R.string.presets_apply_failed))
            return
        }
        val page = host.currentPageForPreset()
        if (page != com.formatunlock.app.util.Pages.IMAGE &&
            page != com.formatunlock.app.util.Pages.AUDIO &&
            page != com.formatunlock.app.util.Pages.VIDEO
        ) {
            toast(getString(R.string.presets_pick_page_first))
            return
        }
        val fmt = host.currentFormatIndex()
        val opt = host.currentOptionIndex()
        val defaultName = getString(R.string.presets_default_name, pageLabel(page), formatLabel(page, fmt))

        val input = Widgets.text(this, Painter.TEXT_BODY, 14f, defaultName, 1)
        val wrap = Widgets.column(this, 4f)
        wrap.addView(input)
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(R.string.presets_save)
            .setView(wrap)
            .setNegativeButton(R.string.common_cancel, null)
            .setPositiveButton(R.string.common_ok) { _, _ ->
                val name = input.text?.toString()?.trim().orEmpty().ifEmpty { defaultName }
                val saved = PresetStore.add(this, name, page, fmt, opt)
                toast(getString(R.string.presets_saved, saved.name))
                reload()
            }
            .show()
    }

    // ── 套用 / 删除 ─────────────────────────────────────────

    private fun applyPreset(preset: PresetStore.Preset) {
        val host = MainActivity.instance
        if (host == null) {
            toast(getString(R.string.presets_apply_failed))
            return
        }
        host.applyPreset(preset.page, preset.formatIndex, preset.optionIndex)
        toast(getString(R.string.presets_applied, preset.name))
        finish()
    }

    private fun removePreset(preset: PresetStore.Preset) {
        PresetStore.remove(this, preset.id)
        toast(getString(R.string.presets_removed))
        reload()
    }

    // ── 文案 ────────────────────────────────────────────────

    private fun pageLabel(page: Int): String = when (page) {
        com.formatunlock.app.util.Pages.IMAGE -> getString(R.string.presets_kind_image)
        com.formatunlock.app.util.Pages.AUDIO -> getString(R.string.presets_kind_audio)
        com.formatunlock.app.util.Pages.VIDEO -> getString(R.string.presets_kind_video)
        else -> getString(R.string.presets_kind_image)
    }

    private fun formatLabel(page: Int, index: Int): String = when (page) {
        com.formatunlock.app.util.Pages.IMAGE ->
            com.formatunlock.app.convert.ImageConverter.FORMATS.getOrElse(index) { "?" }
        com.formatunlock.app.util.Pages.AUDIO ->
            com.formatunlock.app.convert.MediaConverter.AUDIO_FORMATS.getOrElse(index) { "?" }
        com.formatunlock.app.util.Pages.VIDEO ->
            com.formatunlock.app.convert.MediaConverter.VIDEO_FORMATS.getOrElse(index) { "?" }
        else -> "?"
    }

    private fun optionLabel(page: Int, index: Int): String = when (page) {
        com.formatunlock.app.util.Pages.IMAGE ->
            listOf("92", "85", "75", "60").getOrElse(index) { "?" }
        com.formatunlock.app.util.Pages.AUDIO ->
            com.formatunlock.app.convert.MediaConverter.AUDIO_OPTIONS.getOrElse(index) { "?" }
        com.formatunlock.app.util.Pages.VIDEO ->
            com.formatunlock.app.convert.MediaConverter.VIDEO_OPTIONS.getOrElse(index) { "?" }
        else -> "?"
    }

    // ── 列表 ────────────────────────────────────────────────

    private inner class PresetAdapter : RowAdapter<PresetStore.Preset, PresetAdapter.Holder>() {

        inner class Holder(
            root: View,
            val name: TextView,
            val meta: TextView,
            val apply: View,
            val remove: View,
        ) : RowAdapter.RowHolder(root)

        override fun createRow(parent: ViewGroup, viewType: Int): Holder {
            val panel = Widgets.panel(this@PresetsActivity, Painter.PANEL, 12f)
            Widgets.marginVerticalDp(panel, 0f, 8f)

            val name = Widgets.text(this@PresetsActivity, Painter.TEXT_BODY, 14f, "", 1)
            panel.addView(name)

            val meta = Widgets.text(this@PresetsActivity, Painter.TEXT_MUTE, 11.5f, "", 2)
            Widgets.marginVerticalDp(meta, 4f, 8f)
            panel.addView(meta)

            val actions = Widgets.row(this@PresetsActivity)
            val apply = Widgets.button(
                this@PresetsActivity, Painter.BTN_SOFT, getString(R.string.presets_apply), 13f, 34f,
            ) {}
            apply.layoutParams = LinearLayout.LayoutParams(0, tk.dpInt(34f), 1f)
            val remove = Widgets.button(
                this@PresetsActivity, Painter.BTN_DANGER, getString(R.string.presets_remove), 13f, 34f,
            ) {}
            remove.layoutParams = LinearLayout.LayoutParams(0, tk.dpInt(34f), 1f)
            actions.addView(apply)
            actions.addView(Widgets.gapH(this@PresetsActivity, 8f))
            actions.addView(remove)
            panel.addView(actions)

            return Holder(panel, name, meta, apply, remove)
        }

        override fun bindRow(holder: Holder, item: PresetStore.Preset, position: Int) {
            holder.name.text = item.name
            holder.meta.text = buildString {
                append(pageLabel(item.page))
                append(" · ")
                append(formatLabel(item.page, item.formatIndex))
                append(" · ")
                append(optionLabel(item.page, item.optionIndex))
            }
            holder.apply.setOnClickListener { applyPreset(item) }
            holder.remove.setOnClickListener { removePreset(item) }
        }
    }
}
