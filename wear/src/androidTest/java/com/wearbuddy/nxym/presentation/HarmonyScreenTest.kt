package com.wearbuddy.nxym.presentation

import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.wear.compose.material3.AppScaffold
import com.wearbuddy.nxym.data.HarmonyOptions
import com.wearbuddy.nxym.presentation.screens.HarmonyContent
import com.wearbuddy.nxym.presentation.theme.WearbuddyTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class HarmonyScreenTest {
    @get:Rule val compose = createComposeRule()

    @Test fun hiddenAdaptedPagesPauseUpdatesAndResumeWithTheLatestValue() {
        val values = kotlinx.coroutines.flow.MutableStateFlow(1)
        var visible by mutableStateOf(true)
        compose.setContent {
            CompositionLocalProvider(LocalHarmonyAdaptationEnabled provides true,
                androidx.wear.compose.foundation.LocalScreenIsActive provides visible) {
                val value by values.collectAsScreenState()
                androidx.wear.compose.material3.Text("缓存计数 $value")
            }
        }
        compose.onNodeWithText("缓存计数 1").assertExists()
        compose.runOnIdle { visible = false }
        compose.waitForIdle()
        compose.runOnIdle { values.value = 2 }
        compose.waitForIdle()
        compose.onNodeWithText("缓存计数 1").assertExists()
        compose.runOnIdle { visible = true }
        compose.waitForIdle()
        compose.onNodeWithText("缓存计数 2").assertExists()
    }

    @Test fun adaptationStartsDisabledAndEachOptionCanBeChangedSeparately() {
        var options by mutableStateOf(HarmonyOptions())
        compose.setContent { WearbuddyTheme(reduceMotion = options.motionReduced) { AppScaffold {
            HarmonyContent(options, false, { options = it }, {})
        } } }
        val list = compose.onNode(hasScrollAction())
        list.performScrollToNode(hasText("减少动画"))
        compose.onNode(hasText("减少动画") and hasClickAction()).assertIsNotEnabled()
        list.performScrollToNode(hasText("启用适配"))
        compose.onNode(hasText("启用适配") and hasClickAction()).performClick()
        compose.runOnIdle { assertTrue(options.enabled); assertTrue(options.motionReduced) }
        list.performScrollToNode(hasText("减少动画"))
        compose.onNode(hasText("减少动画") and hasClickAction()).performClick()
        compose.runOnIdle { assertFalse(options.reduceMotion); assertTrue(options.saveBackgroundData) }
        list.performScrollToNode(hasText("后台暂停同步"))
        compose.onNode(hasText("后台暂停同步") and hasClickAction()).performClick()
        compose.runOnIdle { assertTrue(options.backgroundPaused); assertFalse(options.reduceMotion) }
    }
}
