package com.formatunlock.app.unlock

import java.util.Base64
import kotlin.math.abs
import kotlin.math.tan

/**
 * TEA 分组密码，移植自 unlock-music src/utils/tea.ts（等价 golang.org/x/crypto/tea）。
 * 全部为 32 位回绕算术；`ushr` 逻辑右移对应 JS `>>>`。
 */
class TeaCipher(key: ByteArray, private val rounds: Int = 64) {
    private val k0: Int
    private val k1: Int
    private val k2: Int
    private val k3: Int

    init {
        require(key.size == 16) { "TEA key must be 16 bytes" }
        require(rounds % 2 == 0) { "rounds must be even" }
        k0 = be32(key, 0)
        k1 = be32(key, 4)
        k2 = be32(key, 8)
        k3 = be32(key, 12)
    }

    fun decryptBlock(input: ByteArray, inOff: Int, output: ByteArray, outOff: Int) {
        var v0 = be32(input, inOff)
        var v1 = be32(input, inOff + 4)
        var s = DELTA * (rounds / 2) // 回绕取模 2^32，与参考实现等价
        repeat(rounds / 2) {
            v1 -= (((v0 shl 4) + k2) xor (v0 + s) xor ((v0 ushr 5) + k3))
            v0 -= (((v1 shl 4) + k0) xor (v1 + s) xor ((v1 ushr 5) + k1))
            s -= DELTA
        }
        put32(output, outOff, v0)
        put32(output, outOff + 4, v1)
    }

    fun decryptBlock(input: ByteArray): ByteArray {
        val out = ByteArray(8)
        decryptBlock(input, 0, out, 0)
        return out
    }

    fun encryptBlock(input: ByteArray, inOff: Int, output: ByteArray, outOff: Int) {
        var v0 = be32(input, inOff)
        var v1 = be32(input, inOff + 4)
        var s = 0
        repeat(rounds / 2) {
            s += DELTA
            v0 += (((v1 shl 4) + k0) xor (v1 + s) xor ((v1 ushr 5) + k1))
            v1 += (((v0 shl 4) + k2) xor (v0 + s) xor ((v0 ushr 5) + k3))
        }
        put32(output, outOff, v0)
        put32(output, outOff + 4, v1)
    }

    companion object {
        const val DELTA = 0x9E3779B9.toInt()

        fun be32(b: ByteArray, off: Int): Int =
            ((b[off].toInt() and 0xff) shl 24) or
                ((b[off + 1].toInt() and 0xff) shl 16) or
                ((b[off + 2].toInt() and 0xff) shl 8) or
                (b[off + 3].toInt() and 0xff)

        fun put32(b: ByteArray, off: Int, v: Int) {
            b[off] = (v ushr 24).toByte()
            b[off + 1] = (v ushr 16).toByte()
            b[off + 2] = (v ushr 8).toByte()
            b[off + 3] = v.toByte()
        }
    }
}

/**
 * QQ Cryptor "TEA 信封" 与 QMC ekey 派生，移植自 unlock-music
 * src/decrypt/qmc_key.ts（decryptTencentTea / simpleMakeKey / QmcDeriveKey）。
 */
object TencentTea {
    private const val SALT_LEN = 2
    private const val ZERO_LEN = 7

    /** simpleMakeKey(106,8) = [0x69,0x56,0x46,0x38,0x2b,0x20,0x15,0x0b] */
    fun simpleMakeKey(salt: Double, length: Int): ByteArray {
        val out = ByteArray(length)
        for (i in 0 until length) {
            out[i] = ((abs(tan(salt + i * 0.1)) * 100.0).toInt() and 0xff).toByte()
        }
        return out
    }

    /**
     * 格式：PadLen(1B 低 3 位) | Padding(0~7B) | Salt(2B) | Body(8B 块链) | Zero(7B)
     */
    fun decryptTencentTea(inBuf: ByteArray, key: ByteArray): ByteArray {
        require(inBuf.size % 8 == 0) { "inBuf size not a multiple of the block size" }
        require(inBuf.size >= 16) { "inBuf size too small" }

        val blk = TeaCipher(key, 32)
        var tmpBuf = blk.decryptBlock(inBuf)

        val nPadLen = tmpBuf[0].toInt() and 0x07
        val outLen = inBuf.size - 1 - nPadLen - SALT_LEN - ZERO_LEN
        require(outLen >= 0) { "inBuf size too small for padding" }
        val outBuf = ByteArray(outLen)

        var ivPrev = ByteArray(8)
        var ivCur = inBuf.copyOfRange(0, 8)
        var pos = 8
        var idx = 1 + nPadLen

        fun cryptBlock() {
            ivPrev = ivCur
            ivCur = inBuf.copyOfRange(pos, pos + 8)
            val x = ByteArray(8)
            for (j in 0..7) x[j] = (tmpBuf[j].toInt() xor ivCur[j].toInt()).toByte()
            tmpBuf = blk.decryptBlock(x)
            pos += 8
            idx = 0
        }

        // 跳过 2 字节 Salt
        var i = 1
        while (i <= SALT_LEN) {
            if (idx < 8) {
                idx++
                i++
            } else {
                cryptBlock()
            }
        }

        // 还原明文
        var outPos = 0
        while (outPos < outLen) {
            if (idx < 8) {
                outBuf[outPos] = (tmpBuf[idx].toInt() xor ivPrev[idx].toInt()).toByte()
                outPos++
                idx++
            } else {
                cryptBlock()
            }
        }

        // 尾部 Zero(7) 校验：与参考实现一致逐字节比对当前位置
        for (k in 1..ZERO_LEN) {
            if (idx >= 8) cryptBlock()
            if (tmpBuf[idx] != ivPrev[idx]) {
                throw IllegalArgumentException("zero check failed — wrong ekey")
            }
        }
        return outBuf
    }

    /**
     * QmcDeriveKey：base64 文本 ekey -> 流密码密钥（256B=map / 512B=RC4）。
     * teaKey[i*2]=simpleKey[i], teaKey[i*2+1]=rawDec[i]；解密 rawDec[8:] 后拼回前 8 字节。
     */
    fun qmcDeriveKey(raw: ByteArray): ByteArray {
        val rawDec = Base64.getDecoder().decode(raw)
        val n = rawDec.size
        require(n >= 16) { "key length is too short" }

        val simpleKey = simpleMakeKey(106.0, 8)
        val teaKey = ByteArray(16)
        for (i in 0..7) {
            teaKey[i shl 1] = simpleKey[i]
            teaKey[(i shl 1) + 1] = rawDec[i]
        }
        val sub = decryptTencentTea(rawDec.copyOfRange(8, n), teaKey)
        return rawDec.copyOf(8) + sub
    }
}
