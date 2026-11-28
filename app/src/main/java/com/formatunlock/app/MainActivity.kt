package com.formatunlock.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import androidx.viewpager2.adapter.FragmentStateAdapter
import androidx.viewpager2.widget.ViewPager2
import com.formatunlock.app.task.TaskHub
import com.formatunlock.app.ui.AppPages
import com.formatunlock.app.ui.ConvertFragment
import com.formatunlock.app.ui.UnlockFragment
import com.formatunlock.app.util.OutputSink
import com.formatunlock.app.util.Prefs
import android.widget.Toast
import kotlin.math.abs
import kotlin.math.min

/**
 * 单 Activity + ViewPager2 的四页壳。
 *
 * v2.1 的两条硬规则：
 *  1. 所有可选项都在首页 —— 输出目录、打开/重置目录、并发线程数全部平铺在 HUD 头部的
 *     global_bar 里，不再有「设置」这样的二级面板。各页内部的格式/参数胶囊也在各自页面上。
 *  2. 页面切换只靠左右滑动 —— 底部只是不可点击的指示器，琥珀滑块跟随手指实时连续位移。
 */
class MainActivity : AppCompatActivity() {

    private lateinit var pager: ViewPager2
    private lateinit var heroTitle: TextView
    private lateinit var heroSub: TextView
    private lateinit var statRunning: TextView
    private lateinit var statOk: TextView
    private lateinit var statFail: TextView
    private lateinit var hudStatus: TextView
    private lateinit var statusDot: View

    private lateinit var dirLabel: TextView
    private lateinit var threadsLabel: TextView

    private lateinit var indicatorTrack: View
    private lateinit var indicatorBar: View
    private val indicatorLabels = ArrayList<TextView>()

    private var currentPage = AppPages.UNLOCK
    private var titleAnimating = false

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
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        TaskHub.init(applicationContext)

        pager = findViewById(R.id.pager)
        heroTitle = findViewById(R.id.tv_hero_title)
        heroSub = findViewById(R.id.tv_hero_sub)
        statRunning = findViewById(R.id.tv_stat_running)
        statOk = findViewById(R.id.tv_stat_ok)
        statFail = findViewById(R.id.tv_stat_fail)
        hudStatus = findViewById(R.id.tv_hud_status)
        statusDot = findViewById(R.id.v_status_dot)
        dirLabel = findViewById(R.id.tv_dir_global)
        threadsLabel = findViewById(R.id.tv_threads)
        indicatorTrack = findViewById(R.id.indicator_track)
        indicatorBar = findViewById(R.id.indicator_bar)

        applyWindowInsets()
        setupIndicator()
        setupPager()
        setupGlobalBar()
        applyHeroText(currentPage, animate = false)
        refreshGlobalBar()
        refreshStats()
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
            findViewById<View>(R.id.bottom_bar).setPadding(0, dp(9), 0, min(nav, dp(34)))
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
            tv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 9.5f)
            tv.typeface = androidx.core.content.res.ResourcesCompat.getFont(this, R.font.akn_mono_bold)
            tv.letterSpacing = 0.08f
            tv.includeFontPadding = false
            tv.isClickable = false
            tv.isFocusable = false
            tv.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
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
        indicatorBar.layoutParams = indicatorBar.layoutParams.apply { width = barW }
        indicatorBar.requestLayout()
        paintIndicator(currentPage.toFloat(), 0f)
    }

    /**
     * 指示器完全是「跟随」的：position 是连续的 currentItem + offset，
     * 琥珀滑块按比例位移，页名颜色跟着最近的一页走。不响应任何点击。
     */
    private fun paintIndicator(position: Float, offset: Float) {
        val w = indicatorTrack.width
        val progress = position + offset
        if (w > 0) {
            val barW = w.toFloat() / AppPages.COUNT
            indicatorBar.translationX = progress * barW
        }
        val nearest = Math.round(progress).coerceIn(0, AppPages.COUNT - 1)
        for (i in indicatorLabels.indices) {
            val active = i == nearest
            val target = if (active) 1f else 0.5f
            if (indicatorLabels[i].alpha != target) {
                indicatorLabels[i].animate().cancel()
                indicatorLabels[i].alpha = target
            }
            indicatorLabels[i].setTextColor(
                ContextCompat.getColor(this, if (active) R.color.text_primary else R.color.text_secondary)
            )
        }
    }

    // ------------------------------------------------------------------ 分页

    private fun setupPager() {
        pager.adapter = object : FragmentStateAdapter(this) {
            override fun getItemCount(): Int = AppPages.COUNT
            override fun createFragment(position: Int): Fragment = when (position) {
                AppPages.IMAGE, AppPages.AUDIO, AppPages.VIDEO -> ConvertFragment.newInstance(position)
                else -> UnlockFragment()
            }
        }
        pager.offscreenPageLimit = 1
        pager.setPageTransformer { page, position ->
            val absPos = min(1f, abs(position))
            page.scaleY = 1f - 0.10f * absPos
            page.scaleX = 1f - 0.06f * absPos
            // 相邻页淡到 0.55 就够，留足对比度；当前页恒定不透明
            page.alpha = 1f - 0.45f * absPos
            page.translationX = page.width * -0.08f * position
        }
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
                pager.getChildAt(0)?.let { host ->
                    (host as? android.view.ViewGroup)?.getChildAt(position)?.let { page ->
                        page.alpha = 1f
                        page.scaleX = 1f
                        page.scaleY = 1f
                        page.translationX = 0f
                    }
                }
                if (position == currentPage) return
                currentPage = position
                swapHeroText(position)
                refreshStats()
            }
        })
    }

    /** 标题/副标题整体淡出→换字→淡入，配合页面位移。 */
    private fun swapHeroText(page: Int) {
        if (titleAnimating) {
            applyHeroText(page, animate = false)
            return
        }
        titleAnimating = true
        val out = 130L
        heroTitle.animate().alpha(0f).translationY(-dp(6).toFloat()).setDuration(out).start()
        heroSub.animate().alpha(0f).translationY(-dp(4).toFloat()).setDuration(out)
            .withEndAction {
                applyHeroText(page, animate = true)
                titleAnimating = false
            }
            .start()
    }

    private fun applyHeroText(page: Int, animate: Boolean) {
        heroTitle.text = getString(AppPages.titleRes(page))
        heroSub.text = getString(AppPages.subRes(page))
        if (animate) {
            heroTitle.translationY = dp(8).toFloat()
            heroSub.translationY = dp(6).toFloat()
            heroTitle.animate().alpha(1f).translationY(0f).setDuration(200L).start()
            heroSub.animate().alpha(1f).translationY(0f).setDuration(230L).start()
        } else {
            heroTitle.alpha = 1f
            heroSub.alpha = 1f
            heroTitle.translationY = 0f
            heroSub.translationY = 0f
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
        // 开源许可（GPL-3.0 要求随分发物提供许可文本）
        findViewById<View>(R.id.btn_licenses).setOnClickListener {
            runCatching { startActivity(android.content.Intent(this, LicensesActivity::class.java)) }
        }
    }

    private fun refreshGlobalBar() {
        dirLabel.text = OutputSink.dirLabel(this)
        threadsLabel.text = Prefs.concurrency(this).toString()
    }

    /** 并发线程：−/+ 直接改，立即重建线程池并提示。 */
    private fun stepConcurrency(delta: Int) {
        val max = Prefs.maxConcurrency()
        val next = (Prefs.concurrency(this) + delta).coerceIn(1, max)
        if (next == Prefs.concurrency(this)) return
        Prefs.setConcurrency(this, next)
        TaskHub.refreshPool(applicationContext)
        threadsLabel.animate().cancel()
        threadsLabel.text = next.toString()
        threadsLabel.scaleX = 1.2f
        threadsLabel.scaleY = 1.2f
        threadsLabel.animate().scaleX(1f).scaleY(1f).setDuration(180L)
            .setInterpolator(DecelerateInterpolator()).start()
        toast(getString(R.string.threads_set, next))
    }

    // ------------------------------------------------------------------ 统计

    /** 供各页 Fragment 在任务状态变化时调用。 */
    fun refreshStats() {
        val stats = TaskHub.globalStats()
        setStat(statRunning, stats.running)
        setStat(statOk, stats.ok)
        setStat(statFail, stats.error)

        val busy = stats.running > 0 || stats.waiting > 0
        val want = getString(if (busy) R.string.hud_active else R.string.hud_standby)
        if (hudStatus.text != want) {
            hudStatus.text = want
            hudStatus.setTextColor(
                ContextCompat.getColor(this, if (busy) R.color.primary else R.color.text_secondary)
            )
            hudStatus.alpha = 0f
            hudStatus.animate().alpha(1f).setDuration(240L).start()
        }
        // 状态灯：忙时琥珀、闲时灰；置位后由呼吸动画控制明暗
        statusDot.setBackgroundColor(
            ContextCompat.getColor(this, if (busy) R.color.primary else R.color.text_mute)
        )
        statusDot.alpha = 1f
        updatePulse(busy)
    }

    private fun setStat(view: TextView, value: Int) {
        val next = value.toString()
        if (view.text == next) return
        view.text = next
        view.animate().cancel()
        view.scaleX = 1.14f
        view.scaleY = 1.14f
        view.animate().scaleX(1f).scaleY(1f).setDuration(200L)
            .setInterpolator(DecelerateInterpolator()).start()
    }

    private var pulsing = false
    private val pulseTask = object : Runnable {
        override fun run() {
            if (!pulsing) return
            hudStatus.animate().alpha(0.35f).setDuration(700L).withEndAction {
                if (!pulsing) return@withEndAction
                hudStatus.animate().alpha(1f).setDuration(700L).withEndAction(this).start()
            }.start()
            statusDot.animate().alpha(0.2f).setDuration(700L).withEndAction {
                if (!pulsing) return@withEndAction
                statusDot.animate().alpha(1f).setDuration(700L).start()
            }.start()
        }
    }

    private fun updatePulse(on: Boolean) {
        if (on == pulsing) return
        pulsing = on
        hudStatus.animate().cancel()
        statusDot.animate().cancel()
        hudStatus.alpha = 1f
        statusDot.alpha = 1f
        if (on) hudStatus.postDelayed(pulseTask, 240L)
    }

    override fun onResume() {
        super.onResume()
        refreshGlobalBar()
        refreshStats()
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
}
