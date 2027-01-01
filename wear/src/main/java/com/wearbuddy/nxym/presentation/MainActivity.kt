package com.wearbuddy.nxym.presentation

import android.Manifest
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.ViewModelProvider
import com.wearbuddy.nxym.data.TaskStatus
import com.wearbuddy.nxym.vm.AppViewModel

/** 入口：整屏 Compose，主题与根路由见 [WearbuddyApp]。 */
class MainActivity : ComponentActivity() {
    private var started = false
    private val screenReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: android.content.Context, intent: Intent) {
            ViewModelProvider(this@MainActivity)[AppViewModel::class.java].setForeground(started)
        }
    }
    private val notifications by lazy { TaskNotifications(this) }
    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        com.wearbuddy.nxym.data.CrashLog.install(this)
        val viewModel = ViewModelProvider(this)[AppViewModel::class.java]
        androidx.core.content.ContextCompat.registerReceiver(this, screenReceiver,
            android.content.IntentFilter().apply { addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_SCREEN_OFF) },
            androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
        if (savedInstanceState == null) handleNotification(intent)
        setContent {
            val state by viewModel.ui.collectAsState()
            val task = state.activeTask
            LaunchedEffect(task?.id, task?.status) {
                if (task?.status == TaskStatus.WORKING && notifications.shouldRequestPermission()) {
                    notifications.createChannel(state.language)
                    notifications.markRequested()
                    permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            WearbuddyApp(viewModel, ViewModelProvider(this)[com.wearbuddy.nxym.vm.UpdateViewModel::class.java])
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNotification(intent)
    }

    private fun handleNotification(intent: Intent) {
        notifications.taskFrom(intent)?.let { (profileId, taskId) ->
            ViewModelProvider(this)[AppViewModel::class.java].openCompletedTask(profileId, taskId)
        }
    }

    override fun onStart() {
        super.onStart()
        started = true
        val app = ViewModelProvider(this)[AppViewModel::class.java]
        // 先更新前台状态，内部会顺带判定登录时效要不要弹提醒。
        app.setForeground(true)
        // 有登录时效提醒时先不检查更新，等提醒关掉后再检查（见 WearbuddyApp）。
        if (app.ui.value.loginAlert == null) {
            ViewModelProvider(this)[com.wearbuddy.nxym.vm.UpdateViewModel::class.java].check()
        }
    }

    override fun onStop() {
        super.onStop()
        started = false
        ViewModelProvider(this)[AppViewModel::class.java].setForeground(false)
    }

    override fun onDestroy() {
        unregisterReceiver(screenReceiver)
        super.onDestroy()
    }
}
