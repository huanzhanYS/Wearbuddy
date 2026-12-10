package com.wearbuddy.nxym.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale

/** 积分明细里的状态与到期文案，纯逻辑，不依赖网络。 */
class UsageTest {
    @Test fun statusIsTranslatedAndUnknownValuesKept() {
        assertEquals("有效", creditStatusLabel(null))
        assertEquals("有效", creditStatusLabel(""))
        assertEquals("有效", creditStatusLabel("valid"))
        assertEquals("已用尽", creditStatusLabel("USED_UP"))
        assertEquals("已过期", creditStatusLabel("expired"))
        assertEquals("自定义状态", creditStatusLabel("自定义状态"))
    }

    @Test fun creditsDropTrailingZero() {
        assertEquals("100", formatCredit(100.0))
        assertEquals("12.5", formatCredit(12.5))
        assertEquals("0", formatCredit(0.0))
    }

    @Test fun expiryShowsRemainingDays() {
        assertNull(creditExpiryLabel(null))
        assertNull(creditExpiryLabel("   "))

        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val day = fmt.parse("2026-12-31")!!
        val tenDaysBefore = day.time - 10 * 86_400_000L
        assertEquals("2026-12-31 剩 10 天", creditExpiryLabel("2026-12-31 23:59:59", tenDaysBefore))
        assertEquals("2026-12-31 今天到期", creditExpiryLabel("2026-12-31 23:59:59", day.time))
        assertEquals("2026-12-31 已过期", creditExpiryLabel("2026-12-31 23:59:59", day.time + 3 * 86_400_000L))

        // 非预期格式只截取日期部分，不崩。
        assertEquals("2026/12/31", creditExpiryLabel("2026/12/31", day.time))
        assertEquals("soon", creditExpiryLabel("soon", day.time))
    }
}
