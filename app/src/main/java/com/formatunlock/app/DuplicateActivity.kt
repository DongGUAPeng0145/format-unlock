package com.formatunlock.app

import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Space
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.formatunlock.app.ui.AppTheme
import com.formatunlock.app.ui.Motion
import com.formatunlock.app.ui.ThemeEngine
import com.formatunlock.app.util.HashUtil
import com.formatunlock.app.util.OutputRegistry
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * 重复文件检测：扫 MediaStore，找出内容完全相同的文件，按组列出，可一键清掉多余副本。
 *
 * 三级筛选，越往后越贵，所以前面的桶越大越省事：
 *  1. **大小分桶**：大小不同的文件内容不可能相同，直接分桶。绝大多数文件在这里就被淘汰。
 *  2. **快速指纹**（[HashUtil.quickFingerprint]：大小 + 头部 128 KiB + 尾部 128 KiB 的 MD5）：
 *     同一大小桶里再分一次。这一步只读头尾，不整读，几 GB 的视频也很快。
 *  3. **全量哈希**（[HashUtil.digest] SHA-256）：只对同指纹的组算，彻底定案。
 *     没有这一步的话，两个头尾相同但中间不同的文件会被误判成重复。
 *
 * 只处理 MediaStore 里能看到的媒体（图片 / 音频 / 视频），因为那是唯一不需要
 * 「所有文件访问」权限就能全量遍历的地方。每组默认保留修改时间最新的一个。
 */
class DuplicateActivity : AppCompatActivity() {

    companion object {
        /** 单次扫描最多收集多少条；防止把整个 MediaStore 拉进内存。 */
        private const val MAX_ITEMS = 6000
    }

    /** 一个重复组：同一个哈希下的所有文件。 */
    private data class Group(
        val hash: String,
        val size: Long,
        val files: MutableList<Item>
    ) {
        val wasted: Long get() = size * (files.size - 1).coerceAtLeast(0)
    }

    private data class Item(val uri: Uri, val name: String, val size: Long, val time: Long)

    private lateinit var listView: RecyclerView
    private lateinit var status: TextView
    private lateinit var btnToggle: TextView
    private lateinit var btnDelete: TextView

    private val groups = ArrayList<Group>()
    private val running = AtomicBoolean(false)
    private val scanned = AtomicInteger(0)
    private val hashed = AtomicInteger(0)

    /** 每组里被勾选要删的 uri（key = uri 字符串）。 */
    private val picked = LinkedHashSet<String>()

    private var type = 0 // 0 全部 / 1 图片 / 2 音频 / 3 视频
    private var adapter: GroupAdapter? = null

    private val permLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted ->
        if (granted.values.any { it }) {
            status.text = getString(R.string.scan_permission_granted)
            startScan()
        } else {
            status.text = getString(R.string.scan_permission_needed)
            btnToggle.text = getString(R.string.scan_grant)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(AppTheme.current(this).styleRes)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_duplicate)
        listView = findViewById(R.id.dup_list)
        status = findViewById(R.id.dup_status)
        btnToggle = findViewById(R.id.btn_dup_toggle)
        btnDelete = findViewById(R.id.btn_dup_delete)
        applyStatusBarInset()

        buildTypeRow()
        adapter = GroupAdapter()
        listView.layoutManager = LinearLayoutManager(this)
        listView.adapter = adapter
        listView.setHasFixedSize(false)
        listView.itemAnimator = null

        Motion.attachPress(btnToggle, 0.95f)
        Motion.attachPress(btnDelete, 0.96f)
        btnToggle.setOnClickListener { toggle() }
        btnDelete.setOnClickListener { confirmDelete() }

        ThemeEngine.apply(findViewById(R.id.dup_header))
        ThemeEngine.apply(findViewById(R.id.dup_type_row))
        ThemeEngine.apply(findViewById(R.id.dup_footer))
        refreshDelete()

        if (!hasMediaPermission()) {
            status.text = getString(R.string.scan_permission_needed)
            btnToggle.text = getString(R.string.scan_grant)
        }
    }

    private fun applyStatusBarInset() {
        val header = findViewById<View>(R.id.dup_header)
        val space = findViewById<Space>(R.id.status_bar_space)
        ViewCompat.setOnApplyWindowInsetsListener(header) { _, insets ->
            val top = insets.getInsets(
                androidx.core.view.WindowInsetsCompat.Type.systemBars()
            ).top
            space.layoutParams = space.layoutParams.apply { height = top }
            insets
        }
        ViewCompat.requestApplyInsets(header)
    }

    // ------------------------------------------------------------------ 权限

    private fun requiredPermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(
                android.Manifest.permission.READ_MEDIA_IMAGES,
                android.Manifest.permission.READ_MEDIA_AUDIO,
                android.Manifest.permission.READ_MEDIA_VIDEO
            )
        } else {
            @Suppress("DEPRECATION")
            arrayOf(android.Manifest.permission.READ_EXTERNAL_STORAGE)
        }

    private fun hasMediaPermission(): Boolean = requiredPermissions().any {
        ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
    }

    // ------------------------------------------------------------------ 类型行

    private fun buildTypeRow() {
        val row = findViewById<LinearLayout>(R.id.dup_type_row)
        row.removeAllViews()
        val labels = listOf(
            R.string.dup_type_all, R.string.dup_type_image,
            R.string.dup_type_audio, R.string.dup_type_video
        )
        labels.forEachIndexed { i, res ->
            val chip = TextView(this).apply {
                text = getString(res)
                textSize = 12f
                includeFontPadding = false
                gravity = Gravity.CENTER
                typeface = ThemeEngine.monoTypeface(this@DuplicateActivity)
                letterSpacing = 0.06f
                setPadding(
                    Motion.dp(this@DuplicateActivity, 14f).toInt(),
                    Motion.dp(this@DuplicateActivity, 8f).toInt(),
                    Motion.dp(this@DuplicateActivity, 14f).toInt(),
                    Motion.dp(this@DuplicateActivity, 8f).toInt()
                )
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = Motion.dp(this@DuplicateActivity, 8f).toInt() }
                isClickable = true
                isFocusable = true
                setOnClickListener { setType(i) }
            }
            row.addView(chip)
            paintChip(chip, i == type)
            Motion.attachPress(chip, 0.95f)
        }
    }

    private fun paintChip(chip: TextView, selected: Boolean) {
        val ctx = this
        chip.background = if (selected) {
            ThemeEngine.shape(
                ctx, ThemeEngine.primary(ctx), ThemeEngine.primary(ctx),
                stroke = ThemeEngine.strokeWidth(ctx),
                corner = ThemeEngine.chipRadius(ctx), chamfer = ThemeEngine.chipCut(ctx)
            )
        } else {
            ThemeEngine.shape(
                ctx, ThemeEngine.chipBg(ctx), ThemeEngine.chipStroke(ctx),
                stroke = ThemeEngine.strokeWidth(ctx),
                corner = ThemeEngine.chipRadius(ctx), chamfer = ThemeEngine.chipCut(ctx)
            )
        }
        chip.setTextColor(
            if (selected) ThemeEngine.chipTextOn(ctx) else ThemeEngine.chipText(ctx)
        )
    }

    private fun setType(i: Int) {
        if (type == i) return
        type = i
        val row = findViewById<LinearLayout>(R.id.dup_type_row)
        for (c in 0 until row.childCount) paintChip(row.getChildAt(c) as TextView, c == type)
        if (groups.isNotEmpty() || !running.get()) clearResult()
    }

    // ------------------------------------------------------------------ 扫描

    private fun toggle() {
        if (running.get()) {
            running.set(false)
            btnToggle.text = getString(R.string.dup_scan)
            status.text = getString(R.string.scan_stopped)
            return
        }
        if (!hasMediaPermission()) {
            permLauncher.launch(requiredPermissions())
            return
        }
        startScan()
    }

    private fun startScan() {
        clearResult()
        running.set(true)
        scanned.set(0)
        hashed.set(0)
        btnToggle.text = getString(R.string.scan_stop)
        status.text = getString(R.string.dup_scanning)
        Thread {
            val found = runCatching { detect() }.getOrDefault(emptyList())
            runOnUiThread {
                // 扫描线程回来时 Activity 可能已经销毁（用户按返回）
                if (isFinishing || isDestroyed) return@runOnUiThread
                running.set(false)
                btnToggle.text = getString(R.string.dup_scan)
                groups.clear()
                groups.addAll(found)
                groups.sortByDescending { it.wasted }
                // 默认勾选每组里除最新一个之外的副本
                picked.clear()
                groups.forEach { g ->
                    val sorted = g.files.sortedByDescending { it.time }
                    sorted.drop(1).forEach { picked.add(it.uri.toString()) }
                }
                adapter?.notifyDataSetChanged()
                status.text = if (found.isEmpty()) {
                    getString(R.string.dup_none)
                } else {
                    val wasted = found.sumOf { it.wasted }
                    getString(
                        R.string.dup_done, found.size,
                        OutputRegistry.humanSize(wasted)
                    )
                }
                refreshDelete()
            }
        }.apply { isDaemon = true; this.name = "dup" }.start()
    }

    private fun clearResult() {
        groups.clear()
        picked.clear()
        adapter?.notifyDataSetChanged()
        status.text = getString(R.string.dup_desc)
        refreshDelete()
    }

    /** 三级筛选：大小 → 快速指纹 → 全量哈希。 */
    private fun detect(): List<Group> {
        val all = ArrayList<Item>()
        if (type == 0 || type == 1) query(all, MediaStore.Images.Media.EXTERNAL_CONTENT_URI)
        if (type == 0 || type == 2) query(all, MediaStore.Audio.Media.EXTERNAL_CONTENT_URI)
        if (type == 0 || type == 3) query(all, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
        if (!running.get()) return emptyList()

        // 1. 大小分桶：只有 1 个文件的桶直接丢弃
        val bySize = all.groupBy { it.size }.filterValues { it.size > 1 }
        if (bySize.isEmpty()) return emptyList()

        // 2. 快速指纹（头尾各 128 KiB）
        val byQuick = LinkedHashMap<String, MutableList<Item>>()
        val total = bySize.values.sumOf { it.size }
        var cursor = 0
        bySize.forEach { (size, list) ->
            list.forEach { item ->
                if (!running.get()) return emptyList()
                cursor++
                if (cursor % 8 == 0) {
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        status.text = getString(
                            R.string.dup_stage_quick, cursor, total
                        )
                    }
                }
                val fp = runCatching {
                    HashUtil.quickFingerprint(applicationContext, item.uri, size)
                }.getOrNull() ?: return@forEach
                byQuick.getOrPut(fp) { ArrayList() }.add(item)
            }
        }
        if (!running.get()) return emptyList()

        // 3. 全量哈希定案：只对同指纹组算
        val candidates = byQuick.values.filter { it.size > 1 }
        val byHash = LinkedHashMap<String, MutableList<Item>>()
        var done = 0
        candidates.forEach { list ->
            list.forEach { item ->
                if (!running.get()) return emptyList()
                done++
                if (done % 4 == 0) {
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        status.text = getString(
                            R.string.dup_stage_hash, done, candidates.sumOf { it.size }
                        )
                    }
                }
                val hex = runCatching {
                    HashUtil.digest(applicationContext, item.uri, HashUtil.Algo.SHA256)
                }.getOrNull() ?: return@forEach
                byHash.getOrPut(hex) { ArrayList() }.add(item)
                hashed.incrementAndGet()
            }
        }

        return byHash.entries
            .filter { it.value.size > 1 }
            .map { (hash, files) ->
                Group(hash, files.first().size, files)
            }
    }

    private fun query(out: MutableList<Item>, collection: Uri) {
        val cols = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_MODIFIED
        )
        contentResolver.query(collection, cols, null, null, null)?.use { c ->
            val idIdx = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            val nameIdx = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
            val sizeIdx = c.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
            val timeIdx = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)
            while (c.moveToNext()) {
                if (!running.get()) return
                scanned.incrementAndGet()
                val size = c.getLong(sizeIdx)
                if (size <= 0L) continue
                val id = c.getLong(idIdx)
                val name = c.getString(nameIdx) ?: continue
                out.add(Item(ContentUris.withAppendedId(collection, id), name, size, c.getLong(timeIdx)))
                if (out.size >= MAX_ITEMS) return
            }
        }
    }

    // ------------------------------------------------------------------ 列表

    private inner class GroupAdapter : RecyclerView.Adapter<GroupHolder>() {
        override fun getItemCount(): Int = groups.size
        override fun getItemViewType(position: Int): Int = 0
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): GroupHolder =
            GroupHolder(buildGroupView(parent.context))

        override fun onBindViewHolder(holder: GroupHolder, position: Int) {
            holder.bind(groups[position])
        }
    }

    private inner class GroupHolder(private val root: LinearLayout) :
        RecyclerView.ViewHolder(root) {

        private val head: TextView = root.getChildAt(0) as TextView
        private val sub: TextView = root.getChildAt(1) as TextView
        private val box: LinearLayout = root.getChildAt(2) as LinearLayout

        fun bind(g: Group) {
            head.text = getString(R.string.dup_group_title, g.files.size)
            sub.text = getString(
                R.string.dup_group_sub,
                OutputRegistry.humanSize(g.size),
                OutputRegistry.humanSize(g.wasted)
            )
            box.removeAllViews()
            // 同组内按修改时间倒序：第一个是保留的那份
            val sorted = g.files.sortedByDescending { it.time }
            sorted.forEachIndexed { i, item ->
                box.addView(buildFileRow(item, i == 0))
            }
        }

        private fun buildFileRow(item: Item, keep: Boolean): View {
            val ctx = this@DuplicateActivity
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(
                    Motion.dp(ctx, 10f).toInt(), Motion.dp(ctx, 8f).toInt(),
                    Motion.dp(ctx, 10f).toInt(), Motion.dp(ctx, 8f).toInt()
                )
                background = ThemeEngine.shape(
                    ctx, ThemeEngine.surface(ctx), ThemeEngine.lineDim(ctx),
                    stroke = ThemeEngine.strokeWidth(ctx),
                    corner = ThemeEngine.chipRadius(ctx), chamfer = ThemeEngine.chipCut(ctx)
                )
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = Motion.dp(ctx, 6f).toInt() }
                isClickable = true
                isFocusable = true
            }
            val dot = View(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(
                    Motion.dp(ctx, 4f).toInt(), Motion.dp(ctx, 16f).toInt()
                ).apply { marginEnd = Motion.dp(ctx, 9f).toInt() }
            }
            row.addView(dot)

            val box = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            box.addView(TextView(ctx).apply {
                text = item.name
                textSize = 12f
                includeFontPadding = false
                typeface = ThemeEngine.textTypeface(this@DuplicateActivity)
                setTextColor(ThemeEngine.text(ctx))
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
            })
            box.addView(TextView(ctx).apply {
                text = if (keep) {
                    getString(R.string.dup_keep, OutputRegistry.humanSize(item.size))
                } else {
                    OutputRegistry.humanSize(item.size)
                }
                textSize = 10.5f
                includeFontPadding = false
                typeface = ThemeEngine.monoTypeface(this@DuplicateActivity)
                letterSpacing = 0.04f
                setTextColor(if (keep) ThemeEngine.success(ctx) else ThemeEngine.textDim(ctx))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = Motion.dp(ctx, 2f).toInt() }
            })
            row.addView(box)

            val key = item.uri.toString()
            fun paint() {
                val selected = picked.contains(key)
                dot.background = ThemeEngine.shape(
                    ctx,
                    if (selected) ThemeEngine.error(ctx) else ThemeEngine.textMute(ctx),
                    0
                )
            }
            paint()
            row.setOnClickListener {
                if (picked.contains(key)) picked.remove(key) else picked.add(key)
                paint()
                Motion.bump(dot, 1.25f, 180L)
                refreshDelete()
            }
            Motion.attachPress(row, 0.985f)
            return row
        }
    }

    private fun buildGroupView(ctx: Context): LinearLayout {
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(
                Motion.dp(ctx, 12f).toInt(), Motion.dp(ctx, 11f).toInt(),
                Motion.dp(ctx, 12f).toInt(), Motion.dp(ctx, 11f).toInt()
            )
            background = ThemeEngine.shape(
                ctx, ThemeEngine.panelRow(ctx), ThemeEngine.divider(ctx),
                stroke = ThemeEngine.strokeWidth(ctx),
                corner = ThemeEngine.radiusSmall(ctx), chamfer = ThemeEngine.cutSmall(ctx)
            )
            layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = Motion.dp(ctx, 8f).toInt() }
        }
        root.addView(TextView(ctx).apply {
            textSize = 13f
            includeFontPadding = false
            typeface = ThemeEngine.displayTypeface(this@DuplicateActivity)
            letterSpacing = 0.04f
            setTextColor(ThemeEngine.text(ctx))
        })
        root.addView(TextView(ctx).apply {
            textSize = 11f
            includeFontPadding = false
            typeface = ThemeEngine.monoTypeface(this@DuplicateActivity)
            letterSpacing = 0.04f
            setTextColor(ThemeEngine.textDim(ctx))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Motion.dp(ctx, 3f).toInt() }
        })
        root.addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Motion.dp(ctx, 6f).toInt() }
        })
        return root
    }

    // ------------------------------------------------------------------ 删除

    private fun refreshDelete() {
        var bytes = 0L
        groups.forEach { g ->
            g.files.forEach { if (picked.contains(it.uri.toString())) bytes += it.size }
        }
        btnDelete.text = getString(R.string.dup_delete_selected, picked.size)
        btnDelete.isEnabled = picked.isNotEmpty()
        btnDelete.alpha = if (picked.isNotEmpty()) 1f else 0.45f
        if (picked.isNotEmpty()) {
            status.text = getString(
                R.string.dup_selected_hint, picked.size, OutputRegistry.humanSize(bytes)
            )
        }
    }

    private fun confirmDelete() {
        if (picked.isEmpty()) return
        var bytes = 0L
        groups.forEach { g ->
            g.files.forEach { if (picked.contains(it.uri.toString())) bytes += it.size }
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.dup_delete_confirm)
            .setMessage(getString(R.string.dup_delete_msg, picked.size, OutputRegistry.humanSize(bytes)))
            .setPositiveButton(R.string.dialog_yes) { _, _ -> doDelete() }
            .setNegativeButton(R.string.dialog_no, null)
            .show()
    }

    private fun doDelete() {
        val targets = ArrayList<Item>()
        groups.forEach { g -> g.files.forEach { if (picked.contains(it.uri.toString())) targets.add(it) } }
        btnDelete.isEnabled = false
        status.text = getString(R.string.dup_deleting)
        Thread {
            var ok = 0
            targets.forEach { item ->
                val done = runCatching {
                    contentResolver.delete(item.uri, null, null) > 0
                }.getOrDefault(false)
                if (done) ok++
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                toast(getString(R.string.dup_deleted, ok, targets.size))
                // 删完重扫一遍：剩下的组会变少，勾选状态要重建
                if (hasMediaPermission()) {
                    startScan()
                } else {
                    clearResult()
                    status.text = getString(R.string.dup_deleted, ok, targets.size)
                }
            }
        }.apply { isDaemon = true; this.name = "dup-del" }.start()
    }

    private fun toast(msg: String) {
        android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_SHORT).show()
    }
}
