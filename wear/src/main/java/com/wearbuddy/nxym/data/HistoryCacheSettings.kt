package com.wearbuddy.nxym.data

import android.content.Context

/** Conversation caching is a device preference shared by every account and watch model. */
internal class HistoryCacheSettings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("conversation_cache_settings", Context.MODE_PRIVATE)
    var enabled: Boolean
        get() = prefs.getBoolean("enabled", true)
        set(value) { prefs.edit().putBoolean("enabled", value).apply() }
}
