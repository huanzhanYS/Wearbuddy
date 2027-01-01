package com.wearbuddy.nxym.presentation

import android.app.Activity
import android.content.ContentUris
import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.UUID

class FilePickerTest {
    @get:Rule val compose = createAndroidComposeRule<FilePickerActivity>()
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext

    private fun loaded(folder: File? = null): SemanticsNodeInteraction {
        val tag = "picker:${folder?.absolutePath.orEmpty()}"
        compose.waitUntil(10000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
        return compose.onNodeWithTag(tag)
    }

    private fun open(folder: File?, file: File, label: String = file.name) {
        loaded(folder).performScrollToKey(file.absolutePath)
        compose.onNodeWithText(label).performClick()
    }

    @Test fun browsesAppFolderAndReadsSelectedFileThroughProviderWithoutSystemPicker() {
        val file = File(context.filesDir, "artifacts/picker-regression.txt")
        file.parentFile!!.mkdirs()
        file.writeText("file-picker-content")
        try {
            open(null, file.parentFile!!, "应用内产物")
            val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.files", file)
            assertEquals("file-picker-content", context.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() })
            val activity = compose.activity
            open(file.parentFile, file)
            compose.waitUntil(5000) { activity.isFinishing }
        } finally { file.delete() }
    }

    @Test fun swipingRightFromFolderReturnsToRoot() {
        val artifacts = File(context.filesDir, "artifacts")
        open(null, artifacts, "应用内产物")
        loaded(artifacts).performTouchInput { swipeRight() }
        loaded().assertExists()
        assertFalse(compose.activity.isFinishing)
    }

    @Test fun appOpsGrantShowsCustomSharedFoldersAndDistinguishesUnreadableFromEmpty() {
        assumeTrue(Build.VERSION.SDK_INT >= 30)
        // Grant from the host before starting instrumentation. Changing this AppOp while the
        // test is running can kill the app (including the instrumentation) on Wear OS.
        assumeTrue("Requires MANAGE_EXTERNAL_STORAGE via appops", Environment.isExternalStorageManager())
        val dir = File(Environment.getExternalStorageDirectory(), "Wearbuddy-picker-${UUID.randomUUID()}")
        val nested = File(dir, "nested")
        try {
            assertTrue(nested.mkdirs())
            compose.activityRule.scenario.recreate()
            loaded().performScrollToIndex(0)
            compose.onNodeWithText("授权浏览手表文件").assertDoesNotExist()
            open(null, dir)
            open(dir, nested)
            loaded(nested).performScrollToNode(hasText("此文件夹没有可选文件"))
            compose.onNodeWithText("此文件夹没有可选文件").assertExists()
            loaded(nested).performScrollToNode(hasText("上一级"))
            compose.onNodeWithText("上一级").performClick()

            // A directory can disappear between listing and tapping. A failed read is not an empty directory.
            loaded(dir).performScrollToKey(nested.absolutePath)
            assertTrue(nested.delete())
            compose.onNodeWithText(nested.name).performClick()
            loaded(nested).performScrollToNode(hasText("无法列出此目录", substring = true))
            compose.onNodeWithText("此文件夹没有可选文件").assertDoesNotExist()
        } finally {
            nested.delete()
            dir.delete()
        }
    }
}

@SdkSuppress(minSdkVersion = 29)
class PhotoPickerTest {
    @get:Rule val compose = createEmptyComposeRule()

    private data class Photo(val name: String, val uri: Uri)

    private fun withGallery(test: (ActivityScenario<FilePickerActivity>, Photo, Photo) -> Unit) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val resolver = context.contentResolver
        val images = mutableListOf<Uri>()
        val bitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        fun insertPhoto(): Photo {
            val name = "wearbuddy-${UUID.randomUUID()}.png"
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val uri = requireNotNull(resolver.insert(collection, values))
            images.add(uri)
            requireNotNull(resolver.openOutputStream(uri)).use {
                assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            assertEquals(1, resolver.update(uri, values, null, null))
            return Photo(name, uri)
        }
        try {
            val older = insertPhoto()
            val newer = insertPhoto()
            val intent = Intent(context, FilePickerActivity::class.java)
                .setType("image/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            ActivityScenario.launchActivityForResult<FilePickerActivity>(intent).use { scenario ->
                compose.waitUntil(10000) { compose.onAllNodesWithTag("picker:").fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithTag("picker:").performScrollToNode(hasContentDescription(newer.name))
                test(scenario, newer, older)
            }
        } finally {
            bitmap.recycle()
            images.forEach { resolver.delete(it, null, null) }
        }
    }

    @Test fun twoColumnsShowNewestFirstAndBackCancelsAfterOneTap() = withGallery { scenario, newer, older ->
        val first = compose.onNodeWithContentDescription(newer.name).assertIsDisplayed()
        val second = compose.onNodeWithContentDescription(older.name).assertIsDisplayed()
        val left = first.fetchSemanticsNode().boundsInRoot
        val right = second.fetchSemanticsNode().boundsInRoot
        val center = compose.onNodeWithTag("picker:").fetchSemanticsNode().boundsInRoot.center.x
        assertEquals(left.top, right.top, 1f)
        assertTrue(left.right <= center + 1f && right.left >= center - 1f)
        compose.onNodeWithText("应用内产物").assertDoesNotExist()
        compose.onNodeWithText("确认").assertDoesNotExist()
        first.performClick().assertIsSelected()
        compose.onNodeWithText("确认").assertIsDisplayed()
        scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitUntil(5000) { scenario.state == Lifecycle.State.DESTROYED }
        assertEquals(Activity.RESULT_CANCELED, scenario.result.resultCode)
    }

    @Test fun longPressThenTapReturnsPhotosInSelectionOrder() = withGallery { scenario, newer, older ->
        // Select in reverse gallery order to catch results sorted by position instead of selection time.
        compose.onNodeWithContentDescription(older.name).performTouchInput { longClick() }.assertIsSelected()
        compose.onNodeWithContentDescription(newer.name).performClick().assertIsSelected()
        compose.onNodeWithText("确认").assertIsDisplayed().performClick()
        val result = scenario.result
        assertEquals(Activity.RESULT_OK, result.resultCode)
        val data = requireNotNull(result.resultData)
        val selection = requireNotNull(data.clipData)
        assertEquals(2, selection.itemCount)
        assertEquals(data.data, selection.getItemAt(0).uri)
        // MediaStore can use either the specific or the aggregate external volume in returned URIs.
        assertEquals(ContentUris.parseId(older.uri), ContentUris.parseId(requireNotNull(selection.getItemAt(0).uri)))
        assertEquals(ContentUris.parseId(newer.uri), ContentUris.parseId(requireNotNull(selection.getItemAt(1).uri)))
    }
}
