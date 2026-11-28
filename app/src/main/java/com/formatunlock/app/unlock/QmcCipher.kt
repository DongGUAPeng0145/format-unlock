package com.formatunlock.app.unlock

/**
 * QMC 流密码三件套，逐字节移植自 unlock-music src/decrypt/qmc_cipher.ts。
 * 已对照官方 testdata 夹具（QmcDeriveKey 4 组 + 64KiB 流 5 组）验证。
 */
class QmcStaticCipher {
    /** 旧版 QMC（qmc0/qmc2/qmc3/qmcflac/qmcogg/tkm/bkcmp3 族）：固定 256 字节表。 */
    fun getMask(offsetIn: Int): Int {
        var offset = offsetIn
        if (offset > 0x7fff) offset %= 0x7fff // 就是 0x7fff，参考实现如此，勿"修正"
        return STATIC_BOX[(offset * offset + 27) and 0xff].toInt() and 0xff
    }

    fun decrypt(buf: ByteArray, offset: Int = 0) {
        for (i in buf.indices) {
            buf[i] = (buf[i].toInt() xor getMask(offset + i)).toByte()
        }
    }

    companion object {
        // fmt: off
        val STATIC_BOX = byteArrayOf(
            0x77.toByte(), 0x48, 0x32, 0x73, 0xDE.toByte(), 0xF2.toByte(), 0xC0.toByte(), 0xC8.toByte(),
            0x95.toByte(), 0xEC.toByte(), 0x30, 0xB2.toByte(), 0x51, 0xC3.toByte(), 0xE1.toByte(), 0xA0.toByte(),
            0x9E.toByte(), 0xE6.toByte(), 0x9D.toByte(), 0xCF.toByte(), 0xFA.toByte(), 0x7F, 0x14, 0xD1.toByte(),
            0xCE.toByte(), 0xB8.toByte(), 0xDC.toByte(), 0xC3.toByte(), 0x4A, 0x67, 0x93.toByte(), 0xD6.toByte(),
            0x28, 0xC2.toByte(), 0x91.toByte(), 0x70, 0xCA.toByte(), 0x8D.toByte(), 0xA2.toByte(), 0xA4.toByte(),
            0xF0.toByte(), 0x08, 0x61, 0x90.toByte(), 0x7E, 0x6F, 0xA2.toByte(), 0xE0.toByte(),
            0xEB.toByte(), 0xAE.toByte(), 0x3E, 0xB6.toByte(), 0x67, 0xC7.toByte(), 0x92.toByte(), 0xF4.toByte(),
            0x91.toByte(), 0xB5.toByte(), 0xF6.toByte(), 0x6C, 0x5E, 0x84.toByte(), 0x40, 0xF7.toByte(),
            0xF3.toByte(), 0x1B, 0x02, 0x7F, 0xD5.toByte(), 0xAB.toByte(), 0x41, 0x89.toByte(),
            0x28, 0xF4.toByte(), 0x25, 0xCC.toByte(), 0x52, 0x11, 0xAD.toByte(), 0x43,
            0x68, 0xA6.toByte(), 0x41, 0x8B.toByte(), 0x84.toByte(), 0xB5.toByte(), 0xFF.toByte(), 0x2C,
            0x92.toByte(), 0x4A, 0x26, 0xD8.toByte(), 0x47, 0x6A, 0x7C, 0x95.toByte(),
            0x61, 0xCC.toByte(), 0xE6.toByte(), 0xCB.toByte(), 0xBB.toByte(), 0x3F, 0x47, 0x58,
            0x89.toByte(), 0x75, 0xC3.toByte(), 0x75, 0xA1.toByte(), 0xD9.toByte(), 0xAF.toByte(), 0xCC.toByte(),
            0x08, 0x73, 0x17, 0xDC.toByte(), 0xAA.toByte(), 0x9A.toByte(), 0xA2.toByte(), 0x16,
            0x41, 0xD8.toByte(), 0xA2.toByte(), 0x06, 0xC6.toByte(), 0x8B.toByte(), 0xFC.toByte(), 0x66,
            0x34, 0x9F.toByte(), 0xCF.toByte(), 0x18, 0x23, 0xA0.toByte(), 0x0A, 0x74,
            0xE7.toByte(), 0x2B, 0x27, 0x70, 0x92.toByte(), 0xE9.toByte(), 0xAF.toByte(), 0x37,
            0xE6.toByte(), 0x8C.toByte(), 0xA7.toByte(), 0xBC.toByte(), 0x62, 0x65, 0x9C.toByte(), 0xC2.toByte(),
            0x08, 0xC9.toByte(), 0x88.toByte(), 0xB3.toByte(), 0xF3.toByte(), 0x43, 0xAC.toByte(), 0x74,
            0x2C, 0x0F, 0xD4.toByte(), 0xAF.toByte(), 0xA1.toByte(), 0xC3.toByte(), 0x01, 0x64,
            0x95.toByte(), 0x4E, 0x48, 0x9F.toByte(), 0xF4.toByte(), 0x35, 0x78, 0x95.toByte(),
            0x7A, 0x39, 0xD6.toByte(), 0x6A, 0xA0.toByte(), 0x6D, 0x40, 0xE8.toByte(),
            0x4F, 0xA8.toByte(), 0xEF.toByte(), 0x11, 0x1D, 0xF3.toByte(), 0x1B, 0x3F,
            0x3F, 0x07, 0xDD.toByte(), 0x6F, 0x5B, 0x19, 0x30, 0x19,
            0xFB.toByte(), 0xEF.toByte(), 0x0E, 0x37, 0xF0.toByte(), 0x0E, 0xCD.toByte(), 0x16,
            0x49, 0xFE.toByte(), 0x53, 0x47, 0x13, 0x1A, 0xBD.toByte(), 0xA4.toByte(),
            0xF1.toByte(), 0x40, 0x19, 0x60, 0x0E, 0xED.toByte(), 0x68, 0x09,
            0x06, 0x5F, 0x4D, 0xCF.toByte(), 0x3D, 0x1A, 0xFE.toByte(), 0x20,
            0x77, 0xE4.toByte(), 0xD9.toByte(), 0xDA.toByte(), 0xF9.toByte(), 0xA4.toByte(), 0x2B, 0x76,
            0x1C, 0x71, 0xDB.toByte(), 0x00, 0xBC.toByte(), 0xFD.toByte(), 0x0C, 0x6C,
            0xA5.toByte(), 0x47, 0xF7.toByte(), 0xF6.toByte(), 0x00, 0x79, 0x4A, 0x11,
        )
        // fmt: on
    }
}

/** QMCv2 "map" 流密码（派生 key <=300B，实测 256B）。 */
class QmcMapCipher(private val key: ByteArray) {
    private val n = key.size

    init {
        require(key.isNotEmpty()) { "qmc/cipher_map: invalid key size" }
    }

    /** 注意：这不是真循环移位，两个移位量相同（参考实现的怪癖，必须保留）。 */
    private fun rotate(value: Int, bits: Int): Int {
        val r = (bits + 4) % 8
        return ((value shl r) or (value ushr r)) and 0xff
    }

    fun getMask(offsetIn: Int): Int {
        var offset = offsetIn
        if (offset > 0x7fff) offset %= 0x7fff
        val idx = (((offset.toLong() * offset + 71214) % n)).toInt()
        return rotate(key[idx].toInt() and 0xff, idx and 0x07)
    }

    fun decrypt(buf: ByteArray, offset: Int = 0) {
        for (i in buf.indices) {
            buf[i] = (buf[i].toInt() xor getMask(offset + i)).toByte()
        }
    }
}

/** QMCv2 "RC4" 流密码（派生 key >300B，512B，mflac0/mflac）。 */
class QmcRC4Cipher(keyIn: ByteArray) {
    private val key = keyIn.copyOf()
    private val n = key.size
    private val s = IntArray(n) { it and 0xff }

    /** uint32 语义的 hash 基数，用 Long 掩码表示（0..0xFFFFFFFF）。 */
    private var hash: Long = 1

    init {
        require(key.isNotEmpty()) { "invalid key size" }
        var j = 0
        for (i in 0 until n) {
            j = (s[i] + j + (key[i % n].toInt() and 0xff)) % n
            val t = s[i]
            s[i] = s[j]
            s[j] = t
        }
        for (b in key) {
            val v = b.toInt() and 0xff
            if (v == 0) continue
            val nh = (hash * v) and 0xFFFFFFFFL
            if (nh == 0L || nh <= hash) break
            hash = nh
        }
    }

    fun getSegmentKey(segId: Int): Int {
        val seed = key[segId % n].toInt() and 0xff
        if (seed == 0) return 0 // JS 里 NaN 索引写回 0，保持一致
        // 用 Long：hash/(1*seed)*100 可达 4.3e11，toInt() 会饱和截断
        val idx = (hash.toDouble() / ((segId.toLong() + 1) * seed) * 100.0).toLong()
        return ((idx % n) + n).toInt() % n
    }

    fun decrypt(buf: ByteArray, offset: Int = 0) {
        var toProcess = buf.size
        var processed = 0
        var off = offset

        // 首段：直接查 key 表，不做 PRGA
        if (off < FIRST_SEGMENT_SIZE) {
            val cnt = minOf(buf.size, FIRST_SEGMENT_SIZE - off)
            for (i in 0 until cnt) {
                buf[i] = (buf[i].toInt() xor (key[getSegmentKey(off + i)].toInt() and 0xff)).toByte()
            }
            toProcess -= cnt
            processed += cnt
            off += cnt
            if (toProcess == 0) return
        }

        // 对齐到段边界
        if (off % SEGMENT_SIZE != 0) {
            val cnt = minOf(SEGMENT_SIZE - (off % SEGMENT_SIZE), toProcess)
            encASegment(buf, processed, cnt, off)
            toProcess -= cnt
            processed += cnt
            off += cnt
            if (toProcess == 0) return
        }

        // 整段
        while (toProcess > SEGMENT_SIZE) {
            encASegment(buf, processed, SEGMENT_SIZE, off)
            toProcess -= SEGMENT_SIZE
            processed += SEGMENT_SIZE
            off += SEGMENT_SIZE
        }

        // 末段
        if (toProcess > 0) {
            encASegment(buf, processed, toProcess, off)
        }
    }

    private fun encASegment(buf: ByteArray, base: Int, length: Int, offset: Int) {
        val S = s.copyOf() // 每段复制一份种子盒
        val skipLen = (offset % SEGMENT_SIZE) + getSegmentKey(offset / SEGMENT_SIZE)
        var j = 0
        var k = 0
        for (i in -skipLen until length) {
            j = (j + 1) % n
            k = (S[j] + k) % n
            val t = S[k]
            S[k] = S[j]
            S[j] = t
            if (i >= 0) {
                buf[base + i] = (buf[base + i].toInt() xor S[(S[j] + S[k]) % n]).toByte()
            }
        }
    }

    companion object {
        const val FIRST_SEGMENT_SIZE = 0x80
        const val SEGMENT_SIZE = 5120
    }
}
