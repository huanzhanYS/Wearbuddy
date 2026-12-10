package com.wearbuddy.nxym.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「未知来源」这道门的判定逻辑：不依赖设备，纯字符串 + 版本比较。
 * 之所以要测，是因为搞错方向会让用户以为应用坏了——明明是系统拦的。
 */
class InstallGateTest {

    @Test fun oldAndroidHasNoUnknownSourcesSwitch() {
        // API 26 以下没有这个开关，不管查询结果是什么都算允许
        assertTrue(InstallGate.allowedFor(canRequest = false, sdkInt = 25))
        assertTrue(InstallGate.allowedFor(canRequest = true, sdkInt = 25))
    }

    @Test fun newAndroidFollowsTheSwitch() {
        assertTrue(InstallGate.allowedFor(canRequest = true, sdkInt = 26))
        assertFalse(InstallGate.allowedFor(canRequest = false, sdkInt = 26))
        assertFalse(InstallGate.allowedFor(canRequest = false, sdkInt = 34))
    }

    @Test fun blockedMessagesAreRecognised() {
        val blocked = listOf(
            "INSTALL_FAILED_USER_RESTRICTED",
            "Failure [INSTALL_FAILED_USER_RESTRICTED: Install canceled by user]",
            "STATUS_FAILURE_BLOCKED",
            "Package com.x is not allowed to install",
            "installs from unknown sources are disabled",
            "不允许安装未知来源应用",
            "已禁止安装未知来源的应用",
            "当前处于纯净模式，无法安装"
        )
        blocked.forEach { message ->
            assertTrue("应识别为未知来源拦截：$message", InstallGate.isSourceBlocked(message))
        }
    }

    @Test fun otherFailuresAreNotMistakenForBlocking() {
        val others = listOf(
            "INSTALL_FAILED_INSUFFICIENT_STORAGE",
            "INSTALL_FAILED_VERSION_DOWNGRADE",
            "INSTALL_PARSE_FAILED_NO_CERTIFICATES",
            "INSTALL_FAILED_UPDATE_INCOMPATIBLE",
            null,
            "",
            "   "
        )
        others.forEach { message ->
            assertFalse("不该误判：$message", InstallGate.isSourceBlocked(message))
        }
    }

    @Test fun tipMentionsAllThreeWaysOut() {
        val tip = InstallGate.blockedTip()
        // 三条出路缺一不可：开设置、退纯净模式、换 ADB
        assertTrue(tip.contains("去开启"))
        assertTrue(tip.contains("纯净模式"))
        assertTrue(tip.contains("ADB"))
    }
}
