package com.wearbuddy.nxym.presentation.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.*
import com.wearbuddy.nxym.BuildConfig
import com.wearbuddy.nxym.data.ApkInstaller
import com.wearbuddy.nxym.data.AppUpdates
import com.wearbuddy.nxym.data.InstallMode
import com.wearbuddy.nxym.data.InstallPreferences
import com.wearbuddy.nxym.vm.UpdateState
import com.wearbuddy.nxym.vm.UpdateViewModel

@Composable
fun UpdateDialog(model: UpdateViewModel) {
    val state by model.state.collectAsState()
    val context = LocalContext.current
    val prefs = remember(context) { InstallPreferences(context) }
    var permissionReturn by remember { mutableIntStateOf(0) }
    var handledPermission by remember { mutableIntStateOf(0) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { permissionReturn++ }

    // 系统通道需要「允许安装未知应用」；用户从设置页回来且已允许时自动继续安装。
    LaunchedEffect(state.needsInstallPermission, permissionReturn) {
        when {
            state.needsInstallPermission -> {
                model.consumeInstallPermissionRequest()
                // 先用 launcher 打开：能回来的话（用户点了允许）可以直接续装。
                // 标准入口在华为/鸿蒙上经常不存在，launch 会抛 ActivityNotFound，
                // 这时交给 InstallGate 按厂商顺序再找一圈，实在没有就告知改走 ADB。
                val opened = runCatching {
                    permissionLauncher.launch(
                        Intent(
                            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:${context.packageName}")
                        )
                    )
                }.isSuccess
                if (!opened) model.openInstallSettings()
            }
            permissionReturn > handledPermission && state.file != null && !state.installing &&
                context.packageManager.canRequestPackageInstalls() -> {
                handledPermission = permissionReturn
                model.install()
            }
        }
    }

    val channel = remember(state.installChannel, state.file, prefs.mode) {
        installChannelLabel(state, prefs)
    }
    UpdatePrompt(
        state = state,
        channel = channel,
        onConfirm = {
            when {
                state.checking || state.downloading || state.installing -> Unit
                // 被未知来源拦住时，再点一次安装只会再失败一次，直接带去开门。
                state.blockedBySource -> model.openInstallSettings()
                state.updatedTo != null -> model.dismiss()
                state.file != null -> model.install()
                state.release != null -> model.download()
                state.error != null -> model.check(true)
                else -> model.dismiss()
            }
        },
        onDismiss = model::dismiss,
        onOpenSettings = model::openInstallSettings,
        onUseAdb = model::installViaAdb
    )
}

/** 预判本次会用哪条通道，安装前就告诉用户会不会弹系统确认框。 */
private fun installChannelLabel(state: UpdateState, prefs: InstallPreferences): String? {
    state.installChannel?.let {
        return when (it) {
            "shizuku" -> "Shizuku 静默安装"
            "harmony" -> "HarmonyOS ADB"
            else -> "系统安装器"
        }
    }
    if (state.file == null) return null
    return when {
        prefs.mode == InstallMode.SYSTEM -> "系统安装器"
        prefs.mode == InstallMode.HARMONY -> "HarmonyOS ADB"
        ApkInstaller.canInstallSilently() -> "Shizuku 静默安装"
        prefs.mode == InstallMode.SILENT -> "需要 Shizuku 授权"
        else -> "系统安装器"
    }
}

@Composable
internal fun UpdatePrompt(
    state: UpdateState,
    channel: String?,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    onOpenSettings: () -> Unit = {},
    onUseAdb: () -> Unit = {}
) {
    AlertDialog(
        visible = state.visible,
        onDismissRequest = onDismiss,
        title = {
            Text(
                when {
                    state.updatedTo != null -> "更新完成"
                    state.installing -> "正在安装"
                    state.checking -> "检测更新"
                    state.release != null -> "新版本 ${state.release!!.version}"
                    state.error != null -> "检测更新"
                    else -> "当前版本 ${BuildConfig.VERSION_NAME}"
                }
            )
        },
        confirmButton = { AlertDialogDefaults.ConfirmButton(onClick = onConfirm) },
        dismissButton = { AlertDialogDefaults.DismissButton(onClick = onDismiss) },
        content = {
            item {
                Text(
                    when {
                        state.updatedTo != null -> "已更新到 ${state.updatedTo}"
                        state.installing -> state.installNote ?: "正在安装，请稍候…"
                        state.release != null -> AppUpdates.notesForDialog(state.release!!.notes)
                        state.checking -> "正在连接更新源…"
                        state.error == null -> "已经是最新版本"
                        else -> "请检查网络后重试"
                    }
                )
            }
            if (state.installing || state.downloading || state.checking) item {
                Column(Modifier.fillMaxWidth()) {
                    if (state.installing || state.checking) {
                        CircularProgressIndicator()
                    } else {
                        DownloadProgressBar(
                            state.downloadFraction,
                            Modifier.fillMaxWidth().testTag("download-progress")
                        )
                        Text("正在下载 ${(state.downloadFraction * 100).toInt()}%")
                    }
                    if (state.installing) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            channel?.let { "通道：$it" } ?: "",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            if (state.file != null && !state.installing && state.updatedTo == null) item {
                Text(
                    buildString {
                        append(channel?.let { "将通过 $it 安装" } ?: "安装包已就绪")
                        state.savedPath?.let { append("，副本在 $it") }
                    }
                )
            }
            state.installNote?.takeIf { !state.installing && state.updatedTo == null }?.let { note ->
                item { Text(note, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            state.error?.let { error ->
                item {
                    Text(
                        error,
                        color = if (state.blockedBySource) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            // 未知来源被禁：给出两条真正能走通的路，而不是让用户反复点「安装」。
            if (state.blockedBySource) {
                item {
                    Column(Modifier.fillMaxWidth()) {
                        FilledTonalButton(
                            onClick = onOpenSettings,
                            modifier = Modifier.fillMaxWidth().height(40.dp)
                        ) {
                            Text("去开启安装权限", maxLines = 1)
                        }
                        Spacer(Modifier.height(4.dp))
                        FilledTonalButton(
                            onClick = onUseAdb,
                            modifier = Modifier.fillMaxWidth().height(40.dp)
                        ) {
                            Text("改用 ADB 安装", maxLines = 1)
                        }
                    }
                }
            }
        }
    )
}
