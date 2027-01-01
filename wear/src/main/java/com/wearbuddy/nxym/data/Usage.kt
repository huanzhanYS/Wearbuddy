package com.wearbuddy.nxym.data

/** 账号积分用量，来自 `/billing/meter` 下的接口。 */
data class UsagePack(
    val name: String,
    val total: Double,
    val left: Double,
    /** 服务端状态原值（valid / usedUp / expired…）。 */
    val status: String? = null,
    /** 到期时间原始字符串，服务端用的格式是 `yyyy-MM-dd HH:mm:ss`。 */
    val expireAt: String? = null
)

data class UsageSnapshot(
    val packs: List<UsagePack>,
    /** 今日请求次数；接口没返回时为 null。 */
    val todayRequests: Int? = null
) {
    val total: Double get() = packs.sumOf { it.total }
    val left: Double get() = packs.sumOf { it.left }
    val used: Double get() = (total - left).coerceAtLeast(0.0)
}


/**
 * 积分包在列表里的 key：同一个订阅的多个资源包经常同名同额度，
 * 只用 name + total（或只用 name）会撞 key，LazyColumn 会直接抛异常闪退，
 * 所以必须带上序号。
 */
fun usagePackKey(index: Int, pack: UsagePack): String = "pack:$index:${pack.name}:${pack.total}"

/** 积分显示：整数不带小数点。 */
fun formatCredit(value: Double): String =
    if (value % 1.0 == 0.0) value.toLong().toString()
    else String.format(java.util.Locale.US, "%.1f", value)

/** 服务端积分包状态转成中文标签；未知值原样返回，避免瞎猜。 */
fun creditStatusLabel(status: String?): String = when (status?.trim()?.lowercase().orEmpty()) {
    "", "valid", "active", "normal", "available" -> "有效"
    "usedup", "used_up", "exhausted", "depleted", "empty" -> "已用尽"
    "expired", "overdue" -> "已过期"
    "frozen", "locked" -> "已冻结"
    else -> status?.trim().orEmpty()
}

/**
 * 到期时间文案：服务端给的是 `yyyy-MM-dd HH:mm:ss`，只保留日期，
 * 并算出还剩几天（向上取整，当天到期单独提示）。
 */
fun creditExpiryLabel(raw: String?, now: Long = System.currentTimeMillis()): String? {
    val text = raw?.trim().orEmpty()
    if (text.isEmpty()) return null
    val day = text.substringBefore(' ')
    if (day.length != 10) return text
    val date = runCatching {
        java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).apply { isLenient = false }.parse(day)
    }.getOrNull() ?: return day
    val days = kotlin.math.ceil((date.time - now) / 86_400_000.0).toInt()
    return when {
        days < 0 -> "$day 已过期"
        days == 0 -> "$day 今天到期"
        else -> "$day 剩 $days 天"
    }
}
