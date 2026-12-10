package com.wearbuddy.nxym.presentation.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.CompactButton
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import com.google.zxing.common.BitMatrix
import com.wearbuddy.nxym.data.CloudSettings
import com.wearbuddy.nxym.data.LoginBridge
import com.wearbuddy.nxym.data.QrCode
import com.wearbuddy.nxym.presentation.LocalStrings
import com.wearbuddy.nxym.presentation.plus
import com.wearbuddy.nxym.presentation.rememberClickHaptic
import com.wearbuddy.nxym.presentation.stringsOf
import com.wearbuddy.nxym.vm.AppViewModel
import com.wearbuddy.nxym.vm.QrLoginState

/**
 * 扫码登录页：屏幕上显示二维码，手机扫码后打开一个极简网页，
 * 在手机上输入手机号和验证码，手表这边完成真正的登录。
 *
 * 二维码固定白底黑码、不参与列表的缩放变形，避免相机识别时模块大小一直在变。
 */
@Composable
fun QrLoginScreen(
    actions: AppViewModel,
    modifier: Modifier = Modifier
) {
    val state by actions.ui.collectAsState()
    val s = LocalStrings.current
    val english = s === stringsOf(CloudSettings.LANG_EN)
    val qr = state.qrLogin
    val haptic = rememberClickHaptic()
    val listState = rememberTransformingLazyColumnState()
    val matrix = remember(qr.url) {
        if (qr.url.isBlank()) null else QrCode.matrix(qr.url)
    }

    ScreenScaffold(scrollState = listState, modifier = modifier) { padding ->
        TransformingLazyColumn(
            state = listState,
            contentPadding = padding + PaddingValues(start = 12.dp, end = 12.dp, top = 20.dp, bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            item(key = "title") {
                ListHeader(modifier = Modifier.fillMaxWidth()) {
                    Text(if (english) "Scan to sign in" else "扫码登录")
                }
            }

            if (qr.status == LoginBridge.STATUS_DONE) {
                item(key = "done") {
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
            } else if (matrix == null) {
                item(key = "offline") {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            if (english) "Connect the watch to Wi-Fi first, then open this page again."
                            else "请先把手表连上 WiFi 再打开扫码登录",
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
                item(key = "qr") {
                    QrImage(
                        matrix = matrix,
                        modifier = Modifier.fillMaxWidth(0.86f).aspectRatio(1f)
                    )
                }
                item(key = "addr") {
                    Text(
                        "${qr.host}:${qr.port}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                item(key = "status") {
                    Text(
                        statusText(qr, english),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (qr.status == LoginBridge.STATUS_ERROR) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            item(key = "close") {
                CompactButton(
                    onClick = {
                        haptic()
                        actions.stopQrLogin()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (english) "Close" else "关闭", maxLines = 1)
                }
            }
        }
    }
}

/** 按模块逐个画方块，避免为大矩阵生成位图；33×33 也只有几百次 drawRect。 */
@Composable
private fun QrImage(matrix: BitMatrix, modifier: Modifier) {
    Canvas(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White)
            .padding(3.dp)
    ) {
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

private fun statusText(state: QrLoginState, english: Boolean): String = when (state.status) {
    LoginBridge.STATUS_CODE_SENT -> if (english) "Code sent. Enter it on the phone." else "验证码已发送，请在手机上输入"
    LoginBridge.STATUS_VERIFYING -> if (english) "Signing in…" else "正在登录…"
    LoginBridge.STATUS_ERROR -> state.message
    LoginBridge.STATUS_CLOSED -> if (english) "Expired. Open it again." else "二维码已失效，请重新打开"
    else -> if (english) "Scan with the phone camera" else "用手机相机扫码，在手机上输入"
}
