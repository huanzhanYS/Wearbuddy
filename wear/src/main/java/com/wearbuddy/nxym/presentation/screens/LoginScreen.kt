package com.wearbuddy.nxym.presentation.screens

import com.wearbuddy.nxym.presentation.collectAsScreenState

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.SwipeToDismissValue
import androidx.wear.compose.foundation.edgeSwipeToDismiss
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.foundation.rememberSwipeToDismissBoxState
import com.wearbuddy.nxym.presentation.AdaptiveCircularProgressIndicator as CircularProgressIndicator
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SwipeToDismissBox
import androidx.wear.compose.material3.Text
import com.wearbuddy.nxym.presentation.LocalStrings
import com.wearbuddy.nxym.presentation.plus
import com.wearbuddy.nxym.presentation.rememberClickHaptic
import com.wearbuddy.nxym.data.CloudSettings
import com.wearbuddy.nxym.presentation.stringsOf
import com.wearbuddy.nxym.vm.AppViewModel
import com.wearbuddy.nxym.vm.LoginMethod
import com.wearbuddy.nxym.vm.QrLoginState

private enum class EditingField {
    PHONE,
    CODE
}

/** 主界面始终可以点登录。短信的发送和重发放在验证码输入页。 */
@Composable
fun LoginScreen(
    actions: AppViewModel,
    modifier: Modifier = Modifier
) {
    val state by actions.ui.collectAsScreenState()
    val s = LocalStrings.current
    val form = state.login
    val context = androidx.compose.ui.platform.LocalContext.current
    val verification = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { result -> actions.resumeSecurityVerification(result.resultCode == android.app.Activity.RESULT_OK) }
    LaunchedEffect(form.verificationUrl) {
        form.verificationUrl?.let { url -> verification.launch(android.content.Intent(context,
            com.wearbuddy.nxym.presentation.SecurityVerificationActivity::class.java)
            .putExtra("url", url).putExtra("profile", form.verificationProfile)) }
    }
    val edgeOpacity by animateFloatAsState(if (state.toast == null) 1f else 0f,
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(), label = "Login action")
    val haptic = rememberClickHaptic()
    var editing by rememberSaveable { mutableStateOf<EditingField?>(null) }

    if (state.loginMethod == LoginMethod.QR) {
        QrLoginScreen(
            state = state.qrLogin,
            onBack = { haptic(); actions.setLoginMethod(LoginMethod.CODE) },
            onAgain = { haptic(); actions.openQrLogin() },
            modifier = modifier
        )
        return
    }

    Box(modifier = modifier.fillMaxSize()) {
        val listState = rememberTransformingLazyColumnState()
        val screen = LocalConfiguration.current
        val horizontal = (screen.screenWidthDp * .085f).dp
        val top = (screen.screenHeightDp * .18f).dp.coerceAtLeast(34.dp)
        ScreenScaffold(
            scrollState = listState,
            contentPadding = PaddingValues(0.dp),
            edgeButton = {
                EdgeButton(
                    modifier = Modifier.alpha(edgeOpacity),
                    onClick = { haptic(); actions.submitLogin() },
                    enabled = state.toast == null && !form.submitting && !form.sending
                ) {
                    if (form.submitting) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Text(s.submitLogin, maxLines = 1, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        ) { padding ->
            TransformingLazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = padding + PaddingValues(
                    start = horizontal,
                    end = horizontal,
                    top = top,
                    bottom = 6.dp
                ),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item(key = "phone-capsule") {
                    LoginCapsuleCard(
                        icon = Icons.Rounded.Person,
                        title = s.accountLabel,
                        value = form.phone,
                        placeholder = s.phonePlaceholder,
                        enabled = !form.submitting && !form.sending,
                        highlighted = form.phone.isNotEmpty(),
                        onClick = {
                            haptic()
                            actions.clearToast()
                            editing = EditingField.PHONE
                        }
                    )
                }

                item(key = "code-capsule") {
                    LoginCapsuleCard(
                        icon = Icons.Rounded.Lock,
                        title = s.codeLabel,
                        value = form.code,
                        placeholder = s.codeInputHint,
                        enabled = !form.submitting && !form.sending,
                        highlighted = form.code.isNotEmpty(),
                        onClick = {
                            haptic()
                            if (form.phone.length == 11) {
                                actions.clearToast()
                                editing = EditingField.CODE
                            } else actions.showToast(s.invalidPhone)
                        }
                    )
                }

                item(key = "qr-capsule") {
                    LoginCapsuleCard(
                        icon = Icons.Rounded.QrCodeScanner,
                        title = s.loginByQr,
                        value = "",
                        placeholder = s.qrLoginHint,
                        enabled = !form.submitting && !form.sending,
                        highlighted = false,
                        onClick = {
                            haptic()
                            actions.clearToast()
                            actions.setLoginMethod(LoginMethod.QR)
                        }
                    )
                }
            }
        }

        editing?.let { target ->
            val dismissState = rememberSwipeToDismissBoxState()
            LaunchedEffect(target, dismissState.currentValue) {
                if (dismissState.currentValue == SwipeToDismissValue.Dismissed) {
                    editing = null
                }
            }
            BackHandler { editing = null }
            SwipeToDismissBox(state = dismissState, userSwipeEnabled = true) { isBackground ->
                if (isBackground) return@SwipeToDismissBox
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                        .edgeSwipeToDismiss(dismissState)
                ) {
                    when (target) {
                        EditingField.PHONE -> LoginInputSubScreen(
                            title = s.enterPhoneTitle,
                            initialValue = form.phone,
                            placeholder = s.phonePlaceholder,
                            maxLength = 11,
                            keyboardType = KeyboardType.Phone,
                            onConfirm = { value ->
                                actions.setLoginPhone(value)
                                editing = null
                            }
                        )
                        EditingField.CODE -> LoginInputSubScreen(
                            title = s.enterCodeTitle,
                            initialValue = form.code,
                            placeholder = s.codePlaceholder,
                            maxLength = 6,
                            keyboardType = KeyboardType.Number,
                            edgeOpacity = edgeOpacity,
                            onSendCode = actions::sendLoginCode,
                            sending = form.sending,
                            countdown = form.countdown,
                            canSend = form.phone.length == 11,
                            onConfirm = { value ->
                                actions.setLoginCode(value)
                                editing = null
                            }
                        )
                    }
                }
            }
        }
    }
}

/** 仿参考样式的胶囊输入入口：左侧图标 + 右侧双行标题/内容，已填写时带蓝色描边。 */
@Composable
private fun LoginCapsuleCard(
    icon: ImageVector,
    title: String,
    value: String,
    placeholder: String,
    enabled: Boolean,
    highlighted: Boolean,
    onClick: () -> Unit
) {
    val borderModifier = if (highlighted) {
        Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary, CircleShape)
    } else {
        Modifier
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 50.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .then(borderModifier)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = title,
            modifier = Modifier.size(22.dp),
            tint = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
            Spacer(Modifier.height(1.dp))
            Text(
                text = value.ifEmpty { placeholder },
                style = MaterialTheme.typography.bodySmall,
                color = if (value.isEmpty()) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun LoginInputSubScreen(
    title: String,
    initialValue: String,
    placeholder: String,
    maxLength: Int,
    keyboardType: KeyboardType,
    edgeOpacity: Float = 1f,
    onSendCode: (() -> Unit)? = null,
    sending: Boolean = false,
    countdown: Int = 0,
    canSend: Boolean = true,
    onConfirm: (String) -> Unit
) {
    val s = LocalStrings.current
    val haptic = rememberClickHaptic()
    val focusManager = LocalFocusManager.current
    val focusRequester = remember { FocusRequester() }
    val listState = rememberTransformingLazyColumnState()
    var draft by rememberSaveable(title) { mutableStateOf(initialValue) }
    var focused by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose { focusManager.clearFocus(force = true) }
    }

    val shape = RoundedCornerShape(24.dp)
    val showBorder = focused || draft.isNotEmpty()
    val sendMode = onSendCode != null && draft.isEmpty()
    fun finishInput() {
        focusManager.clearFocus()
        onConfirm(draft)
    }

    ScreenScaffold(
        scrollState = listState,
        contentPadding = PaddingValues(0.dp),
        edgeButton = {
            EdgeButton(
                modifier = Modifier.alpha(edgeOpacity),
                onClick = {
                    haptic()
                    if (sendMode) {
                        focusManager.clearFocus()
                        onSendCode?.invoke()
                    } else finishInput()
                },
                enabled = edgeOpacity > .9f && (!sendMode || (canSend && !sending && countdown <= 0))
            ) {
                when {
                    !sendMode -> Text(s.confirm, maxLines = 1, fontWeight = FontWeight.SemiBold)
                    sending -> CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    countdown > 0 -> Text("${countdown}s", maxLines = 1)
                    else -> Text(s.sendCode, maxLines = 1, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    ) { padding ->
        TransformingLazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = padding + PaddingValues(
                start = 14.dp,
                end = 14.dp,
                top = 28.dp,
                bottom = 8.dp
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item(key = "header") {
                ListHeader(modifier = Modifier.fillMaxWidth(), transformation = null) {
                    Text(title)
                }
            }
            item(key = "input-box") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(shape)
                        .background(
                            if (focused) MaterialTheme.colorScheme.surfaceContainerHigh
                            else MaterialTheme.colorScheme.surfaceContainer
                        )
                        .then(
                            if (showBorder) Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary, shape)
                            else Modifier
                        )
                        .clickable { focusRequester.requestFocus() }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (draft.isEmpty()) {
                        Text(
                            text = placeholder,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = draft,
                        onValueChange = { raw ->
                            draft = raw.filter { it.isDigit() }.take(maxLength)
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = keyboardType,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = { finishInput() }
                        ),
                        textStyle = TextStyle(
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester)
                            .onFocusChanged { focused = it.isFocused }
                    )
                }
            }
        }
    }
}


/** 扫码登录子页：手表显示二维码，手机扫码后当键盘输入，登录仍在本机完成。 */
@Composable
private fun QrLoginScreen(
    state: QrLoginState,
    onBack: () -> Unit,
    onAgain: () -> Unit,
    modifier: Modifier = Modifier
) {
    val s = LocalStrings.current
    val english = s === stringsOf(CloudSettings.LANG_EN)
    val listState = rememberTransformingLazyColumnState()
    ScreenScaffold(
        scrollState = listState,
        modifier = modifier,
        contentPadding = PaddingValues(0.dp),
        edgeButton = { EdgeButton(onClick = onBack) { Text(s.loginByCode, maxLines = 1) } }
    ) { padding ->
        TransformingLazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = padding + PaddingValues(start = 14.dp, end = 14.dp, top = 28.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            item(key = "qr-title") {
                ListHeader(modifier = Modifier.fillMaxWidth(), transformation = null) { Text(s.qrLogin) }
            }
            qrLoginItems(state = state, english = english, onAgain = onAgain)
        }
    }
}
