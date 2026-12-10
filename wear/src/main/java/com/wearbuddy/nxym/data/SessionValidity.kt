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
     * 开屏提醒的紧急程度。剩余时间每跨过一档提示一次（3 天 → 1 天 → 12 小时），
     * 已经过期的会话按最高一档处理，提醒用户重新登录。
     */
    enum class ExpiryLevel(val key: String, val rank: Int, val thresholdMs: Long) {
        NONE("none", 0, Long.MAX_VALUE),
        THREE_DAYS("3d", 1, 3L * 24 * 60 * 60 * 1000),
        ONE_DAY("1d", 2, 24L * 60 * 60 * 1000),
        TWELVE_HOURS("12h", 3, 12L * 60 * 60 * 1000)
    }

    fun level(expiresAt: Long, now: Long = System.currentTimeMillis()): ExpiryLevel {
        if (expiresAt <= 0L) return ExpiryLevel.NONE
        val left = expiresAt - now
        return when {
            left <= ExpiryLevel.TWELVE_HOURS.thresholdMs -> ExpiryLevel.TWELVE_HOURS
            left <= ExpiryLevel.ONE_DAY.thresholdMs -> ExpiryLevel.ONE_DAY
            left <= ExpiryLevel.THREE_DAYS.thresholdMs -> ExpiryLevel.THREE_DAYS
            else -> ExpiryLevel.NONE
        }
    }

    /** 提醒记录的存储格式：`等级:截止时间`，换账号或重新登录后截止时间变化即失效。 */
    fun noticeRecord(level: ExpiryLevel, expiresAt: Long): String = "${level.rank}:$expiresAt"

    /**
     * 是否值得为这一档再弹一次：同一份凭据只在跨到更紧急的一档时提醒，
     * 已经提醒过 1 天档就不会再为 1 天档重复弹；换了凭据（截止时间不同）重新算。
     */
    fun shouldNotify(level: ExpiryLevel, record: String, expiresAt: Long): Boolean {
        if (level == ExpiryLevel.NONE) return false
        val lastRank = record.substringBefore(':').toIntOrNull() ?: 0
        val lastExpires = record.substringAfter(':', "").toLongOrNull() ?: 0L
        return !(lastExpires == expiresAt && level.rank <= lastRank)
    }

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
