package com.formatunlock.app

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import androidx.viewpager2.adapter.FragmentStateAdapter
import androidx.viewpager2.widget.ViewPager2
import com.formatunlock.app.task.TaskHub
import com.formatunlock.app.ui.AppPages
import com.formatunlock.app.ui.AppTheme
import com.formatunlock.app.ui.ConvertFragment
import com.formatunlock.app.ui.Motion
import com.formatunlock.app.ui.OcrFragment
import com.formatunlock.app.ui.ThemeEngine
import com.formatunlock.app.ui.UnlockFragment
import com.formatunlock.app.util.OutputSink
import com.formatunlock.app.util.Prefs

/**
 * 单 Activity + ViewPager2 的四页壳。
 *
 * v2.1 的两条硬规则：
 *  1. 所有可选项都在首页 —— 输出目录、打开/重置目录、并发线程数、主题、扫描、输出管理、
 *     预设、历史全部平铺在 HUD 头部，不再有「设置」这样的二级面板。
 *  2. 页面切换只靠左右滑动 —— 底部只是不可点击的指示器，滑块跟随手指实时连续位移。
 *
 * v6.0：
 *  - setContentView 之前先 setTheme(AppTheme.current(...).styleRes)，四套主题随时切；
 *  - 整棵树交给 [ThemeEngine.apply]，颜色/形状/字体全部按当前主题绘制；
 *  - 所有动画走 [Motion]（切页、入场、状态回弹、呼吸、按压），不再散落在各处 animate()。
 */
class MainActivity : AppCompatActivity() {

    companion object {
        /** 单进程内唯一的壳实例，供子页（如扫描页）回传一批 Uri 时直接调用。 */
        @Volatile
        var instance: MainActivity? = null
            private set
    }

    private lateinit var pager: ViewPager2
    private lateinit var heroTitle: TextView
    private lateinit var heroSub: TextView
    private lateinit var statRunning: TextView
    private lateinit var statOk: TextView
    private lateinit var statFail: TextView
    private lateinit var statTotal: TextView
    private lateinit var hudStatus: TextView
    private lateinit var statusDot: View
    private lateinit var themeName: TextView

    private lateinit var dirLabel: TextView
    private lateinit var threadsLabel: TextView

    private lateinit var indicatorTrack: View
    private lateinit var indicatorBar: View
    private val indicatorLabels = ArrayList<TextView>()

    private var currentPage = AppPages.UNLOCK

    /** 记录 onCreate 时用的主题 id，onResume 时不一致就 recreate 一次让新主题生效。 */
    private var themeIdAtCreate = ""

    /** 上一次统计里的 busy 状态：呼吸链只在它翻转时重建（见 refreshStats 注释）。 */
    private var lastBusy = false

    /** 扫描页用 startActivityForResult 回来时的契约（子页没拿到 instance 时走这条路）。 */
    private val scanLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
            val data = res.data ?: return@registerForActivityResult
            val uris = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                data.getParcelableArrayListExtra("uris", Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                data.getParcelableArrayListExtra<Uri>("uris")
            } ?: return@registerForActivityResult
            val page = data.getIntExtra(ScanActivity.EXTRA_TARGET_PAGE, currentPage)
            enqueueToPage(uris, page)
        }

    private val dirPicker =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
            if (uri == null) return@registerForActivityResult
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching { contentResolver.takePersistableUriPermission(uri, flags) }
            Prefs.setOutputDir(this, uri, dirLabelOf(uri))
            toast(getString(R.string.dir_set_ok, OutputSink.dirLabel(this)))
            refreshGlobalBar()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        // 主题必须在 setContentView 之前生效
        val theme = AppTheme.current(this)
        themeIdAtCreate = theme.id
        setTheme(theme.styleRes)
        super.onCreate(savedInstanceState)
        instance = this
        setContentView(R.layout.activity_main)
        TaskHub.init(applicationContext)

        pager = findViewById(R.id.pager)
        heroTitle = findViewById(R.id.tv_hero_title)
        heroSub = findViewById(R.id.tv_hero_sub)
        statRunning = findViewById(R.id.tv_stat_running)
        statOk = findViewById(R.id.tv_stat_ok)
        statFail = findViewById(R.id.tv_stat_fail)
        statTotal = findViewById(R.id.tv_stat_total)
        hudStatus = findViewById(R.id.tv_hud_status)
        statusDot = findViewById(R.id.v_status_dot)
        themeName = findViewById(R.id.tv_theme_name)
        dirLabel = findViewById(R.id.tv_dir_global)
        threadsLabel = findViewById(R.id.tv_threads)
        indicatorTrack = findViewById(R.id.indicator_track)
        indicatorBar = findViewById(R.id.indicator_bar)

        // 整棵树按当前主题上色 / 上形状 / 上字体
        ThemeEngine.apply(findViewById(R.id.hero))
        ThemeEngine.apply(findViewById(R.id.overview_card))
        ThemeEngine.apply(findViewById(R.id.bottom_bar))

        applyWindowInsets()
        setupIndicator()
        setupPager()
        setupGlobalBar()
        applyHeroText(currentPage, animate = false)
        refreshGlobalBar()
        refreshStats()

        // 首次布局完成后把头部 / 总览卡错峰入场
        findViewById<View>(R.id.hero).post {
            Motion.enterGroup(
                listOf(
                    findViewById(R.id.tv_hero_title),
                    findViewById(R.id.tv_hero_sub),
                    findViewById(R.id.tool_row)
                ),
                dy = 8f
            )
            Motion.enter(findViewById(R.id.overview_card), 60L, dp(10).toFloat())
        }
    }

    // ------------------------------------------------------------ 边距与状态栏

    private fun applyWindowInsets() {
        val space = findViewById<View>(R.id.status_bar_space)
        // 指示条要根据 track 的实际宽度算滑块尺寸，布局完成后再算一次
        indicatorTrack.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> layoutIndicator() }
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.hero)) { _, insets ->
            val top = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top
            space.layoutParams = space.layoutParams.apply { height = top }
            val nav = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            findViewById<View>(R.id.bottom_bar).setPadding(0, dp(9), 0, minOf(nav, dp(34)))
            insets
        }
        ViewCompat.requestApplyInsets(findViewById(R.id.hero))
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    // ------------------------------------------------- 底部指示器（不可点击）

    /** 四个页名 + 滑块，全部只读；不响应点击，切换只能靠滑动。 */
    private fun setupIndicator() {
        val row = findViewById<LinearLayout>(R.id.page_indicator)
        row.removeAllViews()
        indicatorLabels.clear()
        for (i in 0 until AppPages.COUNT) {
            val tv = TextView(this)
            tv.text = getString(AppPages.tabRes(i))
            tv.gravity = Gravity.CENTER
            tv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 10f)
            tv.typeface = ThemeEngine.monoTypeface(this)
            tv.letterSpacing = 0.08f
            tv.includeFontPadding = false
            tv.isClickable = false
            tv.isFocusable = false
            tv.setTextColor(ThemeEngine.textDim(this))
            val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            row.addView(tv, lp)
            indicatorLabels.add(tv)
        }
        paintIndicator(currentPage.toFloat(), 0f)
    }

    private fun layoutIndicator() {
        val w = indicatorTrack.width
        if (w <= 0) return
        val barW = w / AppPages.COUNT
        val lp = indicatorBar.layoutParams
        // ⚠️ 必须短路：indicator_bar 是 indicator_track 的子 View，无条件 requestLayout()
        // 会让父容器重新 layout → 上面的 OnLayoutChangeListener 再触发一次 layoutIndicator()
        // → 每次 inset / 旋转 / 相邻文本变化都白跑一整轮 layout。宽度没变就不请求。
        if (lp.width == barW) return
        lp.width = barW
        indicatorBar.layoutParams = lp
        indicatorBar.requestLayout()
        paintIndicator(currentPage.toFloat(), 0f)
    }

    /**
     * 指示器完全是「跟随」的：position 是连续的 currentItem + offset，
     * 滑块按比例位移，页名颜色跟着最近的一页走。不响应任何点击。
     */
    private fun paintIndicator(position: Float, offset: Float) {
        val w = indicatorTrack.width
        val progress = position + offset
        if (w > 0) {
            val barW = w.toFloat() / AppPages.COUNT
            indicatorBar.translationX = progress * barW
        }
        val nearest = Math.round(progress).coerceIn(0, AppPages.COUNT - 1)
        val activeColor = ThemeEngine.primary(this)
        val idleColor = ThemeEngine.textDim(this)
        for (i in indicatorLabels.indices) {
            val active = i == nearest
            val tv = indicatorLabels[i]
            val target = if (active) 1f else 0.5f
            if (tv.alpha != target) tv.alpha = target
            tv.setTextColor(if (active) activeColor else idleColor)
        }
    }

    // ------------------------------------------------------------------ 分页

    private fun setupPager() {
        pager.adapter = object : FragmentStateAdapter(this) {
            override fun getItemCount(): Int = AppPages.COUNT
            override fun createFragment(position: Int): Fragment = when (position) {
                AppPages.OCR -> OcrFragment()
                AppPages.IMAGE, AppPages.AUDIO, AppPages.VIDEO -> ConvertFragment.newInstance(position)
                else -> UnlockFragment()
            }
            // 固定 itemId：FragmentStateAdapter 用 "f"+itemId 当 Fragment 的 tag，
            // 有了稳定 id 就能在 FragmentManager 里按页码精确定位（见 fragmentAt）。
            // 默认实现直接返回 position，本来就稳定；显式写出来是为了让 findFragmentByTag
            // 这条路在 adapter 被重建后依然成立。
            override fun getItemId(position: Int): Long = position.toLong()
        }
        pager.offscreenPageLimit = 1
        pager.setPageTransformer(Motion.pageTransformer())
        pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageScrolled(
                position: Int,
                positionOffset: Float,
                positionOffsetPixels: Int
            ) {
                paintIndicator(position.toFloat(), positionOffset)
            }

            override fun onPageSelected(position: Int) {
                // 兜底：确保当前页不残留缩放/透明度（PageTransformer 首帧可能未回调）
                Motion.settlePage(pager, position)
                if (position == currentPage) return
                currentPage = position
                swapHeroText(position)
                refreshStats()
            }
        })
        Motion.settleOnLayout(pager, currentPage)
    }

    /** 标题/副标题整体交叉淡入淡出，配合页面位移。 */
    private fun swapHeroText(page: Int) {
        Motion.crossFade(heroTitle, heroTitle, duration = Motion.D_BASE) {
            heroTitle.text = getString(AppPages.titleRes(page))
        }
        Motion.crossFade(heroSub, heroSub, duration = Motion.D_BASE) {
            heroSub.text = getString(AppPages.subRes(page))
        }
    }

    private fun applyHeroText(page: Int, animate: Boolean) {
        heroTitle.text = getString(AppPages.titleRes(page))
        heroSub.text = getString(AppPages.subRes(page))
        if (!animate) {
            Motion.ensureVisible(heroTitle)
            Motion.ensureVisible(heroSub)
        }
    }

    // ------------------------------------------------- 全局可选项（首页平铺）

    private fun setupGlobalBar() {
        // 输出目录：直接弹系统目录选择器（一级操作）
        findViewById<View>(R.id.btn_pick_dir).setOnClickListener { pickDirectory() }
        findViewById<View>(R.id.btn_open_dir_global).setOnClickListener { openOutputDir() }
        findViewById<View>(R.id.btn_reset_dir_global).setOnClickListener {
            Prefs.setOutputDir(this, null, null)
            toast(getString(R.string.dir_reset_ok))
            refreshGlobalBar()
        }
        findViewById<View>(R.id.btn_threads_minus).setOnClickListener { stepConcurrency(-1) }
        findViewById<View>(R.id.btn_threads_plus).setOnClickListener { stepConcurrency(+1) }

        // v6.0 新增工具入口
        findViewById<View>(R.id.btn_scan).setOnClickListener {
            open(ScanActivity::class.java, AppPages.UNLOCK)
        }
        // 扫描文档：直接跳到 OCR 页（选文件走该页自己的 SAF 多选）
        findViewById<View>(R.id.btn_ocr).setOnClickListener {
            pager.setCurrentItem(AppPages.OCR, true)
        }
        findViewById<View>(R.id.btn_outputs).setOnClickListener {
            runCatching { startActivity(Intent(this, OutputsActivity::class.java)) }
        }
        findViewById<View>(R.id.btn_presets).setOnClickListener {
            runCatching { startActivity(Intent(this, PresetsActivity::class.java)) }
        }
        findViewById<View>(R.id.btn_theme).setOnClickListener {
            runCatching { startActivity(Intent(this, ThemeActivity::class.java)) }
        }
        // v6.1 新增工具入口：媒体信息 / 哈希校验 / 重复文件
        findViewById<View>(R.id.btn_info).setOnClickListener {
            runCatching { startActivity(Intent(this, InfoActivity::class.java)) }
        }
        findViewById<View>(R.id.btn_hash).setOnClickListener {
            runCatching { startActivity(Intent(this, HashActivity::class.java)) }
        }
        findViewById<View>(R.id.btn_dup).setOnClickListener {
            runCatching { startActivity(Intent(this, DuplicateActivity::class.java)) }
        }
        findViewById<View>(R.id.btn_history).setOnClickListener {
            runCatching { startActivity(Intent(this, HistoryActivity::class.java)) }
        }
        // 开源许可（GPL-3.0 要求随分发物提供许可文本）
        findViewById<View>(R.id.btn_licenses).setOnClickListener {
            runCatching { startActivity(Intent(this, LicensesActivity::class.java)) }
        }

        // 按压反馈
        listOf(
            R.id.btn_pick_dir, R.id.btn_open_dir_global, R.id.btn_reset_dir_global,
            R.id.btn_threads_minus, R.id.btn_threads_plus, R.id.btn_scan, R.id.btn_ocr,
            R.id.btn_outputs, R.id.btn_presets, R.id.btn_theme, R.id.btn_history, R.id.btn_licenses,
            R.id.btn_info, R.id.btn_hash, R.id.btn_dup
        ).forEach { Motion.attachPress(findViewById(it)) }
    }

    /** 打开一个带目标页的子页；目标页用于「加入队列」时知道该往哪一页塞任务。 */
    private fun open(cls: Class<*>, targetPage: Int) {
        val intent = Intent(this, cls)
        intent.putExtra(ScanActivity.EXTRA_TARGET_PAGE, targetPage)
        if (cls == ScanActivity::class.java) {
            runCatching { scanLauncher.launch(intent) }
        } else {
            runCatching { startActivity(intent) }
        }
    }

    private fun refreshGlobalBar() {
        dirLabel.text = OutputSink.dirLabel(this)
        threadsLabel.text = Prefs.concurrency(this).toString()
        themeName.text = getString(AppTheme.current(this).titleRes)
    }

    /** 并发线程：−/+ 直接改，立即重建线程池并提示。 */
    private fun stepConcurrency(delta: Int) {
        val max = Prefs.maxConcurrency()
        val next = (Prefs.concurrency(this) + delta).coerceIn(1, max)
        if (next == Prefs.concurrency(this)) return
        Prefs.setConcurrency(this, next)
        TaskHub.refreshPool(applicationContext)
        threadsLabel.text = next.toString()
        Motion.bump(threadsLabel, peak = 1.2f, duration = 180L)
        toast(getString(R.string.threads_set, next))
    }

    // ------------------------------------------------------------------ 统计

    /** 供各页 Fragment 在任务状态变化时调用。 */
    fun refreshStats() {
        val stats = TaskHub.globalStats()
        setStat(statRunning, stats.running)
        setStat(statOk, stats.ok)
        setStat(statFail, stats.error)
        setStat(statTotal, stats.total)

        val busy = stats.running > 0 || stats.waiting > 0
        val want = getString(if (busy) R.string.hud_active else R.string.hud_standby)
        if (hudStatus.text != want) {
            Motion.crossFade(hudStatus, hudStatus, duration = Motion.D_BASE) {
                hudStatus.text = want
                hudStatus.setTextColor(
                    if (busy) ThemeEngine.primary(this) else ThemeEngine.textDim(this)
                )
            }
        }
        // 状态灯：忙时主色、闲时灰；置位后由呼吸动画控制明暗。
        //
        // ⚠️ 呼吸链**必须**只在 busy 翻转时重建。refreshStats 会被每个 Fragment 的
        // refreshActions 调用，而 refreshActions 挂在 onTaskChanged 上 —— 任务每跳一次
        // 进度就会进来一次。如果这里无条件调 Motion.breathe，每一跳都会 cancel 旧链
        // 并从 alpha=lo 重新起步，结果状态灯永远停在最暗的那一档、根本不"呼吸"。
        if (busy != lastBusy) {
            lastBusy = busy
            statusDot.setBackgroundColor(
                if (busy) ThemeEngine.primary(this) else ThemeEngine.textMute(this)
            )
            if (busy) {
                Motion.breathe(statusDot, lo = 0.25f, period = 1400L)
                Motion.breathe(hudStatus, lo = 0.45f, period = 1400L)
            } else {
                Motion.stopBreathe(statusDot)
                Motion.stopBreathe(hudStatus)
            }
        }
    }

    private fun setStat(view: TextView, value: Int) {
        val next = value.toString()
        if (view.text == next) return
        view.text = next
        Motion.bump(view, peak = 1.14f, duration = 200L)
    }

    override fun onResume() {
        super.onResume()
        // 子页里换过主题就整体重建一次（recreate 会重走 onCreate，主题在 setContentView 之前生效）
        if (AppTheme.current(this).id != themeIdAtCreate) {
            recreate()
            return
        }
        refreshGlobalBar()
        refreshStats()
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        // Motion 里的 running / breathing 是 object 级 HashMap，强引用 View。
        // 主题切换会 recreate()，不清理的话旧 Activity 的整棵 View 树被钉住泄漏。
        Motion.clearAll()
        super.onDestroy()
    }

    // ------------------------------------------------------------ 输出目录操作

    private fun pickDirectory() {
        runCatching { dirPicker.launch(null) }
            .onFailure { toast(getString(R.string.open_dir_failed)) }
    }

    private fun openOutputDir() {
        val uri = Prefs.outputDir(this)
        val intent = if (uri != null && Prefs.hasWritePermission(this, uri)) {
            Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "vnd.android.document/directory")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } else {
            null
        }
        val ok = intent != null && runCatching { startActivity(intent) }.isSuccess
        if (!ok) {
            val download = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, "resource/folder")
            }
            if (runCatching { startActivity(download) }.isFailure) {
                toast(getString(R.string.open_dir_failed))
            }
        }
    }

    private fun dirLabelOf(uri: Uri): String = runCatching {
        android.provider.DocumentsContract.getTreeDocumentId(uri).substringAfterLast(':')
            .ifBlank { "已选目录" }
    }.getOrDefault("已选目录")

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    /** 把一批 Uri 交给当前页建任务（扫描页返回时调用）。 */
    fun enqueueToCurrentPage(uris: List<Uri>) = enqueueToPage(uris, currentPage)

    /**
     * 按页码取 Fragment。
     *
     * ⚠️ 不能用 `pager.getChildAt(0).getChildAt(page)`：拿到的是 RecyclerView 的
     * **可见子 View 下标**，不是 adapter position。offscreenPageLimit=1 下同时只有
     * 2~3 个 child，目标页不在可见范围时直接返回 null → 整批扫描结果被静默丢弃。
     * FragmentStateAdapter 用 tag "f"+itemId 注册 Fragment，按 tag 查才是稳定的。
     */
    private fun fragmentAt(page: Int): Fragment? {
        val p = page.coerceIn(0, AppPages.COUNT - 1)
        val adapter = pager.adapter ?: return null
        return supportFragmentManager.findFragmentByTag("f" + adapter.getItemId(p))
    }

    /** 把一批 Uri 交给指定页建任务（扫描页带 EXTRA_TARGET_PAGE 回来时调用）。 */
    fun enqueueToPage(uris: List<Uri>, page: Int) {
        if (uris.isEmpty()) return
        val f = fragmentAt(page) ?: return
        (f as? com.formatunlock.app.ui.BaseTaskFragment)?.enqueue(uris)
    }


    // ------------------------------------------------------------------ 预设

    /** 当前页的 ConvertFragment（解密页返回 null）。 */
    private fun currentConvertFragment(): ConvertFragment? =
        fragmentAt(currentPage) as? ConvertFragment

    /** 预设页「保存」时问的是哪一页：只有图片/音频/视频页有格式可选。 */
    fun currentPageForPreset(): Int =
        if (currentPage == AppPages.UNLOCK || currentPage == AppPages.OCR) -1 else currentPage

    fun currentFormatIndex(): Int = currentConvertFragment()?.currentFormatIndex() ?: 0

    fun currentOptionIndex(): Int = currentConvertFragment()?.currentOptionIndex() ?: 0

    /** 套用预设：跳到对应页并把两个胶囊行的选中态换掉。 */
    fun applyPreset(page: Int, formatIndex: Int, optionIndex: Int) {
        val target = page.coerceIn(0, AppPages.COUNT - 1)
        if (target != currentPage) {
            pager.setCurrentItem(target, true)
            currentPage = target
            applyHeroText(target, animate = true)
        }
        // ViewPager2 的 Fragment 可能要等一帧才可用
        pager.post {
            val f = currentConvertFragment() ?: return@post
            f.applySelection(formatIndex, optionIndex)
            Motion.bump(findViewById(R.id.overview_card), peak = 1.02f, duration = 220L)
        }
    }
}
