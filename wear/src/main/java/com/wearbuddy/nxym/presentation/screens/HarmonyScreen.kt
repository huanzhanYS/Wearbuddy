package com.wearbuddy.nxym.presentation.screens

import com.wearbuddy.nxym.presentation.collectAsScreenState

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SwitchButton
import androidx.wear.compose.material3.Text
import com.wearbuddy.nxym.data.HarmonyOptions
import com.wearbuddy.nxym.presentation.BackEdgeButton
import com.wearbuddy.nxym.presentation.plus
import com.wearbuddy.nxym.vm.AppViewModel

@Composable
fun HarmonyScreen(actions: AppViewModel, modifier: Modifier = Modifier) {
    val state by actions.ui.collectAsScreenState()
    HarmonyContent(state.harmony, state.language == "en", actions::setHarmonyOptions, actions::closeOverlay, modifier)
}

@Composable
internal fun HarmonyContent(options: HarmonyOptions, english: Boolean, onChange: (HarmonyOptions) -> Unit,
    onBack: () -> Unit, modifier: Modifier = Modifier) {
    val list = rememberTransformingLazyColumnState()
    fun label(zh: String, en: String) = if (english) en else zh
    ScreenScaffold(scrollState = list, modifier = modifier, contentPadding = PaddingValues(0.dp),
        edgeButton = { BackEdgeButton(onBack) }) { padding ->
        TransformingLazyColumn(state = list, modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = padding + PaddingValues(start = 12.dp, end = 12.dp, top = 26.dp, bottom = 8.dp)) {
            item { ListHeader { Text(label("HarmonyOS 适配", "HarmonyOS adaptation")) } }
            item { SwitchButton(checked = options.enabled, onCheckedChange = { onChange(options.copy(enabled = it)) },
                modifier = Modifier.fillMaxWidth(), label = { Text(label("启用适配", "Enable adaptation")) }) }
            item { SwitchButton(checked = options.reduceMotion, enabled = options.enabled,
                onCheckedChange = { onChange(options.copy(reduceMotion = it)) }, modifier = Modifier.fillMaxWidth(),
                label = { Text(label("减少动画", "Reduce motion")) },
                secondaryLabel = { Text(label("减少页面过渡、列表变形和加载动画", "Reduce transitions, list effects and loading motion")) }) }
            item { SwitchButton(checked = options.saveBackgroundData, enabled = options.enabled,
                onCheckedChange = { onChange(options.copy(saveBackgroundData = it)) }, modifier = Modifier.fillMaxWidth(),
                label = { Text(label("减少后台同步", "Reduce background sync")) },
                secondaryLabel = { Text(label("运行中任务约每分钟检查一次，通知可能稍晚", "Check running tasks about once a minute; notifications may arrive later")) }) }
            item { SwitchButton(checked = options.pauseInBackground, enabled = options.enabled,
                onCheckedChange = { onChange(options.copy(pauseInBackground = it)) }, modifier = Modifier.fillMaxWidth(),
                label = { Text(label("后台暂停同步", "Pause background sync")) },
                secondaryLabel = { Text(label("返回应用后恢复；后台完成通知会延迟", "Resume on return; completion notifications are delayed in the background")) }) }
            item { SwitchButton(checked = options.batchStreamUpdates, enabled = options.enabled,
                onCheckedChange = { onChange(options.copy(batchStreamUpdates = it)) }, modifier = Modifier.fillMaxWidth(),
                label = { Text(label("降低实时刷新频率", "Reduce live refresh frequency")) },
                secondaryLabel = { Text(label("合并密集文字更新，保留完整内容", "Combine rapid text updates and keep the complete conversation")) }) }
            item { SwitchButton(checked = options.disableBlur, enabled = options.enabled,
                onCheckedChange = { onChange(options.copy(disableBlur = it)) }, modifier = Modifier.fillMaxWidth(),
                label = { Text(label("关闭提示模糊", "Disable toast blur")) }) }
            item { SwitchButton(checked = options.simpleStreaming, enabled = options.enabled,
                onCheckedChange = { onChange(options.copy(simpleStreaming = it)) }, modifier = Modifier.fillMaxWidth(),
                label = { Text(label("简化生成中排版", "Simplify streaming text")) },
                secondaryLabel = { Text(label("先显示文字，回复完成后恢复完整排版", "Show plain text while generating and restore formatting when complete")) }) }
        }
    }
}
