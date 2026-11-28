package com.formatunlock.app.unlock

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/**
 * 解密核心验证：
 * 1. QMC：unlock-music 官方 testdata 夹具（derive key 4 组 + 流解密 5 组）
 * 2. NCM：合成文件回环（移植 ncm_test.py）
 * 3. KGM/VPR：合成文件回环（移植 kgm_test.py）
 */
class UnlockTest {

    private fun fixture(name: String): ByteArray =
        checkNotNull(javaClass.classLoader!!.getResourceAsStream("testdata/$name")) { "missing fixture $name" }
            .readBytes()

    private fun u32le(n: Int) = byteArrayOf(
        (n and 0xff).toByte(), ((n shr 8) and 0xff).toByte(),
        ((n shr 16) and 0xff).toByte(), ((n shr 24) and 0xff).toByte()
    )

    // ---------- QMC 官方夹具 ----------

    @Test
    fun qmcDeriveKeyAgainstFixtures() {
        for (p in listOf("mflac_map", "mgg_map", "mflac0_rc4", "mflac_rc4")) {
            val raw = fixture("td_${p}_key_raw.bin")
            val expect = fixture("td_${p}_key.bin")
            assertArrayEquals("derive $p", expect, TencentTea.qmcDeriveKey(raw))
        }
    }

    @Test
    fun qmcStaticStreamFixture() {
        val raw = fixture("td_qmc0_static_raw.bin")
        val expect = fixture("td_qmc0_static_target.bin")
        QmcStaticCipher().decrypt(raw, 0)
        assertArrayEquals(expect, raw)
    }

    @Test
    fun qmcMapStreamFixtures() {
        for (p in listOf("mflac_map", "mgg_map")) {
            val key = fixture("td_${p}_key.bin")
            val raw = fixture("td_${p}_raw.bin")
            val expect = fixture("td_${p}_target.bin")
            QmcMapCipher(key).decrypt(raw, 0)
            assertArrayEquals("map $p", expect, raw)
        }
    }

    @Test
    fun qmcRc4StreamFixtures() {
        for (p in listOf("mflac0_rc4", "mflac_rc4")) {
            val key = fixture("td_${p}_key.bin")
            val raw = fixture("td_${p}_raw.bin")
            val expect = fixture("td_${p}_target.bin")
            QmcRC4Cipher(key).decrypt(raw, 0)
            assertArrayEquals("rc4 $p", expect, raw)
        }
    }

    /** 分块解密（跨段边界）必须与整段解密一致。 */
    @Test
    fun qmcRc4ChunkedMatchesWhole() {
        val key = ByteArray(512) { i -> ((i * 37 + 5) and 0xff).toByte() }
        val plain = ByteArray(20000) { i -> ((i * 11 + 1) and 0xff).toByte() }
        val whole = plain.copyOf()
        QmcRC4Cipher(key).decrypt(whole, 0)
        val chunked = plain.copyOf()
        val c = QmcRC4Cipher(key)
        var off = 0
        for (s in listOf(100, 5120, 7000, 4880, 2900)) {
            val part = chunked.copyOfRange(off, off + s)
            c.decrypt(part, off)
            System.arraycopy(part, 0, chunked, off, s)
            off += s
        }
        assertEquals(20000, off)
        assertArrayEquals(whole, chunked)
    }

    // ---------- NCM 合成回环（移植 ncm_test.py） ----------

    @Test
    fun ncmRoundtrip() {
        val rc4Key = "0123456789ABCDEF".toByteArray()
        val audioPlain = ByteArray(5000) { i -> ((i * 7 + 3) and 0xff).toByte() }
        val cover = NcmDecryptor.hex("ffd8ffe0") + "FAKEJPEG".toByteArray() + ByteArray(200)
        val metaJson =
            """{"musicName":"Test Song","artist":[["Singer",123]],"format":"flac","album":"Alb","albumPic":"http://p/img.jpg"}"""

        val keyChunk = NcmDecryptor.aesEcbEncrypt(
            NcmDecryptor.CORE_KEY,
            NcmDecryptor.pkcs7Pad("neteasecloudmusic".toByteArray() + rc4Key)
        ).map { (it.toInt() xor 0x64).toByte() }.toByteArray()

        val metaEnc = NcmDecryptor.aesEcbEncrypt(
            NcmDecryptor.META_KEY,
            NcmDecryptor.pkcs7Pad("music:".toByteArray() + metaJson.toByteArray())
        )
        val metaChunk = ("163 key(Don't modify):".toByteArray() +
            java.util.Base64.getEncoder().encode(metaEnc))
            .map { (it.toInt() xor 0x63).toByte() }.toByteArray()

        val box = NcmDecryptor.buildKeyBox(rc4Key)
        val audioCipher = ByteArray(audioPlain.size) { i ->
            (audioPlain[i].toInt() xor (box[i and 0xff].toInt() and 0xff)).toByte()
        }

        val out = ByteArrayOutputStream()
        out.write(NcmDecryptor.MAGIC)
        out.write(byteArrayOf(0, 0))
        out.write(u32le(keyChunk.size)); out.write(keyChunk)
        out.write(u32le(metaChunk.size)); out.write(metaChunk)
        out.write(byteArrayOf(1, 2, 3, 4, 1)) // crc32 + 图片版本
        out.write(u32le(cover.size + 37))
        out.write(u32le(cover.size))
        out.write(cover)
        out.write(ByteArray(37))
        out.write(audioCipher)

        var meta: NcmDecryptor.NcmMeta? = null
        val audioOut = ByteArrayOutputStream()
        NcmDecryptor.decrypt(ByteArrayInputStream(out.toByteArray()), audioOut) { meta = it }

        assertArrayEquals("audio", audioPlain, audioOut.toByteArray())
        val m = checkNotNull(meta)
        assertEquals("Test Song", m.title)
        assertEquals("Singer", m.artist)
        assertEquals("Alb", m.album)
        assertEquals("http://p/img.jpg", m.albumPic)
        assertEquals("flac", m.format)
        assertArrayEquals("cover", cover, m.cover)
        assertEquals("flac", NcmDecryptor.sniffAudioExt("fLaC".toByteArray(), null))
    }

    // ---------- KGM/VPR 合成回环（移植 kgm_test.py） ----------

    @Test
    fun kgmAndVprRoundtrip() {
        val maskV2 = ByteArray(4096) { i -> ((i * 131 + 7) and 0xff).toByte() }
        val plain = ByteArray(2048) { i -> ((i * 13 + 5) and 0xff).toByte() }
        val key1 = ByteArray(17)
        for (i in 0..15) key1[i] = ((i * 29 + 11) and 0xff).toByte()

        fun t(v: Int) = KgmDecryptor.nibbleT(v)

        fun build(header: ByteArray, vpr: Boolean): ByteArray {
            val out = ByteArrayOutputStream()
            out.write(header)
            out.write(u32le(0x2c))
            out.write(ByteArray(8))
            out.write(key1, 0, 16)
            for (i in plain.indices) {
                val m = (KgmDecryptor.MASK_V2_PREDEF[i % 272].toInt() and 0xff) xor
                    (maskV2[i shr 4].toInt() and 0xff)
                val v = if (vpr) (KgmDecryptor.VPR_MASK_DIFF[i % 17].toInt() and 0xff) else 0
                out.write((key1[i % 17].toInt() and 0xff) xor t((plain[i].toInt() and 0xff) xor v xor t(m)))
            }
            return out.toByteArray()
        }

        // T 对合
        for (v in 0..255) assertEquals(v, t(t(v)))

        val kgmOut = ByteArrayOutputStream()
        KgmDecryptor.decrypt(
            ByteArrayInputStream(build(KgmDecryptor.KGM_HEADER, false)), kgmOut, maskV2, false
        )
        assertArrayEquals("kgm", plain, kgmOut.toByteArray())

        val vprOut = ByteArrayOutputStream()
        KgmDecryptor.decrypt(
            ByteArrayInputStream(build(KgmDecryptor.VPR_HEADER, true)), vprOut, maskV2, true
        )
        assertArrayEquals("vpr", plain, vprOut.toByteArray())
    }

    // ---------- MiniJson ----------

    @Test
    fun miniJsonBasics() {
        val v = MiniJson.parse(
            """{"a":[1,2.5,"x\"y",true,null],"b":{"c":"中"},"n":123456789}"""
        ) as Map<*, *>
        val a = v["a"] as List<*>
        assertEquals(1L, a[0])
        assertEquals(2.5, a[1])
        assertEquals("x\"y", a[2])
        assertEquals(true, a[3])
        assertEquals(null, a[4])
        assertEquals("中", (v["b"] as Map<*, *>)["c"])
        assertEquals(123456789L, v["n"])
    }
}
