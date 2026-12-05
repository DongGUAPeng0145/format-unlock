package com.formatunlock.app.ui

import android.content.Context
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.formatunlock.app.R

/**
 * v7.0 底部导航页基类。
 *
 * 四个主页面（首页 / 转换 / 工具 / 设置）都是 View，由 [MainActivity] 的
 * ViewPager2 承载 —— 这样既满足「左右滑动切页」，又不用为每个页面写一个 Fragment
 * 加一套生命周期，页面之间共享 [com.formatunlock.app.task.TaskHub] 监听也简单得多。
 *
 * 生命周期（由宿主 Activity 转发）：
 *  - [onCreateView] 建视图（只跑一次，视图被缓存）；
 *  - [onShown] 页面被滑到前台（刷新数据 / 播入场动画）；
 *  - [onHidden] 页面滑走。
 */
abstract class TabPage(protected val host: TabHost) {

    protected val ctx: Context get() = host.context
    protected val tk: Tokens by lazy { Tokens(ctx) }

    private var cached: View? = null

    /** 页面标题（用于页面指示器与无障碍）。 */
    abstract val titleRes: Int

    /**
     * 视图是否已经建好。
     *
     * ViewPager2 是懒加载的：宿主 `onCreate` 里 `setContentView` 之后立刻同步回调页面方法时，
     * 页面的 `onCreateView` 往往还没跑过（要等第一次 layout 才由 `onBindViewHolder` 触发）。
     * 页面所有对外回调都应先用它（或 `::field.isInitialized`）挡一下，否则会撞
     * `UninitializedPropertyAccessException` —— v7.0.0「点开就闪退」就是这么来的。
     */
    val isCreated: Boolean get() = cached != null

    /** 建视图。只会被调用一次。 */
    abstract fun onCreateView(parent: ViewGroup): View

    /** 页面滑到前台。 */
    open fun onShown() = Unit

    /** 页面滑走。 */
    open fun onHidden() = Unit

    /** 刷新当前页数据（宿主 onResume / 任务变化时调）。 */
    open fun refresh() = Unit

    /** 拿到（或创建）页面视图。 */
    fun obtain(parent: ViewGroup): View {
        cached?.let { return it }
        val v = onCreateView(parent)
        cached = v
        Painter.apply(v)
        return v
    }

    // ── 工具 ────────────────────────────────────────────────

    protected fun toast(message: CharSequence) = host.toast(message)

    protected fun longToast(message: CharSequence) = host.longToast(message)

    protected fun confirm(
        title: CharSequence,
        message: CharSequence,
        positive: CharSequence = ctx.getString(R.string.common_ok),
        onYes: () -> Unit,
    ) = host.confirm(title, message, positive, onYes)

    protected fun dp(value: Float): Int = tk.dpInt(value)

    /** 分节标题。 */
    protected fun sectionTitle(text: CharSequence): android.widget.TextView {
        val tv = Widgets.text(ctx, Painter.TEXT_TITLE, 13f, text, 1)
        Widgets.marginVerticalDp(tv, 4f, 8f)
        return tv
    }

    /** 一行说明文字。 */
    protected fun hintText(text: CharSequence): android.widget.TextView {
        val tv = Widgets.text(ctx, Painter.TEXT_MUTE, 12f, text, 3)
        Widgets.marginVerticalDp(tv, 0f, 10f)
        return tv
    }

    /** 纵向卡片（已带内边距与下外边距）。 */
    protected fun card(paddingDp: Float = 14f, role: Int = Painter.PANEL): android.widget.LinearLayout {
        val panel = Widgets.panel(ctx, role, paddingDp)
        Widgets.marginVerticalDp(panel, 0f, 12f)
        return panel
    }

    /** 竖向列表。 */
    protected fun list(adapter: RecyclerView.Adapter<*>): RecyclerView {
        val rv = RecyclerView(ctx)
        rv.layoutManager = LinearLayoutManager(ctx)
        rv.adapter = adapter
        rv.isVerticalScrollBarEnabled = false
        rv.overScrollMode = View.OVER_SCROLL_NEVER
        return rv
    }

    /** 宿主能力（由 Activity 实现）。 */
    interface TabHost {
        val context: Context
        fun toast(message: CharSequence)
        fun longToast(message: CharSequence)
        fun confirm(title: CharSequence, message: CharSequence, positive: CharSequence, onYes: () -> Unit)
        /** 跳到某个工具页。 */
        fun openTool(kind: ToolKind)
        /** 换肤（宿主负责 recreate）。 */
        fun requestSkinChange()
        /** 触发一次加密歌曲扫描（首页按钮用）。 */
        fun requestLockedScan(force: Boolean)
        /** 把一批加密歌曲加入解密队列。 */
        fun decryptLocked(uris: List<android.net.Uri>)
        /**
         * 为某个转换类型弹文件选择器。
         *
         * @param kindIndex 0 图片 / 1 音频 / 2 视频 / 3 文档（OCR）
         */
        fun pickFilesFor(kindIndex: Int)
        /** 弹目录选择器（设置页输出目录）。 */
        fun pickOutputDir()
        /** 把输出目录恢复成默认（Downloads）。 */
        fun resetOutputDir()
    }

    /** 工具页入口枚举。 */
    enum class ToolKind { SCAN, OUTPUTS, PRESETS, HISTORY, INFO, HASH, DUPLICATE, LICENSES }
}
