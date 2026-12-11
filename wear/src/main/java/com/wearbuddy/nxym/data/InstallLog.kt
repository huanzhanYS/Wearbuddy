package com.wearbuddy.nxym.data

import android.content.Context
import android.os.Build
import android.os.Environment
import com.wearbuddy.nxym.BuildConfig
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 安装日志落盘。
 *
 * 手表上装不上时，界面最多只能给一句概括，真正的原因藏在 `pm install` 的英文输出、
 * ROM 的安装校验返回值里。这些信息一旦只显示在弹窗上就再也找不回来，
 * 所以整段写进 Download/Wearbuddy/install-log.txt：用户不连电脑、不抓 logcat
 * 也能把这个文件发出来定位问题。
 *
 * 公共目录写不进去（未授予「所有文件访问」）时自动降级到应用外部目录，
 * 路径仍然会返回给界面，用户能在系统文件管理里找到。
 */
internal object InstallLog {
    private const val FOLDER = "Wearbuddy"
    const val INSTALL_FILE = "install-log.txt"
    const val DIAG_FILE = "install-check.txt"

    /** 写日志并返回可展示的相对路径；两次都失败返回 null。 */
    fun write(context: Context, text: String, name: String = INSTALL_FILE): String? {
        val body = buildString {
            appendLine("# Wearbuddy 安装日志")
            appendLine("时间：${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())}")
            appendLine("设备：${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("系统：Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
            appendLine("应用：${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine()
            append(text)
        }
        // 先试公共 Download：用户能直接在手表或配对手机的文件管理器里打开。
        val public = runCatching {
            val directory = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                FOLDER
            )
            if (!directory.isDirectory && !directory.mkdirs()) return@runCatching null
            val target = File(directory, name)
            target.writeText(body)
            target
        }.getOrNull()
        if (public != null) return "Download/$FOLDER/$name"

        // 降级：应用专属外部目录，不需要任何存储权限。
        val fallback = runCatching {
            val directory = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
            if (!directory.isDirectory && !directory.mkdirs()) return@runCatching null
            val target = File(directory, name)
            target.writeText(body)
            target
        }.getOrNull()
        return fallback?.let { "Android/data/${context.packageName}/files/Download/$name" }
    }
}
