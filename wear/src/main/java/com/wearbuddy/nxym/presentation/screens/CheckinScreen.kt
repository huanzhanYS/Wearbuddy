package com.wearbuddy.nxym.presentation.screens

import com.wearbuddy.nxym.presentation.collectAsScreenState

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.EventAvailable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SwitchButton
import androidx.wear.compose.material3.Text
import com.wearbuddy.nxym.presentation.BackEdgeButton
import com.wearbuddy.nxym.presentation.EmptyHint
import com.wearbuddy.nxym.presentation.LocalStrings
import com.wearbuddy.nxym.presentation.SectionCard
import com.wearbuddy.nxym.presentation.plus
import com.wearbuddy.nxym.presentation.rememberClickHaptic
import com.wearbuddy.nxym.vm.AppViewModel

/** 每日签到（覆盖页）：显示签到状态并领取当日积分。 */
@Composable
fun CheckinScreen(actions: AppViewModel, modifier: Modifier = Modifier) {
    val state by actions.ui.collectAsScreenState()
    val s = LocalStrings.current
    val listState = rememberTransformingLazyColumnState()
    val haptic = rememberClickHaptic()
    val info = state.checkin

    ScreenScaffold(
        scrollState = listState,
        modifier = modifier,
        contentPadding = PaddingValues(0.dp),
        edgeButton = { BackEdgeButton(actions::closeOverlay) }
    ) { padding ->
        TransformingLazyColumn(
            state = listState,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = padding + PaddingValues(
                start = 14.dp,
                end = 14.dp,
                top = 26.dp,
                bottom = 22.dp
            )
        ) {
            item {
                ListHeader(
                    modifier = Modifier.fillMaxWidth(),
                    transformation = null
                ) {
                    Text(s.checkinTitle)
                }
            }

            item {
                SectionCard(
                    title = s.checkinTitle,
                    shape = RoundedCornerShape(16.dp),
                    transformation = null,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    when {
                        state.checkinLoading && info == null -> Text(
                            s.loading,
                            style = MaterialTheme.typography.bodySmall
                        )

                        state.checkinError != null && info == null -> Text(
                            state.checkinError.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )

                        info == null -> EmptyHint(s.checkinInactive)

                        !info.active -> Text(
                            s.checkinInactive,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        else -> {
                            Text(
                                if (info.todayCheckedIn) s.checkinTodayDone else s.checkinTodayTodo,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (info.todayCheckedIn) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "${s.checkinStreak} ${info.streakDays} ${s.days}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (info.dailyCredit > 0) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "${s.checkinDaily} +${info.dailyCredit}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            if (info != null && state.checkinError != null) {
                item {
                    Text(
                        state.checkinError.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
            if (info?.active == true) {
                item {
                    FilledTonalButton(
                        onClick = {
                            haptic()
                            actions.claimCheckin()
                        },
                        enabled = !state.checkinLoading && !info.todayCheckedIn,
                        modifier = Modifier.fillMaxWidth(),
                        transformation = null
                    ) {
                        Icon(
                            Icons.Rounded.EventAvailable,
                            contentDescription = null,
                            modifier = Modifier.size(ButtonDefaults.IconSize)
                        )
                        Spacer(Modifier.size(6.dp))
                        Text(
                            if (info.todayCheckedIn) s.checkinTodayDone else s.checkinClaim,
                            maxLines = 1
                        )
                    }
                }
            }
            item {
                val zh = state.language == "zh"
                SwitchButton(
                    checked = state.autoCheckin,
                    onCheckedChange = {
                        haptic()
                        actions.setAutoCheckin(it)
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(if (zh) "自动签到" else "Auto check-in") },
                    secondaryLabel = {
                        Text(if (zh) "打开应用时在后台签到" else "Check in when the app opens")
                    }
                )
            }
        }
    }
}
