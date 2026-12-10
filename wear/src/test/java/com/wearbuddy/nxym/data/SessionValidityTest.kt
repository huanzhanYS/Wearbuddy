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
    fun `expiry levels step down at 3 days, 1 day and 12 hours`() {
        val now = 10 * day
        assertEquals(SessionValidity.ExpiryLevel.NONE, SessionValidity.level(now + 4 * day, now))
        assertEquals(SessionValidity.ExpiryLevel.THREE_DAYS, SessionValidity.level(now + 3 * day, now))
        assertEquals(SessionValidity.ExpiryLevel.THREE_DAYS, SessionValidity.level(now + 2 * day, now))
        assertEquals(SessionValidity.ExpiryLevel.ONE_DAY, SessionValidity.level(now + day, now))
        assertEquals(SessionValidity.ExpiryLevel.ONE_DAY, SessionValidity.level(now + 20 * hour, now))
        assertEquals(SessionValidity.ExpiryLevel.TWELVE_HOURS, SessionValidity.level(now + 12 * hour, now))
        assertEquals(SessionValidity.ExpiryLevel.TWELVE_HOURS, SessionValidity.level(now + hour, now))
        // 已过期按最高一档提醒
        assertEquals(SessionValidity.ExpiryLevel.TWELVE_HOURS, SessionValidity.level(now - hour, now))
        // 没有登录记录（0）不提醒
        assertEquals(SessionValidity.ExpiryLevel.NONE, SessionValidity.level(0L, now))
    }

    @Test
    fun `same credential only notifies once per level`() {
        val now = 10 * day
        val expiresAt = now + 2 * day
        val threeDays = SessionValidity.ExpiryLevel.THREE_DAYS
        val oneDay = SessionValidity.ExpiryLevel.ONE_DAY
        val twelveHours = SessionValidity.ExpiryLevel.TWELVE_HOURS

        // 第一次进入 3 天档，要提醒
        assertTrue(SessionValidity.shouldNotify(threeDays, "", expiresAt))
        val record = SessionValidity.noticeRecord(threeDays, expiresAt)
        // 同一份凭据、同一档不重复弹
        assertFalse(SessionValidity.shouldNotify(threeDays, record, expiresAt))
        // 剩得更少时升级提醒
        assertTrue(SessionValidity.shouldNotify(oneDay, record, expiresAt))
        val record2 = SessionValidity.noticeRecord(oneDay, expiresAt)
        assertTrue(SessionValidity.shouldNotify(twelveHours, record2, expiresAt))
        // 不会反过来为更宽松的档位再弹
        assertFalse(SessionValidity.shouldNotify(threeDays, record2, expiresAt))
        // 重新登录（截止时间变了）重新按新凭据提醒
        assertTrue(SessionValidity.shouldNotify(threeDays, record2, expiresAt + 30 * day))
        // 还很久（NONE）不提醒
        assertFalse(SessionValidity.shouldNotify(SessionValidity.ExpiryLevel.NONE, "", expiresAt))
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
