package com.wearbuddy.nxym.presentation.screens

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.itemsIndexed
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.LinearProgressIndicator
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import com.wearbuddy.nxym.data.CloudSettings
import com.wearbuddy.nxym.data.UsagePack
import com.wearbuddy.nxym.data.UsageSnapshot
import com.wearbuddy.nxym.data.creditExpiryLabel
import com.wearbuddy.nxym.data.creditStatusLabel
import com.wearbuddy.nxym.data.formatCredit
import com.wearbuddy.nxym.data.usagePackKey
import com.wearbuddy.nxym.presentation.EmptyHint
import com.wearbuddy.nxym.presentation.LocalStrings
import com.wearbuddy.nxym.presentation.SectionCard
import com.wearbuddy.nxym.presentation.plus
import com.wearbuddy.nxym.vm.AppViewModel

/**
 * 积分明细（覆盖页）：总量 / 剩余 / 已用，以及每个积分包的余量、状态、到期时间。
 * 入口是设置页的积分卡，也可以从云工具的「积分包明细」看到同样的字段。
 */
@Composable
fun CreditsScreen(actions: AppViewModel, modifier: Modifier = Modifier) {
    val state by actions.ui.collectAsState()
    val s = LocalStrings.current
    val english = state.language == CloudSettings.LANG_EN
    val listState = rememberTransformingLazyColumnState()
    val transformation = rememberTransformationSpec()
    val usage = state.usage

    ScreenScaffold(scrollState = listState, modifier = modifier) { padding ->
        TransformingLazyColumn(
            state = listState,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = padding + PaddingValues(start = 14.dp, end = 14.dp, top = 26.dp, bottom = 40.dp)
        ) {
            item {
                ListHeader(modifier = Modifier.fillMaxWidth(), transformation = null) {
                    Text(if (english) "Credits" else "积分明细")
                }
            }

            item {
                SectionCard(
                    title = s.pointsTitle,
                    shape = RoundedCornerShape(16.dp),
                    transformation = SurfaceTransformation(transformation),
                    modifier = Modifier.fillMaxWidth().transformedHeight(this, transformation)
                ) {
                    when {
                        usage != null -> Summary(usage, english)
                        state.usageLoading -> Text(s.loading, style = MaterialTheme.typography.bodySmall)
                        else -> Text(
                            s.signInToView,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            usage?.todayRequests?.let { count ->
                item {
                    EmptyHint(if (english) "$count requests today" else "今日已用 $count 次请求")
                }
            }

            // key 必须唯一：服务端同一订阅下的多个包同名同额度，只按名字会撞 key 直接闪退
            itemsIndexed(usage?.packs.orEmpty(), key = { index, pack -> usagePackKey(index, pack) }) { _, pack ->
                PackCard(
                    pack = pack,
                    english = english,
                    modifier = Modifier.fillMaxWidth().transformedHeight(this, transformation),
                    transformation = SurfaceTransformation(transformation)
                )
            }

            if (state.usageLoading && usage != null) item {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(modifier = Modifier.size(26.dp))
                }
            }

            if (!state.usageLoading && usage?.packs.isNullOrEmpty()) item {
                EmptyHint(if (english) "No credit packs yet" else "暂无积分包")
            }
        }
    }
}

@Composable
private fun Summary(usage: UsageSnapshot, english: Boolean) {
    Row(verticalAlignment = Alignment.Bottom) {
        Text(
            formatCredit(usage.left),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.size(4.dp))
        Text(
            "/ ${formatCredit(usage.total)}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    Spacer(Modifier.height(6.dp))
    LinearProgressIndicator(
        progress = { if (usage.total > 0) (usage.left / usage.total).toFloat().coerceIn(0f, 1f) else 0f },
        modifier = Modifier.fillMaxWidth(),
        strokeWidth = 8.dp
    )
    Spacer(Modifier.height(6.dp))
    Text(
        if (english) "Used ${formatCredit(usage.used)}" else "已用 ${formatCredit(usage.used)}",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun PackCard(
    pack: UsagePack,
    english: Boolean,
    modifier: Modifier = Modifier,
    transformation: SurfaceTransformation? = null
) {
    SectionCard(
        title = pack.name,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier,
        transformation = transformation
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                formatCredit(pack.left),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                " / ${formatCredit(pack.total)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f, fill = false)
            )
            Spacer(Modifier.size(6.dp))
            Text(
                creditStatusLabel(pack.status),
                style = MaterialTheme.typography.labelSmall,
                color = if (pack.left > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.height(6.dp))
        LinearProgressIndicator(
            progress = { if (pack.total > 0) (pack.left / pack.total).toFloat().coerceIn(0f, 1f) else 0f },
            modifier = Modifier.fillMaxWidth(),
            strokeWidth = 6.dp
        )
        val expiry = creditExpiryLabel(pack.expireAt)
        if (expiry != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                (if (english) "Expires " else "到期 ") + expiry,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
