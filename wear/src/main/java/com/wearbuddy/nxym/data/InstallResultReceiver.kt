package com.wearbuddy.nxym.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller

/**
 * 接收 PackageInstaller 会话的安装回执。
 *
 * - `STATUS_PENDING_USER_ACTION`：普通应用没有 INSTALL_PACKAGES，系统会先让我们
 *   把确认界面拉起来，这一步不做的话会话会一直挂着；
 * - 其余状态落盘成回执：更新自身时进程通常会在替换前被结束，回执只在
 *   "还没走到替换"的失败场景（签名冲突、空间不足等）里能收到。
 */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ApkInstaller.ACTION_INSTALL_RESULT) return
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            @Suppress("DEPRECATION")
            val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
            if (confirm != null) {
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { context.startActivity(confirm) }
            }
            return
        }
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        InstallPreferences(context).recordResult(status, message)
    }
}
