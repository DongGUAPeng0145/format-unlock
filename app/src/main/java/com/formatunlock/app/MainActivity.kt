package com.formatunlock.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.formatunlock.app.task.TaskHub
import com.formatunlock.app.ui.Anim
import com.formatunlock.app.ui.ConvertPage
import com.formatunlock.app.ui.HomePage
import com.formatunlock.app.ui.Painter
import com.formatunlock.app.ui.SettingsPage
import com.formatunlock.app.ui.Skin
import com.formatunlock.app.ui.TabPage
import com.formatunlock.app.ui.TaskRunner
import com.formatunlock.app.ui.Tokens
import com.formatunlock.app.ui.ToolsPage
import com.formatunlock.app.ui.Widgets
import com.formatunlock.app.util.LockedScanner
import com.formatunlock.app.util.Prefs

/**
 * v7.0 主界面：四页底部导航（首页 / 转换 / 工具 / 设置）+ 左右滑动切页。
 *
 * ## 结构
 * ```
 * 根（纵向）
 *   ├─ 状态栏留白
 *   ├─ ViewPager2（承载 4 个 [TabPage]）
 *   ├─ 页面指示器（4 个页名 + 滑动指示条）
 *   ├─ 底部导航（4 个图标 + 页名）
 *   └─ 导航栏留白
 * ```
 *
 * ## 为什么页面用 View 而不是 Fragment
 * 四个页面共享同一套 [TaskHub] 监听与扫描结果，用 View 承载省掉 Fragment
 * 事务与生命周期样板；ViewPager2 的 `RecyclerView` 适配器直接返回页面的根视图，
 * 切页动画也完全由 [Anim.pageTransformer] 控制。
 *
 * ## 皮肤切换
 * `setTheme` 在 `super.onCreate` 之前调（[Skin.applyTo]）；
 * 换肤时设置页调 [requestSkinChange] → 这里 `recreate()`，
 * 全部视图与皮肤一起重建，不存在「半新半旧」的中间态。
 */
class MainActivity : AppCompatActivity(), TabPage.TabHost {

    companion object {
        /** 工具页（预设 / 扫描）需要回到主界面执行操作时用。 */
        @Volatile
        var instance: MainActivity? = null
            private set
    }

    override val context: Context get() = this

    private val tk: Tokens by lazy { Tokens(this) }

    private lateinit var root: LinearLayout
    private lateinit var pager: ViewPager2
    private lateinit var indicatorBar: View
    private lateinit var indicatorTrack: ViewGroup
    private lateinit var navButtons: ArrayList<LinearLayout>
    private lateinit var navIcons: ArrayList<android.widget.ImageView>
    private lateinit var navLabels: ArrayList<TextView>
    private lateinit var statusSpacer: View
    private lateinit var navSpacer: View

    private lateinit var pages: List<TabPage>
    private lateinit var homePage: HomePage
    private lateinit var convertPage: ConvertPage

    private var currentPage = 0
    private var skinIdAtCreate: String = ""

    // ── 启动器 ──────────────────────────────────────────────

    private lateinit var filePicker: ActivityResultLauncher<Array<String>>
    private lateinit var dirPicker: ActivityResultLauncher<Uri?>
    private lateinit var permRequest: ActivityResultLauncher<Array<String>>

    private var pendingKind = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        // setTheme 必须早于 super.onCreate
        Skin.applyTo(this)
        super.onCreate(savedInstanceState)
        skinIdAtCreate = Skin.current(this).id
        instance = this

        TaskHub.init(this)
        registerLaunchers()
        buildLayout()
        setContentView(root)
        applyInsets()
        Painter.apply(root)
        Anim.settleOnLayout(root)

        // 首次进入时 ViewPager2 不会回调 onPageSelected，
        // 必须手动调一次，否则首页的 onShown 与转换页的 TaskHub 监听都不会注册。
        switchPage(0)

        // 首页：启动即扫（有缓存先显示缓存）。
        //
        // 必须排在 switchPage(0) 之后并推迟到下一帧：ViewPager2 是懒加载的，
        // 此刻 HomePage 的视图多半还没建（onBindViewHolder 要等第一次 layout 才跑），
        // 同步回调会撞 UninitializedPropertyAccessException —— v7.0.0「点开就闪退」。
        // HomePage 内部另有 isCreated 守卫与 pending 回放兜底，这里只是把顺序摆正。
        root.post {
            if (isFinishing || isDestroyed) return@post
            showCachedScan()
            if (Prefs.autoScanLocked(this)) {
                requestLockedScan(false)
            }
        }
    }

    // ── 布局 ────────────────────────────────────────────────

    private fun buildLayout() {
        WindowCompat.setDecorFitsSystemWindows(window, false)

        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            setBackgroundColor(tk.bg)
        }

        statusSpacer = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0)
        }
        root.addView(statusSpacer)

        homePage = HomePage(this)
        convertPage = ConvertPage(this)
        pages = listOf(
            homePage,
            convertPage,
            ToolsPage(this),
            SettingsPage(this),
        )

        pager = ViewPager2(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            adapter = PageAdapter()
            offscreenPageLimit = 1
            isUserInputEnabled = true
            setPageTransformer(Anim.pageTransformer())
            registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
                override fun onPageScrolled(
                    position: Int,
                    positionOffset: Float,
                    positionOffsetPixels: Int,
                ) {
                    paintIndicator(position + positionOffset)
                }

                override fun onPageSelected(position: Int) {
                    switchPage(position)
                }
            })
        }
        root.addView(pager)

        root.addView(buildIndicator())
        root.addView(buildNavBar())

        navSpacer = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0)
        }
        root.addView(navSpacer)
    }

    /** 页面指示器：四个页名 + 一条会滑动的指示条。 */
    private fun buildIndicator(): View {
        val wrap = Widgets.column(this)
        wrap.setPadding(tk.dpInt(16f), tk.dpInt(6f), tk.dpInt(16f), tk.dpInt(4f))
        indicatorTrack = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, tk.dpInt(3f))
        }
        indicatorBar = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, tk.dpInt(3f))
            setBackgroundColor(tk.primary)
        }
        indicatorTrack.addView(indicatorBar)
        indicatorTrack.addOnLayoutChangeListener { _, l, t, r, b, _, _, _, _ ->
            val w = r - l
            if (w > 0) {
                indicatorBar.layoutParams = LinearLayout.LayoutParams(w / pages.size, tk.dpInt(3f))
                indicatorBar.requestLayout()
                paintIndicator(currentPage.toFloat())
            }
        }
        wrap.addView(indicatorTrack)
        return wrap
    }

    private fun buildNavBar(): View {
        val bar = Widgets.column(this)
        bar.tag = Painter.PANEL_FLAT
        bar.setBackgroundColor(tk.navBg)
        val row = Widgets.row(this)
        row.setPadding(tk.dpInt(8f), tk.dpInt(8f), tk.dpInt(8f), tk.dpInt(8f))
        row.gravity = Gravity.CENTER_VERTICAL

        navButtons = ArrayList()
        navIcons = ArrayList()
        navLabels = ArrayList()
        val iconRes = listOf(R.drawable.ic_music, R.drawable.ic_swap, R.drawable.ic_more, R.drawable.ic_settings)

        pages.forEachIndexed { i, page ->
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                isClickable = true
                isFocusable = true
                setPadding(0, tk.dpInt(6f), 0, tk.dpInt(6f))
            }
            val icon = Widgets.icon(this, iconRes[i], 22f, Painter.ICON)
            cell.addView(icon)
            val label = Widgets.text(this, Painter.TEXT_MUTE, 11f, getString(page.titleRes), 1)
            label.gravity = Gravity.CENTER
            Widgets.marginVerticalDp(label, 4f, 0f)
            cell.addView(label)

            Anim.attachPress(cell)
            cell.setOnClickListener { pager.setCurrentItem(i, true) }

            navButtons.add(cell)
            navIcons.add(icon)
            navLabels.add(label)
            row.addView(cell)
        }
        bar.addView(row)
        return bar
    }

    private fun applyInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
            )
            statusSpacer.layoutParams.height = bars.top
            statusSpacer.requestLayout()
            navSpacer.layoutParams.height = bars.bottom
            navSpacer.requestLayout()
            insets
        }
        ViewCompat.requestApplyInsets(root)
    }

    // ── 切页 ────────────────────────────────────────────────

    private fun paintIndicator(progress: Float) {
        val trackW = indicatorTrack.width
        if (trackW <= 0) return
        val cell = trackW.toFloat() / pages.size
        indicatorBar.translationX = progress * cell
    }

    private fun switchPage(position: Int) {
        val prev = currentPage
        currentPage = position
        if (prev != position) pages.getOrNull(prev)?.onHidden()
        pages[position].onShown()
        navIcons.forEachIndexed { i, icon ->
            val on = i == position
            icon.setColorFilter(if (on) tk.navOn else tk.navOff)
            icon.alpha = if (on) 1f else 0.7f
            Anim.bump(icon, if (on) 1.18f else 1f, 180L)
        }
        navLabels.forEachIndexed { i, label ->
            label.setTextColor(if (i == position) tk.navOn else tk.navOff)
        }
        Anim.settlePage(pager, position)
    }

    /** ViewPager2 的页面容器：一个 FrameLayout 装着 TabPage 的视图。 */
    private class PageHolder(val root: View) : RecyclerView.ViewHolder(root)

    // ── ViewPager2 适配器 ───────────────────────────────────

    private inner class PageAdapter : RecyclerView.Adapter<PageHolder>() {

        override fun getItemCount(): Int = pages.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageHolder {
            // 直接把页面视图塞进一个 FrameLayout 里，交给 RecyclerView 复用
            val frame = android.widget.FrameLayout(this@MainActivity).apply {
                layoutParams = RecyclerView.LayoutParams(
                    RecyclerView.LayoutParams.MATCH_PARENT,
                    RecyclerView.LayoutParams.MATCH_PARENT,
                )
            }
            return PageHolder(frame)
        }

        override fun onBindViewHolder(holder: PageHolder, position: Int) {
            val frame = holder.root as android.widget.FrameLayout
            val page = pages[position]
            val view = page.obtain(frame)
            if (view.parent !== frame) {
                (view.parent as? ViewGroup)?.removeView(view)
                frame.removeAllViews()
                frame.addView(
                    view,
                    android.widget.FrameLayout.LayoutParams(
                        android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                        android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                    ),
                )
            }
        }
    }

    // ── 启动器注册 ──────────────────────────────────────────

    private fun registerLaunchers() {
        filePicker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            if (uris.isNullOrEmpty()) return@registerForActivityResult
            uris.forEach { uri ->
                runCatching {
                    contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                }
            }
            convertPage.onFilesPicked(uris)
            toast(getString(R.string.toast_picked, uris.size))
        }

        dirPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri == null) return@registerForActivityResult
            runCatching {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            Prefs.setOutputDir(this, uri, dirLabelOf(uri))
            toast(getString(R.string.dir_set_ok, dirLabelOf(uri)))
            (pages.getOrNull(3) as? SettingsPage)?.refreshDir()
        }

        permRequest = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            val granted = result.values.any { it }
            if (granted) {
                startScan(force = true)
            } else {
                toast(getString(R.string.locked_perm_denied))
                homePage.onScanFinished(
                    LockedScanner.Result(emptyList(), 0, 0L, false, getString(R.string.locked_perm_needed)),
                )
            }
        }
    }

    private fun dirLabelOf(uri: Uri): String {
        val raw = runCatching { uri.lastPathSegment }.getOrNull().orEmpty()
        val tail = raw.substringAfterLast('/').substringAfterLast(':')
        return if (tail.isBlank()) getString(R.string.output_dir) else tail
    }

    // ── TabHost 实现 ────────────────────────────────────────

    override fun toast(message: CharSequence) {
        if (message.isEmpty()) return
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    override fun longToast(message: CharSequence) {
        if (message.isEmpty()) return
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    override fun confirm(
        title: CharSequence,
        message: CharSequence,
        positive: CharSequence,
        onYes: () -> Unit,
    ) {
        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(message)
            .setNegativeButton(R.string.common_cancel, null)
            .setPositiveButton(positive) { _, _ -> onYes() }
            .show()
    }

    override fun openTool(kind: TabPage.ToolKind) {
        val cls = when (kind) {
            TabPage.ToolKind.SCAN -> ScanActivity::class.java
            TabPage.ToolKind.OUTPUTS -> OutputsActivity::class.java
            TabPage.ToolKind.PRESETS -> PresetsActivity::class.java
            TabPage.ToolKind.HISTORY -> HistoryActivity::class.java
            TabPage.ToolKind.INFO -> InfoActivity::class.java
            TabPage.ToolKind.HASH -> HashActivity::class.java
            TabPage.ToolKind.DUPLICATE -> DuplicateActivity::class.java
            TabPage.ToolKind.LICENSES -> LicensesActivity::class.java
        }
        startActivity(Intent(this, cls))
    }

    override fun requestSkinChange() {
        recreate()
    }

    override fun pickFilesFor(kindIndex: Int) {
        pendingKind = kindIndex
        val mime = when (kindIndex) {
            0 -> arrayOf("image/*")
            1 -> arrayOf("audio/*")
            2 -> arrayOf("video/*")
            else -> arrayOf("image/*")
        }
        runCatching { filePicker.launch(mime) }
            .onFailure { toast(getString(R.string.toast_no_pick_first)) }
    }

    override fun pickOutputDir() {
        runCatching { dirPicker.launch(null) }
            .onFailure { toast(getString(R.string.open_dir_failed)) }
    }

    override fun resetOutputDir() {
        Prefs.setOutputDir(this, null, null)
        toast(getString(R.string.dir_reset_ok))
        (pages.getOrNull(3) as? SettingsPage)?.refreshDir()
    }

    // ── 加密歌曲扫描 ────────────────────────────────────────

    override fun requestLockedScan(force: Boolean) {
        if (!hasMediaPermission()) {
            if (force) {
                permRequest.launch(requiredPermissions())
            } else {
                homePage.onScanFinished(
                    LockedScanner.Result(emptyList(), 0, 0L, false, getString(R.string.locked_perm_needed)),
                )
            }
            return
        }
        startScan(force)
    }

    private fun showCachedScan() {
        val cached = LockedScanner.cache ?: return
        homePage.onScanFinished(cached)
    }

    private fun startScan(force: Boolean) {
        val cached = LockedScanner.cache
        if (!force && cached != null) {
            homePage.onScanFinished(cached)
            return
        }
        if (scanRunning) return
        scanRunning = true
        homePage.onScanStarted()
        LockedScanner.resetCancel()
        val appCtx = applicationContext
        Thread({
            val result = LockedScanner.scan(appCtx) { scanned, _ ->
                runOnUiThread { homePage.onScanProgress(scanned) }
            }
            runOnUiThread {
                scanRunning = false
                homePage.onScanFinished(result)
            }
        }, "locked-scan").apply {
            isDaemon = true
            start()
        }
    }

    private var scanRunning = false

    private fun hasMediaPermission(): Boolean = requiredPermissions().any {
        ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
    }

    private fun requiredPermissions(): Array<String> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        arrayOf(
            Manifest.permission.READ_MEDIA_AUDIO,
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
        )
    } else {
        arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    override fun decryptLocked(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val n = TaskRunner.enqueueUnlock(this, uris)
        toast(getString(R.string.locked_added_count, n))
        // 跳到首页看队列
        pager.setCurrentItem(0, true)
        homePage.refresh()
    }

    /**
     * 工具页（文件扫描）用：把一批文件直接加入指定功能页的队列。
     *
     * 转换页的格式 / 参数保持用户当前的选择，只有类型变了才回到第 0 项。
     *
     * @param page [com.formatunlock.app.util.Pages] 里的功能页
     * @return 实际入队的个数
     */
    fun enqueueToPage(uris: List<Uri>, page: Int): Int {
        if (uris.isEmpty()) return 0
        val n = convertPage.enqueueForPage(page, uris)
        if (n > 0) {
            toast(getString(R.string.toast_started, n))
            pager.setCurrentItem(1, true)
        }
        return n
    }

    // ── 预设页（PresetsActivity）用 ────────────────────────

    /** 转换页当前类型对应的 page 值。 */
    fun currentPageForPreset(): Int = convertPage.currentPageValue()

    fun currentFormatIndex(): Int = convertPage.currentFormatIndex()

    fun currentOptionIndex(): Int = convertPage.currentOptionIndex()

    /** 套用预设：切类型 + 选格式 + 选参数，并跳到转换页。 */
    fun applyPreset(page: Int, formatIndex: Int, optionIndex: Int) {
        convertPage.applySelection(page, formatIndex, optionIndex)
        pager.setCurrentItem(1, true)
    }

    // ── 生命周期 ────────────────────────────────────────────

    override fun onResume() {
        super.onResume()
        // 皮肤在别的页面被改过 → 整体重建
        if (Skin.current(this).id != skinIdAtCreate) {
            recreate()
            return
        }
        pages.getOrNull(currentPage)?.refresh()
    }

    override fun onDestroy() {
        LockedScanner.cancel()
        if (instance === this) instance = null
        super.onDestroy()
    }
}
