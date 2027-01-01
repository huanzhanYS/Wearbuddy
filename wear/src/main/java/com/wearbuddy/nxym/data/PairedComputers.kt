package com.wearbuddy.nxym.data

import org.json.JSONObject

/** Device types verified against the desktop client's PC_DEVICE_TYPES. */
internal fun parsePairedComputers(data: JSONObject): List<WorkBuddyCloudClient.PairedComputer> {
    val devices = data.optJSONArray("devices") ?: error("电脑列表格式不正确")
    return (0 until devices.length()).mapNotNull { index ->
        val device = devices.optJSONObject(index) ?: return@mapNotNull null
        val id = device.optString("deviceId").takeIf { it.isNotBlank() } ?: return@mapNotNull null
        if (device.optString("deviceType").lowercase() !in setOf("local", "pc", "desktop")) return@mapNotNull null
        WorkBuddyCloudClient.PairedComputer(id,
            device.optString("displayName").ifBlank { device.optString("deviceName") }.ifBlank { id.take(8) },
            device.optBoolean("onlineFlag"), device.optInt("remoteViewFlag") != 2)
    }.distinctBy { it.id }.sortedByDescending { it.online }
}
