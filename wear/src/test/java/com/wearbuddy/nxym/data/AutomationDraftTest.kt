package com.wearbuddy.nxym.data

import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject
import java.time.Instant

class AutomationDraftTest {
    @Test fun weekdayScheduleUsesSpecifiedTimezone() {
        val value = AutomationDraft("日报", "汇总今天的进度", ScheduleMode.Weekdays, "08:30", timezone = "Asia/Shanghai").payload()
        assertEquals("0 30 8 * * 1,2,3,4,5", value.getString("cronExpr"))
        assertEquals("Asia/Shanghai", value.getString("timezone"))
        assertEquals("sandbox_agent", value.getString("agentType"))
        assertFalse(value.getJSONObject("deliveryConfig").getBoolean("enabled"))
    }
    @Test fun editingExistingTaskPreservesModelConnectorsAndSchedule() {
        val original = JSONObject("""{"cronExpr":"0 45 7 1 * *","agentConfig":{"model":"custom","connectors":["docs"],"prompt":"old"}}""")
        val value = AutomationDraft("更新", "new", ScheduleMode.Existing).payload(original)
        assertFalse(value.has("cronExpr"))
        assertEquals("custom", value.getJSONObject("agentConfig").getString("model"))
        assertEquals("docs", value.getJSONObject("agentConfig").getJSONArray("connectors").getString(0))
        assertEquals("old", original.getJSONObject("agentConfig").getString("prompt"))
    }
    @Test fun onceScheduleRejectsPastAndUsesTheSelectedLocalDate() {
        val draft = AutomationDraft("提醒", "检查结果", ScheduleMode.Once, "09:00", "2027-01-01", "Asia/Shanghai")
        val value = draft.payload(now = Instant.parse("2026-12-31T00:00:00Z"))
        assertEquals("2027-01-01", value.getString("effectiveStart"))
        assertEquals("0 0 9 1 1 *", value.getString("cronExpr"))
        assertThrows(IllegalArgumentException::class.java) { draft.payload(now = Instant.parse("2027-01-02T00:00:00Z")) }
    }
    @Test fun invalidInputCannotCreateAScheduledTask() {
        assertThrows(IllegalArgumentException::class.java) { AutomationDraft("", "x").payload() }
        assertThrows(IllegalArgumentException::class.java) { AutomationDraft("x", " ").payload() }
        assertThrows(IllegalArgumentException::class.java) { AutomationDraft("x", "x", time = "25:00").payload() }
    }
}
