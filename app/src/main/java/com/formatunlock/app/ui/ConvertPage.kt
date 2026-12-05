package com.formatunlock.app.ui

import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.formatunlock.app.R
import com.formatunlock.app.convert.ImageConverter
import com.formatunlock.app.convert.MediaConverter
import com.formatunlock.app.convert.OcrScanner
import com.formatunlock.app.task.TaskHub
import com.formatunlock.app.util.Pages

/**
 * 转换页：图片 / 音频 / 视频 / 文档（OCR）四合一。
 *
 * ## 页面结构（全部一级可见，无二级页）
 *  1. 类型切换胶囊（图片 / 音频 / 视频 / 文档）；
 *  2. 目标格式胶囊组（[ImageConverter.FORMATS] / [MediaConverter.AUDIO_FORMATS] /
 *     [MediaConverter.VIDEO_FORMATS] / [OcrScanner.FORMATS]）；
 *  3. 参数胶囊组（质量 / 码率 / 分辨率 / 语言 / 版式）；
 *  4. 「选择文件」+「开始转换」；
 *  5. 本组任务队列（[TaskRowHost.QueueAdapter]）。
 *
 * ## 为什么四类合成一页
 * 四类功能的交互完全同构（选文件 → 选格式 → 选参数 → 开始 → 看队列），
 * 合成一页后类型切换只是一次胶囊重绘，省掉四次页面跳转，
 * 也让「左右滑动切页」只用于四个主页面，不被类型切换打乱。
 */
class ConvertPage(host: TabHost) : TabPage(host), TaskHub.Listener {

    override val titleRes: Int = R.string.nav_convert

    private lateinit var kindGroup: View
    private lateinit var formatGroup: View
    private lateinit var optionGroup: View
    private lateinit var formatTitle: TextView
    private lateinit var optionTitle: TextView
    private lateinit var pickLabel: TextView
    private lateinit var btnStart: TextView
    private lateinit var queueTitle: TextView
    private lateinit var emptyBox: LinearLayout
    private lateinit var listView: RecyclerView
    private lateinit var queueAdapter: TaskRowHost.QueueAdapter

    private var kindIndex = 0
    private var formatIndex = 0
    private var optionIndex = 0
    private val picked = ArrayList<android.net.Uri>()
    private var lastQueueSize = -1

    override fun onCreateView(parent: ViewGroup): View {
        val scroll = android.widget.ScrollView(ctx).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val col = Widgets.column(ctx, 16f)
        scroll.addView(
            col,
            android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
            ),
        )

        col.addView(Widgets.text(ctx, Painter.TEXT_DISPLAY, 26f, ctx.getString(R.string.conv_title), 1))
        col.addView(hintText(ctx.getString(R.string.conv_sub)))

        // ── 类型 ───────────────────────────────────────────
        val kindCard = card()
        kindGroup = Widgets.chipGroup(
            ctx,
            listOf(
                ctx.getString(R.string.tab_image),
                ctx.getString(R.string.tab_audio),
                ctx.getString(R.string.tab_video),
                ctx.getString(R.string.tab_ocr),
            ),
            kindIndex,
        ) { idx ->
            kindIndex = idx
            formatIndex = 0
            optionIndex = 0
            rebuildFormatCard()
        }
        kindCard.addView(kindGroup)
        col.addView(kindCard)

        // ── 目标格式 + 参数 ────────────────────────────────
        val fmtCard = card()
        formatTitle = Widgets.text(ctx, Painter.TEXT_TITLE, 13f, ctx.getString(R.string.conv_target_format), 1)
        fmtCard.addView(formatTitle)
        formatGroup = Widgets.column(ctx)
        Widgets.marginVerticalDp(formatGroup, 8f, 0f)
        fmtCard.addView(formatGroup)

        optionTitle = Widgets.text(ctx, Painter.TEXT_TITLE, 13f, ctx.getString(R.string.conv_option), 1)
        Widgets.marginVerticalDp(optionTitle, 14f, 0f)
        fmtCard.addView(optionTitle)
        optionGroup = Widgets.column(ctx)
        Widgets.marginVerticalDp(optionGroup, 8f, 0f)
        fmtCard.addView(optionGroup)
        col.addView(fmtCard)

        // ── 选择文件 / 开始 ────────────────────────────────
        val actCard = card()
        val pickRow = Widgets.row(ctx)
        val btnPick = Widgets.button(ctx, Painter.BTN_SOFT, ctx.getString(R.string.conv_pick), 13f, 44f) {
            host.pickFilesFor(kindIndex)
        }
        btnPick.layoutParams = LinearLayout.LayoutParams(0, dp(44f), 1f)
        pickRow.addView(btnPick)
        pickRow.addView(Widgets.gapH(ctx, 10f))
        btnStart = Widgets.button(ctx, Painter.BTN_PRIMARY, ctx.getString(R.string.conv_start), 13f, 44f) {
            startConvert()
        }
        btnStart.layoutParams = LinearLayout.LayoutParams(0, dp(44f), 1.3f)
        pickRow.addView(btnStart)
        actCard.addView(pickRow)
        pickLabel = Widgets.text(ctx, Painter.TEXT_MUTE, 12f, "", 2)
        Widgets.marginVerticalDp(pickLabel, 10f, 0f)
        actCard.addView(pickLabel)
        col.addView(actCard)

        // ── 队列 ───────────────────────────────────────────
        queueTitle = sectionTitle(ctx.getString(R.string.conv_queue))
        col.addView(queueTitle)
        emptyBox = Widgets.panel(ctx, Painter.PANEL_FLAT, 20f)
        emptyBox.addView(
            Widgets.text(ctx, Painter.TEXT_SUB, 14f, ctx.getString(R.string.conv_empty), 1).apply {
                gravity = android.view.Gravity.CENTER
            },
        )
        val eh = Widgets.text(ctx, Painter.TEXT_MUTE, 12f, ctx.getString(R.string.conv_empty_hint), 2)
        eh.gravity = android.view.Gravity.CENTER
        Widgets.marginVerticalDp(eh, 6f, 0f)
        emptyBox.addView(eh)
        col.addView(emptyBox)

        queueAdapter = TaskRowHost.QueueAdapter(ctx) { task -> onTaskAction(task) }
        listView = RecyclerView(ctx).apply {
            layoutManager = androidx.recyclerview.widget.LinearLayoutManager(ctx)
            adapter = queueAdapter
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            isNestedScrollingEnabled = false
        }
        listView.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
        col.addView(listView)

        rebuildFormatCard()
        refreshPickLabel()
        return scroll
    }

    // ── 格式 / 参数卡（随类型重建） ─────────────────────────

    private fun rebuildFormatCard() {
        val fmtHolder = formatGroup as LinearLayout
        fmtHolder.removeAllViews()
        val optHolder = optionGroup as LinearLayout
        optHolder.removeAllViews()

        val (formats, options, optionTitleRes) = when (kindIndex) {
            0 -> Triple(ImageConverter.FORMATS, QUALITY_LABELS, R.string.quality)
            1 -> Triple(MediaConverter.AUDIO_FORMATS, MediaConverter.AUDIO_OPTIONS, R.string.bitrate)
            2 -> Triple(MediaConverter.VIDEO_FORMATS, MediaConverter.VIDEO_OPTIONS, R.string.resolution)
            else -> Triple(
                OcrScanner.FORMATS,
                OcrScanner.LANGUAGES.map { langLabel(it) },
                R.string.ocr_language,
            )
        }
        optionTitle.text = ctx.getString(optionTitleRes)

        fmtHolder.addView(
            Widgets.chipGroup(ctx, formats, formatIndex) { idx ->
                formatIndex = idx
                Anim.bump(fmtHolder, 1.03f, 160L)
            },
        )
        optHolder.addView(
            Widgets.chipGroup(ctx, options, optionIndex) { idx ->
                optionIndex = idx
                Anim.bump(optHolder, 1.03f, 160L)
            },
        )
        if (kindIndex == 3) {
            val hint = Widgets.text(ctx, Painter.TEXT_MUTE, 11f, ctx.getString(R.string.conv_ocr_hint), 2)
            Widgets.marginVerticalDp(hint, 8f, 0f)
            optHolder.addView(hint)
        }
        Anim.enter(fmtHolder, rise = 6f)
    }

    private fun langLabel(code: String): String = when (code) {
        "ZH" -> ctx.getString(R.string.ocr_lang_zh)
        "EN" -> ctx.getString(R.string.ocr_lang_en)
        else -> ctx.getString(R.string.ocr_lang_auto)
    }

    // ── 选文件 ──────────────────────────────────────────────

    /** 宿主把选中的文件回传进来。 */
    fun onFilesPicked(uris: List<android.net.Uri>) {
        picked.clear()
        picked.addAll(uris)
        refreshPickLabel()
        if (uris.isNotEmpty() && ::pickLabel.isInitialized) Anim.bump(pickLabel, 1.06f, 180L)
    }

    private fun refreshPickLabel() {
        if (!::pickLabel.isInitialized) return
        pickLabel.text = if (picked.isEmpty()) {
            ctx.getString(R.string.conv_need_pick)
        } else {
            ctx.getString(R.string.conv_selected_count, picked.size)
        }
        btnStart.isEnabled = picked.isNotEmpty()
        btnStart.alpha = if (picked.isNotEmpty()) 1f else 0.5f
    }

    // ── 开始转换 ────────────────────────────────────────────

    private fun startConvert() {
        if (picked.isEmpty()) {
            toast(ctx.getString(R.string.conv_need_pick))
            return
        }
        val uris = picked.toList()
        picked.clear()
        refreshPickLabel()
        uris.forEach { uri -> enqueueOne(uri) }
        toast(ctx.getString(R.string.toast_started, uris.size))
        Anim.bump(btnStart)
        refreshQueue()
    }

    /** 按当前类型 / 格式 / 参数入队一个文件。 */
    private fun enqueueOne(uri: android.net.Uri) {
        when (kindIndex) {
            0 -> TaskRunner.enqueueImage(
                ctx, uri, ImageConverter.FORMATS[formatIndex], QUALITY_VALUES[optionIndex],
            )
            1 -> TaskRunner.enqueueMedia(
                ctx, uri, MediaConverter.Kind.AUDIO,
                MediaConverter.AUDIO_FORMATS[formatIndex], MediaConverter.AUDIO_OPTIONS[optionIndex],
            )
            2 -> TaskRunner.enqueueMedia(
                ctx, uri, MediaConverter.Kind.VIDEO,
                MediaConverter.VIDEO_FORMATS[formatIndex], MediaConverter.VIDEO_OPTIONS[optionIndex],
            )
            else -> TaskRunner.enqueueOcr(
                ctx, uri, OcrScanner.FORMATS[formatIndex],
                OcrScanner.LANGUAGES[optionIndex], optionIndex == 0,
            )
        }
    }

    /**
     * 工具页（文件扫描）用：把一批文件直接加入指定功能页的队列。
     *
     * 保持用户当前页选好的格式 / 参数；只有类型变了才回到第 0 项。
     *
     * @param page [Pages] 里的功能页（图片 / 音频 / 视频 / 文档）
     * @return 实际入队的个数
     */
    fun enqueueForPage(page: Int, uris: List<android.net.Uri>): Int {
        if (uris.isEmpty()) return 0
        val kind = when (page) {
            Pages.IMAGE -> 0
            Pages.AUDIO -> 1
            Pages.VIDEO -> 2
            Pages.OCR -> 3
            else -> return 0
        }
        if (kind != kindIndex) {
            formatIndex = 0
            optionIndex = 0
        }
        kindIndex = kind
        if (::formatGroup.isInitialized) rebuildFormatCard()
        uris.forEach { uri -> enqueueOne(uri) }
        refreshQueue()
        return uris.size
    }

    // ── 队列 ────────────────────────────────────────────────

    private fun currentGroup(): String = when (kindIndex) {
        0 -> TaskHub.GROUP_IMAGE
        1 -> TaskHub.GROUP_AUDIO
        2 -> TaskHub.GROUP_VIDEO
        else -> TaskHub.GROUP_OCR
    }

    private fun refreshQueue() {
        if (!::queueAdapter.isInitialized) return
        val group = currentGroup()
        val tasks = TaskHub.tasks(group)
        if (tasks.size != lastQueueSize) {
            lastQueueSize = tasks.size
            queueAdapter.replaceAll(tasks)
            emptyBox.visibility = if (tasks.isEmpty()) View.VISIBLE else View.GONE
            listView.visibility = if (tasks.isEmpty()) View.GONE else View.VISIBLE
            queueTitle.text = if (tasks.isEmpty()) {
                ctx.getString(R.string.conv_queue)
            } else {
                "${ctx.getString(R.string.conv_queue)} · ${tasks.size}"
            }
        } else {
            queueAdapter.refresh()
        }
    }

    private fun onTaskAction(task: TaskHub.Task) {
        if (task.isFinished) {
            TaskHub.remove(task)
        } else {
            TaskHub.cancel(task)
        }
        refreshQueue()
    }

    // ── TaskHub 监听 ────────────────────────────────────────

    override fun onTaskChanged(task: TaskHub.Task) {
        if (task.group != currentGroup()) return
        refreshQueue()
    }

    override fun onQueueChanged(group: String) {
        if (group != currentGroup()) return
        lastQueueSize = -1
        refreshQueue()
    }

    override fun onShown() {
        TaskHub.addListener(this)
        lastQueueSize = -1
        refreshQueue()
    }

    override fun onHidden() {
        TaskHub.removeListener(this)
    }

    override fun refresh() {
        refreshQueue()
    }

    /** 当前类型对应的 page 值（预设保存用）。 */
    fun currentPageValue(): Int = when (kindIndex) {
        0 -> Pages.IMAGE
        1 -> Pages.AUDIO
        2 -> Pages.VIDEO
        else -> Pages.OCR
    }

    fun currentFormatIndex(): Int = formatIndex

    fun currentOptionIndex(): Int = optionIndex

    /** 应用预设：切类型 + 选格式 + 选参数。 */
    fun applySelection(page: Int, formatIdx: Int, optionIdx: Int) {
        kindIndex = when (page) {
            Pages.IMAGE -> 0
            Pages.AUDIO -> 1
            Pages.VIDEO -> 2
            Pages.OCR -> 3
            else -> 0
        }
        formatIndex = formatIdx
        optionIndex = optionIdx
        if (::formatGroup.isInitialized) rebuildFormatCard()
    }

    private companion object {
        val QUALITY_LABELS = listOf("92", "85", "75", "60")
        val QUALITY_VALUES = listOf(92, 85, 75, 60)
    }
}
