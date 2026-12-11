package com.wearbuddy.nxym.presentation.pages

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.wear.compose.material3.RadioButton
import androidx.wear.compose.material3.SwitchButton
import com.wearbuddy.nxym.data.SessionValidity
import com.wearbuddy.nxym.data.InstallMode
import com.wearbuddy.nxym.presentation.theme.colorSchemeOf
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.EventAvailable
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Gradient
import androidx.compose.material.icons.rounded.FontDownload
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Logout
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import kotlinx.coroutines.delay
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import androidx.wear.compose.material3.AlertDialog
import androidx.wear.compose.material3.AlertDialogDefaults
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.Card
import androidx.wear.compose.material3.CardDefaults
import androidx.wear.compose.material3.ScreenScaffold
import com.wearbuddy.nxym.presentation.ProfileAvatar
import com.wearbuddy.nxym.presentation.plus
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.LinearProgressIndicator
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import com.wearbuddy.nxym.data.CloudSettings
import com.wearbuddy.nxym.presentation.LocalStrings
import com.wearbuddy.nxym.presentation.SectionCard
import com.wearbuddy.nxym.presentation.SettingRow
import com.wearbuddy.nxym.presentation.TaskNotifications
import com.wearbuddy.nxym.presentation.formatPoints
import com.wearbuddy.nxym.presentation.maskPhone
import com.wearbuddy.nxym.presentation.rememberClickHaptic
import com.wearbuddy.nxym.vm.AppViewModel
import com.wearbuddy.nxym.vm.UiState
import androidx.compose.runtime.collectAsState

/** 第 3 页：我的（设置）。登录、资料、版本、积分、偏好设置、关于。 */
@Composable
fun SettingsPage(
    actions: AppViewModel,
    modifier: Modifier = Modifier,
    onCheckUpdate: () -> Unit = {}
) {
    val state by actions.ui.collectAsState()
    LaunchedEffect(state.loggedIn) { if (state.loggedIn) actions.loadCheckinIfNeeded() }
    SettingsContent(state, actions, modifier, onCheckUpdate)
}

@Composable
internal fun SettingsContent(state: UiState, actions: AppViewModel, modifier: Modifier = Modifier, onCheckUpdate: () -> Unit = {}) {
    val s = LocalStrings.current
    val listState = rememberTransformingLazyColumnState()
    val transformation = rememberTransformationSpec()
    val haptic = rememberClickHaptic()
    val context = LocalContext.current
    val notifications = remember(context) { TaskNotifications(context) }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    var dialog by remember { mutableStateOf<String?>(null) }
    // Shizuku 可能刚启动/刚被系统停掉，每次进设置页重新探测。
    LaunchedEffect(Unit) { actions.refreshShizukuState() }

    ScreenScaffold(scrollState = listState, modifier = modifier, contentPadding = PaddingValues(0.dp)) { padding ->
        TransformingLazyColumn(
            state = listState,
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = padding + PaddingValues(start = 12.dp, end = 12.dp, top = 26.dp, bottom = 40.dp)
        ) {
            item {
                ListHeader(
                    modifier = Modifier.fillMaxWidth(),
                    transformation = null
                ) {
                    Text(s.tabSettings)
                }
            }


            if (!state.loggedIn) {
                item {
                    LoginCard(
                        transformation = SurfaceTransformation(transformation),
                        modifier = Modifier
                            .fillMaxWidth()
                            .transformedHeight(this, transformation),
                        onClick = {
                            haptic()
                            actions.openLogin()
                        }
                    )
                }
            } else {
                // 资料卡：头像 + 昵称 + 手机号
                item {
                    ProfileCard(
                        onClick = actions::openAccounts,
                        state = state,
                        transformation = SurfaceTransformation(transformation),
                        modifier = Modifier
                            .fillMaxWidth()
                            .transformedHeight(this, transformation)
                    )
                }
            item { SettingRow(if (state.language == "zh") "账号管理" else "Accounts", { actions.openAccounts() }, icon = Icons.Rounded.Person,
                    modifier = Modifier.fillMaxWidth().transformedHeight(this, transformation),
                    transformation = SurfaceTransformation(transformation)
                ) }
                // 版本（套餐）框
                item {
                    PlanCard(
                        onClick = actions::openAccounts,
                        state = state,
                        transformation = SurfaceTransformation(transformation),
                        modifier = Modifier
                            .fillMaxWidth()
                            .transformedHeight(this, transformation)
                    )
                }
                // 积分框
                item {
                    PointsCard(
                        state = state,
                        onClick = actions::openCredits,
                        transformation = SurfaceTransformation(transformation),
                        modifier = Modifier
                            .fillMaxWidth()
                            .transformedHeight(this, transformation)
                    )
                }
                // 每个偏好是独立圆弧行，避免一个大容器包住全部设置。
                item { SettingRow(s.theme, { dialog = "theme" }, icon = Icons.Rounded.Palette, value = themeName(state.themeColor),
                    modifier = Modifier.fillMaxWidth().transformedHeight(this, transformation),
                    transformation = SurfaceTransformation(transformation)
                ) }
                item { SettingRow(s.language, { dialog = "language" }, icon = Icons.Rounded.Language,
                    value = if (state.language == CloudSettings.LANG_EN) s.langEn else s.langZh,
                    modifier = Modifier.fillMaxWidth().transformedHeight(this, transformation),
                    transformation = SurfaceTransformation(transformation)
                ) }
                item { SettingRow(s.fontSize, { dialog = "font" }, icon = Icons.Rounded.FontDownload, value = fontName(state.fontScale),
                    modifier = Modifier.fillMaxWidth().transformedHeight(this, transformation),
                    transformation = SurfaceTransformation(transformation)
                ) }
                item {
                    SettingRow(s.taskCompleteNotifications, {
                        notifications.createChannel(state.language)
                        if (notifications.shouldRequestPermission()) {
                            notifications.markRequested()
                            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else notifications.openSettings()
                    }, icon = Icons.Rounded.Notifications,
                    modifier = Modifier.fillMaxWidth().transformedHeight(this, transformation),
                    transformation = SurfaceTransformation(transformation)
                )
                }
                item {
                    SwitchButton(
                        checked = state.ttsEnabled,
                        onCheckedChange = actions::setTtsEnabled,
                        modifier = Modifier.fillMaxWidth().transformedHeight(this, transformation),
                        transformation = SurfaceTransformation(transformation),
                        icon = { Icon(Icons.Rounded.VolumeUp, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                        label = { Text(s.ttsSetting) }
                    )
                }
                item {
                    SwitchButton(
                        checked = state.hapticsEnabled,
                        onCheckedChange = actions::setHapticsEnabled,
                        modifier = Modifier.fillMaxWidth().transformedHeight(this, transformation),
                        transformation = SurfaceTransformation(transformation),
                        icon = { Icon(Icons.Rounded.Vibration, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                        label = { Text(s.hapticsSetting) }
                    )
                }
                item { SettingRow(s.artifactsTitle, { actions.openArtifacts() }, icon = Icons.Rounded.Folder,
                    modifier = Modifier.fillMaxWidth().transformedHeight(this, transformation),
                    transformation = SurfaceTransformation(transformation)
                ) }
                item { SettingRow(s.sessionsTitle, { actions.openSessions() }, icon = Icons.Rounded.History,
                    modifier = Modifier.fillMaxWidth().transformedHeight(this, transformation),
                    transformation = SurfaceTransformation(transformation)
                ) }
                item { SettingRow(s.agentsTitle, { actions.openAgents() }, icon = Icons.Rounded.SmartToy,
                    modifier = Modifier.fillMaxWidth().transformedHeight(this, transformation),
                    transformation = SurfaceTransformation(transformation)
                ) }
                item { SettingRow(s.checkinTitle, { actions.openCheckin() }, icon = Icons.Rounded.EventAvailable,
                    value = state.checkin?.takeIf { it.active }?.let { info ->
                        if (info.todayCheckedIn) s.checkinTodayDone else s.checkinTodayTodo
                    },
                    modifier = Modifier.fillMaxWidth().transformedHeight(this, transformation),
                    transformation = SurfaceTransformation(transformation)
                ) }
                item { SettingRow(s.storageSetting, { actions.openStorage() }, icon = Icons.Rounded.Storage,
                    modifier = Modifier.fillMaxWidth().transformedHeight(this, transformation),
                    transformation = SurfaceTransformation(transformation)
                ) }
                item {
                    Button(
                        onClick = actions::openCloudTools,
                        modifier = Modifier.fillMaxWidth().transformedHeight(this, transformation),
                        transformation = SurfaceTransformation(transformation),
                        colors = androidx.wear.compose.material3.ButtonDefaults.filledTonalButtonColors(),
                        icon = { Icon(Icons.Rounded.Apps, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                        label = { Text(s.cloudTools) }
                    )
                }
                item {
                    PlaceholderCard(
                        title = s.memoryBank,
                        icon = Icons.Rounded.Memory,
                        transformation = SurfaceTransformation(transformation),
                        modifier = Modifier
                            .fillMaxWidth()
                            .transformedHeight(this, transformation),
                        onClick = { dialog = "unsupported" }
                    )
                }
                item { SettingRow(s.growthPlan, actions::openGrowthPlan, icon = Icons.Rounded.School,
                    modifier = Modifier.fillMaxWidth().transformedHeight(this, transformation),
                    transformation = SurfaceTransformation(transformation)
                ) }

            }
            // 实验性功能：默认关闭，出问题随时能关回来。
            // 液态玻璃是全局的（卡片 / 按钮 / 弹窗容器色 + 背景），所以放在主题设置同一页。
            item {
                ListHeader(modifier = Modifier.fillMaxWidth(), transformation = null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(s.experimentalTitle)
                        Spacer(Modifier.size(6.dp))
                        Box(
                            Modifier
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.tertiary.copy(alpha = 0.20f))
                                .padding(horizontal = 6.dp, vertical = 1.dp)
                        ) {
                            Text(
                                s.experimentalBadge,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.tertiary,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
            item {
                SwitchButton(
                    checked = state.glassEnabled,
                    onCheckedChange = { enabled ->
                        haptic()
                        actions.setGlassEnabled(enabled)
                    },
                    modifier = Modifier.fillMaxWidth().transformedHeight(this, transformation),
                    transformation = SurfaceTransformation(transformation),
                    icon = {
                        Icon(
                            Icons.Rounded.Gradient,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    label = { Text(s.glassMode) }
                )
            }
            item {
                Text(
                    s.glassHint,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp)
                )
            }

            item { SettingRow(if (state.language == "zh") "检测更新" else "Check for updates", onCheckUpdate, icon = Icons.Rounded.SystemUpdate,
                    modifier = Modifier.fillMaxWidth().transformedHeight(this, transformation),
                    transformation = SurfaceTransformation(transformation)
                ) }
            item { SettingRow(s.installMethod, { dialog = "install" }, icon = Icons.Rounded.InstallMobile,
                    value = installModeName(state.installMode),
                    modifier = Modifier.fillMaxWidth().transformedHeight(this, transformation),
                    transformation = SurfaceTransformation(transformation)
                ) }
            // 留出间隔，文字在圆弧按钮内上下居中；未登录也可查看关于。
            item {
                FilledTonalButton(
                    onClick = { haptic(); actions.openAbout() },
                    modifier = Modifier.fillMaxWidth().height(52.dp).transformedHeight(this, transformation),
                    transformation = SurfaceTransformation(transformation)
                ) {
                    Icon(Icons.Rounded.Info, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.size(6.dp))
                    Text(s.aboutApp, maxLines = 1)
                }
            }
            if (state.loggedIn) {
                // 退出登录
                item {
                    FilledTonalButton(
                        onClick = {
                            haptic()
                            actions.logout()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .transformedHeight(this, transformation),
                        transformation = SurfaceTransformation(transformation)
                    ) {
                        Icon(
                            Icons.Rounded.Logout,
                            contentDescription = null,
                            modifier = Modifier.size(ButtonDefaultsIconSize),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.size(6.dp))
                        Text(s.logout, maxLines = 1)
                    }
                }
            }

        }
    }

    when (dialog) {
        "theme" -> OptionDialog(
            title = s.theme,
            options = listOf(
                s.themeBlue to CloudSettings.THEME_BLUE,
                s.themeGreen to CloudSettings.THEME_GREEN,
                s.themePurple to CloudSettings.THEME_PURPLE,
                s.themeAmber to CloudSettings.THEME_AMBER
            ),
            current = state.themeColor,
            showColors = true,
            onPick = {
                actions.setThemeColor(it)
                dialog = null
            },
            onDismiss = { dialog = null }
        )

        "language" -> OptionDialog(
            title = s.language,
            options = listOf(s.langZh to CloudSettings.LANG_ZH, s.langEn to CloudSettings.LANG_EN),
            current = state.language,
            onPick = {
                actions.setLanguage(it)
                dialog = null
            },
            onDismiss = { dialog = null }
        )

        "font" -> OptionDialog(
            title = s.fontSize,
            options = listOf(
                s.fontSmall to CloudSettings.FONT_SMALL,
                s.fontStandard to CloudSettings.FONT_STANDARD,
                s.fontLarge to CloudSettings.FONT_LARGE
            ),
            current = state.fontScale,
            onPick = {
                actions.setFontScale(it)
                dialog = null
            },
            onDismiss = { dialog = null }
        )

        "unsupported" -> AlertDialog(
            visible = true,
            onDismissRequest = { dialog = null },
            confirmButton = {
                AlertDialogDefaults.ConfirmButton(onClick = { dialog = null })
            },
            title = { Text(s.notSupported) }
        )

        "install" -> InstallModeDialog(
            current = state.installMode,
            shizukuState = state.shizukuState,
            adbHost = state.adbHost,
            adbPort = state.adbPort,
            adbState = state.adbState,
            adbDetail = state.adbDetail,
            unknownSourcesAllowed = state.unknownSourcesAllowed,
            onOpenUnknownSources = actions::openUnknownSourcesSettings,
            onPick = {
                actions.setInstallMode(it)
                dialog = null
            },
            onGrant = actions::requestShizukuPermission,
            onTestAdb = actions::testAdbConnection,
            onDiagnose = actions::diagnoseInstall,
            onDismiss = { dialog = null }
        )
    }
}

private val ButtonDefaultsIconSize = 20.dp

@Composable
private fun installModeName(mode: String): String {
    val s = LocalStrings.current
    return when (mode) {
        InstallMode.SILENT.key -> s.installSilent
        InstallMode.HARMONY.key -> s.installHarmony
        InstallMode.SYSTEM.key -> s.installSystem
        else -> s.installAuto
    }
}

@Composable
private fun shizukuStateName(state: String): String {
    val s = LocalStrings.current
    return when (state) {
        "ready" -> s.shizukuReady
        "denied" -> s.shizukuDenied
        "stopped" -> s.shizukuStopped
        else -> s.shizukuAbsent
    }
}

/**
 * 安装方式选择。Shizuku 已授权时与「自动」等价，未授权则在这里直接拉起授权，
 * 省得用户再去找 Shizuku 应用。
 */
@Composable
private fun InstallModeDialog(
    current: String,
    shizukuState: String,
    adbHost: String,
    adbPort: Int,
    adbState: String,
    adbDetail: String,
    unknownSourcesAllowed: Boolean,
    onOpenUnknownSources: () -> Unit,
    onPick: (String) -> Unit,
    onGrant: () -> Unit,
    onTestAdb: () -> Unit,
    onDiagnose: () -> Unit,
    onDismiss: () -> Unit
) {
    val s = LocalStrings.current
    AlertDialog(
        visible = true,
        onDismissRequest = onDismiss,
        title = { Text(s.installMethod, textAlign = TextAlign.Center) },
        content = {
            items(
                listOf(
                    s.installAuto to InstallMode.AUTO.key,
                    s.installSilent to InstallMode.SILENT.key,
                    s.installHarmony to InstallMode.HARMONY.key,
                    s.installSystem to InstallMode.SYSTEM.key
                ),
                key = { it.second }
            ) { (label, value) ->
                RadioButton(
                    selected = value == current,
                    onSelect = { onPick(value) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(label, maxLines = 2) }
                )
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "${s.shizukuLabel}：${shizukuStateName(shizukuState)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    if (shizukuState == "denied") {
                        FilledTonalButton(onClick = onGrant, modifier = Modifier.height(40.dp)) {
                            Text(s.shizukuGrant, maxLines = 1)
                        }
                    }
                }
            }
            // 系统安装器通道必须先过这一关；放在这里让用户装之前就能看到门开没开。
            if (current != InstallMode.HARMONY.key) item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "${s.unknownSources}：${if (unknownSourcesAllowed) s.unknownSourcesOn else s.unknownSourcesOff}",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (unknownSourcesAllowed) MaterialTheme.colorScheme.onSurfaceVariant
                        else MaterialTheme.colorScheme.error,
                        modifier = Modifier.weight(1f)
                    )
                    if (!unknownSourcesAllowed) {
                        FilledTonalButton(
                            onClick = onOpenUnknownSources,
                            modifier = Modifier.height(40.dp)
                        ) {
                            Text(s.unknownSourcesOpen, maxLines = 1)
                        }
                    }
                }
            }
            if (current == InstallMode.HARMONY.key) item {
                Column(Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${s.adbLabel} $adbHost:$adbPort",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        FilledTonalButton(
                            onClick = onTestAdb,
                            enabled = adbState != "testing",
                            modifier = Modifier.height(40.dp)
                        ) {
                            Text(if (adbState == "testing") s.adbTesting else s.adbTest, maxLines = 1)
                        }
                    }
                    // 装不上时说不清是哪一层拦的，这里的体检把调用身份、pm 是否存在、
                    // 校验开关的当前值一次问出来，比反复试装快得多。
                    FilledTonalButton(
                        onClick = onDiagnose,
                        enabled = adbState != "testing",
                        modifier = Modifier.fillMaxWidth().height(40.dp)
                    ) {
                        Text(s.adbDiagnose, maxLines = 1)
                    }
                    Text(
                        when (adbState) {
                            "ok" -> s.adbOk
                            // 体检结论是一行摘要，太长就折行，别把对话框撑爆。
                            "diag" -> adbDetail.ifBlank { s.adbOk }
                            // 失败时直接给出每个地址的结果：拒绝连接＝端口没开，等待授权＝弹窗没点允许
                            "fail" -> adbDetail.ifBlank { "${s.adbFail}（${s.adbHint}）" }
                            "testing" -> s.adbTesting
                            else -> s.adbHint
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (adbState == "fail") MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 10
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "安装时会临时关掉安装校验、冻结安装器，装完自动恢复",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    )
}

@Composable
private fun themeName(color: String): String {
    val s = LocalStrings.current
    return when (color) {
        CloudSettings.THEME_GREEN -> s.themeGreen
        CloudSettings.THEME_PURPLE -> s.themePurple
        CloudSettings.THEME_AMBER -> s.themeAmber
        else -> s.themeBlue
    }
}

@Composable
private fun fontName(scale: String): String {
    val s = LocalStrings.current
    return when (scale) {
        CloudSettings.FONT_SMALL -> s.fontSmall
        CloudSettings.FONT_LARGE -> s.fontLarge
        else -> s.fontStandard
    }
}

/** 未登录时的引导卡片。 */
@Composable
private fun LoginCard(
    transformation: SurfaceTransformation?,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val s = LocalStrings.current
    Card(
        onClick = onClick,
        modifier = modifier,
        transformation = transformation,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Text(s.loginTitle, style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(2.dp))
        Text(
            s.loginSubtitle,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))
        Text(
            s.loginNow,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.SemiBold
        )
    }
}

/** 资料卡：可选圆形头像 + 昵称 + 手机号。 */
@Composable
private fun ProfileCard(
    onClick: () -> Unit,
    state: UiState,
    transformation: SurfaceTransformation?,
    modifier: Modifier = Modifier
) {
    val s = LocalStrings.current
    val remaining = rememberLoginRemaining(state.loginExpiresAt)
    val expiring = state.loginExpiresAt > 0L &&
        (SessionValidity.isExpired(state.loginExpiresAt) || SessionValidity.isExpiring(state.loginExpiresAt))
    val validity = SessionValidity.format(remaining, state.language == CloudSettings.LANG_ZH)
    val initial = state.nickname.take(1).ifBlank { state.phone.takeLast(1).ifBlank { "W" } }
    Card(
        onClick = onClick,
        modifier = modifier,
        transformation = transformation,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ProfileAvatar(account = state.phone, initial = initial, remoteUrl = state.avatarUrl)
            Column(Modifier.weight(1f)) {
                Text(
                    state.nickname.ifBlank { "WorkBuddy 用户" },
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    maskPhone(state.phone),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
                if (state.loginExpiresAt > 0L) {
                    Text(
                        s.loginRemaining.replace("%s", validity),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (expiring) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.primary,
                        maxLines = 1
                    )
                }
            }
            Icon(
                Icons.Rounded.Person,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** 版本（套餐）框：当前套餐 + 到期时间 + 今日请求。 */
@Composable
private fun PlanCard(
    onClick: () -> Unit,
    state: UiState,
    transformation: SurfaceTransformation?,
    modifier: Modifier = Modifier
) {
    val s = LocalStrings.current
    val pack = state.usage?.packs?.firstOrNull()
    SectionCard(title = s.planTitle, modifier = modifier, transformation = transformation, onClick = onClick) {
        if (state.usageLoading && state.usage == null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                Spacer(Modifier.size(8.dp))
                Text(s.loading, style = MaterialTheme.typography.labelSmall)
            }
        } else {
            Text(
                pack?.name ?: s.planUnknown,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            pack?.expireAt?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            state.usage?.todayRequests?.let { count ->
                Text(
                    "${s.todayRequests}: $count",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** 积分框：剩余 / 总量 + 进度条。 */
@Composable
private fun PointsCard(
    state: UiState,
    onClick: () -> Unit,
    transformation: SurfaceTransformation?,
    modifier: Modifier = Modifier
) {
    val s = LocalStrings.current
    val usage = state.usage
    SectionCard(
        title = s.pointsTitle,
        modifier = modifier,
        transformation = transformation,
        shape = RoundedCornerShape(16.dp),
        onClick = onClick
    ) {
        when {
            usage != null -> {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        formatPoints(usage.left),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.size(4.dp))
                    Text(
                        "/ ${formatPoints(usage.total)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { if (usage.total > 0) (usage.left / usage.total).toFloat() else 0f },
                    modifier = Modifier.fillMaxWidth(),
                    strokeWidth = 8.dp
                )
            }

            state.usageLoading -> Text(s.loading, style = MaterialTheme.typography.labelSmall)
            else -> Text(
                s.signInToView,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** 记忆库占位入口。 */
@Composable
private fun PlaceholderCard(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    transformation: SurfaceTransformation?,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val s = LocalStrings.current
    FilledTonalButton(
        onClick = onClick,
        modifier = modifier,
        transformation = transformation
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(
                    s.notSupported,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** 选项对话框（主题 / 语言 / 字体大小）。 */
@Composable
private fun OptionDialog(
    title: String,
    options: List<Pair<String, String>>,
    current: String,
    showColors: Boolean = false,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        visible = true,
        onDismissRequest = onDismiss,
        title = { Text(title, textAlign = TextAlign.Center) },
        content = {
            items(options, key = { it.second }) { (label, value) ->
                RadioButton(
                    selected = value == current,
                    onSelect = { onPick(value) },
                    modifier = Modifier.fillMaxWidth(),
                    icon = if (showColors) {
                        { Box(Modifier.size(22.dp).clip(CircleShape).background(colorSchemeOf(value).primary)) }
                    } else null,
                    label = { Text(label, maxLines = 2) }
                )
            }
        }
    )
}

/** 每 30 秒刷新一次的登录剩余时间；只在已登录时启动。 */
@Composable
private fun rememberLoginRemaining(expiresAt: Long): Long {
    var now by remember(expiresAt) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(expiresAt) {
        if (expiresAt <= 0L) return@LaunchedEffect
        while (true) {
            delay(30_000)
            now = System.currentTimeMillis()
        }
    }
    return if (expiresAt <= 0L) 0L else (expiresAt - now).coerceAtLeast(0L)
}
