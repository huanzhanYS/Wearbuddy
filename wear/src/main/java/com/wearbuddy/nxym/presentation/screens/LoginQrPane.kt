package com.wearbuddy.nxym.presentation.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnScope
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import com.google.zxing.common.BitMatrix
import com.wearbuddy.nxym.data.LoginBridge
import com.wearbuddy.nxym.data.QrCode
import com.wearbuddy.nxym.vm.QrLoginState

/**
 * 扫码登录：登录页里的第二种方式（和「验证码」并列，切过去就在页内显示二维码）。
 *
 * 手表没有摄像头，所以这里是反过来的——手表显示二维码，手机扫码后打开一个极简网页，
 * 在手机上输入手机号和验证码；真正的登录仍由手表侧的 NativeLogin 完成，
 * 登录态也只落在手表本地。
 *
 * 二维码固定白底黑码、不参与列表的缩放变形，避免相机识别时模块大小一直在变。
 */
fun TransformingLazyColumnScope.qrLoginItems(
    state: QrLoginState,
    english: Boolean,
    onAgain: () -> Unit
) {
    if (state.status == LoginBridge.STATUS_DONE) {
        item(key = "qr_done") {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    if (english) "Signed in" else "登录成功",
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    if (english) "You can close the page on the phone." else "可以关闭手机上的页面了",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        }
        return
    }

    if (state.status == LoginBridge.STATUS_CLOSED) {
        item(key = "qr_expired") {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    if (english) "This code has expired." else "二维码已失效",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    if (english) "Tap New code for a fresh one." else "点下面「重新生成」换一张",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        }
        item(key = "qr_again") {
            Button(
                onClick = onAgain,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.filledTonalButtonColors()
            ) {
                Text(if (english) "New code" else "重新生成", maxLines = 1)
            }
        }
        return
    }

    if (state.url.isBlank()) {
        item(key = "qr_offline") {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    if (english) "Connect the watch to Wi-Fi first." else "请先把手表连上 WiFi",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    if (english) "The phone and the watch must be on the same network."
                    else "手机和手表需要连在同一个网络",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        }
    } else {
        item(key = "qr_image") {
            // 33×33 的矩阵，按 url 记住即可；url 变了会重新生成。
            val matrix = remember(state.url) { QrCode.matrix(state.url) }
            if (matrix != null) {
                QrImage(
                    matrix = matrix,
                    modifier = Modifier.fillMaxWidth(0.82f).aspectRatio(1f)
                )
            }
        }
        item(key = "qr_addr") {
            Text(
                "${state.host}:${state.port}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }
        item(key = "qr_status") {
            Text(
                statusText(state, english),
                style = MaterialTheme.typography.bodySmall,
                color = if (state.status == LoginBridge.STATUS_ERROR) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }

    item(key = "qr_again") {
        Button(
            onClick = onAgain,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.filledTonalButtonColors()
        ) {
            Text(if (english) "New code" else "重新生成", maxLines = 1)
        }
    }
}

/** 按模块逐个画方块，避免为大矩阵生成位图；33×33 也只有几百次 drawRect。 */
@Composable
private fun QrImage(matrix: BitMatrix, modifier: Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White)
            .padding(3.dp)
    ) {
        Canvas(Modifier.fillMaxWidth().aspectRatio(1f)) {
            val count = matrix.width
            if (count <= 0) return@Canvas
            val cell = size.minDimension / count
            val offsetX = (size.width - cell * count) / 2f
            val offsetY = (size.height - cell * count) / 2f
            for (y in 0 until count) {
                for (x in 0 until count) {
                    if (!matrix[x, y]) continue
                    drawRect(
                        color = Color.Black,
                        topLeft = Offset(offsetX + x * cell, offsetY + y * cell),
                        size = Size(cell + 0.4f, cell + 0.4f)
                    )
                }
            }
        }
    }
}

private fun statusText(state: QrLoginState, english: Boolean): String = when (state.status) {
    LoginBridge.STATUS_CODE_SENT -> if (english) "Code sent. Enter it on the phone." else "验证码已发送，请在手机上输入"
    LoginBridge.STATUS_VERIFYING -> if (english) "Signing in…" else "正在登录…"
    LoginBridge.STATUS_ERROR -> state.message
    LoginBridge.STATUS_CLOSED -> if (english) "Expired. Tap New code." else "二维码已失效，点下面重新生成"
    else -> if (english) "Scan with the phone camera" else "用手机相机扫码，在手机上输入"
}
