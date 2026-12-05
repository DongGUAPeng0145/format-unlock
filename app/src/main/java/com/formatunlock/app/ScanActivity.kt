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
import com.formatunlock.app.ui.AppPages
import com.formatunlock.app.ui.AppTheme
import com.formatunlock.app.ui.Motion
import com.formatunlock.app.ui.ThemeEngine
import com.formatunlock.app.util.OutputRegistry
import com.formatunlock.app.util.Prefs
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * 文件扫描页：按类型把本机媒体文件列出来，勾选后一次性加入当前页的队列。
 *
 * 扫描走 MediaStore 的三类表（audio / images / video）。
 *
 * 权限（v6.0 修正）：
 *  - API 33+ 需要 READ_MEDIA_IMAGES / AUDIO / VIDEO，32 及以下需要 READ_EXTERNAL_STORAGE。
 *    旧版清单一条都没声明、代码里也没有 requestPermissions，结果 API 33+ 只能查到
 *    本应用自己产出的媒体、29-32 一条都查不到 —— 扫描页基本是空列表。
 *  - 权限被拒时**不放弃**：状态栏说明原因并给「重新授权」按钮，用户也可以直接
 *    用系统文件选择器（SAF）挑文件，不依赖扫描。
 *
 * 「加密音频」类型不靠扩展名判断（Music 库里没有它们），而是把音乐库里
 * 扩展名落在锁定列表里的条目筛出来 —— 实际命中率取决于用户把加密文件放在哪。
 */
class ScanActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_TARGET_PAGE = "target_page"
        private const val LOCKED_EXT = "ncm,qmc,qmc0,qmc1,qmc2,qmc3,qmc4,qmc5,qmc6,qmc7,qmc8," +
            "qmcogg,qmcflac,mflac,mflac0,mgg,mgg0,mgg1,mggl,kgm,kgma,vpr,tkm,bkcmp3"

        /** 文档图片：扫描件 / 截图 / 照片常见扩展名（OCR 页专用类型用）。 */
        private const val DOC_IMG_EXT = "jpg,jpeg,png,webp,bmp,heic,heif,tif,tiff"

        /** 单次扫描最多收集多少条；防止把整个 MediaStore 拉进内存。 */
        private const val MAX_ITEMS = 2000
    }

    private data class Item(val uri: Uri, val name: String, val size: Long, val time: Long)

    private lateinit var listView: RecyclerView
    private lateinit var status: TextView
    private lateinit var btnAdd: TextView
    private lateinit var btnToggle: TextView

    private val items = ArrayList<Item>()
    private val picked = LinkedHashSet<String>()
    private val running = AtomicBoolean(false)
    private val scanned = AtomicInteger(0)

    private var type = 0 // 0 全部 / 1 音频 / 2 图片 / 3 视频 / 4 加密音频 / 5 文档图片
    private var adapter: ItemAdapter? = null

    /** 这一页扫描结果要送去哪一页（0=解密页，4=扫描文档页…）。 */
    private fun targetPage(): Int = intent?.getIntExtra(EXTRA_TARGET_PAGE, 0) ?: 0

    /** 权限申请：拒绝后停在页面上提示，不直接 finish。 */
    private val permLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted ->
        val any = granted.values.any { it }
        if (any) {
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
        setContentView(R.layout.activity_scan)
        listView = findViewById(R.id.scan_list)
        status = findViewById(R.id.scan_status)
        btnAdd = findViewById(R.id.btn_scan_add)
        btnToggle = findViewById(R.id.btn_scan_toggle)
        applyStatusBarInset()

        buildTypeRow()
        adapter = ItemAdapter()
        listView.layoutManager = LinearLayoutManager(this)
        listView.adapter = adapter
        // 行高固定，不需要重新测量，省掉一整轮 measure
        listView.setHasFixedSize(true)
        listView.itemAnimator = null

        Motion.attachPress(btnAdd, 0.96f)
        Motion.attachPress(btnToggle, 0.96f)
        btnToggle.setOnClickListener { toggle() }
        btnAdd.setOnClickListener { submit() }

        ThemeEngine.apply(findViewById(R.id.scan_header))
        ThemeEngine.apply(findViewById(R.id.scan_type_row))
        ThemeEngine.apply(findViewById(R.id.scan_footer))
        refreshAdd()

        if (!hasMediaPermission()) {
            status.text = getString(R.string.scan_permission_needed)
            btnToggle.text = getString(R.string.scan_grant)
        }
    }

    private fun applyStatusBarInset() {
        val header = findViewById<View>(R.id.scan_header)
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

    // ---------------------------------------------------------------- 权限

    /** 当前系统版本下要读媒体需要哪些权限。 */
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

    // ---------------------------------------------------------------- 类型行

    private fun buildTypeRow() {
        val row = findViewById<LinearLayout>(R.id.scan_type_row)
        row.removeAllViews()
        // 目标页是 OCR 时多加一个「文档图片」类型：只列图片，方便批量送去识别
        val base = listOf(
            R.string.scan_type_all, R.string.scan_type_audio, R.string.scan_type_image,
            R.string.scan_type_video, R.string.scan_type_locked
        )
        val labels = if (targetPage() == AppPages.OCR) base + R.string.scan_type_doc else base
        labels.forEachIndexed { i, res ->
            val chip = TextView(this).apply {
                text = getString(res)
                textSize = 12f
                includeFontPadding = false
                gravity = Gravity.CENTER
                typeface = ThemeEngine.monoTypeface(this@ScanActivity)
                letterSpacing = 0.06f
                setPadding(
                    Motion.dp(this@ScanActivity, 14f).toInt(),
                    Motion.dp(this@ScanActivity, 8f).toInt(),
                    Motion.dp(this@ScanActivity, 14f).toInt(),
                    Motion.dp(this@ScanActivity, 8f).toInt()
                )
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = Motion.dp(this@ScanActivity, 8f).toInt() }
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
        val d = if (selected) {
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
        chip.background = d
        chip.setTextColor(
            if (selected) ThemeEngine.chipTextOn(ctx) else ThemeEngine.chipText(ctx)
        )
    }

    private fun setType(i: Int) {
        if (type == i) return
        type = i
        val row = findViewById<LinearLayout>(R.id.scan_type_row)
        for (c in 0 until row.childCount) paintChip(row.getChildAt(c) as TextView, c == type)
        if (items.isNotEmpty() || !running.get()) clearResult()
    }

    // ---------------------------------------------------------------- 扫描

    private fun toggle() {
        if (running.get()) {
            running.set(false)
            btnToggle.text = getString(R.string.scan_start)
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
        btnToggle.text = getString(R.string.scan_stop)
        status.text = getString(R.string.scan_scanning)
        Thread {
            val found = runCatching { scan() }.getOrDefault(emptyList())
            runOnUiThread {
                // ⚠️ 扫描线程回来时 Activity 可能已经销毁（用户按返回）。
                // 没有这个守卫就会往死 View 上 addView / setText，轻则泄漏，
                // 重则 BadTokenException。
                if (isFinishing || isDestroyed) return@runOnUiThread
                running.set(false)
                btnToggle.text = getString(R.string.scan_start)
                items.clear()
                items.addAll(found)
                adapter?.notifyDataSetChanged()
                status.text = if (found.isEmpty()) {
                    getString(R.string.scan_empty)
                } else {
                    getString(R.string.scan_done, found.size)
                }
            }
        }.apply { isDaemon = true; name = "scan" }.start()
    }

    private fun clearResult() {
        items.clear()
        picked.clear()
        adapter?.notifyDataSetChanged()
        status.text = getString(R.string.scan_desc)
        refreshAdd()
    }

    private fun scan(): List<Item> {
        val out = ArrayList<Item>()
        val minBytes = Prefs.scanMinSizeKb(this) * 1024L
        if (type == 0 || type == 1 || type == 4) query(out, MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, minBytes)
        if (type == 0 || type == 2 || type == 5) query(out, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, minBytes)
        if (type == 0 || type == 3) query(out, MediaStore.Video.Media.EXTERNAL_CONTENT_URI, minBytes)
        if (type == 4) {
            val exts = LOCKED_EXT.split(',')
            out.retainAll { item -> exts.any { item.name.endsWith(".$it", ignoreCase = true) } }
        }
        if (type == 5) {
            // 文档图片：截图 / 拍照 / 扫描件等常见文字载体，按体积从小到大更适合批量识别
            val exts = DOC_IMG_EXT.split(',')
            out.retainAll { item -> exts.any { item.name.endsWith(".$it", ignoreCase = true) } }
        }
        return out.sortedByDescending { it.time }
    }

    private fun query(out: MutableList<Item>, collection: Uri, minBytes: Long) {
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
                if (size < minBytes) continue
                val id = c.getLong(idIdx)
                val name = c.getString(nameIdx) ?: continue
                out.add(Item(ContentUris.withAppendedId(collection, id), name, size, c.getLong(timeIdx)))
                if (out.size >= MAX_ITEMS) return
            }
        }
    }

    // ---------------------------------------------------------------- 列表

    /**
     * 行复用：旧实现往 ScrollView 里的 LinearLayout 一次性 addView，
     * 上限 MAX_ITEMS = 2000 行 × 5 个 View = 1 万个 View，全量 measure/layout → OOM 或长卡顿。
     */
    private inner class ItemAdapter : RecyclerView.Adapter<ItemHolder>() {
        override fun getItemCount(): Int = items.size
        override fun getItemViewType(position: Int): Int = 0
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ItemHolder =
            ItemHolder(buildRow(parent.context))

        override fun onBindViewHolder(holder: ItemHolder, position: Int) {
            holder.bind(items[position], picked.contains(items[position].uri.toString()))
        }
    }

    private inner class ItemHolder(private val row: LinearLayout) : RecyclerView.ViewHolder(row) {
        private val dot: View = row.getChildAt(0)
        private val name: TextView
        private val size: TextView

        init {
            val box = row.getChildAt(1) as LinearLayout
            name = box.getChildAt(0) as TextView
            size = box.getChildAt(1) as TextView
        }

        fun bind(item: Item, selected: Boolean) {
            name.text = item.name
            size.text = OutputRegistry.humanSize(item.size)
            paintDot(selected)
            row.setOnClickListener {
                val key = item.uri.toString()
                if (picked.contains(key)) picked.remove(key) else picked.add(key)
                paintDot(picked.contains(key))
                Motion.bump(dot, 1.25f, 180L)
                refreshAdd()
            }
        }

        private fun paintDot(selected: Boolean) {
            dot.background = ThemeEngine.shape(
                this@ScanActivity,
                if (selected) ThemeEngine.primary(this@ScanActivity)
                else ThemeEngine.textMute(this@ScanActivity),
                0
            )
        }
    }

    /** 行只建一次，之后靠 ViewHolder 复用。 */
    private fun buildRow(ctx: Context): LinearLayout {
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(
                Motion.dp(ctx, 10f).toInt(), Motion.dp(ctx, 10f).toInt(),
                Motion.dp(ctx, 10f).toInt(), Motion.dp(ctx, 10f).toInt()
            )
            background = ThemeEngine.shape(
                ctx, ThemeEngine.panelRow(ctx), ThemeEngine.divider(ctx),
                stroke = ThemeEngine.strokeWidth(ctx),
                corner = ThemeEngine.radiusSmall(ctx), chamfer = ThemeEngine.cutSmall(ctx)
            )
            layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = Motion.dp(ctx, 6f).toInt() }
            isClickable = true
            isFocusable = true
        }

        row.addView(View(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(
                Motion.dp(ctx, 4f).toInt(), Motion.dp(ctx, 18f).toInt()
            ).apply { marginEnd = Motion.dp(ctx, 10f).toInt() }
        })

        row.addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(TextView(ctx).apply {
                textSize = 13f
                includeFontPadding = false
                typeface = ThemeEngine.textTypeface(this@ScanActivity)
                setTextColor(ThemeEngine.text(ctx))
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
            })
            addView(TextView(ctx).apply {
                textSize = 11f
                includeFontPadding = false
                typeface = ThemeEngine.monoTypeface(this@ScanActivity)
                setTextColor(ThemeEngine.textDim(ctx))
                letterSpacing = 0.04f
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = Motion.dp(ctx, 3f).toInt() }
            })
        })

        Motion.attachPress(row, 0.985f)
        return row
    }

    private fun refreshAdd() {
        btnAdd.text = getString(R.string.scan_add_selected, picked.size)
        btnAdd.isEnabled = picked.isNotEmpty()
        btnAdd.alpha = if (picked.isNotEmpty()) 1f else 0.45f
    }

    private fun submit() {
        if (picked.isEmpty()) return
        val uris = ArrayList<Uri>()
        items.forEach { if (picked.contains(it.uri.toString())) uris.add(it.uri) }
        val target = intent?.getIntExtra(EXTRA_TARGET_PAGE, 0) ?: 0
        val main = MainActivity.instance
        if (main != null) {
            // 正常情况：壳还在，直接把文件交给目标页建任务
            main.enqueueToPage(uris, target)
            setResult(RESULT_OK)
        } else {
            // 壳被回收了：把结果带回去，由壳的 launcher 接手
            setResult(RESULT_OK, android.content.Intent().apply {
                putParcelableArrayListExtra("uris", uris)
                putExtra(EXTRA_TARGET_PAGE, target)
            })
        }
        finish()
    }
}
