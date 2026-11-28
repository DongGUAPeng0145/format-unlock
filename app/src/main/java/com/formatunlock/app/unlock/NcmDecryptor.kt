package com.formatunlock.app.unlock

import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import javax.crypto.Cipher

/**
 * 网易云 .ncm 解密，逐字节移植自 unlock-music src/decrypt/ncm.ts
 * （与 ncmdump 的 ncmcrypt.cpp 双实现互证）。流式处理，256KiB 分块。
 */
object NcmDecryptor {
    val CORE_KEY: ByteArray = hex("687a4852416d736f356b496e62617857") // "hzHRAmso5kInbaxW"
    val META_KEY: ByteArray = hex("2331346C6A6B5F215C5D2630553C2728") // "#14ljk_!\]&0U<'("
    val MAGIC: ByteArray = "CTENFDAM".toByteArray(Charsets.US_ASCII)
    private val KEY_PREFIX = "neteasecloudmusic".toByteArray(Charsets.US_ASCII) // 17B，丢弃
    private val META_PREFIX = "163 key(Don't modify):".toByteArray(Charsets.US_ASCII) // 22B，丢弃

    const val CHUNK = 256 * 1024

    data class NcmMeta(
        val title: String?,
        val artist: String?,
        val album: String?,
        val albumPic: String?,
        val format: String?,
        val cover: ByteArray?,
    )

    /** RC4 变体 keyBox：KSA + 二次重排（ncm.ts buildKeyBox）。 */
    fun buildKeyBox(keyData: ByteArray): ByteArray {
        require(keyData.isNotEmpty()) { "empty ncm key" }
        val keyLen = keyData.size
        val box = IntArray(256) { it }
        var j = 0
        for (i in 0..255) {
            j = (box[i] + j + (keyData[i % keyLen].toInt() and 0xff)) and 0xff
            val t = box[i]; box[i] = box[j]; box[j] = t
        }
        val box2 = ByteArray(256)
        for (i in 0..255) {
            val i2 = (i + 1) and 0xff
            val si = box[i2]
            val sj = box[(i2 + si) and 0xff]
            box2[i] = box[(si + sj) and 0xff].toByte()
        }
        return box2
    }

    /**
     * 解密整个 .ncm 流：
     * [magic 8][gap 2][keyLen 4LE][key XOR 0x64][metaLen 4LE][meta XOR 0x63]
     * [crc32 4][imgVer 1][coverFrameLen 4LE][imageSize 4LE][image][pad][audio...]
     * 音频逐字节 XOR box2[cur & 0xff]。
     */
    fun decrypt(input: InputStream, output: OutputStream, metaSink: ((NcmMeta) -> Unit)? = null) {
        val magic = readFully(input, 8)
        require(magic.contentEquals(MAGIC)) { "not an NCM file (bad magic)" }
        readFully(input, 2) // 未知 2 字节

        // ---- key chunk ----
        val keyLen = readU32LE(input)
        require(keyLen in 1..0x100000) { "bad ncm key length $keyLen" }
        val keyChunk = readFully(input, keyLen)
        for (i in keyChunk.indices) keyChunk[i] = (keyChunk[i].toInt() xor 0x64).toByte()
        val keyPlain = pkcs7Unpad(aesEcbDecrypt(CORE_KEY, keyChunk))
        val keyData = keyPlain.copyOfRange(KEY_PREFIX.size, keyPlain.size)
        val keyBox = buildKeyBox(keyData)

        // ---- metadata chunk ----
        val metaLen = readU32LE(input)
        var metaMap: Map<String, Any?> = emptyMap()
        if (metaLen > 0) {
            require(metaLen < 0x1000000) { "bad ncm meta length $metaLen" }
            val metaChunk = readFully(input, metaLen)
            for (i in metaChunk.indices) metaChunk[i] = (metaChunk[i].toInt() xor 0x63).toByte()
            val b64 = metaChunk.copyOfRange(META_PREFIX.size, metaChunk.size)
            val metaPlain = pkcs7Unpad(aesEcbDecrypt(META_KEY, java.util.Base64.getDecoder().decode(b64)))
            val text = metaPlain.toString(Charsets.UTF_8)
            val colon = text.indexOf(':')
            if (colon >= 0) {
                val label = text.substring(0, colon)
                val parsed = MiniJson.parse(text.substring(colon + 1))
                var m = parsed as? Map<String, Any?> ?: emptyMap()
                if (label == "dj") {
                    m = m["mainMusic"] as? Map<String, Any?> ?: emptyMap()
                }
                metaMap = m
            }
        }

        // ---- cover chunk ----
        val gap = readFully(input, 5) // crc32(4) + 图片格式/版本(1)
        val coverFrameLen = readU32LE(input)
        val imageSize = readU32LE(input)
        val cover = readFully(input, imageSize)
        val padding = coverFrameLen - imageSize
        if (padding > 0) skipFully(input, padding.toLong())

        metaSink?.invoke(
            NcmMeta(
                title = metaMap["musicName"] as? String,
                artist = flattenArtists(metaMap["artist"]),
                album = metaMap["album"] as? String,
                albumPic = metaMap["albumPic"] as? String,
                format = metaMap["format"] as? String,
                cover = cover,
            )
        )

        // ---- audio stream ----
        val box = keyBox
        val buf = ByteArray(CHUNK)
        var pos = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            for (i in 0 until n) {
                buf[i] = (buf[i].toInt() xor (box[((pos + i) and 0xff).toInt()].toInt() and 0xff)).toByte()
            }
            output.write(buf, 0, n)
            pos += n
        }
        output.flush()
    }

    /** artist: [["名字", id], ...] -> "名字1 / 名字2" */
    fun flattenArtists(artist: Any?): String? {
        val list = artist as? List<*> ?: return null
        val names = list.mapNotNull { item ->
            when (item) {
                is List<*> -> item.firstOrNull() as? String
                is String -> item
                else -> null
            }
        }.filter { it.isNotEmpty() }
        return if (names.isEmpty()) null else names.joinToString(" / ")
    }

    // ---------- AES / helpers ----------

    fun aesEcbDecrypt(key: ByteArray, data: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/ECB/NoPadding")
        c.init(Cipher.DECRYPT_MODE, javax.crypto.spec.SecretKeySpec(key, "AES"))
        return c.doFinal(data)
    }

    fun aesEcbEncrypt(key: ByteArray, data: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/ECB/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, javax.crypto.spec.SecretKeySpec(key, "AES"))
        return c.doFinal(data)
    }

    fun pkcs7Unpad(data: ByteArray): ByteArray {
        require(data.isNotEmpty()) { "empty block" }
        val n = data[data.size - 1].toInt() and 0xff
        require(n in 1..16 && n <= data.size) { "bad pkcs7 padding" }
        return data.copyOfRange(0, data.size - n)
    }

    fun pkcs7Pad(data: ByteArray): ByteArray {
        val n = 16 - data.size % 16
        return data + ByteArray(n) { n.toByte() }
    }

    fun hex(s: String): ByteArray {
        val out = ByteArray(s.length / 2)
        for (i in out.indices) out[i] = s.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        return out
    }

    fun readFully(input: InputStream, n: Int): ByteArray {
        val out = ByteArray(n)
        var off = 0
        while (off < n) {
            val r = input.read(out, off, n - off)
            if (r < 0) throw java.io.EOFException("need $n bytes, got $off")
            off += r
        }
        return out
    }

    fun readU32LE(input: InputStream): Int {
        val b = readFully(input, 4)
        return (b[0].toInt() and 0xff) or
            ((b[1].toInt() and 0xff) shl 8) or
            ((b[2].toInt() and 0xff) shl 16) or
            ((b[3].toInt() and 0xff) shl 24)
    }

    fun skipFully(input: InputStream, n: Long) {
        var left = n
        while (left > 0) {
            val s = input.skip(left)
            if (s > 0) left -= s
            else if (input.read() < 0) throw java.io.EOFException("skip past EOF")
            else left--
        }
    }

    /** 流前 16 字节嗅探真实音频容器，返回扩展名。 */
    fun sniffAudioExt(head: ByteArray, fallback: String?): String {
        fun starts(prefix: ByteArray) = head.size >= prefix.size && prefix.indices.all { head[it] == prefix[it] }
        return when {
            starts("fLaC".toByteArray()) -> "flac"
            starts("OggS".toByteArray()) -> "ogg"
            starts("ID3".toByteArray()) -> "mp3"
            head.size >= 2 && (head[0].toInt() and 0xff) == 0xff && ((head[1].toInt() and 0xe0) == 0xe0) -> "mp3"
            head.size >= 8 && head.copyOfRange(4, 8).toString(Charsets.US_ASCII) == "ftyp" -> "m4a"
            head.size >= 12 && starts("RIFF".toByteArray()) &&
                head.copyOfRange(8, 12).toString(Charsets.US_ASCII) == "WAVE" -> "wav"
            starts("wvpk".toByteArray()) -> "wv"
            !fallback.isNullOrBlank() -> fallback.lowercase()
            else -> "mp3"
        }
    }

    /** 供测试与回环用：SHA-256 前 16 字节（无实际用途，仅示例） */
    fun md5(data: ByteArray): ByteArray = MessageDigest.getInstance("MD5").digest(data)
}
