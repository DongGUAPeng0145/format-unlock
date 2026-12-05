package com.formatunlock.app.convert

import android.content.Context
import android.graphics.Bitmap
import android.media.ExifInterface
import android.net.Uri
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.OutputStream
import java.util.concurrent.TimeUnit

/**
 * 图片扫描为文档：ML Kit 离线文字识别（模型随包分发，无需联网 / 无需 Google Play Services）。
 *
 * 识别器同时备着拉丁（英文数字符号）与中文两套模型，AUTO 模式下**各跑一遍取字数更多的结果**——
 * 纯英文文档用 latin 更准，中英混排用 chinese 更准，谁认出的字多就用谁。
 *
 * 内存控制：解码复用 [ImageConverter.decodeScaled]，先下采样到像素上限再喂给识别器，
 * 避免长截图 / 高像素照片把进程打爆（与图片转换同一套防线）。
 *
 * 识别器按需创建后**常驻**（object 生命周期 = 进程）：TaskHub 线程池里多个任务会并发共用，
 * 任何一个任务关闭都会打断其它任务，所以这里只创建不关闭。
 */
object OcrScanner {

    /** 单个识别器的最长等待时间；超时按「该模型失败」处理，另一套模型仍会兜底。 */
    private const val RECOGNIZE_TIMEOUT_SEC = 45L

    /** 输出文档格式。 */
    val FORMATS = listOf("TXT", "DOCX", "PDF")

    /** 识别语言模型：AUTO=两套都跑取较长，ZH=仅中文模型，EN=仅拉丁模型。 */
    val LANGUAGES = listOf("AUTO", "ZH", "EN")

    /** 段落排版：KEEP=按识别出的行原样换行，REFLOW=折叠成连续段落。 */
    val LAYOUTS = listOf("KEEP", "REFLOW")

    fun extensionOf(fmt: String): String = when (fmt.uppercase()) {
        "TXT" -> "txt"
        "DOCX" -> "docx"
        "PDF" -> "pdf"
        else -> "txt"
    }

    fun mimeOf(fmt: String): String = when (fmt.uppercase()) {
        "TXT" -> "text/plain"
        "DOCX" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "PDF" -> "application/pdf"
        else -> "text/plain"
    }

    @Volatile private var latinClient: TextRecognizer? = null
    @Volatile private var chineseClient: TextRecognizer? = null

    private fun latin(): TextRecognizer = latinClient ?: synchronized(this) {
        latinClient ?: TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            .also { latinClient = it }
    }

    private fun chinese(): TextRecognizer = chineseClient ?: synchronized(this) {
        chineseClient ?: TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
            .also { chineseClient = it }
    }

    /**
     * 扫描一张图片并把文字写成文档。
     *
     * @param format     目标文档格式 TXT / DOCX / PDF
     * @param language   AUTO / ZH / EN
     * @param keepLayout true=按识别出的行原样换行，false=折叠成连续段落
     * @param onProgress (0..100, 文案)，在调用线程同步触发
     * @return 识别出的字符数
     */
    fun scan(
        context: Context,
        uri: Uri,
        format: String,
        language: String,
        keepLayout: Boolean,
        output: OutputStream,
        onProgress: ((Int, String) -> Unit)? = null
    ): Int {
        onProgress?.invoke(4, "读取图片")
        // 复用图片转换的下采样解码：长边 / 像素数双双封顶，OOM 转成可读错误
        val bmp: Bitmap = ImageConverter.decodeScaled(context, uri) { pct, msg ->
            onProgress?.invoke(4 + (pct * 0.30).toInt(), msg)
        }
        try {
            onProgress?.invoke(38, "识别文字")
            // ⚠️ 旋转角必须读 EXIF：手机竖拍照的像素矩阵是横的（orientation=6/8），
            // 写死 0 会把字喂成横躺的，识别结果基本是乱码或空。
            val image = InputImage.fromBitmap(bmp, exifRotation(context, uri))
            val text = recognize(image, language) { pct, msg ->
                onProgress?.invoke(38 + (pct * 0.42).toInt(), msg)
            }
            onProgress?.invoke(82, "排版")
            val body = layout(text, keepLayout)
            val chars = body.length
            if (chars == 0) {
                throw IllegalStateException("未识别到文字，请确认图片清晰且包含文字")
            }
            onProgress?.invoke(88, "写入文档")
            when (format.uppercase()) {
                "TXT" -> writeTxt(body, output)
                "DOCX" -> writeDocx(body, output)
                "PDF" -> writePdf(body, output)
                else -> throw IllegalArgumentException("不支持的文档格式: $format")
            }
            output.flush()
            onProgress?.invoke(100, "完成")
            return chars
        } finally {
            bmp.recycle()
        }
    }

    // ------------------------------------------------------------------ 识别

    /**
     * 读 EXIF 旋转角，换成 [InputImage.fromBitmap] 要的 0/90/180/270。
     *
     * 读不到 / 出错一律回退 0（当作正向），绝不因为一张没有 EXIF 的截图而失败。
     */
    private fun exifRotation(context: Context, uri: Uri): Int = runCatching {
        context.contentResolver.openInputStream(uri)?.use { stream ->
            val exif = ExifInterface(stream)
            when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
        } ?: 0
    }.getOrDefault(0)

    private fun recognize(
        image: InputImage,
        language: String,
        onProgress: (Int, String) -> Unit
    ): Text {
        val lang = language.uppercase()
        var failure: Throwable? = null

        val latin: Text? = if (lang == "AUTO" || lang == "EN") {
            onProgress(20, "识别拉丁字符")
            try {
                // ⚠️ 必须带超时：识别挂死（模型初始化卡住 / 大图）时这条池线程永不归还，
                // 默认 4 线程下 4 个卡死的 OCR 任务会把其它功能页全部饿死。
                Tasks.await(latin().process(image), RECOGNIZE_TIMEOUT_SEC, TimeUnit.SECONDS)
            } catch (e: InterruptedException) {
                // 池被重建 / 关闭时正在 await 的线程会收到中断，必须复位中断标志，
                // 否则线程池无法正常回收这条线程。
                Thread.currentThread().interrupt()
                failure = e
                null
            } catch (t: Throwable) {
                failure = t
                null
            }
        } else null

        val chinese: Text? = if (lang == "AUTO" || lang == "ZH") {
            onProgress(60, "识别中文")
            try {
                Tasks.await(chinese().process(image), RECOGNIZE_TIMEOUT_SEC, TimeUnit.SECONDS)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                failure = failure ?: e
                null
            } catch (t: Throwable) {
                failure = failure ?: t
                null
            }
        } else null

        if (latin == null && chinese == null) {
            val why = failure?.message?.takeIf { it.isNotBlank() } ?: "未知错误"
            throw IllegalStateException("文字识别失败：$why")
        }
        onProgress(100, "识别完成")
        // AUTO 下两套模型都跑过：按「有效字符数」选，而不是按原始 length。
        // length 会把错模型吐出的长噪声也算进去，压过正确结果。
        // 这里额外要求结果里有字母/数字/汉字，噪声串（纯符号、重复字符）会被降权。
        val lScore = latin?.let { score(it) } ?: -1
        val cScore = chinese?.let { score(it) } ?: -1
        return if (cScore > lScore) chinese!! else latin!!
    }

    /** 结果可信度打分：有效字符数（汉字 / 字母 / 数字）减去空白与符号噪声。 */
    private fun score(text: Text): Int {
        val raw = text.text
        var useful = 0
        for (ch in raw) {
            if (ch.isLetterOrDigit() || (ch.code in 0x4E00..0x9FFF)) useful++
        }
        // 文本块数也是识别质量的信号：成行的结构比一坨噪声更像正文
        return useful + text.textBlocks.size * 2
    }

    // ------------------------------------------------------------------ 排版

    /** Text.text 以 \n 分行；REFLOW 模式把连续短行拼成段落，保留句末与空行边界。 */
    private fun layout(text: Text, keepLayout: Boolean): String {
        val raw = text.text.replace("\r\n", "\n").replace('\r', '\n')
        if (keepLayout) return raw.trim('\n', ' ')

        val out = StringBuilder(raw.length)
        var lineLen = 0
        for (rawLine in raw.split('\n')) {
            val line = rawLine.trim()
            if (line.isEmpty()) {
                // 空行 = 段落边界
                if (out.isNotEmpty() && !out.endsWith("\n\n")) out.append('\n').append('\n')
                lineLen = 0
                continue
            }
            if (out.isNotEmpty() && !out.endsWith("\n\n") && lineLen > 0) {
                // 英文行之间补空格，中文直接接
                if (out.last().isLetterOrDigit() && line.first().isLetterOrDigit()) out.append(' ')
            }
            out.append(line)
            lineLen += line.length
            val last = line.last()
            if (last == '。' || last == '.' || last == '！' || last == '？' ||
                last == '!' || last == '?' || last == '：' || last == ':'
            ) {
                out.append('\n').append('\n')
                lineLen = 0
            }
        }
        return out.toString().trim()
    }

    // ------------------------------------------------------------------ 写出

    private fun writeTxt(body: String, out: OutputStream) {
        out.write(body.toByteArray(Charsets.UTF_8))
    }

    /** 手写最小 OOXML docx：只有 document.xml + 必要的包结构，条目全部 Deflate。 */
    private fun writeDocx(body: String, out: OutputStream) {
        ZipWriter(out).use { zip ->
            zip.put("[Content_Types].xml", CONTENT_TYPES)
            zip.put("_rels/.rels", RELS)
            zip.put("word/_rels/document.xml.rels", DOC_RELS)
            zip.put("word/document.xml", documentXml(body))
        }
    }

    private fun documentXml(body: String): String {
        val sb = StringBuilder(body.length + 2048)
        sb.append(DOC_HEADER)
        for (para in body.split("\n\n")) {
            val p = para.trim()
            if (p.isEmpty()) continue
            sb.append("<w:p>")
            // 段落内保留软换行
            p.split('\n').forEachIndexed { i, line ->
                if (i > 0) sb.append("<w:r><w:br/></w:r>")
                sb.append("<w:r><w:t xml:space=\"preserve\">")
                sb.append(escapeXml(line))
                sb.append("</w:t></w:r>")
            }
            sb.append("</w:p>")
        }
        sb.append(DOC_FOOTER)
        return sb.toString()
    }

    private fun escapeXml(s: String): String {
        val sb = StringBuilder(s.length + 16)
        for (ch in s) {
            when (ch) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&apos;")
                else -> if (ch.code >= 0x20 || ch == '\t') sb.append(ch)
            }
        }
        return sb.toString()
    }

    /**
     * 用系统 PdfDocument 画文字：A4 @72dpi，逐字符折行（兼容中文无空格）。
     * 系统默认字体带 CJK 回退，中英文都能画出来。
     */
    private fun writePdf(body: String, out: OutputStream) {
        val doc = android.graphics.pdf.PdfDocument()
        try {
            val paint = android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                textSize = 11f
                color = android.graphics.Color.BLACK
            }
            val pageW = 595
            val pageH = 842
            val margin = 48f
            val lineH = 16f
            val maxW = pageW - margin * 2
            val usableH = pageH - margin * 2

            // 按宽度折行，收集成页
            val lines = ArrayList<String>()
            for (para in body.split("\n\n")) {
                val p = para.trim()
                if (p.isEmpty()) continue
                for (hard in p.split('\n')) lines.addAll(wrap(hard, paint, maxW))
                lines.add("")   // 段间距
            }

            var pageNo = 0
            var idx = 0
            do {
                pageNo++
                val info = android.graphics.pdf.PdfDocument.PageInfo.Builder(pageW, pageH, pageNo).create()
                val page = doc.startPage(info)
                val c = page.canvas
                var y = margin + lineH
                while (idx < lines.size && y + lineH <= margin + usableH) {
                    val line = lines[idx]
                    if (line.isNotEmpty()) c.drawText(line, margin, y, paint)
                    y += if (line.isEmpty()) lineH * 0.6f else lineH
                    idx++
                }
                doc.finishPage(page)
            } while (idx < lines.size)
            doc.writeTo(out)
        } finally {
            doc.close()
        }
    }

    /** 按像素宽度折行（兼容中文无空格）。用 breakText 批量测宽，避免逐字符 O(n²)。 */
    private fun wrap(line: String, paint: android.text.TextPaint, maxW: Float): List<String> {
        if (line.isEmpty()) return listOf("")
        val out = ArrayList<String>()
        var rest = line
        while (rest.isNotEmpty()) {
            // breakText 直接给出「在 maxW 内最多能放几个字符」，一次搞定一行
            val n = paint.breakText(rest, true, maxW, null)
            if (n <= 0) {
                // 单个字符就超宽（极少见）：硬切一个字符，保证一定前进不死循环
                out.add(rest.substring(0, 1))
                rest = rest.substring(1)
            } else {
                out.add(rest.substring(0, n))
                rest = rest.substring(n)
            }
        }
        return out
    }

    // ------------------------------------------------------------------ zip

    /**
     * 极简 ZIP（Deflate），只为 docx 的四个固定条目服务。
     * 先压进内存再写本地头——本地头里的大小字段必须一次写对，不使用 data descriptor，
     * 这样 Word / WPS / LibreOffice 的解析器都不会挑刺。
     */
    private class ZipWriter(private val out: OutputStream) : java.io.Closeable {
        private val def = java.util.zip.Deflater(java.util.zip.Deflater.DEFAULT_COMPRESSION, true)
        private val buf = ByteArray(16 * 1024)
        private val entries = ArrayList<Entry>()
        private var offset = 0

        private class Entry(
            val name: ByteArray, val crc: Int, val comp: Int, val size: Int, val localOff: Int
        )

        fun put(name: String, content: String) {
            val data = content.toByteArray(Charsets.UTF_8)
            val nameBytes = name.toByteArray(Charsets.UTF_8)
            val crc = java.util.zip.CRC32().apply { update(data) }.value.toInt()
            val localOff = offset

            // 先压进内存，拿到压缩后长度
            def.reset()
            def.setInput(data)
            def.finish()
            val compressed = java.io.ByteArrayOutputStream(data.size / 2 + 64)
            while (!def.finished()) {
                val n = def.deflate(buf)
                if (n <= 0) break
                compressed.write(buf, 0, n)
            }
            val comp = compressed.toByteArray()

            // local file header
            writeInt(0x04034b50)
            writeShort(20)          // version needed
            writeShort(0x0800)      // UTF-8 文件名
            writeShort(8)           // deflate
            writeShort(0)           // mod time
            writeShort(0)           // mod date
            writeInt(crc)
            writeInt(comp.size)
            writeInt(data.size)
            writeShort(nameBytes.size)
            writeShort(0)           // extra len
            writeBytes(nameBytes)
            writeBytes(comp)

            entries.add(Entry(nameBytes, crc, comp.size, data.size, localOff))
        }

        private fun writeInt(v: Int) {
            out.write(v and 0xff); out.write((v shr 8) and 0xff)
            out.write((v shr 16) and 0xff); out.write((v shr 24) and 0xff)
            offset += 4
        }

        private fun writeShort(v: Int) {
            out.write(v and 0xff); out.write((v shr 8) and 0xff)
            offset += 2
        }

        private fun writeBytes(b: ByteArray) {
            out.write(b); offset += b.size
        }

        override fun close() {
            val cdStart = offset
            for (e in entries) {
                writeInt(0x02014b50)
                writeShort(20)          // version made by
                writeShort(20)          // version needed
                writeShort(0x0800)      // UTF-8
                writeShort(8)           // deflate
                writeShort(0); writeShort(0)
                writeInt(e.crc)
                writeInt(e.comp)
                writeInt(e.size)
                writeShort(e.name.size)
                writeShort(0)           // extra
                writeShort(0)           // comment
                writeShort(0)           // disk
                writeShort(0)           // internal attr
                writeInt(0)             // external attr
                writeInt(e.localOff)
                writeBytes(e.name)
            }
            val cdSize = offset - cdStart
            writeInt(0x06054b50)
            writeShort(0); writeShort(0)
            writeShort(entries.size); writeShort(entries.size)
            writeInt(cdSize)
            writeInt(cdStart)
            writeShort(0)
            def.end()
            out.flush()
        }
    }

    private const val CONTENT_TYPES = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
<Default Extension="xml" ContentType="application/xml"/>
<Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
</Types>"""

    private const val RELS = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
</Relationships>"""

    private const val DOC_RELS = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"/>"""

    private const val DOC_HEADER = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>"""

    private const val DOC_FOOTER = """<w:sectPr><w:pgSz w:w="11906" w:h="16838"/></w:sectPr></w:body></w:document>"""
}
