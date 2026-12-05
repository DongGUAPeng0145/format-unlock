package com.formatunlock.app

import android.Manifest
import android.app.Application
import android.os.Looper
import android.provider.MediaStore
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import com.formatunlock.app.ui.HomePage
import com.formatunlock.app.ui.TabPage
import com.formatunlock.app.util.LockedScanner
import com.formatunlock.app.util.Prefs
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.fakes.RoboCursor
import org.robolectric.shadows.ShadowLog

/**
 * 真实启动路径的回归测试。
 *
 * 目的：在没有 adb / 模拟器 / KVM 的机器上，把 [MainActivity] 的完整启动链路
 * （onCreate → buildLayout → setContentView → switchPage(0) → root.post { showCachedScan();
 * requestLockedScan() }）在 JVM 上跑一遍，抓住「点开就闪退」。
 *
 * 为什么断言要写成现在这样：MainActivity 的 UI 刷新几乎全包在
 * `runCatching { ... }.onFailure { logUiFailure(...) }` 里，异常被记录进 Log.e / CrashGuard，
 * **不会**让测试自然失败。所以除了常规视图断言，每个用例结束前还会扫一遍 ShadowLog，
 * 把「被吞掉的异常」重新变成测试失败。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = App::class)
class StartupTest {

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = RuntimeEnvironment.getApplication()
        // LockedScanner 是 object，同一个 ClassLoader 里缓存会跨用例残留，
        // 每个用例都从「干净状态」开始。
        LockedScanner.invalidate()
        LockedScanner.resetCancel()
        // 上一个用例的日志不能算到这个用例头上。
        ShadowLog.clear()
    }

    // ── 路径 1：首次安装，无权限、无缓存 ─────────────────────

    @Test
    fun coldStart_noPermission_noCache() {
        revokeMediaPermissions()
        Prefs.setAutoScanLocked(app, true)
        LockedScanner.invalidate()

        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()

        // root.post{} 里的 showCachedScan()/requestLockedScan() 要等主线程队列跑完才执行。
        idleMainThread()
        layoutDecor(activity)
        idleMainThread()

        assertActivityAlive(activity)
        assertViewTreeBuilt(activity)

        // 无权限路径不应该发起扫描，缓存必须仍然是空的。
        assertTrue(
            "无权限启动不应写入 LockedScanner.cache，实际为 ${LockedScanner.cache}",
            LockedScanner.cache == null,
        )

        // requestLockedScan(false) 无权限时会直接给首页塞一条 error 结果，
        // 首页据此显示「扫描失败：需要存储权限才能扫描」。
        assertHomeStatus(
            activity = activity,
            expected = app.getString(R.string.locked_perm_needed),
            message = "无权限启动应当把「需要存储权限」的状态刷到首页",
        )

        assertNoSwallowedFailure()
    }

    // ── 路径 2：已授权 + 首次启动自动扫描 ────────────────────

    @Test
    fun coldStart_withPermission_autoScan() {
        grantMediaPermissions()
        Prefs.setAutoScanLocked(app, true)
        LockedScanner.invalidate()
        installMediaStoreCursor()

        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        idleMainThread()
        layoutDecor(activity)
        idleMainThread()

        // startScan() 起的是 daemon Thread，真正的扫描在后台线程上。
        // 这里边转主线程队列边等它结束（最长 15s），好让 onScanFinished 落地。
        val scanned = drainUntil(15_000L) { LockedScanner.cache != null }
        assertTrue(
            "已授权 + 自动扫描开启时，LockedScanner.cache 应当在启动后变成非空（scan 未完成或被打断）",
            scanned,
        )
        idleMainThread()

        assertActivityAlive(activity)
        assertViewTreeBuilt(activity)

        val result = LockedScanner.cache
        assertNotNull("扫描结束后缓存不应为空", result)
        assertTrue(
            "自动扫描不应当以 error 结束，实际 error=${result!!.error}",
            result.error == null,
        )

        assertNoSwallowedFailure()
    }

    // ── 路径 3：二次启动，LockedScanner.cache 非空 ───────────

    @Test
    fun warmStart_withCachedScan() {
        grantMediaPermissions()
        Prefs.setAutoScanLocked(app, true)
        LockedScanner.invalidate()
        installMediaStoreCursor()

        // LockedScanner.cache 是 `private set`，测试不能直接赋值，也不该为此改生产代码
        // 的可见性。这里走「真实跑一次 scan」把缓存填上 —— 与用户第二次打开 App 时的
        // 状态等价（cache 非空 → showCachedScan() 立刻回填首页）。
        val seeded = LockedScanner.scan(app)
        assertTrue("预热扫描不应失败，实际 error=${seeded.error}", seeded.error == null)
        assertNotNull("预热扫描后缓存必须非空，否则路径 3 不成立", LockedScanner.cache)

        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        idleMainThread()
        layoutDecor(activity)
        idleMainThread()

        assertActivityAlive(activity)
        assertViewTreeBuilt(activity)

        // showCachedScan() 应当把缓存结果直接刷到首页，显示「扫描完成 · N 个文件 · …」。
        assertHomeStatus(
            activity = activity,
            expected = "个文件",
            message = "有缓存时 showCachedScan() 应当把扫描结果回填到首页",
        )

        assertNoSwallowedFailure()
    }

    // ── 视图树自检 ──────────────────────────────────────────

    @Test
    fun viewTreeIsBuilt() {
        grantMediaPermissions()
        Prefs.setAutoScanLocked(app, false) // 关掉扫描，只验证视图
        LockedScanner.invalidate()

        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        idleMainThread()
        layoutDecor(activity)
        idleMainThread()

        assertActivityAlive(activity)
        assertViewTreeBuilt(activity)

        val content = activity.findViewById<ViewGroup>(android.R.id.content)
        assertNotNull("android.R.id.content 必须存在", content)
        assertTrue("content 里必须有子 View", content!!.childCount > 0)

        // 导航栏由 MainActivity 自己建，页面没崩就一定找得到「首页」。
        val allText = collectTexts(activity.window.decorView)
        assertTrue(
            "导航栏应当渲染出「${app.getString(R.string.nav_home)}」，实际文本：$allText",
            allText.any { it.contains(app.getString(R.string.nav_home)) },
        )

        assertNoSwallowedFailure()
    }

    // ── 权限 / 光标 ─────────────────────────────────────────

    private fun grantMediaPermissions() {
        Shadows.shadowOf(app).grantPermissions(
            Manifest.permission.READ_MEDIA_AUDIO,
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
        )
    }

    private fun revokeMediaPermissions() {
        Shadows.shadowOf(app).denyPermissions(
            Manifest.permission.READ_MEDIA_AUDIO,
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.READ_EXTERNAL_STORAGE,
        )
    }

    /**
     * 给 MediaStore.Files 的 external Uri 挂一个列齐全的游标。
     *
     * LockedScanner.scan() 里有 `getColumnIndexOrThrow(_ID / DISPLAY_NAME / SIZE / DATE_MODIFIED)`，
     * 列不全就会走进它的 catch 分支，把 error 填上、缓存不落盘 —— 那正好是路径 2/3 要避免的。
     */
    @Suppress("DEPRECATION")
    private fun installMediaStoreCursor() {
        // 一行「不是加密格式」的普通文件：让 scan() 走完取列 + 过滤的完整分支，
        // 又不会去 openFileDescriptor 读魔数（.txt 在扩展名过滤处就被丢弃）。
        val row: Array<Any> = arrayOf(
            1L,                     // _ID
            "not-encrypted.txt",    // DISPLAY_NAME
            1024L,                  // SIZE
            1_700_000_000L,         // DATE_MODIFIED
            0,                      // MEDIA_TYPE
            "Music/",               // RELATIVE_PATH
        )
        val cursor = RoboCursor().apply {
            setColumnNames(
                listOf(
                    MediaStore.Files.FileColumns._ID,
                    MediaStore.Files.FileColumns.DISPLAY_NAME,
                    MediaStore.Files.FileColumns.SIZE,
                    MediaStore.Files.FileColumns.DATE_MODIFIED,
                    MediaStore.Files.FileColumns.MEDIA_TYPE,
                    MediaStore.Files.FileColumns.RELATIVE_PATH,
                ),
            )
            setResults(arrayOf(row))
        }
        Shadows.shadowOf(app.contentResolver)
            .setCursor(MediaStore.Files.getContentUri("external"), cursor)
    }

    // ── 主线程 / 布局 ───────────────────────────────────────

    /** 把 `root.post { ... }` 这类主线程任务跑完。 */
    private fun idleMainThread() {
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    /**
     * ViewPager2 里的页面要经过一次真正的 measure/layout 才会 onBindViewHolder
     * （→ HomePage.onCreateView）；Robolectric 不会自动做，这里手动跑一遍。
     */
    private fun layoutDecor(activity: MainActivity): View {
        val decor = activity.window.decorView
        val w = View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY)
        val h = View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY)
        decor.measure(w, h)
        decor.layout(0, 0, 1080, 1920)
        idleMainThread()
        return decor
    }

    /** 边转主线程队列边等后台线程的条件成立；Robolectric 的 PAUSED looper 不会自己转。 */
    private fun drainUntil(timeoutMs: Long, until: () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            idleMainThread()
            if (until()) {
                idleMainThread()
                return true
            }
            Thread.sleep(20L)
        }
        idleMainThread()
        return until()
    }

    /**
     * 断言首页状态栏里出现某段文本。
     *
     * 如果 ViewPager2 在这一版 Robolectric 下没把页签绑上去（首页视图还没建），
     * 就手动把 HomePage 的视图建出来再让 MainActivity 重刷一次状态 —— 只调用公开 API，
     * 不碰生产代码。
     */
    private fun assertHomeStatus(activity: MainActivity, expected: String, message: String) {
        var allText = collectTexts(activity.window.decorView)
        if (allText.none { it.contains(expected) }) {
            ensureHomePageView(activity)
            // 重刷：路径 1 走「无权限 → 塞 error 结果」，路径 3 走「有缓存 → 直接回填」。
            activity.requestLockedScan(false)
            idleMainThread()
            allText = collectTexts(activity.window.decorView)
        }
        assertTrue(
            buildString {
                append(message)
                append("；期望包含「").append(expected).append("」")
                append("；首页是否已绑定=").append(homePageCreated(activity))
                append("；实际文本=").append(allText)
            },
            allText.any { it.contains(expected) },
        )
    }

    private fun homePageCreated(activity: MainActivity): Boolean {
        val page = homePageOf(activity) ?: return false
        return page.isCreated
    }

    /** 反射读出 buildLayout() 里建好的 HomePage，然后调用它公开的 obtain() 建视图。 */
    private fun ensureHomePageView(activity: MainActivity) {
        val page = homePageOf(activity) ?: return
        if (page.isCreated) return
        // 必须挂进 activity 自己的视图树（android.R.id.content），否则
        // collectTexts(decorView) 看不到它的文本，断言没有意义。
        val content = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        val frame = FrameLayout(activity).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }
        frame.addView(page.obtain(frame))
        content.addView(frame)
        frame.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY),
        )
        frame.layout(0, 0, 1080, 1920)
        idleMainThread()
    }

    private fun homePageOf(activity: MainActivity): HomePage? = runCatching {
        val field = MainActivity::class.java.getDeclaredField("pages")
        field.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val pages = field.get(activity) as? List<TabPage> ?: return@runCatching null
        pages.getOrNull(0) as? HomePage
    }.getOrNull()

    // ── 断言 ────────────────────────────────────────────────

    private fun assertActivityAlive(activity: MainActivity) {
        assertFalse("启动后 activity 不应处于 finishing", activity.isFinishing)
        assertFalse("启动后 activity 不应处于 destroyed", activity.isDestroyed)
    }

    private fun assertViewTreeBuilt(activity: MainActivity) {
        val decor = activity.window.decorView
        assertNotNull("decorView 不应为空", decor)
        assertTrue(
            "decorView 必须有子 View（否则 setContentView 没生效）",
            decor is ViewGroup && decor.childCount > 0,
        )
        assertNotNull(
            "android.R.id.content 必须能拿到",
            activity.findViewById<View>(android.R.id.content),
        )
    }

    /**
     * MainActivity 的失败路径都是 `runCatching { ... }.onFailure { logUiFailure(...) }`，
     * 异常被吞掉、测试不会自然失败。这里把 `Log.e(TAG, ...)` 里的 throwable
     * 以及「页面未就绪」这类记录重新变成断言失败。
     */
    private fun assertNoSwallowedFailure() {
        val failures = ShadowLog.getLogs()
            .filter { it.tag == "MainActivity" }
            .filter { item -> item.throwable != null || item.msg?.contains("未就绪") == true }
            .map { item ->
                val head = "${item.msg}"
                val cause = item.throwable?.stackTraceToString()
                    ?.lineSequence()
                    ?.take(12)
                    ?.joinToString("\n")
                if (cause.isNullOrEmpty()) head else "$head\n$cause"
            }
        assertTrue(
            buildString {
                append("启动过程中有 ").append(failures.size).append(" 处被吞掉的异常：\n")
                failures.forEach { append(it).append("\n---\n") }
            },
            failures.isEmpty(),
        )
    }

    private fun collectTexts(view: View): List<String> {
        val out = ArrayList<String>()
        fun walk(v: View) {
            if (v is TextView) {
                v.text?.toString()?.takeIf { it.isNotEmpty() }?.let { out.add(it) }
            }
            if (v is ViewGroup) {
                for (i in 0 until v.childCount) walk(v.getChildAt(i))
            }
        }
        walk(view)
        return out
    }
}
