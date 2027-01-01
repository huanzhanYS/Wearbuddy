package com.wearbuddy.nxym.data

import android.content.Context

data class HarmonyOptions(
    val enabled: Boolean = false,
    val reduceMotion: Boolean = true,
    val saveBackgroundData: Boolean = true,
    val pauseInBackground: Boolean = false,
    val batchStreamUpdates: Boolean = true,
    val disableBlur: Boolean = true,
    val simpleStreaming: Boolean = true
) {
    val motionReduced: Boolean get() = enabled && reduceMotion
    val backgroundPaused: Boolean get() = enabled && pauseInBackground
    val backgroundThrottled: Boolean get() = enabled && saveBackgroundData
}

/** Device preferences stay independent of accounts. All adaptation is opt-in. */
internal class HarmonySettings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("harmony_adaptation", Context.MODE_PRIVATE)
    fun read() = HarmonyOptions(prefs.getBoolean("enabled", false), prefs.getBoolean("motion", true),
        prefs.getBoolean("background", true), prefs.getBoolean("pause", false),
        prefs.getBoolean("batch", true), prefs.getBoolean("blur", true), prefs.getBoolean("plain_stream", true))
    fun write(value: HarmonyOptions) { prefs.edit().putBoolean("enabled", value.enabled).putBoolean("motion", value.reduceMotion)
        .putBoolean("background", value.saveBackgroundData).putBoolean("pause", value.pauseInBackground)
        .putBoolean("batch", value.batchStreamUpdates).putBoolean("blur", value.disableBlur)
        .putBoolean("plain_stream", value.simpleStreaming).apply() }
}
