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

    @Test fun listKeysStayUniqueForIdenticalPacks() {
        // 同一个订阅下的月度包经常同名同额度，key 撞了会让积分页直接闪退
        val same = UsagePack(name = "专业版", total = 1_000_000.0, left = 120.0)
        val packs = List(5) { same }
        val keys = packs.mapIndexed { index, pack -> usagePackKey(index, pack) }
        assertEquals(keys.size, keys.toSet().size)
        assertEquals(5, keys.toSet().size)

        val other = UsagePack(name = "专业版", total = 2_000_000.0, left = 0.0)
        assertEquals(false, usagePackKey(0, same) == usagePackKey(0, other))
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
