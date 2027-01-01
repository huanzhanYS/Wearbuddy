package com.wearbuddy.nxym.presentation

import android.app.Application
import androidx.compose.runtime.*
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.ViewModelStore
import androidx.test.platform.app.InstrumentationRegistry
import androidx.wear.compose.material3.AppScaffold
import com.wearbuddy.nxym.data.*
import com.wearbuddy.nxym.presentation.screens.TaskDetailContent
import com.wearbuddy.nxym.presentation.screens.AskCard
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import com.wearbuddy.nxym.presentation.theme.WearbuddyTheme
import com.wearbuddy.nxym.vm.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ConversationFlowTest {
    @get:Rule val compose = createComposeRule()
    private val app get() = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application

    @Test fun emptyListThenDraftAndComposerReturnToChat() {
        val registry = app.getSharedPreferences("wearbuddy_accounts", 0)
        val oldActive = registry.getString("active", null)
        val oldIds = registry.getStringSet("ids", emptySet())!!.toSet()
        val oldOnboarding = CloudSettings.isOnboardingCompleted(app)
        val accounts = AccountStore(app)
        val profile = accounts.create()
        val owner = ViewModelStore()
        try {
            CloudSettings.setOnboardingCompleted(app, true)
            profile.baseUrl = "https://127.0.0.1:1"
            profile.saveSession("test-local")
            profile.cookies.absorb(mapOf("Set-Cookie" to listOf("local=fixture; Path=/")), profile.baseUrl)
            accounts.activate(profile)
            val vm = AppViewModel(app)
            owner.put("vm", vm)
            compose.setContent { WearbuddyApp(vm) }
            compose.onNodeWithText("还没有会话").assertExists()
            compose.onNodeWithContentDescription("语音输入").assertDoesNotExist()
            compose.onNodeWithText("新对话").performClick()
            compose.waitUntil(5000) { vm.ui.value.overlay == Overlay.NewChat }
            compose.waitUntil(5000) { compose.onAllNodesWithContentDescription(stringsOf("zh").composeTitle).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription("语音输入").assertDoesNotExist()
            compose.onNodeWithContentDescription(stringsOf("zh").composeTitle)
                .assertIsDisplayed()
                .performSemanticsAction(SemanticsActions.OnClick) { it() }
            compose.waitUntil(5000) { vm.ui.value.overlay == Overlay.Compose(null) }
            compose.waitUntil(5000) { compose.onAllNodesWithText("粘贴").fetchSemanticsNodes().isNotEmpty() }
            for (label in listOf("文件", "图片", "粘贴")) compose.onNodeWithText(label).assertIsDisplayed()
            compose.onAllNodes(hasScrollAction() and hasAnyDescendant(hasText("粘贴"))).onLast().performTouchInput { swipeUp() }
            compose.onNodeWithText("语音输入").assertDoesNotExist()
            compose.onNodeWithText("换行").assertDoesNotExist()
            compose.onNodeWithText("发送").assertIsDisplayed().assertIsNotEnabled()
            compose.runOnIdle { assertEquals(Overlay.Compose(null), vm.ui.value.overlay); vm.closeOverlay() }
            compose.onNodeWithContentDescription("选择模型")
                .assertIsDisplayed()
                .performSemanticsAction(SemanticsActions.OnClick) { it() }
            compose.runOnIdle { assertEquals(Overlay.ModelPicker, vm.ui.value.overlay); vm.closeOverlay() }
            compose.onNodeWithContentDescription(stringsOf("zh").composeTitle).assertIsDisplayed()
            compose.onNodeWithContentDescription("语音输入").assertDoesNotExist()
            compose.runOnIdle { vm.closeOverlay() }
            compose.onNodeWithText("还没有会话").assertDoesNotExist()
            compose.onNodeWithContentDescription("语音输入").assertDoesNotExist()
            compose.onNodeWithText("发送第一条消息").performClick()
            compose.runOnIdle { assertEquals(Overlay.NewChat, vm.ui.value.overlay) }
        } finally {
            compose.runOnIdle { owner.clear() }
            CloudSettings.setOnboardingCompleted(app, oldOnboarding)
            registry.edit().putString("active", oldActive).putStringSet("ids", oldIds).commit()
            app.deleteSharedPreferences("wearbuddy_account_${profile.profileId}")
        }
    }

    @Test fun firstLaunchShowsWelcomeThenAgreementsThenLoginWithoutChats() {
        val registry = app.getSharedPreferences("wearbuddy_accounts", 0)
        val oldActive = registry.getString("active", null)
        val oldIds = registry.getStringSet("ids", emptySet())!!.toSet()
        val oldOnboarding = CloudSettings.isOnboardingCompleted(app)
        val accounts = AccountStore(app)
        val freshProfile = accounts.create()
        val owner = ViewModelStore()
        try {
            CloudSettings.setOnboardingCompleted(app, false)
            accounts.activate(freshProfile)
            val vm = AppViewModel(app)
            owner.put("vm", vm)
            compose.setContent { WearbuddyApp(vm) }
            compose.onNodeWithText("欢迎使用").assertIsDisplayed()
            compose.onNodeWithText("会话").assertDoesNotExist()
            compose.onNodeWithText("项目").assertDoesNotExist()
            compose.onNodeWithText("下一步").performClick()
            compose.onAllNodesWithText("用户协议").onFirst().assertIsDisplayed()
            compose.onNodeWithText("隐私协议").assertExists()
            compose.onNodeWithText("法律协议").assertExists()
            compose.onNode(hasScrollAction()).performTouchInput { swipeUp() }
            compose.onNodeWithText("同意并继续").performClick()
            compose.onNodeWithText("账号").assertIsDisplayed()
            compose.onNodeWithText("验证码").assertIsDisplayed()
            compose.onNodeWithText("登录").assertIsEnabled()
            compose.onNodeWithText("会话").assertDoesNotExist()
            compose.onNodeWithText("账号").performClick()
            compose.onNode(hasSetTextAction()).performTextInput("13800000001")
            compose.onNode(hasSetTextAction()).performImeAction()
            compose.onNodeWithText("登录").performClick()
            compose.onNodeWithText("请先输入验证码").assertIsDisplayed()
            compose.onNodeWithText("点击输入验证码").performClick()
            compose.onNodeWithText("发送验证码").assertIsEnabled()
            compose.onNode(hasSetTextAction()).performTextInput("123456")
            compose.onNode(hasSetTextAction()).performImeAction()
            compose.onNodeWithText("登录").performClick()
            compose.onNodeWithText("请先获取验证码").assertIsDisplayed()
            compose.runOnIdle {
                vm.setLoginPhone("13800000002")
                assertEquals("", vm.ui.value.login.code)
            }
        } finally {
            compose.runOnIdle { owner.clear() }
            CloudSettings.setOnboardingCompleted(app, oldOnboarding)
            registry.edit().putString("active", oldActive).putStringSet("ids", oldIds).commit()
            app.deleteSharedPreferences("wearbuddy_account_${freshProfile.profileId}")
        }
    }

    @Test fun opensAtLatestAndKeepsArtifactsOutsideTheConversationTarget() {
        val task = Task("test", "历史记录", TaskStatus.DONE, ExecEnv.CLOUD, 0, 0,
            result = TaskResult(emptyList(), listOf(Artifact("报告.txt", "artifact:report")) +
                (2..6).map { Artifact("文件 $it.txt", "artifact:file-$it") }))
        val messages = (1..24).map { ChatMessage(ChatRole.ASSISTANT, "历史消息 $it") }
        var state by mutableStateOf(UiState(overlay = Overlay.TaskDetail(task.id), tasks = listOf(task), history = messages))
        val owner = ViewModelStore()
        val vm = AppViewModel(app)
        owner.put("vm", vm)
        try {
            compose.setContent { WearbuddyTheme { AppScaffold { TaskDetailContent(state, vm) } } }
            compose.onNodeWithText("历史消息 24").assertIsDisplayed()
            compose.onNodeWithText("报告.txt").assertDoesNotExist()
            compose.onNodeWithContentDescription("语音输入").assertDoesNotExist()
            val list = compose.onNode(hasScrollAction())
            list.performTouchInput { swipeDown(startY = height * .25f, endY = height * .75f) }
            list.performScrollToNode(hasText("历史消息 10"))
            val reader = compose.onNodeWithText("历史消息 10")
            val top = reader.getUnclippedBoundsInRoot().top
            compose.runOnIdle {
                state = state.copy(history = messages + ChatMessage(ChatRole.ASSISTANT, "最新消息"))
            }
            reader.assertIsDisplayed()
            assertEquals(top, reader.getUnclippedBoundsInRoot().top)
            list.performTouchInput { click(center) }
            compose.onNodeWithContentDescription("回到最新消息").performClick()
            compose.onNodeWithText("最新消息").assertIsDisplayed()
            compose.onNodeWithContentDescription("回到最新消息").assertIsNotEnabled()
            compose.onNodeWithText("报告.txt").assertDoesNotExist()
            list.performScrollToNode(hasText("云端产物 · 6"))
            compose.onNodeWithText("云端产物 · 6").performClick()
            list.performScrollToNode(hasText("报告.txt"))
            compose.onNodeWithText("报告.txt").assertIsDisplayed()
            val indexForKey = list.fetchSemanticsNode().config[SemanticsProperties.IndexForKey]
            val latestMessageIndex = indexForKey("message:" + messages.size)
            assertTrue(latestMessageIndex >= 0)
            assertTrue(indexForKey("artifact:artifact:report") > indexForKey("latest-message"))
            list.performScrollToIndex(indexForKey("browse-workspace"))
            list.performTouchInput { click(center) }
            compose.onNodeWithContentDescription("回到最新消息").performClick()
            compose.onNodeWithText("最新消息").assertIsDisplayed()
            compose.onNodeWithContentDescription("选择模型").assertIsDisplayed()
            list.performTouchInput { swipeUp(startY = height * .75f, endY = height * .25f) }
            compose.onNodeWithContentDescription("选择模型").assertDoesNotExist()
            compose.onNodeWithContentDescription("回到最新消息").assertDoesNotExist()
            compose.onNodeWithContentDescription(stringsOf("zh").composeTitle).assertDoesNotExist()
            list.performTouchInput { swipeDown(startY = height * .25f, endY = height * .75f) }
            compose.onNodeWithContentDescription("选择模型").assertDoesNotExist()
            list.performTouchInput { click(center) }
            compose.onNodeWithContentDescription("选择模型").assertIsDisplayed()
        } finally { compose.runOnIdle { owner.clear() } }
    }

    @Test fun pendingQuestionsOpenAutomaticallyAndShowNewQuestions() {
        val first = AskQuestion(listOf(AskItem("format", "想要什么格式？")), requestId = "first")
        val next = AskQuestion(listOf(AskItem("language", "想用什么语言？")), requestId = "next")
        val task = Task("ask-test", "待确认的任务", TaskStatus.WORKING, ExecEnv.CLOUD, 0, 0)
        var state by mutableStateOf(UiState(overlay = Overlay.TaskDetail(task.id), tasks = listOf(task)))
        val owner = ViewModelStore()
        val vm = AppViewModel(app)
        owner.put("vm", vm)
        try {
            compose.setContent { WearbuddyTheme { AppScaffold { TaskDetailContent(state, vm) } } }
            compose.onNodeWithText("确认").assertDoesNotExist()
            compose.runOnIdle {
                state = state.copy(tasks = listOf(task.copy(status = TaskStatus.BLOCKED, ask = first)))
            }
            compose.onNodeWithText("想要什么格式？").assertIsDisplayed()
            compose.onNodeWithText("确认").assertIsNotEnabled()
            compose.runOnIdle {
                state = state.copy(tasks = listOf(task.copy(status = TaskStatus.BLOCKED, ask = next)))
            }
            compose.onNodeWithText("想用什么语言？").assertIsDisplayed()
            compose.onNodeWithText("想要什么格式？").assertDoesNotExist()
            compose.runOnIdle { state = state.copy(tasks = listOf(task)) }
            compose.onNodeWithText("确认").assertDoesNotExist()
        } finally { compose.runOnIdle { owner.clear() } }
    }

    @Test fun askCardWaitsForConfirmationAndHasASeparateCancelAction() {
        val option = AskOption("markdown", "Markdown", "纯文本")
        val ask = AskQuestion(listOf(AskItem("format", "想要什么格式？", options = listOf(option))))
        val submissions = mutableListOf<Map<String, AskPick>?>()
        compose.setContent {
            WearbuddyTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    AskCard(ask, busy = false) { submissions.add(it) }
                }
            }
        }
        compose.onNodeWithText("想要什么格式？").assertIsDisplayed()
        val scroll = compose.onNode(hasScrollAction())
        scroll.performScrollToNode(hasText("确认"))
        compose.onNodeWithText("确认").assertIsNotEnabled()
        scroll.performScrollToNode(hasText("Markdown"))
        compose.onNodeWithText("Markdown").performClick().assertIsSelected()
        compose.runOnIdle { assertTrue(submissions.isEmpty()) }
        scroll.performScrollToNode(hasText("确认"))
        compose.onNodeWithText("确认").performClick()
        compose.onNodeWithText("取消").performClick()
        compose.runOnIdle {
            assertEquals(listOf(mapOf("format" to AskPick(listOf(option))), null), submissions)
        }
    }
}
