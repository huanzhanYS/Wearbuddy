package com.wearbuddy.nxym.presentation.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import com.wearbuddy.nxym.presentation.LocalStrings
import com.wearbuddy.nxym.presentation.LocalizedStrings
import com.wearbuddy.nxym.presentation.plus
import com.wearbuddy.nxym.presentation.rememberClickHaptic

/** 协议类别：首次引导与关于页共用同一套协议数据与展示组件。 */
enum class AgreementKind {
    USER,
    PRIVACY,
    LEGAL
}

internal fun AgreementKind.title(s: LocalizedStrings): String = when (this) {
    AgreementKind.USER -> s.userAgreementTitle
    AgreementKind.PRIVACY -> s.privacyPolicyTitle
    AgreementKind.LEGAL -> s.legalNoticeTitle
}

internal fun AgreementKind.body(s: LocalizedStrings): String = when (this) {
    AgreementKind.USER -> s.userAgreementBody
    AgreementKind.PRIVACY -> s.privacyPolicyBody
    AgreementKind.LEGAL -> s.legalNoticeBody
}

internal fun AgreementKind.icon(): ImageVector = when (this) {
    AgreementKind.USER -> Icons.Rounded.Description
    AgreementKind.PRIVACY -> Icons.Rounded.PrivacyTip
    AgreementKind.LEGAL -> Icons.Rounded.Gavel
}

/**
 * 协议胶囊列表与非官方免责声明（首次引导页与关于软件页复用）。
 */
@Composable
fun AgreementsSection(
    onOpenAgreement: (AgreementKind) -> Unit,
    modifier: Modifier = Modifier
) {
    val s = LocalStrings.current
    val haptic = rememberClickHaptic()
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                s.unofficialDisclaimer,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Medium
            )
        }
        AgreementKind.entries.forEach { kind ->
            FilledTonalButton(
                onClick = {
                    haptic()
                    onOpenAgreement(kind)
                },
                shape = CircleShape,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    kind.icon(),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    kind.title(s),
                    maxLines = 1,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** 单篇协议全文阅读页（底部配贴合圆屏的 M3e EdgeButton 返回）。 */
@Composable
fun AgreementDetailScreen(
    kind: AgreementKind,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val s = LocalStrings.current
    val haptic = rememberClickHaptic()
    val listState = rememberTransformingLazyColumnState()
    BackHandler(onBack = onBack)

    ScreenScaffold(
        scrollState = listState,
        modifier = modifier,
        contentPadding = PaddingValues(0.dp),
        edgeButton = {
            EdgeButton(onClick = { haptic(); onBack() }) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(s.back, maxLines = 1)
            }
        }
    ) { padding ->
        TransformingLazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = padding + PaddingValues(start = 12.dp, end = 12.dp, top = 26.dp)
        ) {
            item(key = "header") {
                ListHeader(modifier = Modifier.fillMaxWidth(), transformation = null) {
                    Text(kind.title(s))
                }
            }
            item(key = "body") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        kind.body(s),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        s.unofficialDisclaimer,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

/**
 * 首次打开应用的单次引导：
 * 第 1 步：顶部时间组件 + 应用图标 + 欢迎使用 + 下滑底部 M3e EdgeButton「下一步」；
 * 第 2 步：用户协议 / 隐私协议 / 法律协议 + 非官方声明 + 底部 M3e EdgeButton「同意并继续」进入登录页。
 */
@Composable
fun OnboardingScreen(
    onComplete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val s = LocalStrings.current
    val haptic = rememberClickHaptic()
    val context = LocalContext.current
    val appIcon = remember(context) {
        context.packageManager.getApplicationIcon(context.packageName).toBitmap(160, 160).asImageBitmap()
    }
    var step by rememberSaveable { mutableIntStateOf(0) }
    var activeAgreement by rememberSaveable { mutableStateOf<AgreementKind?>(null) }

    activeAgreement?.let { kind ->
        AgreementDetailScreen(
            kind = kind,
            onBack = { activeAgreement = null },
            modifier = modifier
        )
        return
    }

    if (step == 0) {
        val welcomeListState = rememberTransformingLazyColumnState()
        ScreenScaffold(
            scrollState = welcomeListState,
            modifier = modifier,
            contentPadding = PaddingValues(0.dp),
            edgeButton = {
                EdgeButton(onClick = { haptic(); step = 1 }) {
                    Text(s.nextStep, maxLines = 1)
                    Spacer(Modifier.width(4.dp))
                    Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null, modifier = Modifier.size(18.dp))
                }
            }
        ) { padding ->
            TransformingLazyColumn(
                state = welcomeListState,
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = padding + PaddingValues(start = 16.dp, end = 16.dp, top = 30.dp)
            ) {
                item(key = "welcome-hero") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Image(
                            bitmap = appIcon,
                            contentDescription = null,
                            modifier = Modifier
                                .size(58.dp)
                                .clip(CircleShape)
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            s.welcomeTitle,
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            s.appName,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            s.welcomeSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    } else {
        BackHandler { step = 0 }
        val agreementsListState = rememberTransformingLazyColumnState()
        ScreenScaffold(
            scrollState = agreementsListState,
            modifier = modifier,
            contentPadding = PaddingValues(0.dp),
            edgeButton = {
                EdgeButton(onClick = { haptic(); onComplete() }) {
                    Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(s.agreeAndContinue, maxLines = 1)
                }
            }
        ) { padding ->
            TransformingLazyColumn(
                state = agreementsListState,
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = padding + PaddingValues(start = 12.dp, end = 12.dp, top = 26.dp)
            ) {
                item(key = "agreements-header") {
                    ListHeader(modifier = Modifier.fillMaxWidth(), transformation = null) {
                        Text(s.agreementsHeader)
                    }
                }
                item(key = "agreements-content") {
                    AgreementsSection(onOpenAgreement = { activeAgreement = it })
                }
            }
        }
    }
}
