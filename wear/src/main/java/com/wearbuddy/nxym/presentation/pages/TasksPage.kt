package com.wearbuddy.nxym.presentation.pages

import com.wearbuddy.nxym.presentation.collectAsScreenState

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Share
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.SwipeToDismissValue
import androidx.wear.compose.foundation.edgeSwipeToDismiss
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.foundation.rememberSwipeToDismissBoxState
import androidx.wear.compose.material3.AlertDialog
import androidx.wear.compose.material3.AlertDialogDefaults
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import com.wearbuddy.nxym.presentation.AdaptiveCircularProgressIndicator as CircularProgressIndicator
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.SwipeToDismissBox
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TitleCard
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import com.wearbuddy.nxym.data.Task
import com.wearbuddy.nxym.data.TaskStatus
import com.wearbuddy.nxym.presentation.BackEdgeButton
import com.wearbuddy.nxym.presentation.LocalStrings
import com.wearbuddy.nxym.presentation.StatusBadge
import com.wearbuddy.nxym.presentation.plus
import com.wearbuddy.nxym.presentation.rememberClickHaptic
import com.wearbuddy.nxym.presentation.rememberCopyText
import com.wearbuddy.nxym.presentation.screens.rememberWearTextInput
import com.wearbuddy.nxym.vm.AppViewModel
import com.wearbuddy.nxym.vm.UiState

@Composable
fun TasksPage(actions: AppViewModel, modifier: Modifier = Modifier) {
    val state by actions.ui.collectAsScreenState()
    val context = LocalContext.current
    val s = LocalStrings.current
    var selectedTaskId by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmDeleteId by remember { mutableStateOf<String?>(null) }

    val selectedTask = state.tasks.firstOrNull { it.id == selectedTaskId }
    LaunchedEffect(state.tasks, selectedTaskId) {
        if (selectedTaskId != null && selectedTask == null) selectedTaskId = null
    }

    val renameInput = rememberWearTextInput(
        title = s.renameSessionLabel,
        onUnavailable = {}
    ) { newTitle ->
        selectedTask?.let { task ->
            actions.renameSession(task.id, newTitle)
            selectedTaskId = null
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        ConversationList(
            state = state,
            onChooseComputer = actions::openComputerPicker,
            onNew = actions::openNewChat,
            onOpen = actions::openTask,
            onLongPressTask = { task -> selectedTaskId = task.id }
        )

        selectedTask?.let { target ->
            val dismissState = rememberSwipeToDismissBoxState()
            LaunchedEffect(target.id, dismissState.currentValue) {
                if (dismissState.currentValue == SwipeToDismissValue.Dismissed) {
                    selectedTaskId = null
                }
            }
            BackHandler { selectedTaskId = null }
            SwipeToDismissBox(state = dismissState, userSwipeEnabled = true) { isBackground ->
                if (isBackground) return@SwipeToDismissBox
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                        .edgeSwipeToDismiss(dismissState)
                ) {
                    SessionCapsuleMenu(
                        task = target,
                        pinned = target.id in state.pinnedIds,
                        busy = state.busy,
                        onTogglePin = {
                            actions.toggleSessionPin(target.id)
                            selectedTaskId = null
                        },
                        onShare = {
                            actions.shareTask(target) { payload ->
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(ClipData.newPlainText(target.title, payload))
                                actions.showToast(s.shareCopied)
                                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_SUBJECT, target.title)
                                    putExtra(Intent.EXTRA_TEXT, payload)
                                }
                                runCatching {
                                    context.startActivity(
                                        Intent.createChooser(sendIntent, s.shareSession)
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                }
                                selectedTaskId = null
                            }
                        },
                        onRename = renameInput,
                        onArchive = {
                            actions.archiveTask(target.id)
                            selectedTaskId = null
                        },
                        onDelete = {
                            confirmDeleteId = target.id
                            selectedTaskId = null
                        },
                        onBack = { selectedTaskId = null }
                    )
                }
            }
        }
    }

    confirmDeleteId?.let { deleteId ->
        AlertDialog(
            visible = true,
            onDismissRequest = { confirmDeleteId = null },
            confirmButton = {
                AlertDialogDefaults.ConfirmButton(onClick = {
                    confirmDeleteId = null
                    actions.deleteTask(deleteId)
                })
            },
            title = { Text(s.confirmDeleteSession) }
        )
    }
}

@Composable
internal fun ConversationList(
    state: UiState,
    onChooseComputer: () -> Unit = {},
    onNew: () -> Unit,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
    onLongPressTask: ((Task) -> Unit)? = null
) {
    val s = LocalStrings.current
    val list = rememberTransformingLazyColumnState()
    val transformation = rememberTransformationSpec()
    val haptic = rememberClickHaptic()
    val sortedTasks = remember(state.tasks, state.pinnedIds) {
        if (state.pinnedIds.isEmpty()) state.tasks
        else state.tasks.sortedByDescending { it.id in state.pinnedIds }
    }

    ScreenScaffold(scrollState = list, modifier = modifier, contentPadding = PaddingValues(0.dp)) { padding ->
        TransformingLazyColumn(
            state = list,
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = padding + PaddingValues(start = 12.dp, end = 12.dp, top = 26.dp, bottom = 40.dp)
        ) {
            item(key = "computer") {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    FilledTonalButton(
                        onClick = { haptic(); onChooseComputer() },
                        modifier = Modifier.widthIn(max = (LocalConfiguration.current.screenWidthDp * .76f).dp).height(30.dp),
                        shape = CircleShape,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                            contentColor = Color.White),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 3.dp)
                    ) {
                        Text(state.selectedDeviceName.ifBlank { if (state.language == "zh") "云电脑" else "Cloud" },
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            item(key = "new") {
                Button(
                    onClick = { haptic(); onNew() },
                    modifier = Modifier.fillMaxWidth().transformedHeight(this, transformation),
                    transformation = SurfaceTransformation(transformation),
                    colors = ButtonDefaults.buttonColors(),
                    icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                    label = { Text(s.newChat) },
                    secondaryLabel = {
                        Text(
                            if (state.loggedIn) state.modelLabel else s.connectFirst,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )
            }
            if (state.hasDraftChat) item(key = "draft") {
                FilledTonalButton(
                    onClick = onNew,
                    modifier = Modifier.fillMaxWidth().transformedHeight(this, transformation),
                    transformation = SurfaceTransformation(transformation),
                    label = { Text(s.newChat) },
                    secondaryLabel = { Text(s.startChat) }
                )
            }
            if (!state.hasDraftChat && sortedTasks.isEmpty()) item(key = "empty") {
                TitleCard(
                    onClick = { haptic(); onNew() },
                    modifier = Modifier.fillMaxWidth().transformedHeight(this, transformation),
                    transformation = SurfaceTransformation(transformation),
                    contentPadding = PaddingValues(horizontal = 17.dp, vertical = 12.dp),
                    title = { Text(s.emptyTasks) }
                ) {
                    Text(s.emptyChatHint, style = MaterialTheme.typography.bodySmall)
                }
            }
            items(sortedTasks, key = { "chat:${it.id}" }) { task ->
                TaskCard(
                    task = task,
                    pinned = task.id in state.pinnedIds,
                    modifier = Modifier.fillMaxWidth().transformedHeight(this, transformation),
                    transformation = SurfaceTransformation(transformation),
                    onLongClick = onLongPressTask?.let { callback ->
                        {
                            haptic()
                            callback(task)
                        }
                    },
                    onClick = {
                        haptic()
                        onOpen(task.id)
                    }
                )
            }
            if (state.loggedIn && !state.connected) state.cloudError?.let { error ->
                item { Text(error, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}

/** 会话长按弹出的胶囊操作菜单：置顶 / 分享 / 重命名 / 归档 / 复制 / 删除。 */
@Composable
private fun SessionCapsuleMenu(
    task: Task,
    pinned: Boolean,
    busy: Boolean,
    onTogglePin: () -> Unit,
    onShare: () -> Unit,
    onRename: () -> Unit,
    onArchive: () -> Unit,
    onDelete: () -> Unit,
    onBack: () -> Unit
) {
    val s = LocalStrings.current
    val copy = rememberCopyText()
    val listState = rememberTransformingLazyColumnState()
    val transformation = rememberTransformationSpec()

    ScreenScaffold(
        scrollState = listState,
        contentPadding = PaddingValues(0.dp),
        edgeButton = { BackEdgeButton(onBack) }
    ) { padding ->
        TransformingLazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = padding + PaddingValues(start = 14.dp, end = 14.dp, top = 26.dp, bottom = 8.dp)
        ) {
            item(key = "title") {
                ListHeader(modifier = Modifier.fillMaxWidth().transformedHeight(this, transformation), transformation = SurfaceTransformation(transformation)) {
                    Text(task.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            item(key = "pin") {
                CapsuleMenuAction(
                    modifier = Modifier.transformedHeight(this, transformation),
                    transformation = SurfaceTransformation(transformation),
                    icon = Icons.Rounded.PushPin,
                    label = if (pinned) s.unpinSession else s.pinSession,
                    enabled = !busy,
                    onClick = onTogglePin
                )
            }
            item(key = "share") {
                CapsuleMenuAction(
                    modifier = Modifier.transformedHeight(this, transformation),
                    transformation = SurfaceTransformation(transformation),
                    icon = Icons.Rounded.Share,
                    label = s.shareSession,
                    enabled = !busy,
                    onClick = onShare
                )
            }
            item(key = "rename") {
                CapsuleMenuAction(
                    modifier = Modifier.transformedHeight(this, transformation),
                    transformation = SurfaceTransformation(transformation),
                    icon = Icons.Rounded.Edit,
                    label = s.renameSessionLabel,
                    enabled = !busy,
                    onClick = onRename
                )
            }
            item(key = "archive") {
                CapsuleMenuAction(
                    modifier = Modifier.transformedHeight(this, transformation),
                    transformation = SurfaceTransformation(transformation),
                    icon = Icons.Rounded.Archive,
                    label = s.archiveSession,
                    enabled = !busy,
                    onClick = onArchive
                )
            }
            item(key = "copy") {
                CapsuleMenuAction(
                    modifier = Modifier.transformedHeight(this, transformation),
                    transformation = SurfaceTransformation(transformation),
                    icon = Icons.Rounded.ContentCopy,
                    label = s.copyTextLabel,
                    enabled = true,
                    onClick = {
                        copy(task.title)
                        onBack()
                    }
                )
            }
            item(key = "delete") {
                CapsuleMenuAction(
                    modifier = Modifier.transformedHeight(this, transformation),
                    transformation = SurfaceTransformation(transformation),
                    icon = Icons.Rounded.Delete,
                    label = s.deleteSession,
                    enabled = !busy,
                    destructive = true,
                    onClick = onDelete
                )
            }
        }
    }
}

@Composable
private fun CapsuleMenuAction(
    modifier: Modifier = Modifier,
    transformation: SurfaceTransformation? = null,
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    destructive: Boolean = false,
    onClick: () -> Unit
) {
    val haptic = rememberClickHaptic()
    val colors = if (destructive) {
        ButtonDefaults.filledTonalButtonColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer
        )
    } else {
        ButtonDefaults.filledTonalButtonColors()
    }
    FilledTonalButton(
        onClick = { haptic(); onClick() },
        enabled = enabled,
        shape = CircleShape,
        colors = colors,
        modifier = modifier.fillMaxWidth(),
        transformation = transformation
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** 任务卡片：标题 + 状态徽标；长按弹出胶囊操作菜单（独立测试时回退复制标题）。 */
@Composable
internal fun TaskCard(
    task: Task,
    transformation: SurfaceTransformation? = null,
    modifier: Modifier = Modifier,
    pinned: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    val copy = rememberCopyText()
    val s = LocalStrings.current
    FilledTonalButton(
        onClick = onClick,
        onLongClick = onLongClick ?: { copy(task.title) },
        onLongClickLabel = if (onLongClick != null) s.sessionsTitle else s.copyTextLabel,
        modifier = modifier.heightIn(min = 48.dp),
        transformation = transformation,
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (task.status == TaskStatus.WORKING) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp
                )
                Spacer(Modifier.size(8.dp))
            } else if (pinned) {
                Icon(
                    Icons.Rounded.PushPin,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.size(6.dp))
            }
            Text(
                task.title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.size(8.dp))
            StatusBadge(task.status)
        }
    }
}
