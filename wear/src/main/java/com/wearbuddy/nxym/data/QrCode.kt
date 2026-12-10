package com.wearbuddy.nxym.data

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/**
 * 二维码编码：只用到 zxing 的纯 Java 部分，不碰 `android.graphics`，
 * 因此可以在 JVM 单元测试里直接验证矩阵内容。
 *
 * 传 `width = height = 0` 时 zxing 返回「一个模块一个像素」的原始矩阵，
 * 由调用方按屏幕尺寸自行缩放，避免这里再做一次插值。
 */
internal object QrCode {

    /** 静区（quiet zone）模块数，QR 规范要求至少 4，取 2 兼顾手表上的可用面积。 */
    const val QUIET_ZONE = 2

    /** 生成模块矩阵；内容为空或过长导致编码失败时返回 null。 */
    fun matrix(content: String): BitMatrix? = runCatching {
        if (content.isBlank()) return null
        val hints = mapOf(
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
            EncodeHintType.CHARACTER_SET to "UTF-8",
            EncodeHintType.MARGIN to QUIET_ZONE
        )
        QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, 0, 0, hints)
    }.getOrNull()
}
