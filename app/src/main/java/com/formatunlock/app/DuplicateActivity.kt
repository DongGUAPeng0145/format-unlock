package com.formatunlock.app

import com.formatunlock.app.R

import android.Manifest
import android.content.ContentUris
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.formatunlock.app.ui.Anim
import com.formatunlock.app.ui.BaseActivity
import com.formatunlock.app.ui.Painter
import com.formatunlock.app.ui.RowAdapter
import com.formatunlock.app.ui.Widgets
import com.formatunlock.app.util.HashUtil
import com.formatunlock.app.util.OutputRegistry
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * v7.0 重复文件检测：大小 → 头尾指纹 → 全量哈希三级筛选。
 *
 * ## 为什么必须三级
 * - 只按大小：会把「恰好同体积的不同文件」全报出来，误报率高；
 * - 直接全量哈希：要把整个媒体库都读一遍，I/O 直接跑满；
 * 所以先用零成本的 `groupBy(size)` 把候选压到很少，再逐级加码。
 *
 * ## 默认保留哪一份
 * 每组保留**修改时间最新**的一份，其余默认勾选 —— 用户大概率想要删旧的。
 */
class DuplicateActivity : BaseActivity() {

    override val titleText: CharSequence get() = getString(R.string.dup_title)

    override val scrollable: Boolean = false

    private lateinit var status: TextView
    private lateinit var btnStart: TextView
    private lateinit var btnDelete: TextView
    private lateinit var bar: ProgressBar
    private lateinit var emptyBox: View
    private lateinit var listView: RecyclerView
    private lateinit var adapter: DupAdapter

    private val groups = ArrayList<Group>()
    private val picked = LinkedHashSet<String>()
    private val running = AtomicBoolean(false)
    private val scanned = AtomicInteger(0)

    /** 0 全部 / 1 图片 / 2 音频 / 3 视频 */
    private var type = 0

    private val permLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
            if (granted.values.any { it }) {
                startScan()
            } else {
                status.text = getString(R.string.scan_permission_needed)
                btnStart.text = getString(R.string.scan_grant)
            }
        }

    private data class Item(val uri: Uri, val name: String, val size: Long, val time: Long)

    private data class Group(
        val hash: String,
        val size: Long,
        val files: MutableList<Item>,
    ) {
        val wasted: Long get() = size * (files.size - 1).coerceAtLeast(0)
    }

    override fun onCreateContent(savedInstanceState: Bundle?) {
        content.addView(hintText(getString(R.string.dup_desc)))

        val typeCard = card(12f)
        typeCard.addView(sectionTitle(getString(R.string.output_format)))
        val typeLabels = listOf(
            getString(R.string.dup_type_all),
            getString(R.string.dup_type_image),
            getString(R.string.dup_type_audio),
            getString(R.string.dup_type_video),
        )
        typeCard.addView(Widgets.chipGroup(this, typeLabels, type) { idx -> type = idx })
        content.addView(typeCard)

        btnStart = Widgets.button(this, Painter.BTN_PRIMARY, getString(R.string.dup_scan), 14f, 44f) {
            if (running.get()) return@button
            if (!hasMediaPermission()) {
                permLauncher.launch(requiredPermissions())
                return@button
            }
            startScan()
        }
        Widgets.marginVerticalDp(btnStart, 0f, 10f)
        content.addView(btnStart)

        status = Widgets.text(this, Painter.TEXT_MONO, 12f, getString(R.string.dup_none), 2)
        content.addView(status)

        bar = Widgets.progress(this, thin = true)
        Widgets.marginVerticalDp(bar, 6f, 10f)
        bar.visibility = View.GONE
        content.addView(bar)

        emptyBox = Widgets.text(this, Painter.TEXT_MUTE, 13f, getString(R.string.dup_none), 2).apply {
            gravity = Gravity.CENTER
            setPadding(0, tk.dpInt(40f), 0, tk.dpInt(40f))
        }
        content.addView(emptyBox)

        listView = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@DuplicateActivity)
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        adapter = DupAdapter()
        listView.adapter = adapter
        content.addView(listView)

        // 底部固定：删除所选
        btnDelete = Widgets.button(this, Painter.BTN_DANGER, getString(R.string.dup_delete_selected, 0), 14f, 46f) {
            confirmDelete()
        }
        val host = Widgets.column(this, 12f)
        host.setBackgroundColor(tk.bg)
        host.addView(btnDelete)
        addFloating(host)

        refreshDelete()
        refreshEmpty()
    }

    override fun onDestroy() {
        running.set(false)
        super.onDestroy()
    }

    // ── 扫描 ────────────────────────────────────────────────

    private fun startScan() {
        groups.clear()
        picked.clear()
        adapter.replaceAll(emptyList())
        refreshDelete()
        refreshEmpty()

        running.set(true)
        scanned.set(0)
        btnStart.isEnabled = false
        btnStart.alpha = 0.5f
        status.text = getString(R.string.dup_scanning)
        bar.visibility = View.VISIBLE
        bar.isIndeterminate = true

        Thread({
            val found = runCatching { detect() }.getOrDefault(emptyList())
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                running.set(false)
                btnStart.isEnabled = true
                btnStart.alpha = 1f
                bar.visibility = View.GONE

                groups.clear()
                groups.addAll(found)
                groups.sortByDescending { it.wasted }

                // 每组保留最新的一份，其余默认勾选
                picked.clear()
                groups.forEach { g ->
                    g.files.sortedByDescending { it.time }.drop(1)
                        .forEach { picked.add(it.uri.toString()) }
                }

                adapter.replaceAll(buildRows())
                status.text = if (found.isEmpty()) {
                    getString(R.string.dup_none)
                } else {
                    getString(
                        R.string.dup_done,
                        found.size,
                        OutputRegistry.humanSize(found.sumOf { it.wasted }),
                    )
                }
                refreshEmpty()
                refreshDelete()
                Anim.bump(status, 1.06f, 180L)
            }
        }, "dup").apply { isDaemon = true }.start()
    }

    private fun detect(): List<Group> {
        val all = ArrayList<Item>()
        val minBytes = 0L
        if (type == 0 || type == 2) {
            query(all, MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, minBytes)
        }
        if (type == 0 || type == 1) {
            query(all, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, minBytes)
        }
        if (type == 0 || type == 3) {
            query(all, MediaStore.Video.Media.EXTERNAL_CONTENT_URI, minBytes)
        }
        if (all.isEmpty()) return emptyList()

        // ① 按大小分桶
        val bySize = all.groupBy { it.size }.filterValues { it.size > 1 }
        if (bySize.isEmpty()) return emptyList()

        // ② 头尾指纹
        val byQuick = HashMap<String, MutableList<Item>>()
        val sizeTotal = bySize.values.sumOf { it.size }
        var cursor = 0
        bySize.values.forEach { bucket ->
            bucket.forEach { item ->
                if (!running.get()) return emptyList()
                val fp = HashUtil.quickFingerprint(applicationContext, item.uri, item.size)
                byQuick.getOrPut(fp) { ArrayList() }.add(item)
                cursor++
                if (cursor % 8 == 0) {
                    val done = cursor
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) {
                            status.text = getString(R.string.dup_stage_quick, done, sizeTotal)
                        }
                    }
                }
            }
        }

        // ③ 全量哈希（只对指纹仍重复的桶）
        val candidates = byQuick.values.filter { it.size > 1 }
        if (candidates.isEmpty()) return emptyList()
        val hashTotal = candidates.sumOf { it.size }
        var hashed = 0
        val byHash = HashMap<String, MutableList<Item>>()
        candidates.forEach { bucket ->
            bucket.forEach { item ->
                if (!running.get()) return emptyList()
                val hex = HashUtil.digest(applicationContext, item.uri, HashUtil.Algo.SHA256)
                byHash.getOrPut(hex) { ArrayList() }.add(item)
                hashed++
                if (hashed % 4 == 0) {
                    val done = hashed
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) {
                            status.text = getString(R.string.dup_stage_hash, done, hashTotal)
                        }
                    }
                }
            }
        }

        return byHash.entries
            .filter { it.value.size > 1 }
            .map { (hash, files) -> Group(hash, files.first().size, files) }
    }

    private fun query(out: ArrayList<Item>, collection: Uri, minBytes: Long) {
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_MODIFIED,
        )
        runCatching {
            contentResolver.query(collection, projection, null, null, null)?.use { c ->
                val idCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                val nameCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                val sizeCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
                val timeCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)
                while (c.moveToNext()) {
                    scanned.incrementAndGet()
                    if (!running.get()) return
                    val size = c.getLong(sizeCol)
                    if (size <= 0L || size < minBytes) continue
                    val name = c.getString(nameCol) ?: continue
                    out.add(
                        Item(
                            uri = ContentUris.withAppendedId(collection, c.getLong(idCol)),
                            name = name,
                            size = size,
                            time = c.getLong(timeCol) * 1000L,
                        ),
                    )
                    if (out.size >= MAX_ITEMS) return
                }
            }
        }
    }

    // ── 删除 ────────────────────────────────────────────────

    private fun confirmDelete() {
        if (picked.isEmpty()) return
        val bytes = groups.sumOf { g ->
            g.files.count { picked.contains(it.uri.toString()) } * g.size
        }
        confirm(
            getString(R.string.dup_delete_confirm),
            getString(R.string.dup_delete_msg, picked.size, OutputRegistry.humanSize(bytes)),
            getString(R.string.dialog_yes),
        ) {
            doDelete()
        }
    }

    private fun doDelete() {
        val targets = groups.flatMap { g -> g.files.filter { picked.contains(it.uri.toString()) } }
        if (targets.isEmpty()) return

        btnDelete.isEnabled = false
        btnDelete.alpha = 0.5f
        status.text = getString(R.string.dup_deleting)
        running.set(true)

        Thread({
            var ok = 0
            targets.forEach { item ->
                if (!running.get()) return@forEach
                val done = runCatching {
                    contentResolver.delete(item.uri, null, null) > 0
                }.getOrDefault(false)
                if (done) ok++
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                running.set(false)
                toast(getString(R.string.dup_deleted, ok, targets.size))
                startScan()
            }
        }, "dup-del").apply { isDaemon = true }.start()
    }

    // ── 权限 ────────────────────────────────────────────────

    private fun requiredPermissions(): Array<String> = if (Build.VERSION.SDK_INT >= 33) {
        arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_AUDIO,
            Manifest.permission.READ_MEDIA_VIDEO,
        )
    } else {
        arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    private fun hasMediaPermission(): Boolean = requiredPermissions().any {
        ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
    }

    // ── 状态刷新 ────────────────────────────────────────────

    private fun refreshDelete() {
        btnDelete.text = getString(R.string.dup_delete_selected, picked.size)
        btnDelete.isEnabled = picked.isNotEmpty()
        btnDelete.alpha = if (picked.isEmpty()) 0.5f else 1f
        if (groups.isNotEmpty()) {
            val bytes = groups.sumOf { g ->
                g.files.count { picked.contains(it.uri.toString()) } * g.size
            }
            status.text = if (picked.isEmpty()) {
                getString(
                    R.string.dup_done,
                    groups.size,
                    OutputRegistry.humanSize(groups.sumOf { it.wasted }),
                )
            } else {
                getString(R.string.dup_selected_hint, picked.size, OutputRegistry.humanSize(bytes))
            }
        }
    }

    private fun refreshEmpty() {
        emptyBox.visibility = if (groups.isEmpty()) View.VISIBLE else View.GONE
        listView.visibility = if (groups.isEmpty()) View.GONE else View.VISIBLE
    }

    // ── 列表 ────────────────────────────────────────────────

    private sealed class Row {
        data class Header(val group: Group) : Row()
        data class File(val group: Group, val item: Item, val keep: Boolean) : Row()
    }

    private fun buildRows(): List<Row> {
        val rows = ArrayList<Row>()
        groups.forEach { g ->
            rows.add(Row.Header(g))
            val keepUri = g.files.sortedByDescending { it.time }.firstOrNull()?.uri?.toString()
            g.files.forEach { item ->
                rows.add(Row.File(g, item, item.uri.toString() == keepUri))
            }
        }
        return rows
    }

    private inner class DupAdapter : RowAdapter<Row, DupAdapter.Holder>() {

        inner class Holder(root: View, val check: TextView, val name: TextView, val meta: TextView) :
            RowAdapter.RowHolder(root)

        override fun getItemViewType(position: Int): Int =
            if (items()[position] is Row.Header) 0 else 1

        override fun createRow(parent: ViewGroup, viewType: Int): Holder {
            val name = Widgets.text(this@DuplicateActivity, Painter.TEXT_BODY, 13f, "", 2)
            val meta = Widgets.text(this@DuplicateActivity, Painter.TEXT_MUTE, 11.5f, "", 2)
            if (viewType == 0) {
                val panel = Widgets.panel(this@DuplicateActivity, Painter.PANEL_ACCENT, 12f)
                Widgets.marginVerticalDp(panel, 10f, 6f)
                panel.addView(name)
                Widgets.marginVerticalDp(meta, 4f, 0f)
                panel.addView(meta)
                return Holder(panel, Widgets.text(this@DuplicateActivity, Painter.TEXT_BODY, 1f, "", 0), name, meta)
            }
            val panel = Widgets.panel(this@DuplicateActivity, Painter.PANEL, 12f)
            panel.orientation = LinearLayout.HORIZONTAL
            panel.gravity = Gravity.CENTER_VERTICAL
            Widgets.marginVerticalDp(panel, 0f, 6f)

            val check = Widgets.text(this@DuplicateActivity, Painter.TEXT_ON_PRIMARY, 12f, "", 1).apply {
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(tk.dpInt(22f), tk.dpInt(22f))
                tag = Painter.BTN_DANGER
                Painter.applyTo(this)
            }
            panel.addView(check)

            val col = Widgets.column(this@DuplicateActivity)
            col.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            Widgets.margin(col, tk.dpInt(12f), 0, 0, 0)
            col.addView(name)
            Widgets.marginVerticalDp(meta, 3f, 0f)
            col.addView(meta)
            panel.addView(col)

            return Holder(panel, check, name, meta)
        }

        override fun bindRow(holder: Holder, item: Row, position: Int) {
            when (item) {
                is Row.Header -> {
                    holder.name.text = getString(R.string.dup_group_title, item.group.files.size)
                    holder.meta.text = getString(
                        R.string.dup_group_sub,
                        OutputRegistry.humanSize(item.group.size),
                        OutputRegistry.humanSize(item.group.wasted),
                    )
                    holder.root.setOnClickListener(null)
                }
                is Row.File -> {
                    val key = item.item.uri.toString()
                    val on = picked.contains(key)
                    holder.name.text = item.item.name
                    holder.meta.text = if (item.keep) {
                        getString(R.string.dup_keep, OutputRegistry.humanSize(item.item.size))
                    } else {
                        OutputRegistry.humanSize(item.item.size)
                    }
                    holder.check.text = if (on) "✓" else ""
                    holder.check.alpha = if (on) 1f else 0.45f
                    holder.root.setOnClickListener {
                        if (picked.contains(key)) picked.remove(key) else picked.add(key)
                        adapter.refresh()
                        refreshDelete()
                    }
                }
            }
        }
    }

    private companion object {
        const val MAX_ITEMS = 6000
    }
}
