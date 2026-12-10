package com.wearbuddy.nxym.data

import android.content.Context
import android.os.Build
import android.os.Environment
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 记录最近一次未捕获异常，供反馈闪退时定位用。
 *
 * 手表上不方便接 adb，所以除了应用私有目录，还会尽量往
 * `Download/Wearbuddy/crash-last.txt` 复制一份（有存储权限时）。
 * 只保留最近一次，正常使用时不会产生任何文件。
 */
object CrashLog {

    const val FILE_NAME = "crash-last.txt"

    /** 装一次即可；保留原有处理器，崩溃流程照旧交给系统。 */
    fun install(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { write(app, thread, error) }
            if (previous != null) previous.uncaughtException(thread, error)
        }
    }

    private fun write(context: Context, thread: Thread, error: Throwable) {
        val body = buildString {
            appendLine("time: " + SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date()))
            appendLine("version: " + versionName(context))
            appendLine("device: ${Build.MANUFACTURER} ${Build.MODEL} / API ${Build.VERSION.SDK_INT}")
            appendLine("thread: ${thread.name}")
            appendLine()
            appendLine(error.stackTraceToString())
        }
        runCatching { File(context.filesDir, FILE_NAME).writeText(body) }
        runCatching {
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "Wearbuddy"
            )
            if (dir.isDirectory || dir.mkdirs()) File(dir, FILE_NAME).writeText(body)
        }
    }

    private fun versionName(context: Context): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrNull().orEmpty()
}
