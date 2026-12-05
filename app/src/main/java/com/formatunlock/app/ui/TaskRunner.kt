package com.formatunlock.app.ui

import android.content.Context
import android.net.Uri
import com.formatunlock.app.R
import com.formatunlock.app.convert.ImageConverter
import com.formatunlock.app.convert.MediaConverter
import com.formatunlock.app.convert.OcrScanner
import com.formatunlock.app.task.TaskHub
import com.formatunlock.app.unlock.UnlockCore
import com.formatunlock.app.util.OutputSink
import com.formatunlock.app.util.Prefs

/**
 * v7.0 任务提交器：把「选文件 → 选格式 → 跑」这套流程收成一处。
 *
 * 页面只负责收集参数，真正的任务创建 / 输出流管理 / 取消处理都在这里，
 * 各功能页共用同一套逻辑，避免每个页面各写一遍导致行为不一致。
 *
 * ## 输出名怎么定
 * 解密要先解出元数据才知道真实文件名，所以 [enqueueUnlock] 先用输入名建输出流，
 * `Outcome.outName` 带的是**真实**输出名（`歌手 - 歌名.flac`）。
 *
 * ## 进度约定
 * 所有任务的进度都是 0..100（[TaskHub.progress] 内部 coerceIn(0,100)），界面侧统一按百分比显示。
 */
object TaskRunner {

    // ── 解密 ────────────────────────────────────────────────

    /**
     * 把一批加密音频加入解密队列并立即投递。
     *
     * @return 成功入队的个数
     */
    fun enqueueUnlock(
        context: Context,
        uris: List<Uri>,
        onEach: ((TaskHub.Task) -> Unit)? = null,
    ): Int {
        if (uris.isEmpty()) return 0
        uris.forEach { uri ->
            val name = UnlockCore.displayName(context, uri)
            val task = TaskHub.create(
                group = TaskHub.GROUP_UNLOCK,
                displayName = name,
                kind = TaskHub.Kind.UNLOCK,
            ) { t, signal ->
                unlockOne(context, uri, t, signal)
            }
            onEach?.invoke(task)
        }
        TaskHub.startGroup(context, TaskHub.GROUP_UNLOCK)
        return uris.size
    }

    private fun unlockOne(
        context: Context,
        uri: Uri,
        task: TaskHub.Task,
        signal: TaskHub.AbortSignal,
    ): TaskHub.Outcome {
        val name = UnlockCore.displayName(context, uri)
        val target = OutputSink.open(context, name, "audio/*", Prefs.outputDir(context))
        return try {
            signal.throwIfAborted()
            val result = UnlockCore.unlock(context, uri, target.stream) { done, total ->
                signal.throwIfAborted()
                if (total > 0) {
                    TaskHub.progress(task, ((done * 100L) / total).toInt())
                }
            }
            if (!result.ok) {
                target.abort()
                TaskHub.Outcome(false, result.error ?: context.getString(R.string.unlock_failed))
            } else {
                val out = target.commit()
                TaskHub.Outcome(
                    ok = true,
                    detail = result.meta?.let { m ->
                        listOfNotNull(m.artist, m.title).joinToString(" - ")
                    }.orEmpty(),
                    outName = result.outName,
                    outUri = out,
                )
            }
        } catch (e: TaskHub.CanceledException) {
            target.abort()
            throw e
        } catch (t: Throwable) {
            target.abort()
            TaskHub.Outcome(false, t.message ?: t.javaClass.simpleName)
        }
    }

    // ── 图片 ────────────────────────────────────────────────

    /**
     * 图片互转。
     *
     * @param targetFormat [ImageConverter.FORMATS] 里的一项
     * @param quality JPEG / WEBP 质量 1..100
     */
    fun enqueueImage(
        context: Context,
        uri: Uri,
        targetFormat: String,
        quality: Int,
    ): TaskHub.Task {
        val name = UnlockCore.displayName(context, uri)
        val outName = name.substringBeforeLast('.') + "." + ImageConverter.extensionOf(targetFormat)
        return enqueue(
            context = context,
            group = TaskHub.GROUP_IMAGE,
            kind = TaskHub.Kind.IMAGE,
            displayName = name,
            outName = outName,
            mime = ImageConverter.mimeOf(targetFormat),
        ) { t, signal, target ->
            val written = ImageConverter.convert(
                context = context,
                uri = uri,
                target = targetFormat,
                quality = quality,
                output = target.stream,
            ) { percent, msg ->
                signal.throwIfAborted()
                TaskHub.progress(t, percent, msg)
            }
            signal.throwIfAborted()
            val out = target.commit()
            TaskHub.Outcome(
                ok = true,
                detail = OutputRegistrySize.human(context, written),
                outName = outName,
                outUri = out,
            )
        }
    }

    // ── 音频 / 视频 ─────────────────────────────────────────

    /**
     * 音频或视频互转（走 FFmpeg）。
     *
     * @param targetFormat 对应 [MediaConverter.AUDIO_FORMATS] / [MediaConverter.VIDEO_FORMATS]
     * @param option 音频码率或视频分辨率
     */
    fun enqueueMedia(
        context: Context,
        uri: Uri,
        kind: MediaConverter.Kind,
        targetFormat: String,
        option: String,
    ): TaskHub.Task {
        val name = UnlockCore.displayName(context, uri)
        val outName = name.substringBeforeLast('.') + "." + targetFormat.lowercase()
        val group = if (kind == MediaConverter.Kind.AUDIO) TaskHub.GROUP_AUDIO else TaskHub.GROUP_VIDEO
        val hubKind = if (kind == MediaConverter.Kind.AUDIO) TaskHub.Kind.AUDIO else TaskHub.Kind.VIDEO
        return enqueue(
            context = context,
            group = group,
            kind = hubKind,
            displayName = name,
            outName = outName,
            mime = MediaConverter.mimeOf(targetFormat),
        ) { t, signal, target ->
            var sessionId = 0L
            val cancelHook: () -> Unit = {
                if (sessionId != 0L) {
                    runCatching {
                        com.antonkarpenko.ffmpegkit.FFmpegKit.cancel(sessionId)
                    }
                }
            }
            // 注册取消钩子：任务被取消时真正停掉 FFmpeg 进程
            TaskHub.registerCancelHook(t, cancelHook)
            try {
                MediaConverter.convert(
                    context = context,
                    uri = uri,
                    kind = kind,
                    target = targetFormat,
                    option = option,
                    displayName = name,
                    output = target.stream,
                    onProgress = { percent, msg ->
                        signal.throwIfAborted()
                        TaskHub.progress(t, percent, msg)
                    },
                    onSessionId = { sessionId = it },
                )
                signal.throwIfAborted()
                val out = target.commit()
                TaskHub.Outcome(true, outName = outName, outUri = out)
            } catch (e: MediaConverter.CanceledException) {
                throw TaskHub.CanceledException()
            }
        }
    }

    // ── OCR ─────────────────────────────────────────────────

    /**
     * 图片扫描为文档。
     *
     * @param format [OcrScanner.FORMATS] 里的一项
     * @param language [OcrScanner.LANGUAGES] 里的一项
     * @param keepLayout true = 保留原始换行
     */
    fun enqueueOcr(
        context: Context,
        uri: Uri,
        format: String,
        language: String,
        keepLayout: Boolean,
    ): TaskHub.Task {
        val name = UnlockCore.displayName(context, uri)
        val outName = name.substringBeforeLast('.') + "." + OcrScanner.extensionOf(format)
        return enqueue(
            context = context,
            group = TaskHub.GROUP_OCR,
            kind = TaskHub.Kind.OCR,
            displayName = name,
            outName = outName,
            mime = OcrScanner.mimeOf(format),
        ) { t, signal, target ->
            val chars = OcrScanner.scan(
                context = context,
                uri = uri,
                format = format,
                language = language,
                keepLayout = keepLayout,
                output = target.stream,
            ) { percent, msg ->
                signal.throwIfAborted()
                TaskHub.progress(t, percent, msg)
            }
            signal.throwIfAborted()
            val out = target.commit()
            TaskHub.Outcome(
                ok = true,
                detail = context.getString(R.string.ocr_chars, chars),
                outName = outName,
                outUri = out,
            )
        }
    }

    // ── 底层 ────────────────────────────────────────────────

    /**
     * 统一的转换入队：回调负责「怎么转」，这里负责「排队、输出流、取消」。
     *
     * @param outName 输出文件名（含扩展名）
     * @param mime 输出 MIME
     * @param body 写数据到 [OutputSink.Target.stream]；**必须**自行调
     *   [OutputSink.Target.commit] 或 [OutputSink.Target.abort]
     */
    fun enqueue(
        context: Context,
        group: String,
        kind: TaskHub.Kind,
        displayName: String,
        outName: String,
        mime: String,
        body: (TaskHub.Task, TaskHub.AbortSignal, OutputSink.Target) -> TaskHub.Outcome,
    ): TaskHub.Task {
        val task = TaskHub.create(group, displayName, kind) { t, signal ->
            val target = OutputSink.open(context, outName, mime, Prefs.outputDir(context))
            try {
                signal.throwIfAborted()
                body(t, signal, target)
            } catch (e: TaskHub.CanceledException) {
                target.abort()
                throw e
            } catch (t2: Throwable) {
                target.abort()
                TaskHub.Outcome(false, t2.message ?: t2.javaClass.simpleName)
            }
        }
        TaskHub.start(context, task)
        return task
    }

    /** 体积格式化（转成 [com.formatunlock.app.util.OutputRegistry.humanSize]）。 */
    private object OutputRegistrySize {
        fun human(context: Context, bytes: Long): String =
            com.formatunlock.app.util.OutputRegistry.humanSize(bytes)
    }
}
