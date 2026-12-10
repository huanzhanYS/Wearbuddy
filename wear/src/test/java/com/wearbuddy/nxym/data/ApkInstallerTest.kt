package com.wearbuddy.nxym.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 静默安装的输出解析与失败原因翻译，都是纯逻辑，不依赖设备。 */
class ApkInstallerTest {
    @Test fun exitCodeIsReadFromShellEcho() {
        assertEquals(0, ApkInstaller.parseExitCode("Success\nEXIT:0"))
        assertEquals(1, ApkInstaller.parseExitCode("Failure [INSTALL_FAILED_INVALID_APK]\nEXIT:1"))
        // 进程被系统结束（更新自身时的正常情况）没有回显。
        assertEquals(null, ApkInstaller.parseExitCode("Performing Streamed Install"))
        assertEquals(null, ApkInstaller.parseExitCode(""))
        // 超时用 124 标记，避免和"被系统结束"混为一谈。
        assertEquals(124, ApkInstaller.parseExitCode("Performing Streamed Install\nEXIT:124"))
    }

    @Test fun failuresAreTranslatedForWatchScreen() {
        val cases = mapOf(
            "Failure [INSTALL_FAILED_UPDATE_INCOMPATIBLE: Package ... signatures do not match]" to "签名或版本不兼容",
            "Failure [INSTALL_FAILED_VERSION_DOWNGRADE]" to "版本低于",
            "Failure [INSTALL_FAILED_INSUFFICIENT_STORAGE]" to "存储空间不足",
            "Failure [INSTALL_PARSE_FAILED_NOT_APK]" to "安装包损坏",
            "Failure [INSTALL_FAILED_USER_RESTRICTED]" to "系统限制了安装",
            "Failure [INSTALL_FAILED_ABORTED]" to "安装被取消"
        )
        for ((output, expected) in cases) {
            val text = ApkInstaller.explain(output, 1)
            assertTrue("$output -> $text", text.contains(expected))
            assertTrue("信息应简短", text.length <= 120)
        }
        assertTrue(ApkInstaller.explain("some unknown error", 2).contains("some unknown error"))
        assertTrue(ApkInstaller.explain("", 3).contains("代码 3"))
        assertTrue(ApkInstaller.explain("Performing Streamed Install", 124).contains("超时"))
    }

    @Test fun loopbackStaysFirstWhateverIsSaved() {
        // HarmonyOS 手表的 adbd 就在本机 5555：不管偏好里存了什么，127.0.0.1 都排第一
        assertEquals(listOf("127.0.0.1"), ApkInstaller.adbHostOrder("", emptyList()))
        // localhost 与 127.0.0.1 视同同一个地址，不重复追加
        assertEquals(listOf("127.0.0.1"), ApkInstaller.adbHostOrder("127.0.0.1", listOf("127.0.0.1")))
        assertEquals(listOf("127.0.0.1"), ApkInstaller.adbHostOrder("localhost", emptyList()))
        assertEquals(
            listOf("127.0.0.1", "192.168.1.9", "192.168.1.8"),
            ApkInstaller.adbHostOrder(" 192.168.1.9 ", listOf("192.168.1.8", "192.168.1.9", ""))
        )
        assertEquals(listOf("127.0.0.1", "192.168.1.8"), ApkInstaller.adbHostOrder("", listOf("192.168.1.8")))
    }

    @Test fun installModeFallsBackToAuto() {
        assertEquals(InstallMode.AUTO, InstallMode.of(null))
        assertEquals(InstallMode.AUTO, InstallMode.of(""))
        assertEquals(InstallMode.AUTO, InstallMode.of("unknown"))
        assertEquals(InstallMode.SILENT, InstallMode.of("silent"))
        assertEquals(InstallMode.HARMONY, InstallMode.of("harmony"))
        assertEquals(InstallMode.SYSTEM, InstallMode.of("system"))
    }

    @Test fun harmonyScriptFreezesInstallerBeforeInstallingAndRestoresAfter() {
        val script = ApkInstaller.harmonyInstallScript("/data/local/tmp/x.apk")
        val disable = script.indexOf("pm disable-user --user 0")
        val install = script.indexOf("pm install -r -d -t /data/local/tmp/x.apk")
        val enable = script.indexOf("pm enable")
        assertTrue("要先冻结安装器", disable in 0 until install)
        assertTrue("安装后必须解冻", enable > install)
        // 解冻要跟着安装走，而不是跟成功与否走：脚本里不能有 "&& pm enable"
        assertTrue(script.contains("echo EXIT:"))
        // 原本被用户冻结的安装器不能被我们顺手解冻
        assertTrue(script.contains("pm list packages -d"))
        assertTrue(script.contains("[ \"\$d\" = 0 ]"))
        // 临时包要清理
        assertTrue(script.trimEnd().endsWith("rm -f /data/local/tmp/x.apk"))
    }

    @Test fun harmonyFailuresAreExplained() {
        val text = ApkInstaller.explain("Error: Installation of this package is not allowed", 1)
        assertTrue(text.contains("HarmonyOS"))
        val failure = ApkInstaller.explain("Failure [INSTALL_FAILED_HUAWEI_VERIFY_FAILED]", 1)
        assertTrue(failure.contains("HarmonyOS"))
    }
}
