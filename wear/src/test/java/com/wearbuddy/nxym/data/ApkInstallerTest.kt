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

    @Test fun harmonyScriptTriesFourStrategiesAndAlwaysRestores() {
        val script = ApkInstaller.harmonyInstallScript("/data/local/tmp/x.apk")
        // 四步必须按代价从低到高排：原样装 → 关校验 → 换调用身份 → 伪装市场来源
        val marks = (1..4).map { script.indexOf("WB_TRY$it:") }
        assertTrue("四种方式都要出现在脚本里", marks.all { it > 0 })
        assertEquals("策略顺序不能乱", marks.sorted(), marks)
        assertTrue("第二步要关掉 APK 校验", script.contains("verifier_verify_adb_installs 0"))
        assertTrue("第二步要放行未知来源", script.contains("install_non_market_apps 1"))
        assertTrue("第二步要放行自身的安装权限", script.contains("appops set com.wearbuddy.nxym"))
        assertTrue("第三步要换成电脑 adb 的调用身份", script.contains("-i com.android.shell --user 0"))
        assertTrue("第四步要伪装市场来源", script.contains("com.huawei.appmarket"))
        // 结论标记要在四步之后
        val result = script.indexOf("WB_RESULT:")
        assertTrue(result > marks[3])
        // 解冻必须无条件执行（不是"成功才解冻"），且不能碰用户自己冻结的安装器
        val enable = script.indexOf("pm enable")
        assertTrue("装完必须解冻", enable > result)
        assertTrue(script.contains("pm list packages -d"))
        assertTrue(script.contains("[ \"\$d\" = 0 ]"))
        // 临时包要清理
        assertTrue(script.trimEnd().endsWith("rm -f /data/local/tmp/x.apk"))
    }

    @Test fun harmonyOutcomeIsParsedFromMarks() {
        // 第一条就成功
        val first = ApkInstaller.parseHarmonyOutcome(
            "WB_ID:uid=2000(shell)\nWB_TRY1:Success\nWB_RESULT:0\n"
        )
        assertTrue(first.installed)
        assertEquals(1, first.strategy)

        // 走到第三步才成（换调用身份），并记录了冻结动作
        val third = ApkInstaller.parseHarmonyOutcome(
            "WB_TRY1:Failure [INSTALL_FAILED_USER_RESTRICTED]\n" +
                "WB_STAGE:unlock\nWB_FROZEN\n" +
                "WB_TRY2:Failure [INSTALL_FAILED_USER_RESTRICTED]\n" +
                "WB_TRY3:Success\n" +
                "WB_RESULT:0\n"
        )
        assertTrue(third.installed)
        assertEquals(3, third.strategy)
        assertTrue(third.frozen)

        // 四条全失败：原因取最后一条非空回显，而不是空串
        val failed = ApkInstaller.parseHarmonyOutcome(
            "WB_TRY1:Failure [INSTALL_FAILED_USER_RESTRICTED: Install canceled by user]\n" +
                "WB_TRY2:Failure [INSTALL_FAILED_USER_RESTRICTED: Install canceled by user]\n" +
                "WB_TRY3:\n" +
                "WB_RESULT:1\n"
        )
        assertTrue(!failed.installed)
        assertTrue(failed.failure.contains("USER_RESTRICTED"))

        // 没有 WB_RESULT（进程被 pm 结束）：不能当成失败
        val killed = ApkInstaller.parseHarmonyOutcome("Performing Streamed Install")
        assertTrue(!killed.installed)
    }

    @Test fun sectionStopsAtNextMark() {
        val output = "WB_TRY1:Failure [A]\nWB_TRY2:Success\nWB_RESULT:0"
        assertEquals("Failure [A]", ApkInstaller.section(output, "WB_TRY1")?.trim())
        assertEquals("Success", ApkInstaller.section(output, "WB_TRY2")?.trim())
        assertEquals("0", ApkInstaller.section(output, "WB_RESULT")?.trim())
        assertEquals(null, ApkInstaller.section(output, "WB_TRY9"))
    }

    @Test fun harmonyFailuresAreExplainedWithoutContradiction() {
        // 已经在 HarmonyOS 模式里，不能再提示"请用 HarmonyOS 模式"
        val inHarmony = ApkInstaller.explain(
            "Failure [INSTALL_FAILED_USER_RESTRICTED: Install canceled by user]", 1, harmony = true
        )
        assertTrue(inHarmony.contains("拒绝"))
        assertTrue("要带上 pm 的原文，否则没法判断是哪一层拦的", inHarmony.contains("USER_RESTRICTED"))
        assertTrue(!inHarmony.contains("请用 HarmonyOS 模式"))

        // 其它通道仍指向 HarmonyOS 模式
        val elsewhere = ApkInstaller.explain("Error: Installation of this package is not allowed", 1)
        assertTrue(elsewhere.contains("HarmonyOS"))
        assertTrue(ApkInstaller.explain("Failure [INSTALL_FAILED_HUAWEI_VERIFY_FAILED]", 1).contains("HarmonyOS"))
    }

    @Test fun huaweiWatchIsDetected() {
        assertTrue(ApkInstaller.isHuaweiWatch("HUAWEI", "HUAWEI"))
        assertTrue(ApkInstaller.isHuaweiWatch("HONOR", "honor"))
        assertTrue(ApkInstaller.isHuaweiWatch("Huawei", "harmony"))
        assertTrue(!ApkInstaller.isHuaweiWatch("samsung", "samsung"))
        assertTrue(!ApkInstaller.isHuaweiWatch("Xiaomi", "Redmi"))
    }

    @Test fun diagnoseScriptCoversTheDecidingFactors() {
        val script = ApkInstaller.diagnoseScript("com.example.app")
        listOf("id=", "pm=", "nonmarket=", "verifier=", "adbconfirm=", "appops", "disabled=", "market=")
            .forEach { assertTrue("体检要包含 $it", script.contains(it)) }
        assertTrue("要能看出调用身份", script.contains("com.example.app"))
        assertTrue(script.trimEnd().endsWith("echo WB_DIAG:end"))
    }

    @Test fun diagnoseSummaryStaysOneLine() {
        val report = """
            WB_DIAG:begin
            id=uid=2000(shell) gid=2000(shell)
            model=HUAWEI WATCH 4
            pm=/system/bin/pm
            free=1.2G
            nonmarket=1
            verifier=0
            adbconfirm=0
            disabled=android.packageinstaller
            market=com.huawei.appmarket
            WB_DIAG:end
        """.trimIndent()
        val summary = ApkInstaller.summarise(report)
        assertTrue(summary.contains("pm 可用"))
        assertTrue(summary.contains("shell"))
        assertTrue(summary.contains("com.huawei.appmarket"))
        assertTrue("体检摘要不能换行，否则对话框排版会乱", !summary.contains('\n'))
        // 只有 hdc 没有 pm 的设备要明确说出来，而不是显示 "pm 可用"
        assertTrue(ApkInstaller.summarise("pm=none\n").contains("hdc"))
    }
}
