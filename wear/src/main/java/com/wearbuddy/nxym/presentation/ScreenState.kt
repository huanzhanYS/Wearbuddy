package com.wearbuddy.nxym.presentation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.wear.compose.foundation.LocalScreenIsActive
import kotlinx.coroutines.flow.StateFlow

internal val LocalHarmonyAdaptationEnabled = staticCompositionLocalOf { false }

/** Adaptation suspends hidden/background page subscriptions, resuming with the newest value. */
@Composable
internal fun <T> StateFlow<T>.collectAsScreenState(): State<T> {
    if (!LocalHarmonyAdaptationEnabled.current) return collectAsState()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val active = LocalScreenIsActive.current
    val state = remember(this) { mutableStateOf(value) }
    LaunchedEffect(this, lifecycle, active) {
        if (active) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            collect { state.value = it }
        }
    }
    return state
}
