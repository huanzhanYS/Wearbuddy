package com.wearbuddy.nxym.presentation.screens

import com.wearbuddy.nxym.presentation.collectAsScreenState

import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.shape.RoundedCornerShape
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import com.wearbuddy.nxym.presentation.AttachmentStrip
import com.wearbuddy.nxym.presentation.FilePickerActivity
import com.wearbuddy.nxym.data.Artifact
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.EdgeButtonSize
import androidx.wear.compose.material3.Card
import com.wearbuddy.nxym.presentation.AdaptiveCircularProgressIndicator as CircularProgressIndicator
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import com.wearbuddy.nxym.presentation.plus
import com.wearbuddy.nxym.presentation.LocalStrings
import com.wearbuddy.nxym.presentation.rememberClickHaptic
import com.wearbuddy.nxym.vm.AppViewModel
import com.wearbuddy.nxym.vm.PendingAttachment

/**
 * 「发消息」输入页：文本 + 附件（图片 / 文件）一并发送。
 * 图片、文件、粘贴位于消息框上方，待发送的附件支持横向滑动、预览与移除。
 * 底部贴合屏幕的发送按钮把文字与已选附件一起送出。taskId=null 新建任务，否则追问。
 */
@Composable
fun ComposeScreen(
    actions: AppViewModel,
    taskId: String?,
    modifier: Modifier = Modifier
) {
    val s = LocalStrings.current
    val state by actions.ui.collectAsScreenState()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val haptic = rememberClickHaptic()
    val listState = rememberTransformingLazyColumnState()
    val messageFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    val text = if (taskId == null) state.draft else state.replyDraft
    val setText = if (taskId == null) actions::setDraft else actions::setReplyDraft
    var pickerOpen by rememberSaveable { mutableStateOf(false) }
    var attachments by rememberSaveable(taskId, stateSaver = listSaver(
        save = { list: List<PendingAttachment> -> list.flatMap { listOf(it.name, it.uri, it.mimeType) } },
        restore = { list -> list.chunked(3).map { PendingAttachment(it[0], it[1], it[2]) } }
    )) { mutableStateOf(emptyList<PendingAttachment>()) }
    val reduceMotion = androidx.wear.compose.foundation.LocalReduceMotion.current
    LaunchedEffect(attachments.size) {
        if (attachments.isNotEmpty()) {
            if (reduceMotion) listState.scrollToItem(3) else listState.animateScrollToItem(3)
        }
    }

    fun addAttachment(uri: Uri, fallbackMime: String) {
        val resolver = context.contentResolver
        val localFile = if (uri.scheme == "file") uri.path?.let { java.io.File(it) } else null
        val mime = if (localFile != null) android.webkit.MimeTypeMap.getSingleton()
            .getMimeTypeFromExtension(localFile.extension.lowercase()) ?: "application/octet-stream"
            else resolver.getType(uri) ?: fallbackMime
        val name = localFile?.name ?: resolver.query(uri, null, null, null, null)?.use { c ->
            val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && c.moveToFirst()) c.getString(idx) else null
        } ?: uri.lastPathSegment ?: "file"
        attachments = attachments.filterNot { it.uri == uri.toString() } + PendingAttachment(name, uri.toString(), mime)
    }

    val imageLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        pickerOpen = false
        if (result.resultCode == Activity.RESULT_OK) result.data?.let { data ->
            val clip = data.clipData
            if (clip != null) {
                repeat(clip.itemCount) { i -> clip.getItemAt(i).uri?.let { addAttachment(it, "image/*") } }
            } else data.data?.let { addAttachment(it, "image/*") }
        }
    }
    val fileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        pickerOpen = false
        if (result.resultCode == Activity.RESULT_OK) result.data?.data?.let { addAttachment(it, "application/octet-stream") }
    }

    if (state.busy) {
        ChatLoading(s.sendingMessage, modifier, expressive = false)
        return
    }

    ScreenScaffold(
        scrollState = listState,
        modifier = modifier,
        contentPadding = PaddingValues(0.dp),
        edgeButton = {
            EdgeButton(
                buttonSize = EdgeButtonSize.Small,
                onClick = {
                    haptic()
                    keyboard?.hide()
                    actions.submitCompose(taskId, text, attachments)
                },
                enabled = !state.busy && (text.isNotBlank() || attachments.isNotEmpty())
            ) {
                Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(s.send, maxLines = 1)
            }
        }
    ) { padding ->
        TransformingLazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = padding + PaddingValues(
                start = 12.dp,
                end = 12.dp,
                top = 24.dp,
                bottom = 0.dp
            )
        ) {
            item {
                Text(s.composeTitle, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
            }

            item(key = "attachment-actions") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    ComposeTool(if (state.language == "zh") "文件" else "File", Icons.Rounded.AttachFile, Modifier.weight(1f)) {
                        if (!pickerOpen) {
                            pickerOpen = true
                            haptic()
                            fileLauncher.launch(Intent(context, FilePickerActivity::class.java).setType("*/*"))
                        }
                    }
                    ComposeTool(s.imageLabel, Icons.Rounded.AddPhotoAlternate, Modifier.weight(1f)) {
                        if (pickerOpen) return@ComposeTool
                        pickerOpen = true
                        haptic()
                        imageLauncher.launch(Intent(context, FilePickerActivity::class.java)
                            .setType("image/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true))
                    }
                    ComposeTool(s.paste, Icons.Rounded.ContentPaste, Modifier.weight(1f)) {
                        haptic()
                        val clip = clipboard.getText()?.toString().orEmpty()
                        if (clip.isNotEmpty()) setText(text + clip)
                    }
                }
            }

            // 文本输入
            item {
                Card(
                    onClick = { messageFocus.requestFocus(); keyboard?.show() },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(28.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
                ) {
                    Text(
                        s.messageLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(4.dp))
                    Box(Modifier.fillMaxWidth()) {
                        if (text.isEmpty()) {
                            Text(
                                s.messageHint,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        BasicTextField(
                            value = text,
                            onValueChange = setText,
                            minLines = 3,
                            maxLines = 5,
                            textStyle = TextStyle(
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 16.sp
                            ),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier.fillMaxWidth().focusRequester(messageFocus)
                        )
                    }
                }
            }

            if (attachments.isNotEmpty()) item(key = "attachments") {
                AttachmentStrip(
                    attachments.map { Artifact(it.name, it.uri, it.mimeType) },
                    onRemove = { file -> attachments = attachments.filterNot { it.uri == file.uri } }
                )
            }
        }
    }
}

@Composable
@OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
internal fun ChatLoading(label: String, modifier: Modifier = Modifier, expressive: Boolean = true) {
    ScreenScaffold(scrollState = rememberTransformingLazyColumnState(), modifier = modifier,
        contentPadding = PaddingValues(0.dp)) { _ ->
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (expressive) androidx.compose.material3.LoadingIndicator(
                    modifier = Modifier.size(52.dp), color = MaterialTheme.colorScheme.primary
                ) else CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Text(label, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun ComposeTool(label: String, icon: ImageVector, modifier: Modifier, onClick: () -> Unit) {
    FilledTonalButton(
        onClick = onClick, modifier = modifier.height(48.dp),
        contentPadding = PaddingValues(horizontal = 2.dp), shape = RoundedCornerShape(17.dp)
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(17.dp))
            Text(label, maxLines = 1, style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
        }
    }
}
