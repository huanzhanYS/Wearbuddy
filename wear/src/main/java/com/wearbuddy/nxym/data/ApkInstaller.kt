package com.wearbuddy.nxym.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.FileProvider
import com.wearbuddy.nxym.BuildConfig
import java.io.File

/**
 * 应用内安装新版本，三条通道按能力从强到弱排列（参考微思应用商店、Obtanium 的做法）：
 *
 * 1. **Shizuku 静默安装**：借 shell（uid 2000）执行 `pm install -r -d -t`，系统不会弹确认框。
 *    安装包先 `cat` 进 `/data/local/tmp` 再交给 pm，避免应用私有目录 shell 读不到；
 * 2. **PackageInstaller 会话**：以自身身份提交安装会话，能拿到失败原因（签名冲突、空间不足等），
 *    比裸 `ACTION_VIEW` 更可控；
 * 3. **ACTION_VIEW + FileProvider**：老系统或厂商安装器兜底。
 *
 * 更新自身时系统会在安装前结束当前进程，因此静默通道拿不到返回值属于正常情况，
 * 结果由下次启动时的版本比对确认（见 [InstallPreferences.pendingVersion]）。
 */
internal object ApkInstaller {
    const val ACTION_INSTALL_RESULT = "com.wearbuddy.nxym.action.INSTALL_RESULT"

    /** HarmonyOS 手表上 adbd 的固定回环地址。 */
    const val LOOPBACK = "127.0.0.1"
    private const val REMOTE_APK = "/data/local/tmp/wearbuddy-update.apk"
    /** 生成 shell 脚本时用的美元符，避免 Kotlin 模板插值。 */
    private const val SH = "\u0024"
    private const val DISABLED_MARK = "WB_DISABLED:"

    /** 安装包预检结论。[error] 为空表示可以安装。 */
    data class Check(val error: String? = null) {
        val passed: Boolean get() = error == null
    }

    data class Silent(val ok: Boolean, val message: String)

    fun canInstallSilently(): Boolean = ShizukuAccess.hasPermission()

    /**
     * 包名、版本、签名三重校验。三项都过才允许安装，避免把别的包或他人签名的包推给系统。
     */
    fun verify(context: Context, apk: File): Check {
        if (!apk.isFile || apk.length() <= 0L) return Check("安装包不存在，请重新下载")
        val manager = context.packageManager
        @Suppress("DEPRECATION")
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        @Suppress("DEPRECATION")
        val archive = manager.getPackageArchiveInfo(apk.absolutePath, flags)
            ?: return Check("无法解析安装包，文件可能已损坏")
        if (archive.packageName != context.packageName) return Check("安装包包名不匹配")
        @Suppress("DEPRECATION")
        val version = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            archive.longVersionCode
        } else {
            archive.versionCode.toLong()
        }
        if (version <= BuildConfig.VERSION_CODE) return Check("安装包版本不高于当前版本")
        @Suppress("DEPRECATION")
        val current = manager.getPackageInfo(context.packageName, flags)
        @Suppress("DEPRECATION")
        val expected = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            current.signingInfo?.apkContentsSigners
        } else {
            current.signatures
        }
        @Suppress("DEPRECATION")
        val actual = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            archive.signingInfo?.apkContentsSigners
        } else {
            archive.signatures
        }
        if (expected == null || actual == null || expected.toSet() != actual.toSet()) {
            return Check("安装包签名与当前版本不一致，无法覆盖安装")
        }
        return Check()
    }

    /**
     * Shizuku 静默安装。调用前应先 [verify]。
     *
     * @param relaunch 安装结束后尝试自动把应用拉回前台（手表上少点一次图标）。
     */
    fun silentInstall(context: Context, apk: File, relaunch: Boolean): Silent {
        if (!ShizukuAccess.hasPermission()) return Silent(false, "Shizuku 未授权，无法静默安装")
        if (!apk.isFile) return Silent(false, "安装包不存在")
        // 清掉上次可能残留的临时包，避免空间堆积。
        ShizukuAccess.exec("rm -f $REMOTE_APK")
        if (!ShizukuAccess.copyToRemote(apk, REMOTE_APK)) {
            return Silent(false, "无法把安装包交给 Shizuku，可改用系统安装器")
        }
        if (relaunch) {
            // 安装会结束当前进程，先安排一次延迟拉起；失败也只是回到桌面，不影响安装。
            ShizukuAccess.spawnDetached(
                "am start -n ${context.packageName}/.presentation.MainActivity",
                delayMs = 15_000
            )
        }
        val result = ShizukuAccess.exec("pm install -r -d -t $REMOTE_APK; echo EXIT:\$?", 180_000)
        ShizukuAccess.exec("rm -f $REMOTE_APK")
        if (result == null) return Silent(false, "Shizuku 执行失败，可改用系统安装器")
        return when (val code = parseExitCode(result.output)) {
            0 -> Silent(true, "已通过 Shizuku 完成安装")
            // 进程被系统结束，命令没来得及回显，通常意味着已在安装。
            null -> Silent(true, "安装已开始，应用即将重启")
            else -> Silent(false, explain(result.output, code))
        }
    }

    /** 用 PackageInstaller 会话提交安装，结果通过 [InstallResultReceiver] 回执。 */
    fun sessionInstall(context: Context, apk: File): Boolean = runCatching {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(apk.length())
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("base.apk", 0, apk.length()).use { output ->
                apk.inputStream().use { it.copyTo(output) }
                session.fsync(output)
            }
            val intent = Intent(context, InstallResultReceiver::class.java).setAction(ACTION_INSTALL_RESULT)
            val flags = pendingIntentFlags()
            val pending = android.app.PendingIntent.getBroadcast(context, id, intent, flags)
            session.commit(pending.intentSender)
        }
        true
    }.getOrDefault(false)

    private fun pendingIntentFlags(): Int =
        android.app.PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) android.app.PendingIntent.FLAG_MUTABLE else 0

    /**
     * HarmonyOS 模式：自连本机 adbd（设置 → 开发者选项 → 无线调试，默认 5555），
     * 把包推到 /data/local/tmp 后执行 `pm install`，全程不需要电脑。
     *
     * 与 WearOS 工具箱的做法一致；首次连接会触发手表上的「允许 USB 调试」弹窗。
     */
    fun harmonyInstall(context: Context, apk: File, host: String, port: Int): Silent {
        val key = runCatching { AdbKeys.loadOrCreate(context) }
            .getOrElse { return Silent(false, "无法生成 ADB 密钥：${it.message?.take(40)}") }
        var lastError: Throwable? = null
        val tried = mutableListOf<String>()
        for (candidate in adbCandidates(host)) {
            tried += "$candidate:$port"
            try {
                // 先单独一条连接推包，避免推流和安装命令共用会话时状态串扰。
                AdbSession(candidate, port, key).use { session ->
                    session.connect()
                    if (!session.push(apk, REMOTE_APK)) {
                        return Silent(false, "安装包推送失败，请检查手表存储空间")
                    }
                }
            } catch (e: AdbConnectFailed) {
                // 这个地址连不上（端口没开 / 包被丢弃）：换下一个候选，别直接判死。
                lastError = e
                continue
            } catch (e: Exception) {
                return Silent(false, adbError(e))
            }
            return installOverAdb(candidate, port, key)
        }
        return Silent(false, adbError(lastError ?: java.io.IOException("没有可用的 ADB 地址"), tried))
    }

    private fun installOverAdb(host: String, port: Int, key: java.security.KeyPair): Silent = try {
        AdbSession(host, port, key).use { session ->
            session.connect(60_000)
            val output = session.shell(HARMONY_INSTALL, 240_000)
            val code = parseExitCode(output)
            // 部分 ROM 的 pm 失败时仍返回 0，只能看输出里的 Failure/Error。
            if (output.contains("Failure [") || output.contains("Error: ")) {
                return@use Silent(false, explain(output, code ?: -1))
            }
            when (code) {
                0 -> Silent(
                    true,
                    if (output.contains(DISABLED_MARK)) "已通过 HarmonyOS ADB 完成安装（临时关闭了安装校验）"
                    else "已通过 HarmonyOS ADB 完成安装"
                )
                // 更新自身时进程被杀，adbd 不会回显退出码。
                null -> Silent(true, "安装已开始，应用即将重启")
                else -> Silent(false, explain(output, code))
            }
        }
    } catch (e: Exception) {
        // 会话中途断开（超时、息屏断网）时脚本可能停在「已冻结」那一步，补一次解冻。
        restoreInstaller(host, port, key)
        Silent(false, adbError(e, listOf("$host:$port")))
    }

    /**
     * 华为手表的第三方安装限制来自自带「应用安装器」（`com.android.packageinstaller`）的校验，
     * 不是系统权限。WearOS 工具箱的华为专属模式就是临时冻掉它再装，装完解冻。
     *
     * 整段脚本放在同一次 shell 会话里执行，保证 `pm install` 失败或返回非 0 时也会走到解冻；
     * 原本就被用户冻结的安装器（`pm list packages -d` 能查到）不会被我们误启用。
     */
    private val HARMONY_INSTALL: String get() = harmonyInstallScript()

    internal fun harmonyInstallScript(remote: String = REMOTE_APK): String = listOf(
        "i=com.android.packageinstaller",
        "pm list packages 2>/dev/null | grep -qFw \"${SH}i\" || i=com.huawei.android.packageinstaller",
        "pm list packages 2>/dev/null | grep -qFw \"${SH}i\" || i=com.huawei.packageinstaller",
        "pm list packages 2>/dev/null | grep -qFw \"${SH}i\" || i=",
        "d=0",
        "[ -n \"${SH}i\" ] && pm list packages -d 2>/dev/null | grep -qFw \"${SH}i\" && d=1",
        "[ -n \"${SH}i\" ] && [ \"${SH}d\" = 0 ] && pm disable-user --user 0 \"${SH}i\" >/dev/null 2>&1 " +
            "&& echo $DISABLED_MARK",
        "pm install -r -d -t $remote",
        "echo EXIT:${SH}?",
        "[ -n \"${SH}i\" ] && [ \"${SH}d\" = 0 ] && pm enable \"${SH}i\" >/dev/null 2>&1",
        "rm -f $remote"
    ).joinToString("; ")

    /** 断线后的补偿解冻：两条命令都试一遍，失败不影响主流程。 */
    private fun restoreInstaller(host: String, port: Int, key: java.security.KeyPair) {
        runCatching {
            AdbSession(host, port, key).use { session ->
                session.connect(20_000)
                session.shell(
                    "pm enable com.android.packageinstaller; pm enable com.huawei.android.packageinstaller",
                    30_000
                )
            }
        }
    }

    /**
     * 固定按「127.0.0.1:5555 → 手填地址 → 本机 WLAN 地址」的顺序试。
     *
     * HarmonyOS 手表开了「无线调试 / 本机调试」后 adbd 监听在本机 5555，
     * 所以 loopback 永远排第一；有的 ROM 只把 adbd 绑在 wlan0 上，
     * 手表上又不好手输 IP，连不上时自动补一个 WLAN 候选，免得用户卡住。
     */
    private fun adbCandidates(host: String): List<String> = adbHostOrder(host, lanAddresses())

    /** 候选顺序是纯逻辑，单测固定「本机 5555 永远第一」。 */
    internal fun adbHostOrder(host: String, lanHosts: List<String>): List<String> {
        val result = mutableListOf(LOOPBACK)
        val custom = host.trim()
        if (custom.isNotEmpty() && custom != LOOPBACK && custom != "localhost") result.add(custom)
        for (lan in lanHosts) {
            if (lan.isNotBlank() && lan !in result) result.add(lan)
        }
        return result
    }

    private fun lanAddresses(): List<String> {
        val result = mutableListOf<String>()
        runCatching {
            val interfaces = java.net.NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val nic = interfaces.nextElement()
                if (!nic.isUp || nic.isLoopback) continue
                val addresses = nic.inetAddresses
                while (addresses.hasMoreElements()) {
                    val address = addresses.nextElement()
                    if (address is java.net.Inet4Address && !address.isLoopbackAddress && !address.isLinkLocalAddress) {
                        address.hostAddress?.let { result.add(it) }
                    }
                }
            }
        }
        return result
    }

    /**
     * 试连 adbd 并执行 echo，返回「是否连上 + 每个候选地址的结果」。
     *
     * 安装时是「loopback 连不上就试 WLAN」，测试连接必须走同样的顺序，
     * 否则会出现"测试不通过、实际能装"的错觉；失败时把每个地址的原因列出来，
     * 用户一眼能看出是端口没开（拒绝连接）还是授权弹窗没点（等待授权超时）。
     */
    fun probeAdb(context: Context, host: String, port: Int, timeoutMs: Int = 30_000): Pair<Boolean, String> {
        val key = runCatching { AdbKeys.loadOrCreate(context) }.getOrNull()
            ?: return false to "无法生成 ADB 密钥"
        val notes = mutableListOf<String>()
        for (candidate in adbCandidates(host)) {
            val target = "$candidate:$port"
            try {
                AdbSession(candidate, port, key).use { session ->
                    session.connect(timeoutMs)
                    val output = session.shell("echo wearbuddy-ok", 15_000)
                    if (output.contains("wearbuddy-ok")) return true to "已连接 $target"
                    notes += "$target 无回显"
                }
            } catch (e: AdbConnectFailed) {
                notes += "$target " + if (e.cause is java.net.SocketTimeoutException) "连接超时" else "拒绝连接"
            } catch (e: java.net.SocketTimeoutException) {
                notes += "$target 已连上但等待授权超时"
            } catch (e: Exception) {
                notes += "$target " + (e.message ?: e.javaClass.simpleName).take(40)
            }
        }
        return false to notes.joinToString("；")
    }

    private fun adbError(error: Throwable, tried: List<String> = emptyList()): String = when (error) {
        is AdbConnectFailed, is java.net.ConnectException -> {
            val addresses = tried.ifEmpty { listOf("${ApkInstaller.LOOPBACK}:5555") }.joinToString(" / ")
            "连不上 ADB（已试 $addresses）：先在开发者选项打开「无线调试 / 本机调试」，" +
                "端口保持 5555，手表弹出「允许调试」时点允许再试"
        }
        is java.net.SocketTimeoutException ->
            "等待 ADB 授权超时：请在手表弹窗点「允许」后重试"
        is java.net.UnknownHostException -> "ADB 地址无效，请在设置里检查"
        else -> "HarmonyOS 安装失败：${(error.message ?: error.javaClass.simpleName).take(60)}"
    }

    /** 交给系统安装器界面，用户确认后安装。 */
    fun launchInstaller(context: Context, apk: File): Boolean = runCatching {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", apk)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (context !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    }.getOrDefault(false)

    /** 从 `pm install` 输出里取 `EXIT:` 后的返回码；被系统结束（无回显）时为 null。 */
    fun parseExitCode(output: String): Int? = output.lineSequence()
        .map { it.trim() }
        .firstOrNull { it.startsWith("EXIT:") }
        ?.removePrefix("EXIT:")
        ?.trim()
        ?.toIntOrNull()

    /** 把 pm 的英文失败原因翻译成手表上能看懂的提示。 */
    fun explain(output: String, code: Int): String {
        if (code == 124) return "安装超时，可能在后台继续，稍后重新打开应用确认"
        val raw = output.trim().lines().firstOrNull { it.contains("Failure") || it.contains("Error") }
            ?: output.trim().lines().lastOrNull().orEmpty()
        return when {
            output.contains("INSTALL_FAILED_UPDATE_INCOMPATIBLE") || output.contains("INSTALL_FAILED_ALREADY_EXISTS") ->
                "签名或版本不兼容，无法覆盖安装"
            output.contains("INSTALL_FAILED_VERSION_DOWNGRADE") -> "安装包版本低于已安装版本"
            output.contains("INSTALL_FAILED_INSUFFICIENT_STORAGE") -> "手表存储空间不足，清理后重试"
            output.contains("INSTALL_FAILED_INVALID_APK") || output.contains("INSTALL_PARSE_FAILED") -> "安装包损坏，请重新下载"
            output.contains("INSTALL_FAILED_USER_RESTRICTED") ||
                output.contains("is not allowed", ignoreCase = true) ||
                output.contains("INSTALL_FAILED_HUAWEI", ignoreCase = true) ->
                "系统限制了安装：华为手表请用 HarmonyOS 模式（会临时关闭安装校验）"
            output.contains("INSTALL_FAILED_ABORTED") -> "安装被取消"
            raw.isNotBlank() -> "安装失败：${raw.take(80)}"
            else -> "安装失败（代码 $code）"
        }
    }
}
