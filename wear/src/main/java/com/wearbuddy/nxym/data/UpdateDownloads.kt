package com.wearbuddy.nxym.data

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File

/**
 * 更新包落盘：检查更新下载完成后，把安装包放进手表公共 Download/Wearbuddy，
 * 方便用文件管理器找到、拷走或手动重装。安装仍使用应用内已校验的副本。
 */
internal object UpdateDownloads {
    private const val FOLDER = "Wearbuddy"

    data class Saved(val displayPath: String)

    fun save(context: Context, apk: File, version: String): Saved? {
        if (!apk.isFile) return null
        val name = "Wearbuddy-$version.apk"
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) saveToMediaStore(context, apk, name)
            else saveToLegacyFolder(context, apk, name)
        }.getOrNull()
    }

    private fun saveToMediaStore(context: Context, apk: File, name: String): Saved? {
        val resolver = context.contentResolver
        val folder = "${Environment.DIRECTORY_DOWNLOADS}/$FOLDER/"
        // 同一版本重复下载时先移除旧副本，避免 Download 里堆出 (1)(2)。
        runCatching {
            resolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Downloads._ID),
                "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=?",
                arrayOf(name, folder), null
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    resolver.delete(
                        android.content.ContentUris.withAppendedId(
                            MediaStore.Downloads.EXTERNAL_CONTENT_URI, cursor.getLong(0)
                        ), null, null
                    )
                }
            }
        }
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, "application/vnd.android.package-archive")
            put(MediaStore.Downloads.RELATIVE_PATH, folder)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
        try {
            resolver.openOutputStream(uri, "w")?.use { output ->
                apk.inputStream().use { input -> input.copyTo(output) }
            } ?: error("无法写入 Download")
            check(resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null) == 1) {
                "无法完成 Download 写入"
            }
        } catch (error: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw error
        }
        val actual = runCatching {
            resolver.query(uri, arrayOf(MediaStore.Downloads.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull() ?: name
        return Saved("Download/$FOLDER/$actual")
    }

    @Suppress("DEPRECATION")
    private fun saveToLegacyFolder(context: Context, apk: File, name: String): Saved? {
        if (context.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) return null
        val download = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val directory = File(download, FOLDER)
        if (!directory.isDirectory && !directory.mkdirs()) return null
        val target = File(directory, name)
        apk.copyTo(target, overwrite = true)
        android.media.MediaScannerConnection.scanFile(
            context, arrayOf(target.absolutePath), arrayOf("application/vnd.android.package-archive"), null
        )
        return Saved("Download/$FOLDER/${target.name}")
    }
}
