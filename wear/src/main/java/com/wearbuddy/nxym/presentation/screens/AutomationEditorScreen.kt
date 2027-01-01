package com.wearbuddy.nxym.presentation.screens

import com.wearbuddy.nxym.presentation.AdaptiveCircularProgressIndicator as CircularProgressIndicator

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.*
import com.wearbuddy.nxym.data.*
import com.wearbuddy.nxym.presentation.FieldInput
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import com.wearbuddy.nxym.vm.AppViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject

@Composable
internal fun AutomationEditorScreen(actions: AppViewModel, entry: CloudEntry?, modifier: Modifier = Modifier) {
    val previous = remember(entry?.id) { entry?.configuration?.takeIf { it.isNotBlank() }?.let(::JSONObject) }
    var name by rememberSaveable(entry?.id) { mutableStateOf(entry?.title.orEmpty()) }
    var prompt by rememberSaveable(entry?.id) { mutableStateOf(previous?.optJSONObject("agentConfig")?.optString("prompt").orEmpty()) }
    var mode by rememberSaveable(entry?.id) { mutableStateOf(if (entry == null) ScheduleMode.Daily else ScheduleMode.Existing) }
    var time by rememberSaveable { mutableStateOf("09:00") }
    var date by rememberSaveable { mutableStateOf(java.time.LocalDate.now().plusDays(1).toString()) }
    var timezone by rememberSaveable { mutableStateOf(previous?.optString("timezone")?.ifBlank { null } ?: java.time.ZoneId.systemDefault().id) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val transformation = rememberTransformationSpec()
    CloudList(if (entry == null) "新建定时任务" else "编辑定时任务", modifier, actions::closeOverlay) {
        item { Text("名称"); FieldInput(name, { name = it }, hint = "任务名称") }
        item { Text("任务内容"); FieldInput(prompt, { prompt = it }, hint = "让 WorkBuddy 做什么", singleLine = false) }
        if (entry != null) item {
            RadioButton(selected = mode == ScheduleMode.Existing, onSelect = { mode = ScheduleMode.Existing },
                label = { Text("保留原计划") }, secondaryLabel = { Text(entry.summary) }, modifier = Modifier.fillMaxWidth().transformedHeight(this, transformation), transformation = SurfaceTransformation(transformation))
        }
        for ((choice, label) in listOf(ScheduleMode.Daily to "每天", ScheduleMode.Weekdays to "工作日", ScheduleMode.Hourly to "每小时", ScheduleMode.Once to "执行一次")) item(key = choice.name) {
            RadioButton(selected = mode == choice, onSelect = { mode = choice }, label = { Text(label) },
                modifier = Modifier.fillMaxWidth().transformedHeight(this, transformation), transformation = SurfaceTransformation(transformation), enabled = !busy)
        }
        if (mode != ScheduleMode.Hourly && mode != ScheduleMode.Existing) item {
            Text("执行时间"); FieldInput(time, { time = it }, hint = "HH:mm")
        }
        if (mode == ScheduleMode.Once) item { Text("执行日期"); FieldInput(date, { date = it }, hint = "yyyy-MM-dd") }
        item { Text("时区"); FieldInput(timezone, { timezone = it }, hint = "Asia/Shanghai") }
        error?.let { message -> item { Text(message, color = MaterialTheme.colorScheme.error) } }
        item {
            Button(enabled = !busy, onClick = {
                busy = true; error = null
                scope.launch {
                    try {
                        val body = AutomationDraft(name, prompt, mode, time, date, timezone).payload(previous)
                        actions.saveAutomation(entry?.id, body)
                        actions.closeOverlay()
                    } catch (cancel: CancellationException) { throw cancel }
                    catch (failure: Exception) { error = failure.message ?: "保存失败，请重试" }
                    finally { busy = false }
                }
            }, modifier = Modifier.fillMaxWidth()) {
                if (busy) CircularProgressIndicator(Modifier.size(16.dp)) else Text("保存")
            }
        }
    }
}
