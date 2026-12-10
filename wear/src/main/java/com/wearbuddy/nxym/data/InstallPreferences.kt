package com.wearbuddy.nxym.data

import android.content.Context

/**
 * 应用内安装方式。
 *
 * - [AUTO]：Shizuku 可用就走静默安装，不可用自动退回系统安装器；
 * - [SILENT]：只用 Shizuku 静默安装，不可用时给出明确提示，不弹系统安装器；
 * - [HARMONY]：HarmonyOS 手表模式，自连本机 adbd（无线调试）执行 pm install；
 * - [SYSTEM]：始终交给系统安装器（会弹出确认界面）。
 */
internal enum class InstallMode(val key: String) {
    AUTO("auto"), SILENT("silent"), HARMONY("harmony"), SYSTEM("system");

    companion object {
        fun of(value: String?): InstallMode = entries.firstOrNull { it.key == value } ?: AUTO
    }
}

/**
 * 安装偏好与安装回执。属于设备而不是账号，所以单独放一个 preferences 文件，
 * 切换账号后不变。
 */
internal class InstallPreferences(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("wearbuddy_device", Context.MODE_PRIVATE)

    init {
        // 早期版本可能把地址留在 WLAN IP 上；HarmonyOS 手表一律以本机 5555 为准。
        if (!prefs.getBoolean(KEY_ADB_FIXED, false)) {
            prefs.edit()
                .putString(KEY_ADB_HOST, DEFAULT_ADB_HOST)
                .putInt(KEY_ADB_PORT, DEFAULT_ADB_PORT)
                .putBoolean(KEY_ADB_FIXED, true)
                .apply()
        }
    }

    var mode: InstallMode
        get() = InstallMode.of(prefs.getString(KEY_MODE, null))
        set(value) = prefs.edit().putString(KEY_MODE, value.key).apply()

    /** 静默安装会结束当前进程，安装完成后尝试自动回到应用。 */
    var relaunchAfterInstall: Boolean
        get() = prefs.getBoolean(KEY_RELAUNCH, true)
        set(value) = prefs.edit().putBoolean(KEY_RELAUNCH, value).apply()

    /**
     * HarmonyOS 模式下的 adbd 地址与端口，固定为 `127.0.0.1:5555`：
     * 手表打开「无线调试 / 本机调试」后 adbd 就监听在本机 5555。
     */
    var adbHost: String
        get() = prefs.getString(KEY_ADB_HOST, DEFAULT_ADB_HOST).orEmpty()
        set(value) = prefs.edit().putString(KEY_ADB_HOST, value.trim()).apply()

    var adbPort: Int
        get() = prefs.getInt(KEY_ADB_PORT, DEFAULT_ADB_PORT)
        set(value) = prefs.edit().putInt(KEY_ADB_PORT, value.coerceIn(1, 65535)).apply()

    /** 正在安装的目标版本号；下次启动时用它判断"装完了没有"。 */
    var pendingVersion: String
        get() = prefs.getString(KEY_PENDING_VERSION, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_PENDING_VERSION, value).apply()

    var pendingAt: Long
        get() = prefs.getLong(KEY_PENDING_AT, 0L)
        set(value) = prefs.edit().putLong(KEY_PENDING_AT, value).apply()

    /** 系统安装器 / 会话安装最近一次回执（状态码 + 原因），用于启动后提示。 */
    var lastInstallStatus: Int
        get() = prefs.getInt(KEY_LAST_STATUS, STATUS_NONE)
        set(value) = prefs.edit().putInt(KEY_LAST_STATUS, value).apply()

    var lastInstallMessage: String
        get() = prefs.getString(KEY_LAST_MESSAGE, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_LAST_MESSAGE, value).apply()

    fun markPending(version: String) {
        prefs.edit()
            .putString(KEY_PENDING_VERSION, version)
            .putLong(KEY_PENDING_AT, System.currentTimeMillis())
            .apply()
    }

    fun clearPending() {
        prefs.edit().remove(KEY_PENDING_VERSION).remove(KEY_PENDING_AT).apply()
    }

    fun recordResult(status: Int, message: String?) {
        prefs.edit()
            .putInt(KEY_LAST_STATUS, status)
            .putString(KEY_LAST_MESSAGE, message.orEmpty().take(300))
            .apply()
    }

    fun clearResult() {
        prefs.edit().remove(KEY_LAST_STATUS).remove(KEY_LAST_MESSAGE).apply()
    }

    companion object {
        const val STATUS_NONE = Int.MIN_VALUE
        const val DEFAULT_ADB_HOST = "127.0.0.1"
        const val DEFAULT_ADB_PORT = 5555
        private const val KEY_MODE = "install_mode"
        private const val KEY_ADB_FIXED = "install_adb_fixed"
        private const val KEY_RELAUNCH = "install_relaunch"
        private const val KEY_ADB_HOST = "install_adb_host"
        private const val KEY_ADB_PORT = "install_adb_port"
        private const val KEY_PENDING_VERSION = "install_pending_version"
        private const val KEY_PENDING_AT = "install_pending_at"
        private const val KEY_LAST_STATUS = "install_last_status"
        private const val KEY_LAST_MESSAGE = "install_last_message"
    }
}
