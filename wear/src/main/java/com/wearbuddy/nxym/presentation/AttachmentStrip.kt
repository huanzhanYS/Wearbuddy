package com.wearbuddy.nxym.presentation

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.wear.compose.material3.*
import com.wearbuddy.nxym.data.Artifact
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream

/** Only drafts reference the local content resolver. Sent files always use the conversation reader. */
@Composable
internal fun AttachmentStrip(
    files: List<Artifact>,
    readImage: (suspend (Artifact) -> ByteArray)? = null,
    onRemove: ((Artifact) -> Unit)? = null
) {
    val s = LocalStrings.current
    val haptic = rememberClickHaptic()
    var armed by remember(files) { mutableStateOf<String?>(null) }
    var preview by remember { mutableStateOf<Artifact?>(null) }
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        contentPadding = PaddingValues(horizontal = 4.dp)
    ) {
        items(files, key = { it.uri }) { file ->
            val image = file.mimeType?.startsWith("image/") == true ||
                file.name.substringAfterLast('.').lowercase() in setOf("png", "jpeg", "jpg", "webp", "gif", "heic", "bmp")
            val resolver = LocalContext.current.contentResolver
            val bitmap by produceState<ImageBitmap?>(null, file.uri, image) {
                if (!image) return@produceState
                value = withContext(Dispatchers.IO) {
                    try {
                        when {
                            onRemove != null -> decodeWatchImage { resolver.openInputStream(Uri.parse(file.uri)) }
                            readImage != null -> {
                                val data = readImage(file)
                                decodeWatchImage { data.inputStream() }
                            }
                            else -> null
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                }
            }
            if (preview == file) {
                AttachmentPreview(file, bitmap, onClose = { preview = null })
            }
            val selected = armed == file.uri
            val shape = RoundedCornerShape(15.dp)
            val red = Color(0xFFFF666A)
            Box(
                modifier = Modifier.height(62.dp).width(if (image) 66.dp else 104.dp)
                    .clip(shape).background(MaterialTheme.colorScheme.surfaceContainer)
                    .then(if (selected) Modifier.border(2.dp, red, shape) else Modifier)
                    .semantics { contentDescription = file.name }
                    .combinedClickable(
                        onClick = {
                            haptic()
                            when {
                                selected -> { armed = null; onRemove?.invoke(file) }
                                armed != null -> armed = null
                                else -> preview = file
                            }
                        },
                        onLongClickLabel = s.deleteProject,
                        onLongClick = onRemove?.let { { haptic(); armed = if (selected) null else file.uri } }
                    ),
                contentAlignment = Alignment.Center
            ) {
                val loaded = bitmap
                if (loaded != null) {
                    Image(loaded, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                } else {
                    Column(Modifier.padding(horizontal = 5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.AutoMirrored.Rounded.InsertDriveFile, null, Modifier.size(18.dp), tint = Color(0xFFEAC477))
                        Text(file.name, style = MaterialTheme.typography.labelSmall,
                            maxLines = 2, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (selected) {
                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .7f)), contentAlignment = Alignment.Center) {
                        Text(s.deleteProject, color = red, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun AttachmentPreview(file: Artifact, bitmap: ImageBitmap?, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            if (bitmap != null) {
                Image(bitmap, file.name, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            } else {
                Text(file.name, modifier = Modifier.padding(horizontal = 24.dp, vertical = 54.dp),
                    textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
            }
            FilledTonalIconButton(
                onClick = onClose,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp).size(42.dp).clip(CircleShape)
            ) { Icon(Icons.Rounded.Close, LocalStrings.current.back) }
        }
    }
}

internal fun decodeWatchImage(maxPixels: Int = 640, open: () -> InputStream?): ImageBitmap? {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    open()?.use { BitmapFactory.decodeStream(it, null, options) }
    if (options.outWidth <= 0 || options.outHeight <= 0) return null
    options.inJustDecodeBounds = false
    options.inSampleSize = 1
    while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > maxPixels) {
        options.inSampleSize *= 2
    }
    return open()?.use { BitmapFactory.decodeStream(it, null, options)?.asImageBitmap() }
}
