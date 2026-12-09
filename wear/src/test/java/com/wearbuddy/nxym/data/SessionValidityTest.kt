package com.wearbuddy.nxym.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionValidityTest {

    private val hour = 60L * 60 * 1000
    private val day = 24 * hour

    @Test
    fun `cookie expiry wins when it is later than login time`() {
        val loginAt = 1_000_000L
        val cookie = loginAt + 300 * day
        assertEquals(cookie, SessionValidity.expiresAt(loginAt, cookie))
    }

    @Test
    fun `fallback ttl is used when cookies are session-only`() {
        val loginAt = 1_000_000L
        assertEquals(loginAt + SessionValidity.DEFAULT_TTL_MS, SessionValidity.expiresAt(loginAt, null))
        // 早于登录时间的过期 cookie 不可信，同样走兜底
        assertEquals(loginAt + SessionValidity.DEFAULT_TTL_MS, SessionValidity.expiresAt(loginAt, loginAt - day))
    }

    @Test
    fun `remaining never goes negative`() {
        val now = 10 * day
        assertEquals(2 * day, SessionValidity.remaining(now + 2 * day, now))
        assertEquals(0L, SessionValidity.remaining(now - day, now))
    }

    @Test
    fun `expired and expiring thresholds`() {
        val now = 10 * day
        assertTrue(SessionValidity.isExpired(now - 1, now))
        assertTrue(SessionValidity.isExpired(0L, now))
        assertFalse(SessionValidity.isExpired(now + hour, now))

        assertTrue(SessionValidity.isExpiring(now + 2 * day, now))
        assertFalse(SessionValidity.isExpiring(now + 4 * day, now))
        // 已过期不再算「即将到期」
        assertFalse(SessionValidity.isExpiring(now - hour, now))
    }

    @Test
    fun `countdown text keeps two useful units`() {
        assertEquals("已过期", SessionValidity.format(-1, zh = true))
        assertEquals("不足 1 分钟", SessionValidity.format(30_000, zh = true))
        assertEquals("8 分钟", SessionValidity.format(8 * 60_000L, zh = true))
        assertEquals("3 小时 20 分", SessionValidity.format(3 * hour + 20 * 60_000L, zh = true))
        assertEquals("12 天 5 小时", SessionValidity.format(12 * day + 5 * hour, zh = true))

        assertEquals("Expired", SessionValidity.format(0, zh = false))
        assertEquals("3 h 20 min", SessionValidity.format(3 * hour + 20 * 60_000L, zh = false))
        assertEquals("12 d 5 h", SessionValidity.format(12 * day + 5 * hour, zh = false))
    }
}
