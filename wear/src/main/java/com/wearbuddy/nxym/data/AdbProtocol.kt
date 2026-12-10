package com.wearbuddy.nxym.data

import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.interfaces.RSAPublicKey
import java.util.Base64
import java.util.zip.CRC32

/**
 * ADB 传输层报文格式（host 侧）。
 *
 * 参考 adb 的 transport 协议：每条消息 24 字节头（小端）+ 可选负载，
 * magic 为 command 取反，用来做一次廉价校验。这里的实现只覆盖
 * 「认证 + 打开 shell 流 + 收发数据」这一条路径，够安装 APK 用。
 */
internal object AdbProtocol {
    const val A_CNXN = 0x4e584e43      // CNXN
    const val A_AUTH = 0x48545541      // AUTH
    const val A_OPEN = 0x4e45504f      // OPEN
    const val A_OKAY = 0x59414b4f      // OKAY
    const val A_CLSE = 0x45534c43      // CLSE
    const val A_WRTE = 0x45545257      // WRTE
    const val A_STLS = 0x534c5453      // STLS

    const val AUTH_TOKEN = 1
    const val AUTH_SIGNATURE = 2
    const val AUTH_RSAPUBLICKEY = 3

    /** adb 协议版本：0x01000000。 */
    const val VERSION = 0x01000000

    /** 单个 WRTE 负载上限，保守取值，足够覆盖 adbd 的接收窗口。 */
    const val MAX_PAYLOAD = 4096

    data class Message(val command: Int, val arg0: Int, val arg1: Int, val payload: ByteArray)

    fun header(command: Int, arg0: Int, arg1: Int, length: Int, checksum: Int): ByteArray =
        ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(command)
            putInt(arg0)
            putInt(arg1)
            putInt(length)
            putInt(checksum)
            putInt(command.inv())
        }.array()

    fun checksum(payload: ByteArray): Int = CRC32().apply { update(payload) }.value.toInt()

    /** 解析 24 字节消息头；magic 不符或长度异常返回 null。 */
    fun parseHeader(bytes: ByteArray): Message? {
        if (bytes.size < 24) return null
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val command = buffer.int
        val arg0 = buffer.int
        val arg1 = buffer.int
        val length = buffer.int
        buffer.int
        val magic = buffer.int
        if (magic != command.inv()) return null
        if (length < 0 || length > 1024 * 1024) return null
        return Message(command, arg0, arg1, ByteArray(0))
    }

    /**
     * ADB RSA 公钥编码（524 字节后 base64）。
     *
     * 结构见 `system/core/libcrypto_utils/android_pubkey.c`：
     * modulus_size_words(4) | n0inv(4) | modulus(256，小端) | rr(256，小端) | exponent(4)。
     * 设备侧的 adbd 只认这个格式，普通的 X.509 公钥它读不懂。
     */
    fun encodePublicKey(key: RSAPublicKey): ByteArray {
        val modulus = key.modulus
        val buffer = ByteBuffer.allocate(524).order(ByteOrder.LITTLE_ENDIAN)
        buffer.putInt(2048 / 32)
        buffer.putInt(montgomeryInverse(modulus).toInt())
        buffer.put(littleEndian(modulus, 256))
        buffer.put(littleEndian(BigInteger.ONE.shiftLeft(4096).mod(modulus), 256))
        buffer.putInt(key.publicExponent.toInt())
        return Base64.getEncoder().encode(buffer.array())
    }

    /** -n⁻¹ mod 2³²，Montgomery 编码需要；n 必须是奇数（RSA 模数恒为奇数）。 */
    fun montgomeryInverse(modulus: BigInteger): Long {
        val n0 = modulus.toLong() and 0xFFFFFFFFL
        var x = 1L
        // 每轮把精度翻倍，5 轮达到 32 位。
        repeat(5) { x *= 2 - n0 * x }
        return (-x) and 0xFFFFFFFFL
    }

    private fun littleEndian(value: BigInteger, size: Int): ByteArray {
        val raw = value.toByteArray()
        val out = ByteArray(size)
        val count = minOf(raw.size, size)
        for (i in 0 until count) out[i] = raw[raw.size - 1 - i]
        return out
    }
}
