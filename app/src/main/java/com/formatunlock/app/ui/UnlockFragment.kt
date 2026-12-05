package com.formatunlock.app.ui

import android.net.Uri
import android.view.View
import com.formatunlock.app.R
import com.formatunlock.app.task.TaskHub
import com.formatunlock.app.unlock.UnlockCore
import com.formatunlock.app.util.OutputSink
import com.formatunlock.app.util.Prefs
import java.io.File
import java.io.FileOutputStream

/**
 * 音乐解密页：选文件 → 后台流式解密 → 落到用户选的目录（默认下载目录）。
 *
 * 解密在 TaskHub 线程池里并发跑，进度按已处理字节数回报，
 * 中途取消会在下一个 256KB 分块处停下并删除半成品。
 */
class UnlockFragment : BaseTaskFragment(R.layout.fragment_unlock) {

    override val group: String = TaskHub.GROUP_UNLOCK
    override val taskKind: TaskHub.Kind = TaskHub.Kind.UNLOCK

    private val unlockExts = arrayOf(
        "ncm", "qmc0", "qmc2", "qmc3", "qmc4", "qmc6", "qmc8", "qmcogg", "qmcflac",
        "mflac", "mflac0", "mgg", "mgg0", "mgg1", "mggl", "kgm", "kgma", "vpr", "tkm", "bkcmp3"
    )

    override fun mimeFilters(): Array<String> = arrayOf("*/*")

    override fun displayNameOf(uri: Uri): String =
        runCatching { UnlockCore.displayName(requireContext(), uri) }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: super.displayNameOf(uri)

    override fun createRunner(uri: Uri): (TaskHub.Task, TaskHub.AbortSignal) -> TaskHub.Outcome {
        val appCtx = requireContext().applicationContext
        val name = displayNameOf(uri)
        return runner@{ task, signal ->
            val tmp = File(appCtx.cacheDir, "unlock_${task.id}.bin")
            try {
                TaskHub.progress(task, 1, appCtx.getString(R.string.unlocking))
                FileOutputStream(tmp).use { out ->
                    val result = UnlockCore.unlock(appCtx, uri, out) { done, total ->
                        signal.throwIfAborted()
                        if (total > 0) {
                            val pct = (done * 100 / total).toInt().coerceIn(1, 92)
                            if (pct != task.progress) TaskHub.progress(task, pct)
                        }
                    }
                    if (!result.ok) {
                        return@runner TaskHub.Outcome(false, result.error ?: appCtx.getString(R.string.failed))
                    }
                    signal.throwIfAborted()
                    TaskHub.progress(task, 94, appCtx.getString(R.string.unlocking))

                    val mime = mimeOf(result.ext)
                    val sink = OutputSink.open(appCtx, result.outName, mime, Prefs.outputDir(appCtx))
                    val out: android.net.Uri?
                    try {
                        tmp.inputStream().use { it.copyTo(sink.stream, 128 * 1024) }
                        out = sink.commit()
                    } catch (e: Throwable) {
                        sink.abort()
                        throw e
                    }
                    TaskHub.progress(task, 100, appCtx.getString(R.string.unlocked))
                    TaskHub.Outcome(true, outName = sink.displayName, outUri = out)
                }
            } finally {
                runCatching { tmp.delete() }
            }
        }
    }

    private fun mimeOf(ext: String): String = when (ext.lowercase()) {
        "mp3" -> "audio/mpeg"
        "flac" -> "audio/flac"
        "m4a" -> "audio/mp4"
        "ogg" -> "audio/ogg"
        "opus" -> "audio/ogg"
        "wav" -> "audio/wav"
        "wv" -> "audio/x-wavpack"
        "aac" -> "audio/aac"
        else -> "application/octet-stream"
    }

    @Suppress("unused")
    private fun keepExtsUsed() = unlockExts.size

    override fun onViewCreated(view: View, savedInstanceState: android.os.Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        view.findViewById<View>(R.id.btn_pick)
            .contentDescription = getString(R.string.cd_add_files)
    }
}
