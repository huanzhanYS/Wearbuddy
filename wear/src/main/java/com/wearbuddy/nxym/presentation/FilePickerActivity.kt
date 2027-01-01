package com.wearbuddy.nxym.presentation

import com.wearbuddy.nxym.presentation.AdaptiveCircularProgressIndicator as CircularProgressIndicator

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import android.webkit.MimeTypeMap
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.wear.compose.foundation.edgeSwipeToDismiss
import androidx.wear.compose.foundation.lazy.*
import androidx.wear.compose.foundation.rememberSwipeToDismissBoxState
import androidx.wear.compose.foundation.SwipeToDismissValue
import androidx.wear.compose.material3.*
import androidx.wear.compose.material3.lazy.ResponsiveTransformationSpec
import androidx.wear.compose.material3.lazy.TransformationVariableSpec
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import com.wearbuddy.nxym.data.CloudSettings
import com.wearbuddy.nxym.data.ShizukuAccess
import com.wearbuddy.nxym.presentation.theme.WearbuddyTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Browses the watch's primary shared storage even without a system document provider. */
class FilePickerActivity : ComponentActivity() {
    private var revision by mutableIntStateOf(0)

    override fun onResume() {
        super.onResume()
        revision++ // Also picks up grants made with AppOps while the picker was in the background.
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val settings = CloudSettings(this)
        val imagesOnly = intent.type == "image/*"
        val allowMultiple = imagesOnly && intent.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false)
        setContent {
            WearbuddyTheme(themeColor = settings.themeColor, fontScale = settings.fontScale,
                reduceMotion = com.wearbuddy.nxym.data.HarmonySettings(this).read().motionReduced ||
                    androidx.wear.compose.foundation.LocalReduceMotion.current) {
                CompositionLocalProvider(
                    LocalStrings provides stringsOf(settings.language),
                    LocalHapticsEnabled provides settings.hapticsEnabled
                ) {
                    AppScaffold {
                        LocalFilePicker(imagesOnly, allowMultiple, settings.language == "zh", revision, onCancel = ::finish) { uris ->
                            val result = Intent().setData(uris.first()).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            if (uris.size > 1) {
                                result.clipData = ClipData.newRawUri(null, uris.first()).apply {
                                    uris.drop(1).forEach { addItem(ClipData.Item(it)) }
                                }
                            }
                            setResult(Activity.RESULT_OK, result)
                            finish()
                        }
                    }
                }
            }
        }
    }
}

private fun hasStorageAccess(context: Context): Boolean = if (Build.VERSION.SDK_INT >= 30) {
    // This is Android's effective MANAGE_EXTERNAL_STORAGE AppOp, including shell-granted access.
    Environment.isExternalStorageManager()
} else {
    context.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
}

private fun imagePermissions(): Array<String> = when {
    Build.VERSION.SDK_INT >= 34 -> arrayOf(
        Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
    )
    Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
    else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
}

private fun hasPickerAccess(context: Context, imagesOnly: Boolean): Boolean =
    hasStorageAccess(context) || (imagesOnly && imagePermissions().any {
        context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
    })

private data class PickerEntry(
    val file: File,
    val label: String,
    val directory: Boolean,
    /** 非空表示由 Shizuku shell 列出，需要用 shell 读取。 */
    val shellPath: String? = null
)
private data class PickerImage(val uri: Uri, val label: String)
private data class FolderListing(
    val entries: List<PickerEntry>,
    val unreadable: Boolean,
    val photos: List<List<PickerImage>>
)

private fun readableUri(context: Context, file: File): Uri? = runCatching {
    if (!file.isFile || !file.canRead()) return null
    FileProvider.getUriForFile(context, "${context.packageName}.files", file)
}.getOrNull()

private fun indexedImages(context: Context): List<PickerImage> = runCatching {
    val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    val id = MediaStore.Images.Media._ID
    val name = MediaStore.Images.Media.DISPLAY_NAME
    context.contentResolver.query(collection, arrayOf(id, name), null, null,
        "${MediaStore.Images.Media.DATE_ADDED} DESC, $id DESC")?.use { cursor ->
        buildList {
            while (cursor.moveToNext()) {
                val uri = ContentUris.withAppendedId(collection, cursor.getLong(0))
                add(PickerImage(uri, cursor.getString(1) ?: uri.toString()))
            }
        }
    }.orEmpty()
}.getOrDefault(emptyList())

private fun gallery(context: Context): FolderListing {
    val photos = indexedImages(context).toMutableList()
    // Some watches never index the camera roll. Show readable images as tiles there too.
    val roots = mutableListOf(File(context.filesDir, "artifacts"))
    context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)?.let(roots::add)
    if (photos.isEmpty()) {
        val shared = Environment.getExternalStorageDirectory()
        for (name in listOf(Environment.DIRECTORY_PICTURES, Environment.DIRECTORY_DCIM, Environment.DIRECTORY_DOWNLOADS)) {
            roots.add(File(shared, name))
        }
    }
    val mime = MimeTypeMap.getSingleton()
    photos += roots.asSequence().filter { it.isDirectory }
        .flatMap { it.walkTopDown().maxDepth(6) }
        .filter { it.isFile && mime.getMimeTypeFromExtension(it.extension.lowercase())?.startsWith("image/") == true }
        .sortedByDescending { it.lastModified() }
        .mapNotNull { file -> readableUri(context, file)?.let { PickerImage(it, file.name) } }
    return FolderListing(emptyList(), unreadable = false, photos = photos.chunked(2))
}

private val pickerRowTransformation = ResponsiveTransformationSpec.smallScreen(
    minTransitionAreaHeightFraction = 0.50f,
    maxTransitionAreaHeightFraction = 0.58f,
    containerAlpha = TransformationVariableSpec(0.85f),
    contentAlpha = TransformationVariableSpec(0.9f),
    scale = TransformationVariableSpec(0.56f)
)

@Suppress("DEPRECATION")
private fun listFolder(context: Context, folder: File?, zh: Boolean, shell: Boolean = false): FolderListing {
    if (shell) {
        val base = folder?.absolutePath ?: "/sdcard"
        val entries = ShizukuAccess.list(base)?.map { entry ->
            PickerEntry(
                File(base, entry.name), entry.name, entry.directory,
                base.trimEnd('/') + "/" + entry.name
            )
        } ?: return FolderListing(emptyList(), unreadable = true, photos = emptyList())
        return FolderListing(entries, unreadable = false, photos = emptyList())
    }
    val shared = Environment.getExternalStorageDirectory()
    val entries = mutableListOf<PickerEntry>()
    if (folder == null) {
        context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)?.takeIf { it.isDirectory }?.let {
            entries += PickerEntry(it, if (zh) "应用下载" else "App downloads", true)
        }
    }
    val children = try { (folder ?: shared).listFiles() } catch (_: SecurityException) { null }
    // Some scoped-storage implementations allow access to known public locations but not root listing.
    val files = children?.asList() ?: if (folder == null) {
        listOf(Environment.DIRECTORY_DOWNLOADS, Environment.DIRECTORY_DOCUMENTS,
            Environment.DIRECTORY_PICTURES, Environment.DIRECTORY_DCIM)
            .map { File(shared, it) }.filter { it.isDirectory }
    } else emptyList()
    entries += files.map { file ->
        PickerEntry(file, file.name, file.isDirectory)
    }.sortedWith(compareBy<PickerEntry> { !it.directory }.thenBy { it.label.lowercase() }.thenBy { it.label })
    if (folder == null) {
        val artifacts = File(context.filesDir, "artifacts")
        if (artifacts.isDirectory || artifacts.mkdirs()) {
            entries += PickerEntry(artifacts, if (zh) "应用内产物" else "App artifacts", true)
        }
    }
    return FolderListing(entries, unreadable = children == null, photos = emptyList())
}

@Composable
private fun LocalFilePicker(
    imagesOnly: Boolean, allowMultiple: Boolean, zh: Boolean, revision: Int,
    onCancel: () -> Unit, onSelect: (List<Uri>) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var path by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var selection by rememberSaveable { mutableStateOf(arrayListOf<Uri>()) }
    val folder = path.lastOrNull()?.let(::File)
    var reload by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    var settingsUnavailable by rememberSaveable { mutableStateOf(false) }
    var requested by rememberSaveable { mutableStateOf(false) }
    val granted = remember(revision, reload) { hasPickerAccess(context, imagesOnly) }
    var shellMode by rememberSaveable { mutableStateOf(false) }
    val shizukuInstalled = remember(revision) { ShizukuAccess.isInstalled(context) }
    val shizukuRunning = remember(revision, reload, shizukuInstalled) { shizukuInstalled && ShizukuAccess.isRunning() }
    var shizukuGranted by remember(revision, reload, shizukuRunning) {
        mutableStateOf(shizukuRunning && ShizukuAccess.hasPermission())
    }
    var shizukuAsked by remember { mutableStateOf(false) }
    val state = key(folder, shellMode) { rememberTransformingLazyColumnState() }
    val transformation = rememberTransformationSpec(pickerRowTransformation)
    val swipe = key(folder) { rememberSwipeToDismissBoxState() }
    val haptic = rememberClickHaptic()
    val neutralColors = ButtonDefaults.buttonColors(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = Color.White,
        iconColor = Color(0xFFEAC477)
    )
    fun accessResult() {
        if (hasPickerAccess(context, imagesOnly)) reload++ else onCancel()
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { accessResult() }
    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { accessResult() }
    val listing by key(folder, revision, reload, settingsUnavailable, shellMode) {
        produceState<FolderListing?>(null) {
            if (shellMode) {
                value = withContext(Dispatchers.IO) { listFolder(context, folder, zh, shell = true) }
            } else if (granted || settingsUnavailable) {
                value = withContext(Dispatchers.IO) {
                    if (imagesOnly) gallery(context) else listFolder(context, folder, zh)
                }
            }
        }
    }
    fun useShizuku(grantedNow: Boolean) {
        shizukuGranted = grantedNow
        if (grantedNow) {
            error = null
            shellMode = true
            path = arrayListOf("/sdcard")
        }
    }
    // 打开文件选择器（上传入口）时先尝试申请 Shizuku 权限，每次界面只请求一次。
    LaunchedEffect(shizukuRunning, shizukuGranted) {
        if (!imagesOnly && shizukuRunning && !shizukuGranted && !shizukuAsked) {
            shizukuAsked = true
            ShizukuAccess.requestPermission(::useShizuku)
        }
    }
    fun goBack() {
        when {
            path.isNotEmpty() -> path = ArrayList(path.dropLast(1))
            else -> onCancel()
        }
        error = null
    }
    fun toggle(uri: Uri) {
        haptic()
        selection = ArrayList(if (uri in selection) selection - uri else selection + uri)
    }
    // Returning from system settings also resumes the activity. Only launch once per visit.
    LaunchedEffect(Unit) {
        if (granted || requested) return@LaunchedEffect
        requested = true
        if (imagesOnly || Build.VERSION.SDK_INT < 30) {
            permission.launch(imagePermissions())
            return@LaunchedEffect
        }
        val intents = listOf(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            Uri.fromParts("package", context.packageName, null)), Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
        for (intent in intents) {
            try {
                settings.launch(intent)
                return@LaunchedEffect
            } catch (_: ActivityNotFoundException) {
                // Some watches only implement the global all-files screen.
            } catch (_: SecurityException) {
                // The vendor may not export its app-specific screen.
            }
        }
        settingsUnavailable = true
    }
    BackHandler { goBack() }
    // Never snap the dismissed picker back into view while the activity is finishing.
    LaunchedEffect(swipe.currentValue) {
        if (swipe.currentValue == SwipeToDismissValue.Dismissed) goBack()
    }
    SwipeToDismissBox(state = swipe) { background ->
        if (background) return@SwipeToDismissBox
        ScreenScaffold(
            scrollState = state,
            modifier = Modifier.edgeSwipeToDismiss(swipe),
            contentPadding = PaddingValues(0.dp)
        ) { padding ->
            val current = listing
            TransformingLazyColumn(
                state = state,
                modifier = Modifier.fillMaxSize()
                    .testTag(if (current == null) "picker-loading" else "picker:${folder?.absolutePath.orEmpty()}"),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = padding + PaddingValues(
                    start = 14.dp, end = 14.dp, top = if (imagesOnly) 22.dp else 28.dp,
                    bottom = if (allowMultiple) 62.dp else 36.dp
                )
            ) {
                item {
                    ListHeader {
                        Text(if (imagesOnly) { if (zh) "选择图片" else "Choose image" } else LocalStrings.current.chooseFile)
                    }
                }
                if (folder != null) {
                    item {
                        Text(
                            folder.absolutePath, style = MaterialTheme.typography.bodySmall,
                            maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 12.dp)
                        )
                    }
                    item {
                        Button(
                            onClick = ::goBack, colors = neutralColors,
                            modifier = Modifier.fillMaxWidth().transformedHeight(this, transformation),
                            transformation = SurfaceTransformation(transformation)
                        ) { Text(if (zh) "上一级" else "Up") }
                    }
                }
                if (!imagesOnly && shizukuInstalled) {
                    item(key = "shizuku") {
                        if (!shizukuRunning) {
                            Text(
                                if (zh) "已安装 Shizuku，启动服务后可读取全部目录。" else
                                    "Shizuku is installed. Start its service to browse every folder.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            Button(
                                onClick = {
                                    if (!shizukuGranted) ShizukuAccess.requestPermission(::useShizuku)
                                    else {
                                        shellMode = !shellMode
                                        path = if (shellMode) arrayListOf("/sdcard") else arrayListOf()
                                        error = null
                                    }
                                },
                                colors = neutralColors,
                                modifier = Modifier.fillMaxWidth().transformedHeight(this, transformation),
                                transformation = SurfaceTransformation(transformation),
                                icon = { Icon(Icons.Rounded.Terminal, contentDescription = null) }
                            ) {
                                Text(
                                    when {
                                        !shizukuGranted -> if (zh) "通过 Shizuku 授权全部文件" else "Grant Shizuku access"
                                        shellMode -> if (zh) "退出 Shizuku 浏览" else "Leave Shizuku browsing"
                                        else -> if (zh) "用 Shizuku 浏览全部文件" else "Browse all files with Shizuku"
                                    },
                                    maxLines = 2
                                )
                            }
                        }
                    }
                }
                error?.let { message -> item { Text(message, color = MaterialTheme.colorScheme.error) } }
                when {
                    current == null -> item { CircularProgressIndicator() }
                    current.unreadable -> item { Text(
                        if (zh) "无法列出此目录，可能受系统限制。" else "This directory cannot be listed. Access may be restricted.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    current.entries.isEmpty() && current.photos.isEmpty() -> item {
                        Text(if (imagesOnly) { if (zh) "暂无可选图片" else "No photos available" }
                            else if (zh) "此文件夹没有可选文件" else "No selectable files")
                    }
                }
                items(current?.photos.orEmpty(), key = { it.first().uri.toString() }) { photos ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        photos.forEach { photo ->
                            PickerTile(
                                photo, selection.indexOf(photo.uri) + 1, zh,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    if (allowMultiple) toggle(photo.uri) else onSelect(listOf(photo.uri))
                                },
                                onLongClick = if (allowMultiple) ({ toggle(photo.uri) }) else null
                            )
                        }
                        if (photos.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
                items(current?.entries.orEmpty(), key = { it.shellPath ?: it.file.absolutePath }) { entry ->
                    Button(
                        onClick = {
                            error = null
                            if (entry.directory) path = ArrayList(path + entry.file.absolutePath)
                            else if (entry.shellPath != null) {
                                val name = entry.label.replace(Regex("[^\\p{L}\\p{N}._-]"), "_").take(80).ifBlank { "file" }
                                scope.launch {
                                    val target = File(context.cacheDir, "shizuku-uploads/$name")
                                    val ok = withContext(Dispatchers.IO) { ShizukuAccess.copyTo(entry.shellPath, target) }
                                    val uri = if (ok) runCatching {
                                        FileProvider.getUriForFile(context, "${context.packageName}.files", target)
                                    }.getOrNull() else null
                                    if (uri != null) onSelect(listOf(uri))
                                    else error = if (zh) "Shizuku 读取失败，请重新授权" else "Shizuku could not read this file"
                                }
                            } else {
                                val uri = readableUri(context, entry.file)
                                if (uri != null) onSelect(listOf(uri))
                                else error = if (zh) "文件不可读取" else "File is not readable"
                            }
                        },
                        colors = neutralColors,
                        modifier = Modifier.fillMaxWidth().transformedHeight(this, transformation),
                        transformation = SurfaceTransformation(transformation),
                        icon = { Icon(if (entry.directory) Icons.Rounded.Folder else Icons.AutoMirrored.Rounded.InsertDriveFile, contentDescription = null) },
                        label = { Text(entry.label, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                    )
                }
            }
            // A scaffold edge slot only appears at the end of a list. Keep confirmation
            // reachable even when the first photo in a long album has been selected.
            AnimatedVisibility(
                visible = selection.isNotEmpty(), modifier = Modifier.align(Alignment.BottomCenter),
                enter = slideInVertically(tween(480)) { it }, exit = slideOutVertically(tween(240)) { it }
            ) {
                Button(
                    onClick = { if (selection.isNotEmpty()) { haptic(); onSelect(selection) } },
                    modifier = Modifier.padding(bottom = 12.dp).width(86.dp).height(38.dp),
                    shape = CircleShape, contentPadding = PaddingValues(horizontal = 6.dp)
                ) { Text(LocalStrings.current.confirm, modifier = Modifier.fillMaxWidth(), maxLines = 1,
                    textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium) }
            }
        }
    }
}

@Composable
private fun PickerTile(
    photo: PickerImage, order: Int, zh: Boolean, modifier: Modifier,
    onClick: () -> Unit, onLongClick: (() -> Unit)?
) {
    val shape = RoundedCornerShape(14.dp)
    val primary = MaterialTheme.colorScheme.primary
    Box(
        modifier.aspectRatio(1f)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .then(if (order > 0) Modifier.border(2.dp, primary, shape) else Modifier)
            .semantics { contentDescription = photo.label; selected = order > 0 }
            .combinedClickable(
                role = Role.Button, onClick = onClick, onLongClick = onLongClick,
                onLongClickLabel = if (zh) "多选" else "Select multiple"
            ),
        contentAlignment = Alignment.Center
    ) {
        PickerThumbnail(photo)
        if (order > 0) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(5.dp).size(22.dp).background(primary, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text(order.toString(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimary)
            }
        }
    }
}

@Composable
private fun PickerThumbnail(photo: PickerImage) {
    val resolver = LocalContext.current.contentResolver
    val bitmap by produceState<ImageBitmap?>(null, photo.uri) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                decodeWatchImage(maxPixels = 384) { resolver.openInputStream(photo.uri) }
            }.getOrNull()
        }
    }
    val preview = bitmap
    if (preview != null) {
        Image(preview, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    } else {
        Text(photo.label, modifier = Modifier.padding(6.dp), maxLines = 2, textAlign = TextAlign.Center,
            overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
    }
}
