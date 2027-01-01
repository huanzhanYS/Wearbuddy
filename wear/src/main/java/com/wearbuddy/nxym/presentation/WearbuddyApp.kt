package com.wearbuddy.nxym.presentation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.wear.compose.foundation.LocalScreenIsActive
import androidx.wear.compose.foundation.SwipeToDismissValue
import androidx.wear.compose.foundation.edgeSwipeToDismiss
import androidx.wear.compose.foundation.pager.HorizontalPager
import androidx.wear.compose.foundation.pager.rememberPagerState
import androidx.wear.compose.foundation.rememberSwipeToDismissBoxState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.HorizontalPagerScaffold
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.SwipeToDismissBox
import com.wearbuddy.nxym.presentation.pages.SettingsPage
import com.wearbuddy.nxym.presentation.pages.TasksPage
import com.wearbuddy.nxym.presentation.screens.AboutScreen
import com.wearbuddy.nxym.presentation.screens.AddProjectScreen
import com.wearbuddy.nxym.presentation.screens.AgentsScreen
import com.wearbuddy.nxym.presentation.screens.ArtifactsScreen
import com.wearbuddy.nxym.presentation.screens.CheckinScreen
import com.wearbuddy.nxym.presentation.screens.CloudToolScreen
import com.wearbuddy.nxym.presentation.screens.CloudToolsScreen
import com.wearbuddy.nxym.presentation.screens.ComposeScreen
import com.wearbuddy.nxym.presentation.screens.GrowthPlanScreen
import com.wearbuddy.nxym.presentation.screens.LoginScreen
import com.wearbuddy.nxym.presentation.screens.ModelPickerScreen
import com.wearbuddy.nxym.presentation.screens.OnboardingScreen
import com.wearbuddy.nxym.presentation.screens.SessionsScreen
import com.wearbuddy.nxym.presentation.screens.StorageScreen
import com.wearbuddy.nxym.presentation.screens.TaskDetailScreen
import com.wearbuddy.nxym.presentation.screens.WorkspaceScreen
import com.wearbuddy.nxym.presentation.theme.WearbuddyTheme
import com.wearbuddy.nxym.vm.AppViewModel
import com.wearbuddy.nxym.vm.CloudModule
import com.wearbuddy.nxym.vm.Overlay
import com.wearbuddy.nxym.vm.parentOverlayOf
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * 应用根：
 * 1. 首次启动展示单次欢迎与协议引导（[OnboardingScreen]）；
 * 2. 未登录时直接展示登录页（[LoginScreen]），不展示会话主页；
 * 3. 已登录展示双分页（会话 / 我的），子页面以完整父子栈覆盖显示，左边缘右滑无缝返回父级页面。
 */
@Composable
fun WearbuddyApp(viewModel: AppViewModel, updateModel: com.wearbuddy.nxym.vm.UpdateViewModel? = null) {
    val ui = viewModel.ui

    val onboardingCompleted by rememberStateOf(ui) { it.onboardingCompleted }
    val loggedIn by rememberStateOf(ui) { it.loggedIn }
    val overlay by rememberStateOf(ui) { it.overlay }
    val themeColor by rememberStateOf(ui) { it.themeColor }
    val language by rememberStateOf(ui) { it.language }
    val fontScale by rememberStateOf(ui) { it.fontScale }
    val hapticsEnabled by rememberStateOf(ui) { it.hapticsEnabled }
    val toast by rememberStateOf(ui) { it.toast }
    val harmony by rememberStateOf(ui) { it.harmony }
    val loginAlert by rememberStateOf(ui) { it.loginAlert }
    val loginExpiresAt by rememberStateOf(ui) { it.loginExpiresAt }
    val reduceMotion = harmony.motionReduced || androidx.wear.compose.foundation.LocalReduceMotion.current

    CompositionLocalProvider(
        LocalStrings provides stringsOf(language),
        LocalHapticsEnabled provides hapticsEnabled,
        LocalRoundToast provides viewModel::showToast,
        LocalHarmonyAdaptationEnabled provides harmony.enabled
    ) {
        WearbuddyTheme(themeColor = themeColor, fontScale = fontScale, reduceMotion = reduceMotion) {
            RoundToastHost(toast, blurEnabled = !(harmony.enabled && harmony.disableBlur)) {
                AppScaffold {
                    when {
                        !onboardingCompleted -> {
                            OnboardingScreen(onComplete = viewModel::completeOnboarding)
                        }

                        !loggedIn -> {
                            LoginScreen(actions = viewModel)
                        }

                        else -> {
                            val pagerState = rememberPagerState(initialPage = 0) { 2 }
                            val scope = rememberCoroutineScope()
                            val currentOverlay = overlay
                            Box(Modifier.fillMaxSize()) {
                                BackHandler(enabled = currentOverlay == null && pagerState.currentPage > 0) {
                                    scope.launch {
                                        if (reduceMotion) pagerState.scrollToPage(pagerState.currentPage - 1)
                                        else pagerState.animateScrollToPage(pagerState.currentPage - 1)
                                    }
                                }
                                CompositionLocalProvider(LocalScreenIsActive provides (currentOverlay == null)) {
                                    HorizontalPagerScaffold(pagerState = pagerState) {
                                        HorizontalPager(state = pagerState) { page ->
                                            when (page) {
                                                0 -> TasksPage(actions = viewModel)
                                                else -> SettingsPage(
                                                    actions = viewModel,
                                                    onCheckUpdate = { updateModel?.check(true) }
                                                )
                                            }
                                        }
                                    }
                                }
                                if (currentOverlay != null) {
                                    BackHandler { viewModel.closeOverlay() }
                                    val snapshot = ui.value
                                    val stack = generateSequence(currentOverlay) { parentOverlayOf(it, snapshot) }
                                        .toList().asReversed()
                                    stack.forEachIndexed { depth, screen ->
                                        key(screen) {
                                            OverlayScreen(
                                                screen, depth, active = screen == currentOverlay,
                                                onSwipedAway = viewModel::closeOverlay, viewModel = viewModel
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 登录时效提醒优先：提醒还在时不检查更新，关掉后再补一次，
                    // 这样两个弹窗不会互相盖住，顺序也符合「先提醒、再更新」。
                    var hadLoginAlert by remember { mutableStateOf(false) }
                    // 点「去登录」时别再弹更新，用户正要去处理登录。
                    var skipUpdateCheck by remember { mutableStateOf(false) }
                    LaunchedEffect(loginAlert) {
                        if (loginAlert != null) {
                            hadLoginAlert = true
                        } else if (hadLoginAlert) {
                            hadLoginAlert = false
                            if (skipUpdateCheck) skipUpdateCheck = false else updateModel?.check()
                        }
                    }
                    loginAlert?.let { level ->
                        com.wearbuddy.nxym.presentation.screens.LoginExpiryDialog(
                            level = level,
                            expiresAt = loginExpiresAt,
                            onDismiss = viewModel::dismissLoginAlert,
                            onLogin = {
                                skipUpdateCheck = true
                                viewModel.dismissLoginAlert()
                                viewModel.openAccounts()
                            }
                        )
                    }
                    if (updateModel != null) com.wearbuddy.nxym.presentation.screens.UpdateDialog(updateModel)
                }
            }
        }
    }
}

/** 覆盖层容器：只有从左边缘起的右滑才会返回，页面中间的横滑不再触发返回。 */
@Composable
private fun OverlayScreen(overlay: Overlay, depth: Int, active: Boolean, onSwipedAway: () -> Unit, viewModel: AppViewModel) {
    if (overlay == Overlay.NewChat) {
        val edgeBack = Modifier.pointerInput(active) {
            var fromEdge = false
            var distance = 0f
            detectHorizontalDragGestures(
                onDragStart = { position -> fromEdge = active && position.x < size.width * .15f; distance = 0f },
                onDragEnd = { if (fromEdge && distance > size.width * .25f) onSwipedAway() },
                onHorizontalDrag = { change, delta -> if (fromEdge) { distance += delta; change.consume() } }
            )
        }
        Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black).zIndex(1f + depth)) {
            com.wearbuddy.nxym.presentation.screens.NewChatScreen(viewModel, edgeBack)
        }
        return
    }
    val dismissState = rememberSwipeToDismissBoxState()
    val edgeModifier = if (active) Modifier.edgeSwipeToDismiss(dismissState) else Modifier
    LaunchedEffect(active, dismissState.currentValue) {
        if (active && dismissState.currentValue == SwipeToDismissValue.Dismissed) onSwipedAway()
    }

    SwipeToDismissBox(state = dismissState, modifier = Modifier.fillMaxSize().zIndex(1f + depth), userSwipeEnabled = active) { isBackground ->
        if (isBackground) return@SwipeToDismissBox
        val visible = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
        val layer = if (active) visible else visible.semantics { hideFromAccessibility() }
        CompositionLocalProvider(LocalScreenIsActive provides (active && LocalScreenIsActive.current)) {
            Box(layer) {
                when (overlay) {
                    is Overlay.AutomationEditor -> com.wearbuddy.nxym.presentation.screens.AutomationEditorScreen(viewModel,
                        overlay.id?.let { com.wearbuddy.nxym.data.CloudEntry(it, overlay.title, overlay.summary, configuration = overlay.configuration) }, edgeModifier)
                    Overlay.ComputerPicker -> {
                        val visibility = remember { MutableTransitionState(false).apply { targetState = true } }
                        AnimatedVisibility(
                            visibleState = visibility, modifier = Modifier.fillMaxSize(),
                            enter = fadeIn(animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec()) +
                                scaleIn(initialScale = .92f, animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec())
                        ) { com.wearbuddy.nxym.presentation.screens.ComputerPickerScreen(viewModel, edgeModifier) }
                    }
                    Overlay.NewChat -> com.wearbuddy.nxym.presentation.screens.NewChatScreen(viewModel, edgeModifier)
                    is Overlay.TaskDetail -> TaskDetailScreen(viewModel, edgeModifier)
                    is Overlay.Compose -> ComposeScreen(viewModel, overlay.taskId, edgeModifier)
                    Overlay.AddProject -> AddProjectScreen(viewModel, edgeModifier)
                    Overlay.ModelPicker -> ModelPickerScreen(viewModel, edgeModifier)
                    Overlay.Login -> LoginScreen(viewModel, edgeModifier)
                    Overlay.Accounts -> com.wearbuddy.nxym.presentation.screens.AccountsScreen(viewModel, edgeModifier)
                    Overlay.About -> AboutScreen(onBack = viewModel::closeOverlay, modifier = edgeModifier)
                    Overlay.Storage -> StorageScreen(onBack = viewModel::closeOverlay, modifier = edgeModifier)
                    Overlay.Harmony -> com.wearbuddy.nxym.presentation.screens.HarmonyScreen(viewModel, edgeModifier)
                    Overlay.Artifacts -> ArtifactsScreen(viewModel, edgeModifier)
                    Overlay.Sessions -> SessionsScreen(viewModel, edgeModifier)
                    Overlay.Agents -> AgentsScreen(viewModel, edgeModifier)
                    Overlay.Checkin -> CheckinScreen(viewModel, edgeModifier)
                    Overlay.Credits -> com.wearbuddy.nxym.presentation.screens.CreditsScreen(viewModel, edgeModifier)
                    Overlay.GrowthPlan -> GrowthPlanScreen(viewModel, edgeModifier)
                    Overlay.CloudTools -> CloudToolsScreen(viewModel, edgeModifier)
                    Overlay.Workspace -> WorkspaceScreen(viewModel, edgeModifier)
                    is CloudModule -> CloudToolScreen(overlay.destination, viewModel, edgeModifier, overlay.entry)
                }
            }
        }
    }
}

/** 按选择器订阅 UiState 的单个字段，只有该字段真正变化时才重组读取处。 */
@Composable
private fun <T> rememberStateOf(
    flow: kotlinx.coroutines.flow.StateFlow<com.wearbuddy.nxym.vm.UiState>,
    selector: (com.wearbuddy.nxym.vm.UiState) -> T
): androidx.compose.runtime.State<T> =
    androidx.compose.runtime.remember(flow, selector) {
        flow.map(selector).distinctUntilChanged()
    }.collectAsState(initial = remember(flow) { selector(flow.value) })
