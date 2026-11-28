package com.formatunlock.app.unlock

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.FileInputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/**
 * 解锁编排器：按魔数/扩展名识别 ncm / kgm / vpr / qmc 系列，
 * 流式解密到输出流。QMC 通过文件尾原始密钥派生密钥（QTag 或 LE 长度尾）。
 */
object UnlockCore {

    data class Result(
        val ok: Boolean,
        val outName: String,
        val ext: String,
        val meta: NcmDecryptor.NcmMeta?,
        val songId: Long?,
        val error: String? = null
    )

    /** QMCv2：密钥附在文件尾（大小在尾部） */
    private val QMC_V2_EXT = setOf(
        "mgg", "mflac", "mgg0", "mgg1", "mggl", "mflac0", "qmcflac", "qmcogg"
    )

    private const val CHUNK = 256 * 1024

    fun displayName(context: Context, uri: Uri): String {
        context.contentResolver.query(uri, null, null, null, null)?.use { c ->
            val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && c.moveToFirst()) {
                val n = c.getString(idx)
                if (!n.isNullOrBlank()) return n
            }
        }
        return uri.lastPathSegment ?: "input"
    }

    /**
     * @param onProgress 进度回调 (已处理字节, 总字节)，用于界面进度条与取消检查。
     *                   在调用线程同步触发，抛异常即可中断解密。
     */
    fun unlock(
        context: Context,
        uri: Uri,
        output: OutputStream,
        onProgress: ((Long, Long) -> Unit)? = null
    ): Result {
        val name = displayName(context, uri)
        val ext = name.substringAfterLast('.', "").lowercase()
        return try {
            val pfd = context.contentResolver.openFileDescriptor(uri, "r")
            if (pfd != null) {
                pfd.use {
                    FileInputStream(it.fileDescriptor).use { fis ->
                        unlockSeekable(context, fis.channel, ext, name, output, onProgress)
                    }
                }
            } else {
                val data = context.contentResolver.openInputStream(uri)?.use { s -> s.readBytes() }
                    ?: return Result(false, name, "", null, null, "无法打开输入文件")
                onProgress?.invoke(0L, data.size.toLong())
                unlockBytes(context, data, ext, name, output).also {
                    onProgress?.invoke(data.size.toLong(), data.size.toLong())
                }
            }
        } catch (e: Exception) {
            Result(false, name, "", null, null, e.message ?: e.javaClass.simpleName)
        }
    }

    // ---------------------------------------------------------------- seekable

    private fun unlockSeekable(
        context: Context, ch: FileChannel, ext: String, name: String, output: OutputStream,
        onProgress: ((Long, Long) -> Unit)? = null
    ): Result {
        val len = ch.size()
        val head = readAt(ch, 0, minOf(16L, len).toInt())
        val r = when {
            head.size >= 8 && String(head, 0, 8, Charsets.US_ASCII) == "CTENFDAM" -> {
                var meta: NcmDecryptor.NcmMeta? = null
                ch.position(0)
                onProgress?.invoke(0L, len)
                NcmDecryptor.decrypt(BufferedInputStream(FileInputStreamFor(ch)), output) { meta = it }
                onProgress?.invoke(len, len)
                finish(name, head, meta, null)
            }
            head.size >= 16 && head.copyOfRange(0, 16).contentEquals(KgmDecryptor.KGM_HEADER) -> {
                ch.position(0)
                onProgress?.invoke(0L, len)
                KgmDecryptor.decrypt(
                    BufferedInputStream(FileInputStreamFor(ch)), output,
                    loadKgmMask(context), false
                )
                onProgress?.invoke(len, len)
                Result(true, name.substringBeforeLast('.') + ".mp3", "mp3", null, null)
            }
            head.size >= 16 && head.copyOfRange(0, 16).contentEquals(KgmDecryptor.VPR_HEADER) -> {
                ch.position(0)
                onProgress?.invoke(0L, len)
                KgmDecryptor.decrypt(
                    BufferedInputStream(FileInputStreamFor(ch)), output,
                    loadKgmMask(context), true
                )
                onProgress?.invoke(len, len)
                Result(true, name.substringBeforeLast('.') + ".mp3", "mp3", null, null)
            }
            else -> qmcSeekable(ch, ext, name, output, onProgress)
        }
        return r
    }

    private fun qmcSeekable(
        ch: FileChannel, ext: String, name: String, output: OutputStream,
        onProgress: ((Long, Long) -> Unit)? = null
    ): Result {
        val len = ch.size()
        var audioSize = len
        var rawKey: ByteArray? = null
        var songId: Long? = null

        if (ext in QMC_V2_EXT && len >= 8) {
            val tail = readAt(ch, len - 8, 8)
            if (tail.size == 8 && String(tail, 4, 4) == "QTag") {
                val keySize = ((tail[0].toInt() and 0xff) shl 24) or ((tail[1].toInt() and 0xff) shl 16) or
                    ((tail[2].toInt() and 0xff) shl 8) or (tail[3].toInt() and 0xff)
                if (keySize in 1 until len - 8) {
                    audioSize = len - keySize - 8
                    val raw = readAt(ch, audioSize, keySize)
                    val comma = raw.indexOfFirst { it == ','.code.toByte() }
                    if (comma > 0) {
                        rawKey = raw.copyOfRange(0, comma)
                        val rest = String(raw, comma + 1, raw.size - comma - 1, Charsets.US_ASCII)
                        songId = rest.substringBefore(',').toLongOrNull()
                    }
                }
            } else {
                val keySize = ((tail[4].toInt() and 0xff)) or ((tail[5].toInt() and 0xff) shl 8) or
                    ((tail[6].toInt() and 0xff) shl 16) or ((tail[7].toInt() and 0xff) shl 24)
                if (keySize in 1 until 0x300 && keySize < len - 4) {
                    audioSize = len - keySize - 4
                    rawKey = readAt(ch, audioSize, keySize)
                }
            }
        }

        val cipher: Any = when {
            rawKey == null -> QmcStaticCipher()
            else -> {
                val keyDec = TencentTea.qmcDeriveKey(rawKey)
                if (keyDec.size > 300) QmcRC4Cipher(keyDec) else QmcMapCipher(keyDec)
            }
        }

        ch.position(0)
        val buf = ByteArray(CHUNK)
        var pos = 0L
        var readHead: ByteArray? = null
        while (pos < audioSize) {
            val want = minOf(CHUNK.toLong(), audioSize - pos).toInt()
            val n = readInto(ch, pos, buf, want)
            if (n <= 0) break
            val chunk = if (n == buf.size) buf else buf.copyOf(n)
            when (cipher) {
                is QmcStaticCipher -> cipher.decrypt(chunk, pos.toInt())
                is QmcMapCipher -> cipher.decrypt(chunk, pos.toInt())
                is QmcRC4Cipher -> cipher.decrypt(chunk, pos.toInt())
            }
            if (readHead == null) readHead = chunk.copyOf(minOf(16, n))
            output.write(chunk, 0, n)
            pos += n
            onProgress?.invoke(pos, audioSize)
        }
        val head = readHead ?: ByteArray(0)
        return finish(name, head, null, songId)
    }

    // ------------------------------------------------------------- whole buffer

    private fun unlockBytes(
        context: Context, data: ByteArray, ext: String, name: String, output: OutputStream
    ): Result {
        val head = data.copyOfRange(0, minOf(16, data.size))
        val r = when {
            data.size >= 8 && String(data, 0, 8, Charsets.US_ASCII) == "CTENFDAM" -> {
                var meta: NcmDecryptor.NcmMeta? = null
                NcmDecryptor.decrypt(ByteArrayInputStream(data), output) { meta = it }
                finish(name, head, meta, null)
            }
            data.size >= 16 && data.copyOfRange(0, 16).contentEquals(KgmDecryptor.KGM_HEADER) -> {
                KgmDecryptor.decrypt(ByteArrayInputStream(data), output, loadKgmMask(context), false)
                Result(true, name.substringBeforeLast('.') + ".mp3", "mp3", null, null)
            }
            data.size >= 16 && data.copyOfRange(0, 16).contentEquals(KgmDecryptor.VPR_HEADER) -> {
                KgmDecryptor.decrypt(ByteArrayInputStream(data), output, loadKgmMask(context), true)
                Result(true, name.substringBeforeLast('.') + ".mp3", "mp3", null, null)
            }
            else -> {
                var audioSize = data.size
                var rawKey: ByteArray? = null
                var songId: Long? = null
                if (ext in QMC_V2_EXT && data.size >= 8) {
                    val tail = data.copyOfRange(data.size - 8, data.size)
                    if (String(tail, 4, 4) == "QTag") {
                        val keySize = ((tail[0].toInt() and 0xff) shl 24) or ((tail[1].toInt() and 0xff) shl 16) or
                            ((tail[2].toInt() and 0xff) shl 8) or (tail[3].toInt() and 0xff)
                        if (keySize in 1 until data.size - 8) {
                            audioSize = data.size - keySize - 8
                            val raw = data.copyOfRange(audioSize, data.size - 8)
                            val comma = raw.indexOfFirst { it == ','.code.toByte() }
                            if (comma > 0) {
                                rawKey = raw.copyOfRange(0, comma)
                                songId = String(raw, comma + 1, raw.size - comma - 1, Charsets.US_ASCII)
                                    .substringBefore(',').toLongOrNull()
                            }
                        }
                    } else {
                        val keySize = (tail[4].toInt() and 0xff) or ((tail[5].toInt() and 0xff) shl 8) or
                            ((tail[6].toInt() and 0xff) shl 16) or ((tail[7].toInt() and 0xff) shl 24)
                        if (keySize in 1 until 0x300 && keySize < data.size - 4) {
                            audioSize = data.size - keySize - 4
                            rawKey = data.copyOfRange(audioSize, data.size - 4)
                        }
                    }
                }
                val audio = data.copyOfRange(0, audioSize)
                if (rawKey == null) {
                    QmcStaticCipher().decrypt(audio, 0)
                } else {
                    val keyDec = TencentTea.qmcDeriveKey(rawKey)
                    if (keyDec.size > 300) QmcRC4Cipher(keyDec).decrypt(audio, 0)
                    else QmcMapCipher(keyDec).decrypt(audio, 0)
                }
                output.write(audio)
                finish(name, audio.copyOfRange(0, minOf(16, audio.size)), null, songId)
            }
        }
        return r
    }

    // ------------------------------------------------------------------ helpers

    private fun finish(
        name: String, head: ByteArray, meta: NcmDecryptor.NcmMeta?, songId: Long?
    ): Result {
        val outExt = NcmDecryptor.sniffAudioExt(head, meta?.format)
        val base = meta?.let { listOfNotNull(it.artist, it.title).joinToString(" - ").ifBlank { null } }
            ?: name.substringBeforeLast('.')
        return Result(true, "$base.$outExt", outExt, meta, songId)
    }

    private val kgmMaskLock = Any()
    private var kgmMaskCache: ByteArray? = null

    private fun loadKgmMask(context: Context): ByteArray = synchronized(kgmMaskLock) {
        kgmMaskCache ?: context.assets.open("kgm.mask").use { it.readBytes() }.also { kgmMaskCache = it }
    }

    private fun readAt(ch: FileChannel, pos: Long, len: Int): ByteArray {
        val target = ByteArray(len)
        val n = readInto(ch, pos, target, len)
        return if (n == len) target else target.copyOf(n)
    }

    private fun readInto(ch: FileChannel, pos: Long, buf: ByteArray, len: Int): Int {
        val bb = ByteBuffer.wrap(buf, 0, len)
        var p = pos
        while (bb.hasRemaining()) {
            val n = ch.read(bb, p)
            if (n <= 0) break
            p += n
        }
        return bb.position()
    }

    /** 用 FileChannel 位置当作流读取（position 0 起） */
    private class FileInputStreamFor(private val ch: FileChannel) : InputStream() {
        private val one = ByteBuffer.allocate(1)
        override fun read(): Int {
            one.clear()
            val n = ch.read(one)
            return if (n <= 0) -1 else one[0].toInt() and 0xff
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val n = ch.read(ByteBuffer.wrap(b, off, len))
            return if (n == -1 && len > 0) -1 else n
        }
    }
}
