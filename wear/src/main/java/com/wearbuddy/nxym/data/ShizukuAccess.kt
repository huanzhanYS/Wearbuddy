package com.wearbuddy.nxym.data

import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import moe.shizuku.server.IShizukuService
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuBinderWrapper
import java.io.File

/**
 * Shizuku 通道：把上传文件时的读取权限借给 shell（uid 2000），
 * 这样在未授予「所有文件访问」的手表上也能浏览 /sdcard 与其它应用目录。
 *
 * 没有安装或没有启动 Shizuku 时全部方法安全降级，文件选择器继续走原有逻辑。
 */
internal object ShizukuAccess {
    const val PACKAGE = "moe.shizuku.privileged.api"
    private const val REQUEST_CODE = 0x5A17
    private val main = Handler(Looper.getMainLooper())

    private var listener: Shizuku.OnRequestPermissionResultListener? = null
    private var callback: ((Boolean) -> Unit)? = null

    /** 手表上是否装了 Shizuku（有无服务另算）。 */
    fun isInstalled(context: Context): Boolean = runCatching {
        context.packageManager.getPackageInfo(PACKAGE, 0)
        true
    }.getOrDefault(false)

    /** Shizuku 服务是否正在运行且 binder 可用。 */
    fun isRunning(): Boolean = runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    fun hasPermission(): Boolean = runCatching {
        isRunning() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    /** 请求授权；结果回到主线程。已授权或没有服务时直接回调。 */
    fun requestPermission(onResult: (Boolean) -> Unit) {
        if (hasPermission()) { onResult(true); return }
        if (!isRunning()) { onResult(false); return }
        callback = onResult
        if (listener == null) {
            val created = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
                if (requestCode != REQUEST_CODE) return@OnRequestPermissionResultListener
                val granted = grantResult == PackageManager.PERMISSION_GRANTED
                callback?.invoke(granted)
                callback = null
                listener?.let { Shizuku.removeRequestPermissionResultListener(it) }
                listener = null
            }
            listener = created
            Shizuku.addRequestPermissionResultListener(created, main)
        }
        runCatching { Shizuku.requestPermission(REQUEST_CODE) }
            .onFailure { callback?.invoke(false); callback = null }
    }

    data class Entry(val name: String, val directory: Boolean)

    /** 用 shell 列目录；没有权限或读取失败返回 null。 */
    fun list(path: String): List<Entry>? {
        val result = shell("ls -1pA -- ${quote(path)} 2>&1") ?: return null
        if (result.code != 0) return null
        return result.output.lineSequence()
            .map { it.trimEnd('\r') }
            .filter { it.isNotBlank() }
            .map { line ->
                val directory = line.endsWith("/")
                Entry(line.removeSuffix("/"), directory)
            }
            .sortedWith(compareBy<Entry> { !it.directory }.thenBy { it.name.lowercase() })
            .toList()
    }

    /** 把 shell 能读到的文件复制到应用私有目录，供上传读取。 */
    fun copyTo(source: String, destination: File): Boolean {
        if (!hasPermission()) return false
        return runCatching {
            val process = newProcess("cat -- ${quote(source)} 2>/dev/null") ?: return false
            ParcelFileDescriptor.AutoCloseInputStream(process.inputStream).use { input ->
                destination.parentFile?.mkdirs()
                destination.outputStream().use { output -> input.copyTo(output) }
            }
            process.waitFor() == 0 && destination.length() > 0
        }.getOrDefault(false).also { ok -> if (!ok) destination.delete() }
    }

    private data class ShellResult(val code: Int, val output: String)

    private fun shell(command: String): ShellResult? {
        if (!hasPermission()) return null
        return runCatching {
            val process = newProcess(command) ?: return null
            val output = ParcelFileDescriptor.AutoCloseInputStream(process.inputStream)
                .use { it.readBytes().toString(Charsets.UTF_8) }
            ShellResult(process.waitFor(), output)
        }.getOrNull()
    }

    private fun newProcess(command: String): moe.shizuku.server.IRemoteProcess? {
        val binder = runCatching { Shizuku.getBinder() }.getOrNull() ?: return null
        val service = IShizukuService.Stub.asInterface(ShizukuBinderWrapper(binder))
        return service.newProcess(arrayOf("sh", "-c", command), null, null)
    }

    /** 单引号包裹，内部单引号按 shell 规则转义。 */
    private fun quote(value: String): String = "'" + value.replace("'", "'\\''") + "'"
}
