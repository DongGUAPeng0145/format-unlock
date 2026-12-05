package com.formatunlock.app.convert

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.os.Build
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 图片格式互转：PNG / JPG / WEBP 走系统编码器；BMP、ICO 手写封装。
 *
 * 内存控制：解码前先按尺寸下采样，保证解码后像素数不超过 [MAX_PIXELS]，
 * 避免大图直接把进程打爆（低内存机型尤其重要）。
 */
object ImageConverter {

    val FORMATS = listOf("PNG", "JPG", "WEBP", "BMP", "ICO")

    /** 单张图解码后的像素上限（约 24 MB 的 ARGB_8888）。 */
    private const val MAX_PIXELS = 6_000_000

    /** 最长边上限，超出则视为异常图片。 */
    private const val MAX_SIDE = 8192

    fun mimeOf(fmt: String): String = when (fmt.uppercase()) {
        "PNG" -> "image/png"
        "JPG", "JPEG" -> "image/jpeg"
        "WEBP" -> "image/webp"
        "BMP" -> "image/bmp"
        "ICO" -> "image/x-icon"
        else -> "application/octet-stream"
    }

    fun extensionOf(fmt: String): String = when (fmt.uppercase()) {
        "JPG", "JPEG" -> "jpg"
        else -> fmt.lowercase()
    }

    /**
     * @param onProgress 进度回调（0..100 + 文字），在调用线程同步触发
     * @return 输出文件字节数
     */
    fun convert(
        context: Context,
        uri: Uri,
        target: String,
        quality: Int,
        output: OutputStream,
        onProgress: ((Int, String) -> Unit)? = null
    ): Long {
        onProgress?.invoke(5, "读取图片")
        val bmp = decode(context, uri, onProgress)
        try {
            onProgress?.invoke(55, "编码 ${target.uppercase()}")
            val counter = CountingOutputStream(output)
            val t = target.uppercase()
            when (t) {
                "PNG" -> compress(bmp, Bitmap.CompressFormat.PNG, 100, counter)
                "JPG", "JPEG" -> {
                    // JPG 无透明通道：先铺白底
                    val flat = if (bmp.hasAlpha()) {
                        val b = Bitmap.createBitmap(bmp.width, bmp.height, Bitmap.Config.ARGB_8888)
                        val c = Canvas(b)
                        c.drawColor(Color.WHITE)
                        c.drawBitmap(bmp, 0f, 0f, null)
                        b
                    } else null
                    try {
                        compress(flat ?: bmp, Bitmap.CompressFormat.JPEG, quality, counter)
                    } finally {
                        flat?.recycle()
                    }
                }
                "WEBP" -> {
                    val fmt = if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY
                    else @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
                    compress(bmp, fmt, quality, counter)
                }
                "BMP" -> writeBmp(bmp, counter, onProgress)
                "ICO" -> writeIco(bmp, counter)
                else -> throw IllegalArgumentException("不支持的图片格式: $target")
            }
            counter.flush()
            onProgress?.invoke(100, "完成")
            return counter.count
        } finally {
            bmp.recycle()
        }
    }

    private class CountingOutputStream(private val inner: OutputStream) : OutputStream() {
        var count = 0L
            private set

        override fun write(b: Int) {
            inner.write(b)
            count++
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            inner.write(b, off, len)
            count += len
        }

        override fun flush() = inner.flush()

        override fun close() = inner.close()
    }

    /**
     * 带下采样的解码：长边 <= [MAX_SIDE] 且像素数 <= [MAX_PIXELS]。
     *
     * 对外暴露给 OCR 复用——文字识别同样要把大图降下来再喂给模型，
     * 否则长截图 / 高像素照片会直接把进程打爆。
     */
    internal fun decodeScaled(
        context: Context, uri: Uri, onProgress: ((Int, String) -> Unit)? = null
    ): Bitmap = decode(context, uri, onProgress)

    private fun decode(
        context: Context, uri: Uri, onProgress: ((Int, String) -> Unit)?
    ): Bitmap {
        val resolver = context.contentResolver
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        val w = opts.outWidth
        val h = opts.outHeight
        if (w <= 0 || h <= 0) throw IllegalArgumentException("无法识别的图片文件")

        // 下采样：保证长边 <= MAX_SIDE 且像素数 <= MAX_PIXELS
        var sample = 1
        while (w / (sample * 2) > MAX_SIDE || h / (sample * 2) > MAX_SIDE ||
            (w.toLong() / sample) * (h.toLong() / sample) > MAX_PIXELS
        ) {
            sample *= 2
            if (sample > 64) break
        }
        onProgress?.invoke(25, "解码 ${w}×$h")

        val o = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bmp = try {
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
        } catch (oom: OutOfMemoryError) {
            throw IllegalStateException("图片过大，无法在不耗尽内存的情况下处理")
        } ?: throw IllegalArgumentException("无法解码图片")

        onProgress?.invoke(45, "准备像素数据")
        // 归一到 ARGB_8888，保证手写编码器可遍历像素
        return if (bmp.config != Bitmap.Config.ARGB_8888) {
            val b = bmp.copy(Bitmap.Config.ARGB_8888, false)
            bmp.recycle()
            b ?: throw IllegalStateException("图片过大，无法在不耗尽内存的情况下处理")
        } else bmp
    }

    private fun compress(bmp: Bitmap, fmt: Bitmap.CompressFormat, q: Int, out: OutputStream) {
        if (!bmp.compress(fmt, q.coerceIn(1, 100), out)) throw IllegalStateException("编码失败")
    }

    // --------------------------------------------------------------- BMP 24bit

    private fun writeBmp(
        bmp: Bitmap, out: OutputStream, onProgress: ((Int, String) -> Unit)?
    ) {
        val w = bmp.width
        val h = bmp.height
        val rowRaw = w * 3
        val rowPad = (4 - rowRaw % 4) % 4
        val imgSize = (rowRaw + rowPad) * h
        val fileSize = 54 + imgSize

        val header = ByteBuffer.allocate(54).order(ByteOrder.LITTLE_ENDIAN)
        header.put('B'.code.toByte()).put('M'.code.toByte())
        header.putInt(fileSize)
        header.putInt(0)
        header.putInt(54)
        header.putInt(40)              // BITMAPINFOHEADER
        header.putInt(w)
        header.putInt(h)               // 正数=底到顶
        header.putShort(1)
        header.putShort(24)
        header.putInt(0)               // BI_RGB
        header.putInt(imgSize)
        header.putInt(2835).putInt(2835)
        header.putInt(0).putInt(0)
        out.write(header.array())

        // 逐行取像素，避免一次性分配整幅 IntArray
        val px = IntArray(w)
        val row = ByteArray(rowRaw + rowPad)
        var lastPct = 55
        for (y in h - 1 downTo 0) {
            bmp.getPixels(px, 0, w, 0, y, w, 1)
            var o = 0
            for (x in 0 until w) {
                val p = px[x]
                row[o++] = (p and 0xff).toByte()              // B
                row[o++] = ((p shr 8) and 0xff).toByte()      // G
                row[o++] = ((p shr 16) and 0xff).toByte()     // R
            }
            out.write(row)
            val pct = 55 + ((h - 1 - y) * 40 / h)
            if (pct - lastPct >= 5) {
                lastPct = pct
                onProgress?.invoke(pct, "写入 BMP")
            }
        }
    }

    // -------------------------------------------------------- ICO (PNG payload)

    private fun writeIco(bmp: Bitmap, out: OutputStream) {
        // ICO 规范里尺寸字段是 1 字节，256 记作 0
        val size = bmp.width.coerceIn(1, 256)
        val src = if (bmp.width != size || bmp.height != size) {
            Bitmap.createScaledBitmap(bmp, size, size, true)
        } else bmp
        try {
            val baos = ByteArrayOutputStream()
            compress(src, Bitmap.CompressFormat.PNG, 100, baos)
            val png = baos.toByteArray()
            val dir = ByteBuffer.allocate(22).order(ByteOrder.LITTLE_ENDIAN)
            dir.putShort(0)                     // reserved
            dir.putShort(1)                     // type = icon
            dir.putShort(1)                     // count
            dir.put(size.toByte()).put(size.toByte())
            dir.put(0).put(0)                   // palette
            dir.putShort(1).putShort(32)
            dir.putInt(png.size)
            dir.putInt(22)                      // offset
            out.write(dir.array())
            out.write(png)
        } finally {
            if (src !== bmp) src.recycle()
        }
    }
}
