package com.formatunlock.app.util

import android.content.Context
import android.net.Uri
import java.io.InputStream
import java.security.MessageDigest

/**
 * 文件哈希工具：流式计算摘要，不把整个文件读进内存。
 *
 * 两种用途：
 *  - 校验：算某个文件的 MD5 / SHA-1 / SHA-256，给用户和官方值比对；
 *  - 去重：先用「大小 + 头尾各一段内容」快速分桶，桶里再算全量哈希定案。
 *
 * 内存防线：全程 64 KiB 缓冲 + `MessageDigest.update`，任何大小的文件都是常数内存。
 * 进度回调按已读字节 / 总字节给，超过 4 GiB 的文件进度用 double 计算，避免 long 溢出。
 */
object HashUtil {

    enum class Algo(val label: String, val javaName: String) {
        MD5("MD5", "MD5"),
        SHA1("SHA-1", "SHA-1"),
        SHA256("SHA-256", "SHA-256")
    }

    private const val BUFFER = 64 * 1024

    /** 头尾采样各取多少字节做快速指纹。 */
    private const val SAMPLE = 128 * 1024

    // ------------------------------------------------------------------ 基础

    /** 文件字节数；拿不到（罕见）时返回 -1。 */
    fun sizeOf(context: Context, uri: Uri): Long {
        return try {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: -1L
        } catch (e: Throwable) {
            -1L
        }
    }

    /**
     * 流式算摘要，返回小写十六进制串。
     *
     * @param onProgress (百分比 0..100, 阶段文案)
     */
    fun digest(
        context: Context,
        uri: Uri,
        algo: Algo,
        onProgress: ((Int, String) -> Unit)? = null
    ): String {
        val total = sizeOf(context, uri)
        val md = MessageDigest.getInstance(algo.javaName)
        var done = 0L
        var lastPct = -1
        onProgress?.invoke(0, "读取文件")
        openStream(context, uri).use { input ->
            val buf = ByteArray(BUFFER)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
                done += n
                if (total > 0 && onProgress != null) {
                    val pct = ((done.toDouble() / total.toDouble()) * 100.0).toInt().coerceIn(0, 100)
                    if (pct != lastPct) {
                        lastPct = pct
                        onProgress(pct, "计算 ${algo.label}")
                    }
                }
            }
        }
        onProgress?.invoke(100, "完成")
        return hex(md.digest())
    }

    /**
     * 快速指纹：文件大小 + 头部 [SAMPLE] 字节 + 尾部 [SAMPLE] 字节的摘要。
     *
     * 去重时先用它把「大概率相同」的文件分到一组，再对同组算全量哈希定案，
     * 这样绝大多数文件只需要读开头和结尾，不必整读一遍。
     * 小于 2×SAMPLE 的文件直接整读（反正都读了）。
     */
    fun quickFingerprint(context: Context, uri: Uri, size: Long): String {
        val md = MessageDigest.getInstance("MD5")
        md.update(byteArrayOf(
            (size ushr 56).toByte(), (size ushr 48).toByte(), (size ushr 40).toByte(),
            (size ushr 32).toByte(), (size ushr 24).toByte(), (size ushr 16).toByte(),
            (size ushr 8).toByte(), size.toByte()
        ))
        if (size in 0..(2L * SAMPLE)) {
            openStream(context, uri).use { input -> pump(input, md) }
            return hex(md.digest())
        }

        // 头部
        openStream(context, uri).use { input ->
            val buf = ByteArray(BUFFER)
            var left = SAMPLE
            while (left > 0) {
                val n = input.read(buf, 0, minOf(buf.size, left))
                if (n <= 0) break
                md.update(buf, 0, n)
                left -= n
            }
        }
        // 尾部：只读最后 SAMPLE 字节（openInputStream 不保证可 seek，这里读一遍流并只保留窗口）
        val tail = ByteArray(SAMPLE)
        var filled = 0
        openStream(context, uri).use { input ->
            val buf = ByteArray(BUFFER)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                if (n >= SAMPLE) {
                    System.arraycopy(buf, n - SAMPLE, tail, 0, SAMPLE)
                    filled = SAMPLE
                } else if (filled + n <= SAMPLE) {
                    System.arraycopy(buf, 0, tail, filled, n)
                    filled += n
                } else {
                    // 窗口滑动：丢掉最老的 n 字节，追加新的
                    val keep = SAMPLE - n
                    System.arraycopy(tail, filled - keep, tail, 0, keep)
                    System.arraycopy(buf, 0, tail, keep, n)
                    filled = SAMPLE
                }
            }
        }
        md.update(tail, 0, filled)
        return hex(md.digest())
    }

    /** 把两个十六进制串按大小写不敏感比较；空串视为不匹配。 */
    fun sameHex(a: String, b: String): Boolean {
        val x = a.trim().lowercase()
        val y = b.trim().lowercase()
        return x.isNotEmpty() && x == y
    }

    fun hex(bytes: ByteArray): String {
        val chars = "0123456789abcdef"
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            sb.append(chars[v ushr 4])
            sb.append(chars[v and 0x0F])
        }
        return sb.toString()
    }

    // ------------------------------------------------------------------ 内部

    private fun openStream(context: Context, uri: Uri): InputStream {
        return context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("无法打开文件")
    }

    private fun pump(input: InputStream, md: MessageDigest) {
        val buf = ByteArray(BUFFER)
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            md.update(buf, 0, n)
        }
    }
}
