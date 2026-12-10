package com.wearbuddy.nxym.data

import com.google.zxing.BinaryBitmap
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.BitMatrix
import com.google.zxing.common.HybridBinarizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 二维码生成的正确性用 zxing 自己解码回来验证：编码 → 像素化 → 识别，
 * 保证手表上那块图形确实能被手机相机读出正确的地址。
 */
class QrCodeTest {

    @Test
    fun `scan url round trips through the decoder`() {
        val url = "http://192.168.1.23:8788/t/ab3k9"
        val matrix = QrCode.matrix(url)
        assertNotNull("二维码应能生成", matrix)
        assertEquals(url, decode(matrix!!))
    }

    @Test
    fun `long url still decodes`() {
        val url = "http://10.100.200.30:65535/t/zzzzz"
        val matrix = QrCode.matrix(url)!!
        assertEquals(url, decode(matrix))
    }

    @Test
    fun `quiet zone is included`() {
        val matrix = QrCode.matrix("http://a.b:1/t/x")!!
        // 静区至少 1 个模块，整体宽度必然是「4*版本+17 + 2*静区」。
        assertTrue(matrix.width >= 25)
        assertEquals(matrix.width, matrix.height)
        // 四个角落在静区里，必须是白
        assertEquals(false, matrix[0, 0])
        assertEquals(false, matrix[matrix.width - 1, 0])
    }

    @Test
    fun `blank content is rejected`() {
        assertNull(QrCode.matrix(""))
        assertNull(QrCode.matrix("   "))
    }

    /**
     * 模拟手机相机看到的画面：每个模块放大 [SCALE] 像素、外围留白边。
     * 1 像素 1 模块的原始矩阵 zxing 认不出来，缩放后才等价于真实拍摄。
     */
    private fun decode(matrix: BitMatrix): String {
        val scale = 4
        val margin = 4 * scale
        val width = matrix.width * scale + margin * 2
        val height = matrix.height * scale + margin * 2
        val pixels = IntArray(width * height) { 0xFFFFFFFF.toInt() }
        for (y in 0 until matrix.height) {
            for (x in 0 until matrix.width) {
                if (!matrix[x, y]) continue
                for (dy in 0 until scale) {
                    for (dx in 0 until scale) {
                        val px = margin + x * scale + dx
                        val py = margin + y * scale + dy
                        pixels[py * width + px] = 0xFF000000.toInt()
                    }
                }
            }
        }
        val source = RGBLuminanceSource(width, height, pixels)
        val bitmap = BinaryBitmap(HybridBinarizer(source))
        return MultiFormatReader().decode(bitmap).text
    }
}
