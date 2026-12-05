package com.formatunlock.app.ui

import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.formatunlock.app.R
import com.formatunlock.app.convert.OcrScanner
import com.formatunlock.app.task.TaskHub
import com.formatunlock.app.util.OutputSink
import com.formatunlock.app.util.Prefs

/**
 * 图片扫描为文档页：选图片 → ML Kit 离线识别 → 输出 TXT / DOCX / PDF。
 *
 * 三行胶囊：文档格式 / 识别语言 / 排版方式。识别在 TaskHub 线程池里并发跑，
 * 解码复用图片转换的下采样防线，长截图不会把进程打爆。
 */
class OcrFragment : BaseTaskFragment(R.layout.fragment_ocr) {

    override val group: String = TaskHub.GROUP_OCR
    override val taskKind: TaskHub.Kind = TaskHub.Kind.OCR

    @Volatile private var formatIndex = 0
    @Volatile private var languageIndex = 0
    @Volatile private var layoutIndex = 0

    private var formatContainer: LinearLayout? = null
    private var languageContainer: LinearLayout? = null
    private var optionContainer: LinearLayout? = null
    private var actionTitle: TextView? = null
    private var actionSummary: TextView? = null

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val ctx = requireContext()

        // 旋转 / 主题 recreate 后把三个胶囊的选中项读回来
        savedInstanceState?.let {
            formatIndex = it.getInt(KEY_FORMAT, 0)
            languageIndex = it.getInt(KEY_LANGUAGE, 0)
            layoutIndex = it.getInt(KEY_LAYOUT, 0)
        }

        formatContainer = view.findViewById(R.id.format_container)
        languageContainer = view.findViewById(R.id.language_container)
        optionContainer = view.findViewById(R.id.option_container)
        actionTitle = view.findViewById(R.id.tv_action_title)
        actionSummary = view.findViewById(R.id.tv_action_summary)

        formatContainer?.let { c ->
            Chips.build(ctx, c, OcrScanner.FORMATS, formatIndex) { i ->
                formatIndex = i
                updateSummary()
            }
        }
        languageContainer?.let { c ->
            Chips.build(ctx, c, languageLabels(), languageIndex) { i ->
                languageIndex = i
                updateSummary()
            }
        }
        optionContainer?.let { c ->
            Chips.build(ctx, c, layoutLabels(), layoutIndex) { i ->
                layoutIndex = i
                updateSummary()
            }
        }
        updateSummary()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_FORMAT, formatIndex)
        outState.putInt(KEY_LANGUAGE, languageIndex)
        outState.putInt(KEY_LAYOUT, layoutIndex)
    }

    /** 视图销毁必须放掉 View 引用，否则旋转 / 主题 recreate 每次泄一整棵树。 */
    override fun onDestroyView() {
        formatContainer = null
        languageContainer = null
        optionContainer = null
        actionTitle = null
        actionSummary = null
        super.onDestroyView()
    }

    override fun mimeFilters(): Array<String> = arrayOf("image/*")

    private fun languageLabels(): List<String> = listOf(
        getString(R.string.ocr_lang_auto),
        getString(R.string.ocr_lang_zh),
        getString(R.string.ocr_lang_en)
    )

    private fun layoutLabels(): List<String> = listOf(
        getString(R.string.ocr_layout_keep),
        getString(R.string.ocr_layout_reflow)
    )

    private fun updateSummary() {
        val fmt = OcrScanner.FORMATS.getOrElse(formatIndex) { OcrScanner.FORMATS.first() }
        val lang = languageLabels().getOrElse(languageIndex) { "" }
        val lay = layoutLabels().getOrElse(layoutIndex) { "" }
        actionTitle?.text = getString(R.string.hero_ocr_title) + " · " + fmt
        actionSummary?.text = "$lang · $lay"
    }

    // ------------------------------------------------------------------ 任务

    override fun createRunner(uri: Uri): (TaskHub.Task, TaskHub.AbortSignal) -> TaskHub.Outcome {
        val appCtx = requireContext().applicationContext
        val inputName = displayNameOf(uri)
        // 选择在「选中文件那一刻」定死，之后改胶囊不会影响已排队的任务
        val target = OcrScanner.FORMATS.getOrElse(formatIndex) { OcrScanner.FORMATS.first() }
        val language = OcrScanner.LANGUAGES.getOrElse(languageIndex) { OcrScanner.LANGUAGES.first() }
        val keepLayout = OcrScanner.LAYOUTS.getOrElse(layoutIndex) { "KEEP" } == "KEEP"

        return runner@{ task, signal ->
            val base = inputName.substringBeforeLast('.', inputName).ifBlank { "scan" }
            val outName = "$base.${OcrScanner.extensionOf(target)}"
            val sink = OutputSink.open(appCtx, outName, OcrScanner.mimeOf(target), Prefs.outputDir(appCtx))
            try {
                val chars = OcrScanner.scan(
                    context = appCtx,
                    uri = uri,
                    format = target,
                    language = language,
                    keepLayout = keepLayout,
                    output = sink.stream
                ) { pct, msg ->
                    signal.throwIfAborted()
                    TaskHub.progress(task, pct.coerceIn(1, 97), msg)
                }
                signal.throwIfAborted()
                val out = sink.commit()
                TaskHub.progress(task, 100, appCtx.getString(R.string.done))
                TaskHub.Outcome(
                    true,
                    detail = appCtx.getString(R.string.ocr_chars, chars),
                    outName = sink.displayName,
                    outUri = out
                )
            } catch (e: Throwable) {
                sink.abort()
                throw e
            }
        }
    }

    private companion object {
        const val KEY_FORMAT = "ocr_format"
        const val KEY_LANGUAGE = "ocr_language"
        const val KEY_LAYOUT = "ocr_layout"
    }
}
