package com.wearbuddy.nxym.data

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings

/**
 * 「允许安装未知来源应用」这道门。
 *
 * 单独抽出来的原因有两个：
 *  1. 系统设置页在各家 ROM 上位置完全不同，华为/鸿蒙经常连标准页都没有，
 *     `ACTION_MANAGE_UNKNOWN_APP_SOURCES` 打不开时不能静默失败——否则用户会卡在
 *     「点安装 → 提示不允许 → 再点还是不允许」的死循环里，还以为应用坏了；
 *  2. 「这条错误是不是被未知来源拦住了」要能单测，不能靠肉眼认字符串。
 */
object InstallGate {

    /** 打开设置的结果：成功时带上打开的是哪个入口，失败说明这台设备一个都没有。 */
    data class Jump(val opened: Boolean, val page: String = "")

    /**
     * 是否允许本应用安装未知来源。API 26 以下没有这个开关，一律视为允许。
     * 拆成纯函数是为了能在 JVM 单测里固定各种组合。
     */
    fun allowedFor(canRequest: Boolean, sdkInt: Int = Build.VERSION.SDK_INT): Boolean =
        sdkInt < Build.VERSION_CODES.O || canRequest

    fun allowed(context: Context): Boolean = allowedFor(
        runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(false)
    )

    /**
     * 依次尝试各家 ROM 的「允许安装未知应用」入口，返回第一个真的能打开的。
     *
     * 顺序刻意从精确到宽泛：先试只针对本应用的开关（用户改起来最省事），
     * 再试厂商管家里的未知来源/纯净模式页，最后才退到通用安全设置首页，
     * 让用户自己找。
     */
    fun openSettings(context: Context): Jump {
        for ((page, intent) in candidates(context)) {
            if (start(context, intent)) return Jump(true, page)
        }
        return Jump(false)
    }

    private fun candidates(context: Context): List<Pair<String, Intent>> = buildList {
        // 1. 标准入口：直接定位到本应用的开关（Android 8+）
        add("unknown_sources" to Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        ))
        // 2. 不带包名的标准列表页，个别 ROM 只认这种
        add("unknown_sources" to Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES))
        // 3. 华为 / 鸿蒙：标准页常年不存在，手机管家里另有入口
        add("huawei_unknown" to component(
            "com.huawei.systemmanager",
            "com.huawei.systemmanager.appcontrol.activity.UnknownSourceAppActivity"
        ))
        add("huawei_unknown" to component(
            "com.huawei.systemmanager",
            "com.huawei.systemmanager.appcontrol.activity.UnknownSourceAppActivity"
        ).putExtra("android.intent.extra.PACKAGE_NAME", context.packageName))
        // 4. 华为纯净模式：开启时任何第三方安装都会被拦，且「允许未知来源」灰掉
        add("pure_mode" to component(
            "com.huawei.systemmanager",
            "com.huawei.systemmanager.puremode.activity.PureModeActivity"
        ))
        // 5. 兜底：安全设置 → 应用设置 → 设置首页
        add("security" to Intent(Settings.ACTION_SECURITY_SETTINGS))
        add("apps" to Intent(Settings.ACTION_APPLICATION_SETTINGS))
        add("settings" to Intent(Settings.ACTION_SETTINGS))
    }

    private fun component(pkg: String, cls: String): Intent =
        Intent().setComponent(ComponentName(pkg, cls))

    private fun start(context: Context, intent: Intent): Boolean = runCatching {
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }.isSuccess

    /** 这些字样出现时，基本可以断定是"不让装未知来源"而不是包坏了/空间不够。 */
    private val BLOCK_HINTS = listOf(
        "install_failed_user_restricted",
        "install_failed_blocked",
        "status_failure_blocked",
        "unknown source",
        "unknown app",
        "not allowed",
        "unknown_sources",
        "未知来源",
        "不允许安装",
        "禁止安装",
        "纯净模式"
    )

    /** 判断一条安装失败消息是不是被未知来源（含纯净模式）拦下的。 */
    fun isSourceBlocked(message: String?): Boolean {
        if (message.isNullOrBlank()) return false
        val lower = message.lowercase()
        return BLOCK_HINTS.any { lower.contains(it) }
    }

    /** 被拦住时给用户看的完整出路，顺序按"最省事的先试"排。 */
    fun blockedTip(): String =
        "系统禁止安装未知来源应用。可以：① 点「去开启」在设置里允许本应用安装；" +
            "② 华为/鸿蒙手表若开着「纯净模式」，先到设置里退出；" +
            "③ 直接改用 HarmonyOS ADB 模式，它走 shell 安装，不需要这项权限"
}
