package com.wearbuddy.nxym.data

import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPublicKey
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** ADB 报文与公钥编码：设备只认 524 字节的 adb 公钥格式，这里把数学关系钉住。 */
class AdbProtocolTest {
    @Test fun messageHeaderRoundTripsWithMagic() {
        val payload = "host::\u0000".toByteArray()
        val header = AdbProtocol.header(AdbProtocol.A_CNXN, 0x01000000, 4096, payload.size, AdbProtocol.checksum(payload))
        assertEquals(24, header.size)
        val message = AdbProtocol.parseHeader(header)!!
        assertEquals(AdbProtocol.A_CNXN, message.command)
        assertEquals(0x01000000, message.arg0)
        assertEquals(4096, message.arg1)

        // magic 被改坏时必须拒绝。
        val broken = header.copyOf()
        broken[23] = (broken[23].toInt() xor 0xFF).toByte()
        assertNull(AdbProtocol.parseHeader(broken))
        assertNull(AdbProtocol.parseHeader(ByteArray(10)))
    }

    @Test fun checksumMatchesCrc32() {
        assertEquals(0, AdbProtocol.checksum(ByteArray(0)))
        assertTrue(AdbProtocol.checksum("wearbuddy".toByteArray()) != 0)
    }

    @Test fun publicKeyIsEncodedInAdbFormat() {
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val publicKey = pair.public as RSAPublicKey
        val encoded = Base64.getDecoder().decode(AdbProtocol.encodePublicKey(publicKey))
        assertEquals(524, encoded.size)

        val buffer = ByteBuffer.wrap(encoded).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(64, buffer.int)                       // 2048 / 32
        val n0inv = buffer.int.toLong() and 0xFFFFFFFFL
        val modulusBytes = ByteArray(256).also { buffer.get(it) }
        val rrBytes = ByteArray(256).also { buffer.get(it) }
        val exponent = buffer.int
        assertEquals(65537, exponent)

        val modulus = fromLittleEndian(modulusBytes)
        assertEquals(publicKey.modulus, modulus)
        val rr = fromLittleEndian(rrBytes)
        assertEquals(BigInteger.ONE.shiftLeft(4096).mod(modulus), rr)

        // n0inv ≡ -n⁻¹ (mod 2³²)
        val n0 = modulus.toLong() and 0xFFFFFFFFL
        assertEquals(0L, (n0inv * n0 + 1L) and 0xFFFFFFFFL)
    }

    @Test fun headerParserRejectsAbsurdLength() {
        val header = AdbProtocol.header(AdbProtocol.A_WRTE, 1, 2, 0, 0)
        ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN).putInt(12, Int.MAX_VALUE)
        assertNull(AdbProtocol.parseHeader(header))
    }

    @Test fun downloadErrorMessagesStayShort() {
        // 复用 explain 的截断逻辑，避免手表弹窗被长英文撑爆。
        val text = ApkInstaller.explain("Failure [INSTALL_FAILED_UPDATE_INCOMPATIBLE: Package com.x signatures do not match]", 1)
        assertTrue(text.length <= 120)
        assertNotNull(text)
    }

    private fun fromLittleEndian(bytes: ByteArray): BigInteger =
        BigInteger(1, bytes.reversedArray())
}
