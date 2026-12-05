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
import com.formatunlock.app.util.OutputRegistry
import com.formatunlock.app.util.Pages
import com.formatunlock.app.util.Prefs
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * v7.0 文件扫描：按类型扫本机 MediaStore，勾选后直接加入对应功能页的队列。
 *
 * ## 去向由扫描类型决定
 * 音频 → 音频转换、图片 → 图片转换、视频 → 视频转换、文档图片 → 扫描文档、
 * 加密音频 → 解密队列；「全部」没有唯一去向，交给转换页当前选中的类型。
 *
 * ## 为什么必须读 MediaStore 三张表
 * 加密音频没有 MIME，MediaScanner 不会把它登记成 `MEDIA_TYPE_AUDIO`，
 * 只查 Audio 表会一条都扫不到 —— 这里对「加密音频」类型额外用扩展名白名单兜底。
 */
class ScanActivity : BaseActivity() {

    override val titleText: CharSequence get() = getString(R.string.scan_title)

    override val scrollable: Boolean = false

    private lateinit var status: TextView
    private lateinit var btnStart: TextView
    private lateinit var btnAdd: TextView
    private lateinit var bar: ProgressBar
    private lateinit var emptyBox: View
    private lateinit var listView: RecyclerView
    private lateinit var adapter: ScanAdapter

    private val items = ArrayList<Item>()
    private val picked = LinkedHashSet<String>()
    private val running = AtomicBoolean(false)
    private val scanned = AtomicInteger(0)

    /** 0 全部 / 1 音频 / 2 图片 / 3 视频 / 4 加密音频 / 5 文档图片 */
    private var type = 0
    private var minKb = 0

    private val permLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
            if (granted.values.any { it }) {
                toast(getString(R.string.scan_permission_granted))
                startScan()
            } else {
                status.text = getString(R.string.scan_permission_needed)
                btnStart.text = getString(R.string.scan_grant)
            }
        }

    private data class Item(val uri: Uri, val name: String, val size: Long, val time: Long)

    override fun onCreateContent(savedInstanceState: Bundle?) {
        content.addView(hintText(getString(R.string.scan_desc)))

        // 类型
        val typeLabels = listOf(
            getString(R.string.scan_type_all),
            getString(R.string.scan_type_audio),
            getString(R.string.scan_type_image),
            getString(R.string.scan_type_video),
            getString(R.string.scan_type_locked),
            getString(R.string.scan_type_doc),
        )
        val typeCard = card(12f)
        typeCard.addView(sectionTitle(getString(R.string.output_format)))
        typeCard.addView(Widgets.chipGroup(this, typeLabels, type) { idx ->
            type = idx
        })
        content.addView(typeCard)

        // 最小体积
        minKb = Prefs.scanMinSizeKb(this)
        val sizeCard = card(12f)
        sizeCard.addView(sectionTitle(getString(R.string.scan_min_size)))
        val sizeLabels = MIN_SIZES.map { kb ->
            if (kb <= 0) getString(R.string.scan_min_size_none) else getString(R.string.scan_size_kb, kb)
        }
        sizeCard.addView(
            Widgets.chipGroup(this, sizeLabels, MIN_SIZES.indexOf(minKb).coerceAtLeast(0)) { idx ->
                minKb = MIN_SIZES[idx]
                Prefs.setScanMinSizeKb(this, minKb)
            },
        )
        content.addView(sizeCard)

        // 开始 / 停止
        btnStart = Widgets.button(this, Painter.BTN_PRIMARY, getString(R.string.scan_start), 14f, 44f) {
            toggle()
        }
        Widgets.marginVerticalDp(btnStart, 0f, 10f)
        content.addView(btnStart)

        status = Widgets.text(this, Painter.TEXT_MONO, 12f, getString(R.string.scan_empty), 2)
        content.addView(status)

        bar = Widgets.progress(this, thin = true)
        Widgets.marginVerticalDp(bar, 6f, 10f)
        bar.visibility = View.GONE
        content.addView(bar)

        emptyBox = Widgets.text(this, Painter.TEXT_MUTE, 13f, getString(R.string.scan_empty), 2).apply {
            gravity = Gravity.CENTER
            setPadding(0, tk.dpInt(40f), 0, tk.dpInt(40f))
        }
        content.addView(emptyBox)

        listView = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@ScanActivity)
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        adapter = ScanAdapter()
        listView.adapter = adapter
        content.addView(listView)

        // 底部固定：加入队列
        btnAdd = Widgets.button(this, Painter.BTN_SOFT, getString(R.string.scan_add_selected, 0), 14f, 46f) {
            submit()
        }
        val host = Widgets.column(this, 12f)
        host.setBackgroundColor(tk.bg)
        host.addView(btnAdd)
        addFloating(host)

        refreshAdd()
        refreshEmpty()
    }

    override fun onDestroy() {
        running.set(false)
        super.onDestroy()
    }

    // ── 扫描 ────────────────────────────────────────────────

    private fun toggle() {
        if (running.get()) {
            running.set(false)
            btnStart.text = getString(R.string.scan_start)
            status.text = getString(R.string.scan_stopped)
            bar.visibility = View.GONE
            return
        }
        if (!hasMediaPermission()) {
            permLauncher.launch(requiredPermissions())
            return
        }
        startScan()
    }

    private fun startScan() {
        items.clear()
        picked.clear()
        adapter.replaceAll(emptyList())
        refreshAdd()
        refreshEmpty()

        running.set(true)
        scanned.set(0)
        btnStart.text = getString(R.string.scan_stop)
        status.text = getString(R.string.scan_scanning)
        bar.visibility = View.VISIBLE
        bar.isIndeterminate = true

        Thread({
            val found = runCatching { scan() }.getOrDefault(emptyList())
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                running.set(false)
                btnStart.text = getString(R.string.scan_start)
                bar.visibility = View.GONE
                items.clear()
                items.addAll(found)
                adapter.replaceAll(found)
                status.text = if (found.isEmpty()) {
                    getString(R.string.scan_empty)
                } else {
                    getString(R.string.scan_done, found.size)
                }
                refreshEmpty()
                Anim.bump(status, 1.06f, 180L)
            }
        }, "scan").apply { isDaemon = true }.start()
    }

    private fun scan(): List<Item> {
        val out = ArrayList<Item>()
        val minBytes = minKb * 1024L
        if (type == 0 || type == 1 || type == 4) {
            query(out, MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, minBytes)
        }
        if (type == 0 || type == 2 || type == 5) {
            query(out, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, minBytes)
        }
        if (type == 0 || type == 3) {
            query(out, MediaStore.Video.Media.EXTERNAL_CONTENT_URI, minBytes)
        }
        if (type == 4) {
            out.retainAll { item -> LOCKED_EXT.any { item.name.endsWith(".$it", ignoreCase = true) } }
        }
        if (type == 5) {
            out.retainAll { item -> DOC_IMG_EXT.any { item.name.endsWith(".$it", ignoreCase = true) } }
        }
        return out.sortedByDescending { it.time }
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

    // ── 提交 ────────────────────────────────────────────────

    private fun submit() {
        val host = MainActivity.instance
        if (host == null) {
            toast(getString(R.string.presets_apply_failed))
            return
        }
        val uris = items.filter { picked.contains(it.uri.toString()) }.map { it.uri }
        if (uris.isEmpty()) return

        when (type) {
            1 -> host.enqueueToPage(uris, Pages.AUDIO)
            2 -> host.enqueueToPage(uris, Pages.IMAGE)
            3 -> host.enqueueToPage(uris, Pages.VIDEO)
            5 -> host.enqueueToPage(uris, Pages.OCR)
            4 -> host.decryptLocked(uris)
            else -> host.enqueueToPage(uris, host.currentPageForPreset())
        }
        finish()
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

    private fun refreshAdd() {
        btnAdd.text = getString(R.string.scan_add_selected, picked.size)
        btnAdd.isEnabled = picked.isNotEmpty()
        btnAdd.alpha = if (picked.isEmpty()) 0.5f else 1f
    }

    private fun refreshEmpty() {
        emptyBox.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        listView.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE
    }

    // ── 列表 ────────────────────────────────────────────────

    private inner class ScanAdapter : RowAdapter<Item, ScanAdapter.Holder>() {

        inner class Holder(
            root: View,
            val check: TextView,
            val name: TextView,
            val meta: TextView,
        ) : RowAdapter.RowHolder(root)

        override fun createRow(parent: ViewGroup, viewType: Int): Holder {
            val panel = Widgets.panel(this@ScanActivity, Painter.PANEL, 12f)
            panel.orientation = LinearLayout.HORIZONTAL
            panel.gravity = Gravity.CENTER_VERTICAL
            Widgets.marginVerticalDp(panel, 0f, 8f)

            val check = Widgets.text(this@ScanActivity, Painter.TEXT_ON_PRIMARY, 12f, "", 1).apply {
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(tk.dpInt(22f), tk.dpInt(22f))
                tag = Painter.BTN_PRIMARY
                Painter.applyTo(this)
            }
            panel.addView(check)

            val col = Widgets.column(this@ScanActivity)
            col.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            Widgets.margin(col, tk.dpInt(12f), 0, 0, 0)
            val name = Widgets.text(this@ScanActivity, Painter.TEXT_BODY, 13f, "", 2)
            val meta = Widgets.text(this@ScanActivity, Painter.TEXT_MUTE, 11.5f, "", 2)
            Widgets.marginVerticalDp(meta, 3f, 0f)
            col.addView(name)
            col.addView(meta)
            panel.addView(col)

            return Holder(panel, check, name, meta)
        }

        override fun bindRow(holder: Holder, item: Item, position: Int) {
            val key = item.uri.toString()
            val on = picked.contains(key)
            holder.name.text = item.name
            holder.meta.text = buildString {
                append(OutputRegistry.humanSize(item.size))
                append(" · ")
                append(timeLabel(item.time))
            }
            holder.check.text = if (on) "✓" else ""
            holder.check.alpha = if (on) 1f else 0.45f
            holder.root.setOnClickListener {
                if (picked.contains(key)) picked.remove(key) else picked.add(key)
                adapter.refresh()
                refreshAdd()
            }
        }
    }

    private fun timeLabel(time: Long): String {
        val cal = Calendar.getInstance().apply { timeInMillis = time }
        return String.format(
            Locale.US,
            "%02d-%02d %02d:%02d",
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH),
            cal.get(Calendar.HOUR_OF_DAY),
            cal.get(Calendar.MINUTE),
        )
    }

    private companion object {
        const val MAX_ITEMS = 2000

        val MIN_SIZES = listOf(0, 16, 128, 512)

        val LOCKED_EXT = listOf(
            "ncm", "qmc", "qmc0", "qmc1", "qmc2", "qmc3", "qmc4", "qmc5", "qmc6", "qmc7",
            "qmc8", "qmcogg", "qmcflac", "mflac", "mflac0", "mgg", "mgg0", "mgg1", "mggl",
            "kgm", "kgma", "vpr", "tkm", "bkcmp3",
        )

        val DOC_IMG_EXT = listOf(
            "jpg", "jpeg", "png", "webp", "bmp", "heic", "heif", "tif", "tiff",
        )
    }
}
