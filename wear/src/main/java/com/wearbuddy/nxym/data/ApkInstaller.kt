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
    /** 脚本分段标记：每段以 `WB_xxx:` 打头，输出按段切开就能看到每一步的真实返回。 */
    private const val TRY_MARK = "WB_TRY"
    private const val RESULT_MARK = "WB_RESULT:"
    private const val FROZEN_MARK = "WB_FROZEN"

    /** 安装包预检结论。[error] 为空表示可以安装。 */
    data class Check(val error: String? = null) {
        val passed: Boolean get() = error == null
    }

    /** [detail] 是完整过程记录（含 pm 原始输出），失败时由 [InstallLog] 落盘。 */
    data class Silent(val ok: Boolean, val message: String, val detail: String = "")

    fun canInstallSilently(): Boolean = ShizukuAccess.hasPermission()

    /**
     * 「自动」模式下要不要直接走 ADB。
     *
     * 华为/荣耀手表上「未知来源」开关常常连设置页都没有，系统安装器必然被拦；
     * 与其让用户先撞一次墙再点「改用 ADB」，不如一次到位。
     * 其它设备仍走标准通道，免得为了一个大概率不存在的 adbd 白等几轮连接超时。
     */
    fun preferAdb(context: Context, unknownAllowed: Boolean = InstallGate.allowed(context)): Boolean =
        !unknownAllowed && isHuaweiWatch()

    /** 厂商判断单独抽成纯函数，方便在 JVM 单测里固定住各种写法。 */
    internal fun isHuaweiWatch(manufacturer: String = Build.MANUFACTURER, brand: String = Build.BRAND): Boolean {
        val text = "$manufacturer $brand".lowercase()
        return text.contains("huawei") || text.contains("honor") || text.contains("harmony")
    }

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
        // 同版本允许覆盖安装：装不上的时候用户最先做的就是重装同一个包，
        // 这里卡住会让人误以为"安装功能坏了"。
        if (version < BuildConfig.VERSION_CODE) return Check("安装包版本低于当前版本，无需安装")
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
     * 华为手表上 `pm install` 会被安装校验拒（`INSTALL_FAILED_USER_RESTRICTED` /
     * "is not allowed"），只冻结安装器往往不够，所以按代价从低到高分四步试，
     * 每一步的原始输出都记进 [Silent.detail]，失败时能直接看出是被谁拦下的。
     */
    fun harmonyInstall(context: Context, apk: File, host: String, port: Int): Silent {
        val log = StringBuilder()
        log.appendLine("apk: ${apk.name} ${apk.length()} 字节")
        log.appendLine("address: $host:$port")
        val key = runCatching { AdbKeys.loadOrCreate(context) }
            .getOrElse {
                log.appendLine("key: ${it.message}")
                return Silent(false, "无法生成 ADB 密钥：${it.message?.take(40)}", log.toString())
            }
        var lastError: Throwable? = null
        val tried = mutableListOf<String>()
        for (candidate in adbCandidates(host)) {
            tried += "$candidate:$port"
            log.appendLine("connect: $candidate:$port")
            try {
                // 先单独一条连接推包，避免推流和安装命令共用会话时状态串扰。
                AdbSession(candidate, port, key).use { session ->
                    session.connect()
                    val started = System.currentTimeMillis()
                    if (!session.push(apk, REMOTE_APK)) {
                        log.appendLine("push: failed")
                        return Silent(false, "安装包推送失败，请检查手表存储空间", log.toString())
                    }
                    log.appendLine("push: ok, ${System.currentTimeMillis() - started} ms")
                }
            } catch (e: AdbConnectFailed) {
                // 这个地址连不上（端口没开 / 包被丢弃）：换下一个候选，别直接判死。
                lastError = e
                log.appendLine("connect: ${e.cause?.javaClass?.simpleName ?: "失败"}")
                continue
            } catch (e: Exception) {
                log.appendLine("connect: ${e.message}")
                return Silent(false, adbError(e), log.toString())
            }
            return installOverAdb(candidate, port, key, context.packageName, log)
        }
        val message = adbError(lastError ?: java.io.IOException("没有可用的 ADB 地址"), tried)
        log.appendLine("result: $message")
        return Silent(false, message, log.toString())
    }

    private fun installOverAdb(
        host: String,
        port: Int,
        key: java.security.KeyPair,
        pkg: String,
        log: StringBuilder
    ): Silent = try {
        AdbSession(host, port, key).use { session ->
            session.connect(60_000)
            val output = session.shell(harmonyInstallScript(pkg = pkg), 300_000)
            log.appendLine("---- shell 输出 ----").appendLine(output)
            // 没有结果标记：更新自身时 pm 安装会结束本进程，adbd 来不及回显。
            if (!output.contains(RESULT_MARK)) {
                log.appendLine("result: 进程在安装中被结束，判定为已开始")
                return@use Silent(true, "安装已开始，应用即将重启", log.toString())
            }
            val outcome = parseHarmonyOutcome(output)
            if (outcome.installed) {
                Silent(
                    true,
                    when {
                        outcome.strategy <= 1 -> "已通过 HarmonyOS ADB 完成安装"
                        outcome.frozen -> "已通过 HarmonyOS ADB 完成安装（临时关闭了安装校验）"
                        else -> "已通过 HarmonyOS ADB 完成安装（第 ${outcome.strategy} 种方式）"
                    },
                    log.toString()
                )
            } else {
                Silent(false, explain(outcome.failure, -1, harmony = true), log.toString())
            }
        }
    } catch (e: Exception) {
        // 会话中途断开（超时、息屏断网）时脚本可能停在「已冻结」那一步，补一次解冻。
        restoreInstaller(host, port, key)
        log.appendLine("session: ${e.message}")
        Silent(false, adbError(e, listOf("$host:$port")), log.toString())
    }

    /**
     * 四步策略，代价从低到高：
     *
     * 1. 原样 `pm install`——非华为设备到这一步就成功了；
     * 2. 关掉 APK 校验（`verifier_verify_adb_installs` / `package_verifier_enable`）、
     *    关掉华为的安装确认（`adb_install_need_confirm`）、把「未知来源」写进 settings、
     *    用 appops 放行自身的安装权限，并临时冻结华为的安装校验组件；
     * 3. 改用 `-i com.android.shell --user 0`——和电脑 `adb install` 完全同一种调用身份；
     * 4. 伪装成应用市场来源再装一次。
     *
     * 解冻放在 `WB_RESULT` 之后，且带「原本没被冻结」的条件，任何一步失败都会恢复现场。
     */
    internal fun harmonyInstallScript(remote: String = REMOTE_APK, pkg: String = "com.wearbuddy.nxym"): String =
        listOf(
            "r=1",
            "echo \"WB_ID:${SH}(id 2>&1 | head -n 1)\"",

            // 1. 原样安装
            "o1=${SH}(pm install -r -d -t $remote 2>&1); echo \"WB_TRY1:${SH}o1\"",
            "echo \"${SH}o1\" | grep -q Success && r=0",

            // 2. 关校验 + 放行来源 + 冻结安装器
            "[ ${SH}r = 0 ] || { echo WB_STAGE:unlock; " +
                "settings put global verifier_verify_adb_installs 0 2>/dev/null; " +
                "settings put global package_verifier_enable 0 2>/dev/null; " +
                "settings put global adb_install_need_confirm 0 2>/dev/null; " +
                "settings put secure install_non_market_apps 1 2>/dev/null; " +
                "settings put global install_non_market_apps 1 2>/dev/null; " +
                "appops set $pkg REQUEST_INSTALL_PACKAGES allow 2>/dev/null; " +
                freezeInstallerCommands() + "; " +
                "o2=${SH}(pm install -r -d -t $remote 2>&1); echo \"WB_TRY2:${SH}o2\"; " +
                "echo \"${SH}o2\" | grep -q Success && r=0; }",

            // 3. 换成和电脑 adb install 相同的调用身份
            "[ ${SH}r = 0 ] || { echo WB_STAGE:shell; " +
                "o3=${SH}(pm install -r -d -t -i com.android.shell --user 0 $remote 2>&1); " +
                "echo \"WB_TRY3:${SH}o3\"; echo \"${SH}o3\" | grep -q Success && r=0; }",

            // 4. 伪装成应用市场来源
            "[ ${SH}r = 0 ] || { echo WB_STAGE:market; " +
                "m=com.huawei.appmarket; pm list packages 2>/dev/null | grep -qFw \"${SH}m\" || m=com.huawei.hwid; " +
                "o4=${SH}(pm install -r -d -t -i \"${SH}m\" --user 0 $remote 2>&1); " +
                "echo \"WB_TRY4:${SH}o4\"; echo \"${SH}o4\" | grep -q Success && r=0; }",

            "echo \"WB_RESULT:${SH}r\"",

            // 收尾：解冻 + 删临时包（本来就是用户冻结的不碰）
            "[ -n \"${SH}i\" ] && [ \"${SH}d\" = 0 ] && pm enable \"${SH}i\" >/dev/null 2>&1",
            "rm -f $remote"
        ).joinToString("; ")

    /** 定位并冻结华为的安装校验组件；置空 [i] 表示没找到，后续步骤一律跳过。 */
    private fun freezeInstallerCommands(): String = listOf(
        "i=com.android.packageinstaller",
        "pm list packages 2>/dev/null | grep -qFw \"${SH}i\" || i=com.huawei.android.packageinstaller",
        "pm list packages 2>/dev/null | grep -qFw \"${SH}i\" || i=com.huawei.packageinstaller",
        "pm list packages 2>/dev/null | grep -qFw \"${SH}i\" || i=com.huawei.hwinstaller",
        "pm list packages 2>/dev/null | grep -qFw \"${SH}i\" || i=",
        "d=0",
        "[ -n \"${SH}i\" ] && pm list packages -d 2>/dev/null | grep -qFw \"${SH}i\" && d=1",
        "[ -n \"${SH}i\" ] && [ \"${SH}d\" = 0 ] && " +
            "pm disable-user --user 0 \"${SH}i\" >/dev/null 2>&1 && echo $FROZEN_MARK"
    ).joinToString("; ")

    /** 脚本结论。[strategy] 是成功的第几种方式，失败时为 0。 */
    data class HarmonyOutcome(
        val installed: Boolean,
        val strategy: Int = 0,
        val frozen: Boolean = false,
        val failure: String = ""
    )

    /**
     * 从脚本输出里取结论：`WB_TRY{n}:` 到下一个 `WB_` 标记之间的内容就是该步的原始回显。
     * 解析放在这里而不是现场拼字符串，是为了能用单测固定住各段标记的格式。
     */
    internal fun parseHarmonyOutcome(output: String): HarmonyOutcome {
        val result = section(output, RESULT_MARK.removeSuffix(":"))?.trim()?.toIntOrNull()
        val frozen = output.contains(FROZEN_MARK)
        if (result == 0) {
            val strategy = (1..4).firstOrNull { index ->
                section(output, "$TRY_MARK$index")?.contains("Success") == true
            } ?: 1
            return HarmonyOutcome(true, strategy, frozen)
        }
        // 取最靠后一段非空回显：那才是最终拦住安装的原因。
        val failure = (4 downTo 1).firstNotNullOfOrNull { index ->
            section(output, "$TRY_MARK$index")?.trim()?.takeIf { it.isNotBlank() }
        }.orEmpty()
        return HarmonyOutcome(false, 0, frozen, failure)
    }

    /** 取 `tag:` 之后、下一条 `WB_` 标记之前的内容。 */
    internal fun section(output: String, tag: String): String? {
        val start = output.indexOf("$tag:")
        if (start < 0) return null
        val from = start + tag.length + 1
        val next = output.indexOf("\nWB_", from)
        return if (next < 0) output.substring(from) else output.substring(from, next)
    }

    /** 断线后的补偿解冻：几个可能的包名都试一遍，失败不影响主流程。 */
    private fun restoreInstaller(host: String, port: Int, key: java.security.KeyPair) {
        runCatching {
            AdbSession(host, port, key).use { session ->
                session.connect(20_000)
                session.shell(
                    "pm enable com.android.packageinstaller; " +
                        "pm enable com.huawei.android.packageinstaller; " +
                        "pm enable com.huawei.packageinstaller; " +
                        "pm enable com.huawei.hwinstaller",
                    30_000
                )
            }
        }
    }

    /**
     * 安装体检：连上 adbd 后把决定成败的环境项一次问清楚——调用身份、pm 是否存在、
     * 三个校验开关的当前值、安装器有没有被冻结、存储余量、应用市场的包名。
     *
     * 装不上又看不出原因时，这份报告比任何猜测都有用；调用方还会把它写进
     * `Download/Wearbuddy/install-check.txt`。
     */
    fun diagnose(context: Context, host: String, port: Int, timeoutMs: Int = 20_000): Pair<Boolean, String> {
        val key = runCatching { AdbKeys.loadOrCreate(context) }.getOrNull()
            ?: return false to "无法生成 ADB 密钥"
        val notes = mutableListOf<String>()
        for (candidate in adbCandidates(host)) {
            try {
                AdbSession(candidate, port, key).use { session ->
                    session.connect(timeoutMs)
                    val report = session.shell(diagnoseScript(context.packageName), 60_000)
                    if (report.contains("WB_DIAG:end")) return true to summarise(report)
                    notes += "$candidate:$port 已连上但没有回显"
                }
            } catch (e: AdbConnectFailed) {
                notes += "$candidate:$port " +
                    if (e.cause is java.net.SocketTimeoutException) "连接超时" else "拒绝连接"
            } catch (e: Exception) {
                notes += "$candidate:$port " + (e.message ?: e.javaClass.simpleName).take(40)
            }
        }
        return false to notes.joinToString("；")
    }

    /** 体检脚本：每行一个 `key=value`，解析侧只认这个格式。 */
    internal fun diagnoseScript(pkg: String = "com.wearbuddy.nxym"): String = listOf(
        "echo WB_DIAG:begin",
        "echo \"id=${SH}(id 2>&1 | head -n 1)\"",
        "echo \"model=${SH}(getprop ro.product.model)\"",
        "echo \"release=${SH}(getprop ro.build.version.release)\"",
        "echo \"harmony=${SH}(getprop ro.build.harmony.version)\"",
        "echo \"secure=${SH}(getprop ro.adb.secure)\"",
        "echo \"pm=${SH}(which pm 2>/dev/null || echo none)\"",
        "echo \"free=${SH}(df /data 2>/dev/null | tail -n 1 | awk '{print ${SH}4}')\"",
        "echo \"nonmarket=${SH}(settings get secure install_non_market_apps 2>&1)\"",
        "echo \"verifier=${SH}(settings get global verifier_verify_adb_installs 2>&1)\"",
        "echo \"adbconfirm=${SH}(settings get global adb_install_need_confirm 2>&1)\"",
        "echo \"appops=${SH}(appops get $pkg REQUEST_INSTALL_PACKAGES 2>&1 | head -n 1)\"",
        "echo \"disabled=${SH}(pm list packages -d 2>/dev/null | grep -iE 'installer' | sed 's/package://' | tr '\\n' ' ')\"",
        "echo \"market=${SH}(pm list packages 2>/dev/null | grep -E 'appmarket|hwid' | sed 's/package://' | tr '\\n' ' ')\"",
        "echo WB_DIAG:end"
    ).joinToString("; ")

    /** 把体检报告压成一行结论，放得进安装方式对话框。 */
    internal fun summarise(report: String): String {
        val lines = report.lineSequence().map { it.trim() }.filter { it.contains('=') }.toList()
        fun value(key: String): String =
            lines.firstOrNull { it.startsWith("$key=") }?.substringAfter('=')?.trim().orEmpty()
        val pm = value("pm")
        return buildString {
            append("调用身份 ${value("id").take(28).ifBlank { "未知" }}｜")
            append(if (pm.isBlank() || pm == "none") "pm 不可用（只有 hdc，装不了 APK）" else "pm 可用")
            append("｜未知来源 ${value("nonmarket").ifBlank { "?" }}")
            append("｜ADB 校验 ${value("verifier").ifBlank { "?" }}")
            append("｜安装确认 ${value("adbconfirm").ifBlank { "?" }}")
            val disabled = value("disabled")
            if (disabled.isNotBlank()) append("｜已冻结 $disabled")
            append("｜市场 ${value("market").ifBlank { "无" }}")
            append("｜剩余 ${value("free").ifBlank { "?" }}")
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
    fun explain(output: String, code: Int, harmony: Boolean = false): String {
        if (code == 124) return "安装超时，可能在后台继续，稍后重新打开应用确认"
        val raw = output.trim().lines()
            .firstOrNull { it.contains("Failure") || it.contains("Error") || it.contains("Exception") }
            ?: output.trim().lines().lastOrNull().orEmpty()
        val brief = raw.trim().take(90)
        return when {
            output.contains("INSTALL_FAILED_UPDATE_INCOMPATIBLE") || output.contains("INSTALL_FAILED_ALREADY_EXISTS") ->
                "签名或版本不兼容，无法覆盖安装"
            output.contains("INSTALL_FAILED_VERSION_DOWNGRADE") -> "安装包版本低于已安装版本"
            output.contains("INSTALL_FAILED_INSUFFICIENT_STORAGE") -> "手表存储空间不足，清理后重试"
            output.contains("INSTALL_FAILED_INVALID_APK") || output.contains("INSTALL_PARSE_FAILED") -> "安装包损坏，请重新下载"
            output.contains("INSTALL_FAILED_USER_RESTRICTED") ||
                output.contains("INSTALL_FAILED_BLOCKED") ||
                output.contains("is not allowed", ignoreCase = true) ||
                output.contains("INSTALL_FAILED_HUAWEI", ignoreCase = true) ->
                // 已经在 HarmonyOS 模式里还提示「请用 HarmonyOS 模式」是自相矛盾的，
                // 所以这里按通道分开写，并把 pm 的原文带上，方便判断是哪一层拦的。
                if (harmony) {
                    "手表的安装校验拒绝了本次安装（已依次尝试直接安装、关闭校验并冻结安装器、" +
                        "改用 shell 身份、伪装市场来源）。原始信息：$brief"
                } else {
                    "系统限制了安装：改用 HarmonyOS ADB 模式（走 shell 安装，并会临时关闭安装校验）"
                }
            output.contains("INSTALL_FAILED_ABORTED") -> "安装被取消"
            raw.isNotBlank() -> "安装失败：$brief"
            else -> "安装失败（代码 $code）"
        }
    }
}
