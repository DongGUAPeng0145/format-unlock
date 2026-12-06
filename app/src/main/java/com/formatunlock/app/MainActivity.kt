package com.formatunlock.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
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
import com.formatunlock.app.util.Pages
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
        private const val TAG = "MainActivity"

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
    private lateinit var tabLabels: ArrayList<TextView>
    private lateinit var statusSpacer: View
    private lateinit var navSpacer: View

    private lateinit var pages: List<TabPage>
    private lateinit var homePage: HomePage
    private lateinit var convertPage: ConvertPage

    private var currentPage = 0
    private var skinIdAtCreate: String = ""

    /**
     * [pages] / [homePage] / [convertPage] 是否已经建好。
     *
     * 正常路径下 `buildLayout()` 在 `onCreate` 里同步跑完，这个标志永远是 true；
     * 它挡的是**异常**路径：`buildLayout()` 中途抛错（比如资源 / 主题问题）时
     * `pages` 等 lateinit 仍是未初始化状态，此后任何回调（启动器、外部 Activity
     * 通过 [instance] 回调、onResume）再碰 `homePage.refresh()` 之类就会二次崩溃，
     * 把真正的原因盖住。只挡这一层，正常语义不变。
     */
    private var pagesReady = false

    // ── 页面回调用的小工具 ──────────────────────────────────

    /**
     * 记一条「启动期/异步期 UI 刷新失败」，**只记不杀**。
     *
     * 落盘复用 [CrashGuard.record]（App 里已经 `CrashGuard.install`），
     * 不新造文件写入逻辑。注意：这里绝不吞掉正常业务的异常 —— 只用于
     * 包页面刷新这一类「就算失败也不该让用户闪退」的调用。
     */
    private fun logUiFailure(where: String, e: Throwable) {
        Log.e(TAG, "$where failed", e)
        runCatching { CrashGuard.record(this, "UI 刷新失败 @ $where", CrashGuard.describe(e)) }
    }

    /**
     * 页面没建好时记一笔并跳过 UI 动作。
     *
     * @return true 表示「没建好，调用方应当跳过 UI 部分」，此时已落日志。
     */
    private fun skipIfPagesNotReady(where: String): Boolean {
        if (pagesReady) return false
        Log.e(TAG, "$where: 页面未就绪（buildLayout 未完成），跳过 UI 刷新")
        runCatching { CrashGuard.record(this, "页面未就绪 @ $where", "pagesReady == false") }
        return true
    }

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
        //
        // 只包「页面刷新类」调用：switchPage 里的 pages[position].onShown() 属于刷新，
        // 失败最多是首屏统计数字不对，不该让 Activity 起不来；setContentView /
        // super.onCreate / 布局构建一律不包，真问题必须继续炸出来。
        runCatching { switchPage(0) }
            .onFailure { logUiFailure("onCreate/switchPage(0)", it) }

        // 首页：启动即扫（有缓存先显示缓存）。
        //
        // 必须排在 switchPage(0) 之后并推迟到下一帧：ViewPager2 是懒加载的，
        // 此刻 HomePage 的视图多半还没建（onBindViewHolder 要等第一次 layout 才跑），
        // 同步回调会撞 UninitializedPropertyAccessException —— v7.0.0「点开就闪退」。
        // HomePage 内部另有 isCreated 守卫 + 每个入口独立的 pending 回放兜底，
        // 这里只是把顺序摆正。
        root.post {
            if (isFinishing || isDestroyed) return@post
            runCatching {
                showCachedScan()
                if (Prefs.autoScanLocked(this)) {
                    requestLockedScan(false)
                }
            }.onFailure { logUiFailure("onCreate/首屏扫描", it) }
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

        // 到这里才敢说「页面的容器都齐了」。放在最后一行：中途抛错就保持 false，
        // 之后的 onResume / 启动器回调 / 外部 Activity 通过 instance 的调用
        // 一律走「跳过 + 记录」，而不是去碰还没初始化的 lateinit。
        pagesReady = true
    }

    /**
     * 页面指示器：一排可点击的页名 + 一条会滑动的指示条。
     *
     * 页名本身就是切换按钮（除了底部导航栏，顶部也能点）。点击区按整格算，
     * 高度由内边距撑到 36dp 以上，避免只能点到文字本身。
     */
    private fun buildIndicator(): View {
        val wrap = Widgets.column(this)
        wrap.setPadding(tk.dpInt(16f), tk.dpInt(4f), tk.dpInt(16f), tk.dpInt(4f))

        val tabs = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }
        tabLabels = ArrayList()
        pages.forEachIndexed { i, page ->
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                isClickable = true
                isFocusable = true
                setPadding(0, tk.dpInt(8f), 0, tk.dpInt(6f))
            }
            val label = Widgets.text(this, Painter.TEXT_MUTE, 11.5f, getString(page.titleRes), 1)
            label.gravity = Gravity.CENTER
            cell.addView(label)

            Anim.attachPress(cell, 0.94f)
            cell.setOnClickListener { goToPage(i) }

            tabLabels.add(label)
            tabs.addView(cell)
        }
        wrap.addView(tabs)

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
            cell.setOnClickListener { goToPage(i) }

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
        // pages / indicatorTrack / indicatorBar 都是 lateinit，布局没建完就别碰。
        if (!pagesReady) return
        val trackW = indicatorTrack.width
        if (trackW <= 0) return
        val cell = trackW.toFloat() / pages.size
        indicatorBar.translationX = progress * cell
    }

    /**
     * 点按切页。
     *
     * 相邻页走平滑滑动；跨两页以上直接跳过去 —— 让 ViewPager2 把中间页逐帧
     * 划一遍既慢又毫无意义（还会把中间页的入场动画误触发一遍）。
     */
    private fun goToPage(position: Int) {
        if (!pagesReady) {
            Log.e(TAG, "goToPage($position): 页面未就绪，跳过")
            return
        }
        if (position !in pages.indices) return
        if (position == currentPage) {
            // 已经在目标页，再点一下只做一次轻微反馈，不重播整页动画。
            tabLabels.getOrNull(position)?.let { Anim.bump(it, 1.06f, 160L) }
            return
        }
        val smooth = kotlin.math.abs(position - currentPage) <= 1
        pager.setCurrentItem(position, smooth)
    }

    private fun switchPage(position: Int) {
        // pages / navIcons / navLabels / pager 全是 lateinit；布局没建完就调会直接炸。
        if (!pagesReady) {
            Log.e(TAG, "switchPage($position): 页面未就绪，跳过")
            return
        }
        val prev = currentPage
        currentPage = position
        if (prev != position) pages.getOrNull(prev)?.onHidden()
        pages.getOrNull(position)?.onShown()
        navIcons.forEachIndexed { i, icon ->
            val on = i == position
            icon.setColorFilter(if (on) tk.navOn else tk.navOff)
            icon.alpha = if (on) 1f else 0.7f
            Anim.bump(icon, if (on) 1.18f else 1f, 180L)
        }
        navLabels.forEachIndexed { i, label ->
            label.setTextColor(if (i == position) tk.navOn else tk.navOff)
        }
        tabLabels.forEachIndexed { i, label ->
            val on = i == position
            label.setTextColor(if (on) tk.primary else tk.textMute)
            label.alpha = if (on) 1f else 0.78f
        }
        Anim.settlePage(pager, position)
        // 瞬时跳转（跨两页以上）不会有 onPageScrolled 来推进指示条，这里补一次归位。
        // 平滑滑动时此刻仍处于 SETTLING，交给 onPageScrolled 逐帧推进，避免指示条先跳后回。
        pager.post {
            if (pagesReady && pager.scrollState == ViewPager2.SCROLL_STATE_IDLE) {
                paintIndicator(currentPage.toFloat())
            }
        }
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
            // RecyclerView 复用 frame：越界或空页必须直接跳过，不能硬索引。
            val page = pages.getOrNull(position) ?: return
            val view = page.obtain(frame)
            // 判据是「frame 里恰好只有这一个孩子」，不能只判 parent：
            // frame 被 RecyclerView 复用时 parent 可能仍指向它，但孩子已被换掉。
            if (view.parent !== frame || frame.childCount != 1 || frame.getChildAt(0) !== view) {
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
            // convertPage 是 lateinit：布局没建完（buildLayout 中途抛错）时碰不得。
            // onFilesPicked 内部只写普通字段 / 走 isInitialized 守卫，跳过 UI 也不丢数据，
            // 所以这里直接跳过并记录，不另存一份。
            if (skipIfPagesNotReady("filePicker/onFilesPicked")) return@registerForActivityResult
            runCatching { convertPage.onFilesPicked(uris) }
                .onFailure { logUiFailure("filePicker/onFilesPicked", it) }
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
            refreshSettingsDir()
        }

        permRequest = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            val granted = result.values.any { it }
            if (granted) {
                startScan(force = true)
            } else {
                toast(getString(R.string.locked_perm_denied))
                if (skipIfPagesNotReady("permRequest/onScanFinished")) return@registerForActivityResult
                runCatching {
                    homePage.onScanFinished(
                        LockedScanner.Result(emptyList(), 0, 0L, false, getString(R.string.locked_perm_needed)),
                    )
                }.onFailure { logUiFailure("permRequest/onScanFinished", it) }
            }
        }
    }

    /**
     * 通知设置页刷新「输出目录」一行。
     *
     * 设置页还没建视图时 [SettingsPage.refreshDir] 自己会 no-op（字段守卫）。
     * `pages` 本身是 lateinit，所以先确认布局建完。
     */
    private fun refreshSettingsDir() {
        if (skipIfPagesNotReady("settings/refreshDir")) return
        runCatching { (pages.getOrNull(3) as? SettingsPage)?.refreshDir() }
            .onFailure { logUiFailure("settings/refreshDir", it) }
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
        refreshSettingsDir()
    }

    // ── 加密歌曲扫描 ────────────────────────────────────────

    override fun requestLockedScan(force: Boolean) {
        if (!hasMediaPermission()) {
            if (force) {
                // permRequest 只可能在布局建完之后才被点到（按钮在页面里），
                // 但仍然挡一层：lateinit 启动器在极端情况下可能还没注册。
                runCatching { permRequest.launch(requiredPermissions()) }
                    .onFailure { logUiFailure("requestLockedScan/permRequest", it) }
            } else {
                if (skipIfPagesNotReady("requestLockedScan/onScanFinished")) return
                runCatching {
                    homePage.onScanFinished(
                        LockedScanner.Result(emptyList(), 0, 0L, false, getString(R.string.locked_perm_needed)),
                    )
                }.onFailure { logUiFailure("requestLockedScan/onScanFinished", it) }
            }
            return
        }
        startScan(force)
    }

    private fun showCachedScan() {
        val cached = LockedScanner.cache ?: return
        if (skipIfPagesNotReady("showCachedScan/onScanFinished")) return
        // HomePage 内部还有 pendingResult 兜底（视图没建就存起来等回放），
        // 所以这里只是最后一道保险，不改变任何正常结果。
        runCatching { homePage.onScanFinished(cached) }
            .onFailure { logUiFailure("showCachedScan/onScanFinished", it) }
    }

    private fun startScan(force: Boolean) {
        val cached = LockedScanner.cache
        if (!force && cached != null) {
            if (skipIfPagesNotReady("startScan/cached")) return
            runCatching { homePage.onScanFinished(cached) }
                .onFailure { logUiFailure("startScan/cached", it) }
            return
        }
        if (scanRunning) return
        // 扫描本身不依赖视图，但「开始/进度/结束」三个回调都要打到 HomePage 上；
        // 布局没建完就干脆不启动这一轮，免得回调全打在未初始化的字段上。
        // 正常路径 pagesReady 恒为 true，行为不变。
        if (skipIfPagesNotReady("startScan")) return
        scanRunning = true
        runCatching { homePage.onScanStarted() }
            .onFailure { logUiFailure("startScan/onScanStarted", it) }
        LockedScanner.resetCancel()
        val appCtx = applicationContext
        Thread({
            // 后台线程里抛异常 = 整个 App 直接没（没有界面给用户看），
            // 所以这里接住并**转成界面上看得见的失败**（走 onScanFinished 的 error 分支），
            // 同时落一份到崩溃日志 —— 既不死，也不是静默错乱。
            val outcome = runCatching {
                LockedScanner.scan(appCtx) { scanned, _ ->
                    runOnUiThread {
                        runCatching { homePage.onScanProgress(scanned) }
                            .onFailure { logUiFailure("scan/onScanProgress", it) }
                    }
                }
            }
            val result = outcome.getOrElse { e ->
                logUiFailure("scan", e)
                LockedScanner.Result(
                    emptyList(),
                    0,
                    0L,
                    false,
                    e.message ?: e.javaClass.simpleName,
                )
            }
            runOnUiThread {
                scanRunning = false
                runCatching { homePage.onScanFinished(result) }
                    .onFailure { logUiFailure("scan/onScanFinished", it) }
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
        // 入队本身不碰视图，必须照常执行（不能因为 UI 没建好就丢掉用户选的文件）。
        val n = TaskRunner.enqueueUnlock(this, uris)
        toast(getString(R.string.locked_added_count, n))
        // 只有「跳到首页看队列」这部分是纯 UI，未就绪就跳过并记录。
        if (skipIfPagesNotReady("decryptLocked")) return
        runCatching {
            pager.setCurrentItem(0, true)
            homePage.refresh()
        }.onFailure { logUiFailure("decryptLocked/refresh", it) }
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
        // convertPage 是 lateinit：布局没建完就无从入队，记一笔并如实返回 0。
        // （enqueueForPage 内部对视图字段都有 isInitialized 守卫，这里挡的是 lateinit 本身。）
        if (skipIfPagesNotReady("enqueueToPage")) return 0
        val n = runCatching { convertPage.enqueueForPage(page, uris) }
            .onFailure { logUiFailure("enqueueToPage/enqueueForPage", it) }
            .getOrDefault(0)
        if (n > 0) {
            toast(getString(R.string.toast_started, n))
            runCatching { pager.setCurrentItem(1, true) }
                .onFailure { logUiFailure("enqueueToPage/setCurrentItem", it) }
        }
        return n
    }

    // ── 预设页（PresetsActivity）用 ────────────────────────

    /** 转换页当前类型对应的 page 值。 */
    fun currentPageForPreset(): Int =
        if (!pagesReady) Pages.IMAGE else convertPage.currentPageValue()

    fun currentFormatIndex(): Int = if (!pagesReady) 0 else convertPage.currentFormatIndex()

    fun currentOptionIndex(): Int = if (!pagesReady) 0 else convertPage.currentOptionIndex()

    /** 套用预设：切类型 + 选格式 + 选参数，并跳到转换页。 */
    fun applyPreset(page: Int, formatIndex: Int, optionIndex: Int) {
        // convertPage.applySelection 只写普通字段 + 守卫式重绘，未就绪时跳过 UI 部分。
        if (skipIfPagesNotReady("applyPreset")) return
        runCatching { convertPage.applySelection(page, formatIndex, optionIndex) }
            .onFailure { logUiFailure("applyPreset/applySelection", it) }
        runCatching { pager.setCurrentItem(1, true) }
            .onFailure { logUiFailure("applyPreset/setCurrentItem", it) }
    }

    // ── 生命周期 ────────────────────────────────────────────

    override fun onResume() {
        super.onResume()
        // 皮肤在别的页面被改过 → 整体重建
        if (Skin.current(this).id != skinIdAtCreate) {
            recreate()
            return
        }
        // 布局没建完（buildLayout 抛过错）→ 没有页面可刷新。
        // 正常路径下这里永远是 true，不改变任何既有行为。
        if (!pagesReady) {
            Log.e(TAG, "onResume: 页面未就绪，跳过 refresh()")
            return
        }
        runCatching { pages.getOrNull(currentPage)?.refresh() }
            .onFailure { logUiFailure("onResume/refresh", it) }
    }

    override fun onDestroy() {
        LockedScanner.cancel()
        if (instance === this) instance = null
        super.onDestroy()
    }
}
