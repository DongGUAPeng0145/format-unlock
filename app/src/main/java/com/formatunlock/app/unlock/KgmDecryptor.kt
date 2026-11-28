package com.formatunlock.app.unlock

import java.io.InputStream
import java.io.OutputStream

/**
 * 酷狗 .kgm/.kgma/.vpr 解密，移植自 unlock-music src/decrypt/kgm.ts。
 * GetMask(pos) = MaskV2PreDef[pos % 272] ^ MaskV2[pos >> 4]，mask_v2 为 4MiB 表
 * （assets: kgm.mask）。流式处理，256KiB 分块。
 */
object KgmDecryptor {
    val KGM_HEADER: ByteArray = NcmDecryptor.hex(
        "7CD532EB86027F4BA8AFA68E0FFF9914"
    )
    val VPR_HEADER: ByteArray = NcmDecryptor.hex(
        "0528BC96E9E45A4391AABDD07AF53631"
    )
    /** 17 字节，VPR 解密后额外 XOR */
    val VPR_MASK_DIFF: ByteArray = NcmDecryptor.hex(
        "25DFE8A6751E750E2F80F32DB8B6E31100"
    )

    /** 272 字节预定义掩码表（kgm.ts MaskV2PreDef） */
    val MASK_V2_PREDEF: ByteArray = NcmDecryptor.hex(
        "B8D53DB2E9AF788C" +
            "8333715176A0CD37" +
            "2F3E358DA9BE98B7" +
            "E78C22CE5A61DF68" +
            "6989FEA5B6DEA977" +
            "FCC8BDBDE56D3E5A" +
            "36EF694EBEE1E966" +
            "1CF3D902B6F2129B" +
            "44D06FB93589B646" +
            "6D73820669C1EDD7" +
            "85C230DFA262BE79" +
            "2D62623D0D7EBE48" +
            "892302A0E4D57551" +
            "320253FD163A213B" +
            "160FC3B2BBB3E2BA" +
            "3A3D13ECF6014584" +
            "A5700F93490C64CD" +
            "31D5CC4C07019E00" +
            "1A2390BF881E3BAB" +
            "A63EC47347107E3B" +
            "5EBCE30084FF09D4" +
            "E0890F5B58704FFB" +
            "65D85C531BD3C8C6" +
            "BFEF98B0504F0FEA" +
            "E583588C282C8467" +
            "CDD09E47DB2750CA" +
            "F46363E8977F1B4B" +
            "0CC2C1214CCC58F5" +
            "9452A3F3D3E068F4" +
            "0023F35E0A7B93DD" +
            "AB12B213E884D7A7" +
            "9F0F324C551D0436" +
            "52DC03F3F94E42E9" +
            "3D61EF7CB6B39350"
    )

    const val CHUNK = 256 * 1024

    /** T(y) = y ^ ((y & 0x0f) << 4)，对合：T(T(y)) == y */
    fun nibbleT(v: Int): Int = v xor ((v and 0x0f) shl 4)

    fun getMask(pos: Int, maskV2: ByteArray): Int {
        val pre = MASK_V2_PREDEF[pos % MASK_V2_PREDEF.size].toInt() and 0xff
        // 真实文件 <=64MiB 音频时不会越界；防超大文件索引回绕
        val m2 = maskV2[(pos shr 4) % maskV2.size].toInt() and 0xff
        return pre xor m2
    }

    /**
     * 布局：[0x00] 16B 文件头 | [0x10] headerLen(4LE) | [0x1c] 16B key1 材料 | 音频自 headerLen 起。
     * 解密：med8 = T(key1[i%17] ^ b)；msk8 = T(GetMask(i))；b' = med8 ^ msk8；VPR 再 XOR VprMaskDiff[i%17]。
     */
    fun decrypt(
        input: InputStream,
        output: OutputStream,
        maskV2: ByteArray,
        isVpr: Boolean,
        onProgress: ((Long) -> Unit)? = null,
    ) {
        val hdr = NcmDecryptor.readFully(input, 16)
        val want = if (isVpr) VPR_HEADER else KGM_HEADER
        require(hdr.contentEquals(want)) { "not a valid ${if (isVpr) "vpr" else "kgm/kgma"} file" }
        val headerLen = NcmDecryptor.readU32LE(input) // @0x10
        require(headerLen >= 0x2c) { "bad kgm header length $headerLen" }
        NcmDecryptor.readFully(input, 8) // 0x14..0x1c gap
        val key1 = ByteArray(17) // 0x1c..0x2c + 尾部 0x00
        key1.copyOfRange(0, 0)
        val k = NcmDecryptor.readFully(input, 16)
        System.arraycopy(k, 0, key1, 0, 16)
        NcmDecryptor.skipFully(input, (headerLen - 0x2c).toLong())

        val buf = ByteArray(CHUNK)
        var pos = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            for (i in 0 until n) {
                val p = (pos + i).toInt() // 流内绝对偏移
                val med8 = nibbleT((key1[p % 17].toInt() and 0xff) xor (buf[i].toInt() and 0xff))
                val msk8 = nibbleT(getMask(p, maskV2))
                var v = med8 xor msk8
                if (isVpr) v = v xor (VPR_MASK_DIFF[p % 17].toInt() and 0xff)
                buf[i] = v.toByte()
            }
            output.write(buf, 0, n)
            pos += n
            onProgress?.invoke(pos)
        }
        output.flush()
    }
}
