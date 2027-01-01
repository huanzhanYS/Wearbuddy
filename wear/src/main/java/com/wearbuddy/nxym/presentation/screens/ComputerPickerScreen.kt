package com.wearbuddy.nxym.presentation.screens

import com.wearbuddy.nxym.presentation.collectAsScreenState

import com.wearbuddy.nxym.presentation.AdaptiveCircularProgressIndicator as CircularProgressIndicator

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.*
import com.wearbuddy.nxym.presentation.BackEdgeButton
import com.wearbuddy.nxym.presentation.plus
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import com.wearbuddy.nxym.vm.AppViewModel

@Composable
fun ComputerPickerScreen(actions: AppViewModel, modifier: Modifier = Modifier) {
    val state by actions.ui.collectAsScreenState()
    val list = rememberTransformingLazyColumnState()
    val transformation = rememberTransformationSpec()
    val zh = state.language == "zh"
    ScreenScaffold(scrollState = list, modifier = modifier, contentPadding = PaddingValues(0.dp),
        edgeButton = { BackEdgeButton(actions::closeOverlay) }) { padding ->
        TransformingLazyColumn(state = list, modifier = Modifier.fillMaxSize(),
            contentPadding = padding + PaddingValues(start = 12.dp, end = 12.dp, top = 28.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            item { ListHeader { Text(if (zh) "选择电脑" else "Computer") } }
            item(key = "cloud") {
                RadioButton(selected = state.selectedDeviceId.isEmpty(), onSelect = { actions.selectComputer(null) },
                    modifier = Modifier.fillMaxWidth().transformedHeight(this, transformation),
                    transformation = SurfaceTransformation(transformation),
                    label = { Text(if (zh) "云电脑" else "Cloud computer") },
                    icon = { Icon(Icons.Rounded.Cloud, null) })
            }
            item { ListHeader { Text("WorkBuddy") } }
            if (state.computersLoading) item { CircularProgressIndicator(Modifier.size(20.dp)) }
            state.computersError?.let { error -> item {
                Text(error, color = MaterialTheme.colorScheme.error)
                TextButton(onClick = actions::loadComputers) { Text(if (zh) "重试" else "Retry") }
            } }
            if (!state.computersLoading && state.computersError == null && state.computers.isEmpty()) item {
                Text(if (zh) "暂无已配对电脑，请先在 WorkBuddy 中配对。" else "Pair your computer in WorkBuddy first.")
            }
            items(state.computers, key = { it.id }) { computer ->
                RadioButton(selected = state.selectedDeviceId == computer.id,
                    onSelect = { actions.selectComputer(computer) }, enabled = computer.remoteAllowed,
                    modifier = Modifier.fillMaxWidth().transformedHeight(this, transformation),
                    transformation = SurfaceTransformation(transformation),
                    label = { Text(computer.name, maxLines = 2) },
                    secondaryLabel = { Text(if (!computer.remoteAllowed) (if (zh) "远程访问已关闭" else "Remote access disabled")
                        else if (computer.online) (if (zh) "在线" else "Online") else (if (zh) "离线" else "Offline")) },
                    icon = { Icon(Icons.Rounded.Computer, null) })
            }
        }
    }
}
