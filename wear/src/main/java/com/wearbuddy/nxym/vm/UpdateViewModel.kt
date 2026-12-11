package com.wearbuddy.nxym.vm

import android.app.Application
import android.content.pm.PackageInstaller
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.wearbuddy.nxym.BuildConfig
import com.wearbuddy.nxym.data.ApkInstaller
import com.wearbuddy.nxym.data.AppRelease
import com.wearbuddy.nxym.data.AppUpdates
import com.wearbuddy.nxym.data.InstallGate
import com.wearbuddy.nxym.data.InstallLog
import com.wearbuddy.nxym.data.InstallMode
import com.wearbuddy.nxym.data.InstallPreferences
import com.wearbuddy.nxym.data.UpdateDownloads
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal data class UpdateState(
    val visible: Boolean = false,
    val checking: Boolean = false,
    val release: AppRelease? = null,
    val downloading: Boolean = false,
    val bytes: Long = 0,
    val file: File? = null,
    val savedPath: String? = null,
    val error: String? = null,
    /** 正在安装，或等待系统安装器返回。 */
    val installing: Boolean = false,
    /** 本次使用的安装通道：shizuku / system，仅用于界面提示。 */
    val installChannel: String? = null,
    /** 安装过程提示（"已通过 Shizuku 完成安装"等）。 */
    val installNote: String? = null,
    /** 非空表示"已经装到这个版本"，用于启动后确认上次静默安装的结果。 */
    val updatedTo: String? = null,
    /** 需要用户先去系统设置允许安装未知来源。 */
    val needsInstallPermission: Boolean = false,
    /** 明确被"未知来源 / 纯净模式"拦下：界面要给可操作的两条出路，而不只是一行红字。 */
    val blockedBySource: Boolean = false
) {
    val downloadFraction: Float get() = if (file != null) 1f else
        (bytes.toDouble() / (release?.size ?: 0).coerceAtLeast(1)).toFloat().coerceIn(0f, 1f)
}

class UpdateViewModel(app: Application): AndroidViewModel(app) {
    private val mutable = MutableStateFlow(UpdateState())
    internal val state = mutable.asStateFlow()
    private val prefs = InstallPreferences(app)
    private var job: Job? = null

    fun check(manual: Boolean = false) {
        if (job?.isActive == true || (!manual && mutable.value.visible)) return
        val settled = consumeInstallResult()
        if (!manual && settled) return
        job = viewModelScope.launch {
            mutable.value = UpdateState(visible = manual, checking = true)
            try {
                val release = withContext(Dispatchers.IO) { AppUpdates.latest(BuildConfig.VERSION_NAME) }
                mutable.value = UpdateState(visible = manual || release != null, release = release)
            } catch (e: CancellationException) { throw e }
              catch (e: Exception) { mutable.value = UpdateState(visible = manual, error = e.message ?: "检测更新失败") }
        }
    }

    /**
     * 上次安装的回执：版本已经追平 pending 说明静默安装成功；
     * PackageInstaller 广播留下的失败原因则提示用户。
     */
    private fun consumeInstallResult(): Boolean {
        val pending = prefs.pendingVersion
        // 超过一天还没追平，说明上次安装没成（用户取消 / 被系统拦截），记录作废。
        if (pending.isNotBlank() && System.currentTimeMillis() - prefs.pendingAt > DAY_MS) prefs.clearPending()
        if (pending.isNotBlank() && !AppUpdates.isNewer(pending, BuildConfig.VERSION_NAME)) {
            prefs.clearPending()
            prefs.clearResult()
            mutable.value = UpdateState(visible = true, updatedTo = pending, installNote = "更新完成")
            return true
        }
        val status = prefs.lastInstallStatus
        if (status != InstallPreferences.STATUS_NONE) {
            val message = prefs.lastInstallMessage
            prefs.clearResult()
            if (status != PackageInstaller.STATUS_SUCCESS) {
                // 未知来源被拦是最常见的一种：原文是英文/厂商文案，直接抛给用户看不懂，
                // 换成中文并标记 blockedBySource，弹窗会额外给「去开启 / 改用 ADB」两个按钮。
                val blocked = InstallGate.isSourceBlocked(message)
                mutable.value = UpdateState(
                    visible = true,
                    error = if (blocked) InstallGate.blockedTip()
                    else "上次安装未完成：${message.ifBlank { "未知原因" }}".take(160),
                    blockedBySource = blocked
                )
                return true
            }
        }
        return false
    }

    internal fun download() {
        val release = mutable.value.release ?: return
        if (job?.isActive == true) return
        job = viewModelScope.launch {
            mutable.update { it.copy(downloading = true, error = null, bytes = 0, file = null) }
            try {
                val app = getApplication<Application>()
                val file = withContext(Dispatchers.IO) {
                    val context = currentCoroutineContext()
                    AppUpdates.download(release, File(app.filesDir, "updates/wearbuddy-${release.version}.apk"),
                        { count -> mutable.update { it.copy(bytes = count) } }, { context.ensureActive() })
                }
                // 安装包同时放一份到公共 Download，方便在手表上找到或重新安装。
                val saved = withContext(Dispatchers.IO) { UpdateDownloads.save(app, file, release.version) }
                mutable.update { it.copy(downloading = false, file = file, savedPath = saved?.displayPath) }
            } catch (e: CancellationException) { throw e }
              catch (e: Exception) { mutable.update { it.copy(downloading = false, error = e.message ?: "下载失败") } }
        }
    }

    /**
     * 安装已下载的更新包。
     *
     * 顺序：Shizuku 静默 → 系统会话安装 → 系统安装器界面。
     * 静默通道返回失败时（签名不符、空间不足等）自动降级，用户不会卡住。
     */
    internal fun install() {
        val file = mutable.value.file ?: return
        if (job?.isActive == true) return
        val app = getApplication<Application>()
        job = viewModelScope.launch {
            mutable.update { it.copy(installing = true, error = null, installNote = null) }
            try {
                val check = withContext(Dispatchers.IO) { ApkInstaller.verify(app, file) }
                if (!check.passed) {
                    mutable.update { it.copy(installing = false, error = check.error) }
                    return@launch
                }
                val mode = prefs.mode
                val silentReady = ApkInstaller.canInstallSilently()
                if (mode == InstallMode.HARMONY) {
                    runAdbInstall(app, file)
                    return@launch
                }
                if (mode == InstallMode.SILENT && !silentReady) {
                    mutable.update {
                        it.copy(installing = false, error = "没有可用的 Shizuku，请先在设置里授权，或把安装方式改成「自动」")
                    }
                    return@launch
                }
                if (mode != InstallMode.SYSTEM && silentReady) {
                    mutable.update { it.copy(installChannel = "shizuku", installNote = "正在通过 Shizuku 静默安装…") }
                    mutable.value.release?.version?.let(prefs::markPending)
                    val result = withContext(Dispatchers.IO) {
                        ApkInstaller.silentInstall(app, file, prefs.relaunchAfterInstall)
                    }
                    if (result.ok) {
                        mutable.update {
                            it.copy(installing = false, installChannel = "shizuku", installNote = result.message)
                        }
                        return@launch
                    }
                    // 静默失败先尝试系统通道；但未知来源被禁时别去弹安装器——
                    // 那只会得到一句"不允许安装未知来源应用"，不如直接告诉用户怎么开门。
                    if (!InstallGate.allowed(app)) {
                        mutable.update {
                            it.copy(
                                installing = false, installChannel = "system",
                                needsInstallPermission = true, blockedBySource = true,
                                error = InstallGate.blockedTip()
                            )
                        }
                        return@launch
                    }
                    val launched = startSystemInstall(app, file)
                    mutable.update {
                        it.copy(
                            installing = false,
                            installChannel = "system",
                            installNote = if (launched) "${result.message}，已改用系统安装器" else null,
                            error = if (launched) null else result.message
                        )
                    }
                    return@launch
                }
                if (!InstallGate.allowed(app) && ApkInstaller.preferAdb(app)) {
                    // 华为手表上「未知来源」经常连设置页都没有：与其让用户撞墙再点
                    // 「改用 ADB」，不如这一次就直接从 ADB 走。
                    runAdbInstall(app, file)
                    return@launch
                }
                if (!InstallGate.allowed(app)) {
                    mutable.update {
                        it.copy(
                            installing = false,
                            needsInstallPermission = true,
                            blockedBySource = true,
                            error = InstallGate.blockedTip()
                        )
                    }
                    return@launch
                }
                mutable.value.release?.version?.let(prefs::markPending)
                val launched = startSystemInstall(app, file)
                mutable.update {
                    it.copy(
                        installing = false,
                        installChannel = "system",
                        installNote = if (launched) "已打开系统安装界面，请确认安装" else null,
                        error = if (launched) null else "此手表无法打开安装器，安装包已保存在 Download 文件夹"
                    )
                }
            } catch (e: CancellationException) { throw e }
              catch (e: Exception) { mutable.update { it.copy(installing = false, error = e.message ?: "安装失败") } }
        }
    }

    /**
     * HarmonyOS ADB 通道的完整一轮：安装 + 落盘日志 + 回填界面。
     *
     * 日志不管成败都写。装不上时界面只能放一句概括，而真正拦人的是
     * `pm install` 的英文回显和脚本里每一步的结果，那才是下次修问题的依据。
     */
    private suspend fun runAdbInstall(app: Application, file: File) {
        mutable.update {
            it.copy(installChannel = "harmony", installNote = "正在通过 HarmonyOS ADB 安装…")
        }
        mutable.value.release?.version?.let(prefs::markPending)
        val result = withContext(Dispatchers.IO) {
            ApkInstaller.harmonyInstall(app, file, prefs.adbHost, prefs.adbPort)
        }
        val logPath = withContext(Dispatchers.IO) {
            InstallLog.write(
                app,
                buildString {
                    appendLine("通道：HarmonyOS ADB ${prefs.adbHost}:${prefs.adbPort}")
                    appendLine("结果：${if (result.ok) "成功" else "失败"}")
                    appendLine("提示：${result.message}")
                    appendLine()
                    append(result.detail)
                }
            )
        }
        mutable.update {
            it.copy(
                installing = false,
                installChannel = "harmony",
                installNote = if (result.ok) result.message
                else logPath?.let { path -> "详细日志已存到 $path" },
                error = if (result.ok) null else result.message
            )
        }
    }

    private fun startSystemInstall(app: Application, file: File): Boolean {
        // 会话安装能拿到失败原因；个别厂商 ROM 不支持时退回 ACTION_VIEW。
        if (ApkInstaller.sessionInstall(app, file)) return true
        return ApkInstaller.launchInstaller(app, file)
    }

    internal fun consumeInstallPermissionRequest() {
        mutable.update { it.copy(needsInstallPermission = false) }
    }

    /**
     * 打开「允许安装未知应用」设置。
     *
     * 标准入口在各家 ROM 上未必存在（华为手表尤其），InstallGate 会按
     * 标准页 → 厂商管家 → 安全设置 → 设置首页 的顺序找，一个都打不开就明说，
     * 而不是让用户对着"请先允许安装此来源的应用"反复点确认。
     */
    internal fun openInstallSettings() {
        val jump = InstallGate.openSettings(getApplication())
        mutable.update {
            it.copy(
                needsInstallPermission = false,
                // 清掉拦截标记：否则确认键会一直跳设置，永远走不到"真的重试一次"。
                // 重新点安装时会再查一次权限，没开门会重新被拦，闭环是安全的。
                blockedBySource = false,
                installNote = if (jump.opened) "已打开系统设置，允许本应用安装后回来点「安装」"
                else "这台手表打不开「未知来源」设置页，请改用 HarmonyOS ADB 模式，或在电脑上执行 adb install"
            )
        }
    }

    /** 未知来源走不通时的正路：切到 HarmonyOS ADB（pm install 不受这项权限限制）并立即重试。 */
    internal fun installViaAdb() {
        prefs.mode = InstallMode.HARMONY
        mutable.update { it.copy(blockedBySource = false, needsInstallPermission = false, error = null) }
        install()
    }

    internal fun dismiss() { job?.cancel(); mutable.update { it.copy(visible = false, downloading = false, installing = false) } }
    internal fun installError(message: String) { mutable.update { it.copy(error = message) } }

    private companion object {
        const val DAY_MS = 24L * 60 * 60 * 1000
    }
}
