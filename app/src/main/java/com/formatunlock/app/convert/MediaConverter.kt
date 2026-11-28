package com.formatunlock.app.convert

import android.content.Context
import android.net.Uri
import com.antonkarpenko.ffmpegkit.FFmpegKit
import com.antonkarpenko.ffmpegkit.FFmpegKitConfig
import com.antonkarpenko.ffmpegkit.FFprobeKit
import com.antonkarpenko.ffmpegkit.Statistics
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * 音视频格式互转：基于 ffmpeg-kit（FFmpeg 9.1 GPL 全能版）。
 *
 * 走 executeAsync + Statistics 回调，因此能给出真实进度（按已处理时长 / 总时长），
 * 也支持中途取消（FFmpegKit.cancel(sessionId)）。方法本身仍在调用线程阻塞等待结果，
 * 由 TaskHub 的线程池提供并发。
 */
object MediaConverter {

    enum class Kind { AUDIO, VIDEO }

    val AUDIO_FORMATS = listOf("MP3", "FLAC", "WAV", "M4A", "OGG", "OPUS")
    val VIDEO_FORMATS = listOf("MP4", "WEBM", "MKV", "MOV", "AVI", "GIF")

    /** 音频码率选项 */
    val AUDIO_OPTIONS = listOf("128k", "192k", "256k", "320k")

    /** 视频分辨率选项（第一项为保持原始） */
    val VIDEO_OPTIONS = listOf("原始", "1080p", "720p", "480p")

    fun mimeOf(fmt: String): String = when (fmt.uppercase()) {
        "MP3" -> "audio/mpeg"
        "FLAC" -> "audio/flac"
        "WAV" -> "audio/wav"
        "M4A", "AAC" -> "audio/mp4"
        "OGG", "OPUS" -> "audio/ogg"
        "MP4" -> "video/mp4"
        "WEBM" -> "video/webm"
        "MKV" -> "video/x-matroska"
        "MOV" -> "video/quicktime"
        "AVI" -> "video/x-msvideo"
        "GIF" -> "image/gif"
        else -> "application/octet-stream"
    }

    /** 转换结果：输出文件名（不含目录）。 */
    class Converted(val outName: String)

    /**
     * 转换单个文件。
     *
     * @param onProgress 进度回调（0..100，附带文字说明），在 ffmpeg 回调线程触发
     * @param onSessionId 拿到 ffmpeg 会话 id，供外部取消（[FFmpegKit.cancel]）
     */
    fun convert(
        context: Context,
        uri: Uri,
        kind: Kind,
        target: String,
        option: String,
        displayName: String,
        output: OutputStream,
        onProgress: ((Int, String) -> Unit)? = null,
        onSessionId: ((Long) -> Unit)? = null
    ) {
        val stamp = System.nanoTime()
        val inFile = File(context.cacheDir, "conv_in_$stamp.${guessExt(context, uri, kind)}")
        val outFile = File(context.cacheDir, "conv_out_$stamp.${target.lowercase()}")
        try {
            onProgress?.invoke(2, "读取源文件")
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(inFile).use { input.copyTo(it, 128 * 1024) }
            } ?: throw IllegalArgumentException("无法读取输入文件")

            onProgress?.invoke(6, "分析媒体信息")
            val totalMs = probeDurationMs(inFile.absolutePath)

            val cmd = buildCommand(inFile.absolutePath, outFile.absolutePath, kind, target, option)
            val latch = CountDownLatch(1)
            var failed = false
            var failMsg = ""
            var canceled = false

            val stats = { s: Statistics ->
                if (totalMs > 0) {
                    val pct = (s.time / totalMs * 100.0).toInt()
                    onProgress?.invoke((6 + pct * 0.9).toInt().coerceIn(6, 96), "转码中")
                } else {
                    // 无法读取时长（少见）：用帧号做一个递增的估算
                    onProgress?.invoke((10 + s.videoFrameNumber % 80).coerceIn(6, 96), "转码中")
                }
                Unit
            }

            val session = FFmpegKit.executeAsync(cmd, { sess ->
                val rc = sess.returnCode
                when {
                    rc == null -> { failed = true; failMsg = "转换异常结束" }
                    rc.isValueCancel -> canceled = true
                    rc.isValueSuccess -> Unit
                    else -> {
                        failed = true
                        failMsg = sess.failStackTrace?.takeLast(400)
                            ?: sess.allLogsAsString?.takeLast(400)
                            ?: "rc=${rc.value}"
                    }
                }
                latch.countDown()
            }, null, stats)

            onSessionId?.invoke(session.sessionId)
            onProgress?.invoke(8, "转码中")

            if (!latch.await(30, TimeUnit.MINUTES)) {
                FFmpegKit.cancel(session.sessionId)
                throw IllegalStateException("转换超时")
            }
            if (canceled) throw CanceledException()
            if (failed) throw IllegalStateException("转换失败：$failMsg")
            if (!outFile.exists() || outFile.length() == 0L) throw IllegalStateException("输出文件为空")

            onProgress?.invoke(97, "写入输出目录")
            outFile.inputStream().use { it.copyTo(output, 128 * 1024) }
            onProgress?.invoke(100, "完成")
        } finally {
            runCatching { inFile.delete() }
            runCatching { outFile.delete() }
        }
    }

    class CanceledException : RuntimeException("已取消")

    private fun probeDurationMs(path: String): Double {
        return try {
            val info = FFprobeKit.getMediaInformation(path).mediaInformation ?: return 0.0
            val d = info.duration ?: return 0.0
            (d.toDoubleOrNull() ?: 0.0) * 1000.0
        } catch (e: Throwable) {
            0.0
        }
    }

    fun buildCommand(
        inPath: String, outPath: String, kind: Kind, target: String, option: String
    ): String {
        val t = target.uppercase()
        return when (kind) {
            Kind.AUDIO -> {
                val br = option.ifBlank { "192k" }
                val codec = when (t) {
                    "MP3" -> "-vn -c:a libmp3lame -b:a $br"
                    "FLAC" -> "-vn -c:a flac -compression_level 5"
                    "WAV" -> "-vn -c:a pcm_s16le"
                    "M4A", "AAC" -> "-vn -c:a aac -b:a $br"
                    "OGG" -> "-vn -c:a libvorbis -q:a 5"
                    "OPUS" -> "-vn -c:a libopus -b:a $br"
                    else -> throw IllegalArgumentException("不支持的音频格式: $t")
                }
                "-y -i \"$inPath\" $codec \"$outPath\""
            }
            Kind.VIDEO -> {
                val scale = when (option) {
                    "1080p" -> "-vf scale=-2:1080"
                    "720p" -> "-vf scale=-2:720"
                    "480p" -> "-vf scale=-2:480"
                    else -> ""
                }
                when (t) {
                    "GIF" -> "-y -i \"$inPath\" -vf fps=12,scale=480:-2:flags=lanczos -loop 0 \"$outPath\""
                    "WEBM" -> "-y -i \"$inPath\" $scale -c:v libvpx-vp9 -crf 32 -b:v 0 -c:a libopus -b:a 128k \"$outPath\""
                    "AVI" -> "-y -i \"$inPath\" $scale -c:v mpeg4 -q:v 5 -c:a libmp3lame -b:a 192k \"$outPath\""
                    "MP4", "MKV", "MOV" -> {
                        val f = when (t) {
                            "MP4" -> "-f mp4"
                            "MKV" -> "-f matroska"
                            else -> "-f mov"
                        }
                        "-y -i \"$inPath\" $scale $f -c:v libx264 -preset veryfast -crf 23 -c:a aac -b:a 192k \"$outPath\""
                    }
                    else -> throw IllegalArgumentException("不支持的视频格式: $t")
                }
            }
        }
    }

    /** 初始化 ffmpeg-kit 的异步并发上限，避免内部线程数超过机器能承受的范围。 */
    fun configureConcurrency(n: Int) {
        runCatching { FFmpegKitConfig.setAsyncConcurrencyLimit(n.coerceIn(1, 8)) }
        runCatching { FFmpegKitConfig.setSessionHistorySize(64) }
    }

    private fun guessExt(context: Context, uri: Uri, kind: Kind): String {
        val name = uri.lastPathSegment ?: ""
        val ext = name.substringAfterLast('.', "")
        return ext.ifBlank { if (kind == Kind.AUDIO) "audio" else "video" }
    }
}
