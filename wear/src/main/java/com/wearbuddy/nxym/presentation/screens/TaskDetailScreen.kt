package com.wearbuddy.nxym.presentation.screens

import com.wearbuddy.nxym.presentation.collectAsScreenState

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.focus.FocusRequester
import androidx.wear.compose.foundation.LocalScreenIsActive
import androidx.wear.compose.foundation.requestFocusOnHierarchyActive
import androidx.wear.compose.foundation.rotary.rotaryScrollable
import androidx.wear.compose.foundation.rotary.RotaryScrollableDefaults
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.rotary.onPreRotaryScrollEvent
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.Card
import androidx.wear.compose.material3.CardDefaults
import com.wearbuddy.nxym.presentation.AdaptiveCircularProgressIndicator as CircularProgressIndicator
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TimeText
import androidx.wear.compose.material3.TitleCard
import com.wearbuddy.nxym.data.TaskStatus
import com.wearbuddy.nxym.presentation.InputBar
import com.wearbuddy.nxym.presentation.LocalStrings
import com.wearbuddy.nxym.presentation.MessageBubble
import com.wearbuddy.nxym.presentation.rememberClickHaptic
import com.wearbuddy.nxym.presentation.statusLabelOf
import com.wearbuddy.nxym.vm.AppViewModel
import androidx.compose.runtime.getValue
import kotlin.math.abs

private val ChatControlsBottomInset = 28.dp
private val ChatTopInset = 26.dp
private val ChatBottomInset = ChatControlsBottomInset + 58.dp
private const val LATEST_MESSAGE = "latest-message"

/**
 * 任务详情（覆盖页）：状态头（思考中转圈）、完整对话消息（含「思考」过程）、
 * askuser 应答、产物清单、停止/重试、底部追问输入条。
 */
@Composable
fun TaskDetailScreen(
    actions: AppViewModel,
    modifier: Modifier = Modifier
) {
    val state by actions.ui.collectAsScreenState()
    TaskDetailContent(state, actions, modifier)
}

@Composable
internal fun TaskDetailContent(state: com.wearbuddy.nxym.vm.UiState, actions: AppViewModel, modifier: Modifier = Modifier) {
    val task = state.activeTask ?: return
    key(task.id) { TaskConversation(state, task, actions, modifier) }
}

@Composable
private fun TaskConversation(
    state: com.wearbuddy.nxym.vm.UiState,
    task: com.wearbuddy.nxym.data.Task,
    actions: AppViewModel,
    modifier: Modifier
) {
    val s = LocalStrings.current
    val listState = rememberLazyListState()
    val haptic = rememberClickHaptic()
    val copy = com.wearbuddy.nxym.presentation.rememberCopyText()

    val scope = rememberCoroutineScope()
    val rotaryFocus = remember { FocusRequester() }
    val ask = task.ask?.takeIf { task.status == TaskStatus.BLOCKED }
    val loadingEmptyHistory = state.historyLoading && state.history.isEmpty()
    val waitingForFirstMessage = state.history.isEmpty() && task.status == TaskStatus.WORKING
    val showPendingReply = state.historyBusy && !loadingEmptyHistory && !waitingForFirstMessage
    val conversationEndIndex = 1 + (if (state.historySyncFailed) 1 else 0) +
        (if (task.error != null) 1 else 0) +
        (if (loadingEmptyHistory || waitingForFirstMessage) 1 else state.history.size) +
        (if (showPendingReply) 1 else 0) + (if (ask != null) 1 else 0)
    // 列表坐标从顶部内边距后开始，末尾标记需停在悬浮按钮上方。
    val reserve = with(LocalDensity.current) { (ChatTopInset + ChatBottomInset + 4.dp).roundToPx() }
    val tolerance = with(LocalDensity.current) { 18.dp.roundToPx() }
    val atLatest by remember(listState, reserve, tolerance) {
        derivedStateOf {
            val layout = listState.layoutInfo
            val row = layout.visibleItemsInfo.firstOrNull { it.key == LATEST_MESSAGE }
            val target = (layout.viewportSize.height - reserve).coerceAtLeast(0)
            row != null && when {
                !listState.canScrollBackward -> row.offset <= target + tolerance
                else -> row.offset in (target - tolerance)..(target + tolerance)
            }
        }
    }
    val latestVisible by rememberUpdatedState(atLatest)
    var followLatest by remember { mutableStateOf(true) }
    var rotaryScrolling by remember { mutableStateOf(false) }
    var controlsVisible by rememberSaveable { mutableStateOf(true) }
    val controlsFade by animateFloatAsState(if (controlsVisible) 1f else 0f,
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(), label = "Chat controls scrim")
    var askDialogVisible by remember(ask) { mutableStateOf(ask != null) }
    var artifactsExpanded by rememberSaveable { mutableStateOf(false) }
    val scrollTracker = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y != 0f) { followLatest = false; controlsVisible = false }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && consumed.y != 0f) followLatest = latestVisible
                return Offset.Zero
            }
        }
    }
    suspend fun scrollToLatest() {
        val height = snapshotFlow { listState.layoutInfo.viewportSize.height }.first { it > 0 }
        listState.scrollToItem(conversationEndIndex, -(height - reserve).coerceAtLeast(0))
    }
    val hasConversation = state.history.isNotEmpty() || ask != null
    // 页面重新变为活跃（首次进入 / 从输入或子页面返回 / 从其它覆盖层返回）时，
    // 等列表完成布局后再把焦点交给 rotaryScrollable。只在首帧请求一次容易失败，
    // 失败后实体表冠就再也推不动列表。
    val screenActive = LocalScreenIsActive.current
    LaunchedEffect(screenActive, task.id, askDialogVisible) {
        if (!screenActive || askDialogVisible) return@LaunchedEffect
        runCatching {
            snapshotFlow { listState.layoutInfo.totalItemsCount }.first { it > 0 }
            rotaryFocus.requestFocus()
        }
    }
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }.collect { scrolling ->
            if (!scrolling && rotaryScrolling) {
                rotaryScrolling = false
                followLatest = latestVisible
            }
        }
    }
    LaunchedEffect(conversationEndIndex, state.history.lastOrNull(), ask, reserve) {
        if (hasConversation && followLatest) scrollToLatest()
    }
    val controlsGesture = Modifier.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var dragged = false
            while (true) {
                val change = awaitPointerEvent(PointerEventPass.Initial).changes
                    .firstOrNull { it.id == down.id && it.pressed } ?: break
                val drag = change.position - down.position
                if (maxOf(abs(drag.x), abs(drag.y)) > viewConfiguration.touchSlop) {
                    dragged = true
                    if (abs(drag.y) > abs(drag.x)) controlsVisible = false
                    break
                }
            }
            if (!dragged && !controlsVisible) controlsVisible = true
        }
    }

    ScreenScaffold(
        scrollState = listState,
        modifier = modifier.then(controlsGesture),
        contentPadding = PaddingValues(0.dp),
        timeText = { TimeText(backgroundColor = Color.Transparent) }
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().drawWithCache {
                // Let the scrolling content recede smoothly behind the floating controls.
                val fade = Brush.verticalGradient(
                    0f to Color.Transparent, .52f to Color.Black.copy(alpha = .69f),
                    1f to Color.Black.copy(alpha = .88f),
                    startY = size.height - ChatBottomInset.toPx(), endY = size.height
                )
                onDrawWithContent {
                    drawContent()
                    if (controlsFade > 0f) drawRect(fade, alpha = controlsFade)
                }
            }.nestedScroll(scrollTracker)
                .onPreRotaryScrollEvent { event ->
                    rotaryScrolling = true
                    followLatest = false
                    if (event.verticalScrollPixels != 0f) controlsVisible = false
                    if (event.verticalScrollPixels > 0f && listState.canScrollForward) controlsVisible = false
                    false
                }
                .requestFocusOnHierarchyActive()
                .rotaryScrollable(RotaryScrollableDefaults.behavior(listState), rotaryFocus),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            // 让消息从悬浮按钮下方滚过，末尾的操作项仍可滑到按钮上方。
            contentPadding = PaddingValues(
                start = 12.dp,
                end = 12.dp,
                top = ChatTopInset,
                bottom = ChatBottomInset
            )
        ) {
            // 状态头
            item(key = "header") {
                Column {
                TitleCard(
                    onClick = {},
                    onLongClick = { copy(task.title) },
                    onLongClickLabel = s.copyTextLabel,
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (task.status == TaskStatus.WORKING) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(Modifier.width(6.dp))
                            }
                            Text(
                                when (task.status) {
                                    TaskStatus.WORKING -> s.statusThinking
                                    else -> statusLabelOf(task.status)
                                },
                                maxLines = 1
                            )
                        }
                    },
                    subtitle = {
                        Text(
                            task.title,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                    transformation = null
                )
                if (task.status != TaskStatus.WORKING && task.status != TaskStatus.BLOCKED) {
                    FilledTonalButton(onClick = actions::retryHistory, enabled = !state.historyRefreshing,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(if (state.language == "en") "Refresh from cloud" else "刷新云端内容") },
                        secondaryLabel = { Text(if (state.language == "en") "Download the complete history again" else "重新下载完整历史") })
                }
                }
            }

            if (state.historySyncFailed) item(key = "history-sync") {
                FilledTonalButton(onClick = actions::retryHistory, modifier = Modifier.fillMaxWidth(),
                    label = { Text(if (state.selectedDeviceId.isNotBlank()) "电脑对话需要独立远程通道，当前仅可查看列表" else s.historyUnavailable) },
                    secondaryLabel = { Text(s.retry) })
            }

            task.error?.let { err ->
                item {
                    Card(
                        onClick = {},
                        modifier = Modifier.fillMaxWidth(),
                        transformation = null,
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer
                        )
                    ) {
                        Text(err, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            // 对话消息
            if (loadingEmptyHistory) {
                item {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 18.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp))
                    }
                }
            } else if (waitingForFirstMessage) {
                item {
                    Text(
                        s.statusThinking + "…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                }
            } else {
                itemsIndexed(state.history, key = { index, _ -> "message:$index" }) { index, message ->
                    MessageBubble(message, streamingPlainText = state.harmony.enabled && state.harmony.simpleStreaming &&
                        task.status == TaskStatus.WORKING && index == state.history.lastIndex,
                        readImage = { actions.readChatImage(it, task.id) })
                }
                // 追问等待云端回复
                if (showPendingReply) {
                    item {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp),
                            horizontalArrangement = Arrangement.Center
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                s.statusThinking,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
            if (ask != null) {
                item(key = "ask") {
                    FilledTonalButton(
                        onClick = { askDialogVisible = true },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(if (ask.permission) s.askPermission else s.askPrompt) },
                        transformation = null
                    )
                }
            }
            // 跳到最新消息时，让后续操作留在屏幕下方，避免与悬浮按钮重叠。
            item(key = LATEST_MESSAGE) { Spacer(Modifier.height(ChatBottomInset)) }

            // 停止 / 重试
            item(key = "actions") {
                when (task.status) {
                    TaskStatus.WORKING, TaskStatus.BLOCKED -> {
                        FilledTonalButton(
                            onClick = {
                                haptic()
                                actions.stopActiveTask()
                            },
                            modifier = Modifier.fillMaxWidth(),
                            transformation = null,
                            colors = androidx.wear.compose.material3.ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer
                            )
                        ) {
                            Icon(
                                Icons.Rounded.Stop,
                                contentDescription = null,
                                modifier = Modifier.size(ButtonDefaults.IconSize)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(s.stop, maxLines = 1)
                        }
                    }

                    TaskStatus.FAILED -> {
                        Button(
                            onClick = {
                                haptic()
                                actions.retryActiveTask()
                            },
                            modifier = Modifier.fillMaxWidth(),
                            transformation = null
                        ) {
                            Text(s.retry, maxLines = 1)
                        }
                    }

                    else -> Unit
                }
            }

            val artifactFiles = task.result?.files.orEmpty()
            if (artifactFiles.isNotEmpty()) {
                item(key = "artifacts-header") {
                    FilledTonalButton(
                        onClick = {
                            haptic()
                            artifactsExpanded = !artifactsExpanded
                            if (artifactsExpanded) followLatest = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                        transformation = null
                    ) {
                        Icon(Icons.Rounded.Folder, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(s.cloudArtifacts + " · " + artifactFiles.size, modifier = Modifier.weight(1f))
                        Icon(if (artifactsExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                }
                if (artifactsExpanded) {
                    items(artifactFiles, key = { "artifact:" + it.uri }) { file ->
                        ArtifactRow(actions, task.id, file,
                            state.artifactPreviews[com.wearbuddy.nxym.vm.artifactPreviewKey(task.id, file.uri)],
                            Modifier.fillMaxWidth())
                    }
                }
            }
            item(key = "browse-workspace") {
                FilledTonalButton(
                    onClick = {
                        haptic()
                        actions.openWorkspaceBrowser()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    transformation = null
                ) {
                    Icon(
                        Icons.Rounded.FolderOpen,
                        contentDescription = null,
                        modifier = Modifier.size(ButtonDefaults.IconSize)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(s.browseWorkspace, maxLines = 1)
                }
            }
            item(key = "bottom") { Spacer(Modifier.height(1.dp)) }
        }
        AnimatedVisibility(
            visible = controlsVisible,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec()) { it },
            exit = slideOutVertically(animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec()) { it }
        ) {
            InputBar(
                onJumpToLatest = {
                    followLatest = true
                    scope.launch { scrollToLatest() }
                },
                atLatest = atLatest || !hasConversation,
                onModelClick = actions::openModelPicker,
                onOpenInput = { actions.openCompose(task.id) },
                modifier = Modifier.padding(bottom = ChatControlsBottomInset),
                enabled = !state.busy && !(state.selectedDeviceId.isNotBlank() && state.historySyncFailed) &&
                    (task.status != TaskStatus.WORKING || state.history.isNotEmpty())
            )
        }
    }
    if (ask != null) {
        key(ask) {
            AskDialog(ask, askDialogVisible, state.busy, onDismiss = { askDialogVisible = false }) { picks ->
                actions.answerAsk(ask, picks)
            }
        }
    }
}

@Composable
internal fun NewChatScreen(actions: AppViewModel, modifier: Modifier = Modifier) {
    val state by actions.ui.collectAsScreenState()
    val s = LocalStrings.current
    if (state.modelsLoading) {
        ChatLoading(s.creatingChat, modifier)
        return
    }
    ScreenScaffold(
        scrollState = androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState(),
        modifier = modifier, contentPadding = PaddingValues(0.dp)
    ) { _ ->
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    ListHeader { Text(s.newChat) }
                    Text(s.startChat, style = MaterialTheme.typography.bodySmall)
                }
            }
            InputBar(
                onModelClick = actions::openModelPicker,
                onOpenInput = { actions.openCompose(null) },
                modifier = Modifier.padding(bottom = ChatControlsBottomInset),
                enabled = !state.busy
            )
        }
    }
}
