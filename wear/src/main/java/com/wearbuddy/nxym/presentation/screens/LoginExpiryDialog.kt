package com.wearbuddy.nxym.presentation.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.AlertDialog
import androidx.wear.compose.material3.AlertDialogDefaults
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import com.wearbuddy.nxym.data.CloudSettings
import com.wearbuddy.nxym.data.SessionValidity
import com.wearbuddy.nxym.data.SessionValidity.ExpiryLevel
import com.wearbuddy.nxym.presentation.LocalStrings
import com.wearbuddy.nxym.presentation.stringsOf

/**
 * 开屏的「登录即将过期」提醒：剩不到 3 天 / 1 天 / 12 小时时各弹一次。
 *
 * 只在 [com.wearbuddy.nxym.vm.AppViewModel.maybeAlertLoginExpiry] 判定跨档时显示，
 * 关闭后才继续检查更新，保证这条提醒排在更新弹窗前面。
 */
@Composable
fun LoginExpiryDialog(
    level: ExpiryLevel,
    expiresAt: Long,
    onDismiss: () -> Unit,
    onLogin: () -> Unit
) {
    val s = LocalStrings.current
    val english = s === stringsOf(CloudSettings.LANG_EN)
    val remaining = SessionValidity.remaining(expiresAt)
    val expired = SessionValidity.isExpired(expiresAt)
    val text = SessionValidity.format(remaining, zh = !english)

    AlertDialog(
        visible = true,
        onDismissRequest = onDismiss,
        title = {
            Text(
                when {
                    expired -> if (english) "Session expired" else "登录已过期"
                    else -> if (english) "Session expiring" else "登录即将过期"
                }
            )
        },
        confirmButton = {
            // 主按钮直接带去登录，省得用户自己翻到「我的」。
            Button(onClick = onLogin, modifier = Modifier.fillMaxWidth()) {
                Text(if (english) "Sign in" else "去登录")
            }
        },
        dismissButton = {
            AlertDialogDefaults.DismissButton(onClick = onDismiss)
        },
        content = {
            item {
                Column(Modifier.fillMaxWidth()) {
                    Text(
                        when {
                            expired -> if (english) "Your session has expired ($text)."
                            else "当前登录已过期（$text）。"
                            english -> "Your session expires in $text."
                            else -> "当前登录只剩 $text。"
                        }
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        hint(level, english),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    )
}

private fun hint(level: ExpiryLevel, english: Boolean): String = when {
    english -> when (level) {
        ExpiryLevel.TWELVE_HOURS -> "You may be signed out at any time. Sign in again now."
        ExpiryLevel.ONE_DAY -> "Please sign in again soon to keep syncing."
        else -> "Sign in again in the next few days to keep syncing."
    }
    else -> when (level) {
        ExpiryLevel.TWELVE_HOURS -> "随时可能退出登录，建议现在就重新登录。"
        ExpiryLevel.ONE_DAY -> "不足 1 天，请尽快重新登录，避免同步中断。"
        else -> "不足 3 天，建议这几天找时间重新登录一次，避免同步中断。"
    }
}
