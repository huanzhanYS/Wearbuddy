package com.wearbuddy.nxym.data

/**
 * 登录时效的计算与展示。
 *
 * 云端的网关会话由 Keycloak SSO cookie 支撑，cookie 自身带过期时间；
 * 拿不到明确过期时间时（服务端下发的是会话 cookie），按 [DEFAULT_TTL_MS] 兜底。
 * 这里只做「凭据还能用多久」的保守估算，到期并不会自动清除登录态，
 * 只是提示用户重新登录一次。
 */
object SessionValidity {

    /** 服务端没有给出 cookie 过期时间时的兜底有效期：30 天。 */
    const val DEFAULT_TTL_MS = 30L * 24 * 60 * 60 * 1000

    /** 剩余不足这个值时进入「即将到期」状态。 */
    const val WARN_THRESHOLD_MS = 3L * 24 * 60 * 60 * 1000

    /**
     * 计算本次登录的有效期截止时间。
     *
     * @param loginAt 登录成功时间
     * @param cookieExpiry cookie 罐里最晚的过期时间（没有则为 null）
     */
    fun expiresAt(loginAt: Long, cookieExpiry: Long?): Long {
        val fallback = loginAt + DEFAULT_TTL_MS
        // cookie 比兜底还短（例如只签发了 10 分钟）就按 cookie 走；
        // 明显更长（Keycloak 的长期 SSO）也以服务端为准。
        return cookieExpiry?.takeIf { it > loginAt } ?: fallback
    }

    fun remaining(expiresAt: Long, now: Long = System.currentTimeMillis()): Long =
        (expiresAt - now).coerceAtLeast(0L)

    fun isExpired(expiresAt: Long, now: Long = System.currentTimeMillis()): Boolean =
        expiresAt <= 0L || expiresAt <= now

    fun isExpiring(expiresAt: Long, now: Long = System.currentTimeMillis()): Boolean =
        expiresAt > now && expiresAt - now <= WARN_THRESHOLD_MS

    /**
     * 倒计时文案：不足 1 小时按分钟，不足 1 天按小时，其余按天 + 小时。
     * 例：`12 天 5 小时`、`3 小时 20 分`、`8 分钟`、`已过期`。
     */
    fun format(remainingMs: Long, zh: Boolean = true): String {
        if (remainingMs <= 0L) return if (zh) "已过期" else "Expired"
        val minutes = remainingMs / 60_000L
        val hours = remainingMs / 3_600_000L
        val days = remainingMs / 86_400_000L
        return when {
            days > 0 -> {
                val h = (remainingMs - days * 86_400_000L) / 3_600_000L
                if (zh) "$days 天 $h 小时" else "$days d $h h"
            }
            hours > 0 -> {
                val m = (remainingMs - hours * 3_600_000L) / 60_000L
                if (zh) "$hours 小时 $m 分" else "$hours h $m min"
            }
            minutes > 0 -> if (zh) "$minutes 分钟" else "$minutes min"
            else -> if (zh) "不足 1 分钟" else "<1 min"
        }
    }
}
