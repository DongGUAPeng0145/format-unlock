package com.formatunlock.app.ui

import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.antonkarpenko.ffmpegkit.FFmpegKit
import com.formatunlock.app.R
import com.formatunlock.app.convert.ImageConverter
import com.formatunlock.app.convert.MediaConverter
import com.formatunlock.app.task.TaskHub
import com.formatunlock.app.util.OutputSink
import com.formatunlock.app.util.Prefs

/**
 * 图片 / 音频 / 视频转换页（同一份 UI，按 [ARG_PAGE] 区分用途）。
 *
 * 格式与选项都是自定义胶囊行；切换即时生效并更新顶部说明。
 * 真正的转换在 TaskHub 线程池里并发执行，图片走 Bitmap 编解码，
 * 音视频走 ffmpeg 异步会话（带真实进度与取消）。
 */
class ConvertFragment : BaseTaskFragment(R.layout.fragment_convert) {

    private val page: Int
        get() = arguments?.getInt(ARG_PAGE, AppPages.IMAGE) ?: AppPages.IMAGE

    private val mediaKind: MediaConverter.Kind
        get() = if (page == AppPages.AUDIO) MediaConverter.Kind.AUDIO else MediaConverter.Kind.VIDEO

    override val group: String
        get() = AppPages.groupOf(page)

    override val taskKind: TaskHub.Kind
        get() = when (page) {
            AppPages.IMAGE -> TaskHub.Kind.IMAGE
            AppPages.AUDIO -> TaskHub.Kind.AUDIO
            else -> TaskHub.Kind.VIDEO
        }

    private var formats: List<String> = emptyList()
    private var options: List<String> = emptyList()

    @Volatile private var formatIndex = 0
    @Volatile private var optionIndex = 0

    private var formatContainer: LinearLayout? = null
    private var optionContainer: LinearLayout? = null
    private var actionTitle: TextView? = null
    private var actionSummary: TextView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        formats = when (page) {
            AppPages.IMAGE -> ImageConverter.FORMATS
            AppPages.AUDIO -> MediaConverter.AUDIO_FORMATS
            else -> MediaConverter.VIDEO_FORMATS
        }
        options = when (page) {
            AppPages.IMAGE -> listOf(
                getString(R.string.opt_quality_high),
                getString(R.string.opt_quality_std),
                getString(R.string.opt_quality_mid),
                getString(R.string.opt_quality_low)
            )
            AppPages.AUDIO -> MediaConverter.AUDIO_OPTIONS
            else -> MediaConverter.VIDEO_OPTIONS
        }
    }

    override fun mimeFilters(): Array<String> = when (page) {
        AppPages.IMAGE -> arrayOf("image/*")
        AppPages.AUDIO -> arrayOf("audio/*")
        else -> arrayOf("video/*")
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        formatContainer = view.findViewById(R.id.format_container)
        optionContainer = view.findViewById(R.id.option_container)
        actionTitle = view.findViewById(R.id.tv_action_title)
        actionSummary = view.findViewById(R.id.tv_action_summary)

        formatContainer?.let { c ->
            Chips.build(requireContext(), c, formats, formatIndex) { i ->
                formatIndex = i
                updateSummary()
            }
        }
        optionContainer?.let { c ->
            Chips.build(requireContext(), c, options, optionIndex) { i ->
                optionIndex = i
                updateSummary()
            }
        }
        updateSummary()
    }

    private fun updateSummary() {
        val t = formats.getOrElse(formatIndex) { "" }
        val o = options.getOrElse(optionIndex) { "" }
        actionTitle?.text = when (page) {
            AppPages.IMAGE -> getString(R.string.hero_image_title)
            AppPages.AUDIO -> getString(R.string.hero_audio_title)
            else -> getString(R.string.hero_video_title)
        } + " · " + t
        val label = when (page) {
            AppPages.IMAGE -> getString(R.string.quality)
            AppPages.AUDIO -> getString(R.string.bitrate)
            else -> getString(R.string.resolution)
        }
        actionSummary?.text = "$label：$o"
    }

    // ------------------------------------------------------------------ 任务

    override fun createRunner(uri: Uri): (TaskHub.Task, TaskHub.AbortSignal) -> TaskHub.Outcome {
        val appCtx = requireContext().applicationContext
        val inputName = displayNameOf(uri)
        // 选择在「选中文件那一刻」定死，之后改胶囊不会影响已排队的任务
        val target = formats.getOrElse(formatIndex) { formats.first() }
        val option = options.getOrElse(optionIndex) { options.first() }
        val quality = qualityOf(optionIndex)
        return runner@{ task, signal ->
            val base = inputName.substringBeforeLast('.', inputName).ifBlank { "output" }

            if (page == AppPages.IMAGE) {
                convertImage(appCtx, uri, target, base, task, signal)
            } else {
                convertMedia(appCtx, uri, target, option, base, inputName, task, signal)
            }
        }
    }

    private fun convertImage(
        appCtx: android.content.Context,
        uri: Uri,
        target: String,
        base: String,
        task: TaskHub.Task,
        signal: TaskHub.AbortSignal
    ): TaskHub.Outcome {
        val ext = ImageConverter.extensionOf(target)
        val outName = "$base.$ext"
        val sink = OutputSink.open(appCtx, outName, ImageConverter.mimeOf(target), Prefs.outputDir(appCtx))
        try {
            ImageConverter.convert(appCtx, uri, target, qualityOf(optionIndex), sink.stream) { pct, msg ->
                signal.throwIfAborted()
                TaskHub.progress(task, pct.coerceIn(1, 97), msg)
            }
            signal.throwIfAborted()
            val out = sink.commit()
            TaskHub.progress(task, 100, appCtx.getString(R.string.done))
            return TaskHub.Outcome(true, outName = sink.displayName, outUri = out)
        } catch (e: Throwable) {
            sink.abort()
            throw e
        }
    }

    private fun convertMedia(
        appCtx: android.content.Context,
        uri: Uri,
        target: String,
        option: String,
        base: String,
        inputName: String,
        task: TaskHub.Task,
        signal: TaskHub.AbortSignal
    ): TaskHub.Outcome {
        val ext = target.lowercase()
        val outName = "$base.$ext"
        val sink = OutputSink.open(appCtx, outName, MediaConverter.mimeOf(target), Prefs.outputDir(appCtx))
        try {
            MediaConverter.convert(
                appCtx, uri, mediaKind, target, option, inputName, sink.stream,
                onProgress = { pct, msg ->
                    signal.throwIfAborted()
                    TaskHub.progress(task, pct.coerceIn(1, 97), msg)
                },
                onSessionId = { sid ->
                    TaskHub.registerCancelHook(task) { runCatching { FFmpegKit.cancel(sid) } }
                }
            )
            signal.throwIfAborted()
            val out = sink.commit()
            TaskHub.progress(task, 100, appCtx.getString(R.string.done))
            return TaskHub.Outcome(true, outName = sink.displayName, outUri = out)
        } catch (e: Throwable) {
            sink.abort()
            throw e
        }
    }

    private fun qualityOf(index: Int): Int = when (index) {
        0 -> 95
        1 -> 85
        2 -> 70
        else -> 50
    }

    // ------------------------------------------------------------------ 预设

    /** 当前选中的目标格式下标（预设页「保存」时读取）。 */
    fun currentFormatIndex(): Int = formatIndex

    /** 当前选中的参数下标。 */
    fun currentOptionIndex(): Int = optionIndex

    /** 套用一份预设：把两个胶囊行的选中态直接换掉。 */
    fun applySelection(formatIdx: Int, optionIdx: Int) {
        val fi = formatIdx.coerceIn(0, formats.lastIndex.coerceAtLeast(0))
        val oi = optionIdx.coerceIn(0, options.lastIndex.coerceAtLeast(0))
        formatIndex = fi
        optionIndex = oi
        formatContainer?.let { Chips.selectRow(it, fi) }
        optionContainer?.let { Chips.selectRow(it, oi) }
        updateSummary()
    }

    companion object {
        private const val ARG_PAGE = "page"

        fun newInstance(page: Int): ConvertFragment = ConvertFragment().apply {
            arguments = Bundle().apply { putInt(ARG_PAGE, page) }
        }
    }
}
