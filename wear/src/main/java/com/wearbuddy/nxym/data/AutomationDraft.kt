package com.wearbuddy.nxym.data

import org.json.JSONObject
import java.time.*

enum class ScheduleMode { Daily, Weekdays, Hourly, Once, Existing }

/** Structured watch form for the desktop scheduler protocol. */
data class AutomationDraft(
    val name: String = "", val prompt: String = "", val mode: ScheduleMode = ScheduleMode.Daily,
    val time: String = "09:00", val date: String = LocalDate.now().plusDays(1).toString(),
    val timezone: String = ZoneId.systemDefault().id
) {
    fun payload(previous: JSONObject? = null, now: Instant = Instant.now()): JSONObject {
        require(name.trim().isNotEmpty() && name.length <= 80) { "请输入 1–80 字的任务名称" }
        require(prompt.trim().isNotEmpty()) { "请输入任务内容" }
        val zone = ZoneId.of(timezone)
        val body = JSONObject().put("name", name.trim()).put("timezone", zone.id)
        val config = JSONObject(previous?.optJSONObject("agentConfig")?.toString() ?: "{}")
            .put("prompt", prompt.trim())
        body.put("agentConfig", config)
        if (previous == null) body.put("agentType", "sandbox_agent").put("ownerType", "personal")
            .put("status", 1).put("deliveryConfig", JSONObject().put("enabled", false))
        if (mode == ScheduleMode.Existing) {
            require(previous != null) { "原计划不存在" }
            return body
        }
        val clock = if (mode == ScheduleMode.Hourly) LocalTime.MIDNIGHT else runCatching { LocalTime.parse(time) }
            .getOrElse { throw IllegalArgumentException("时间格式应为 HH:mm") }
        val cron = when (mode) {
            ScheduleMode.Hourly -> "0 0 * * * *"
            ScheduleMode.Daily -> "0 ${clock.minute} ${clock.hour} * * *"
            ScheduleMode.Weekdays -> "0 ${clock.minute} ${clock.hour} * * 1,2,3,4,5"
            ScheduleMode.Once -> {
                val day = runCatching { LocalDate.parse(date) }.getOrElse { throw IllegalArgumentException("日期格式应为 yyyy-MM-dd") }
                require(day.atTime(clock).atZone(zone).toInstant().isAfter(now)) { "请选择未来的执行时间" }
                body.put("effectiveStart", day.toString()).put("effectiveEnd", day.toString())
                "0 ${clock.minute} ${clock.hour} ${day.dayOfMonth} ${day.monthValue} *"
            }
            ScheduleMode.Existing -> error("Already handled")
        }
        if (mode != ScheduleMode.Once) body.put("effectiveStart", "").put("effectiveEnd", "")
        return body.put("cronExpr", cron).put("frequencyType", when (mode) {
            ScheduleMode.Once -> "once"
            ScheduleMode.Hourly -> "interval"
            else -> "daily"
        })
    }
}
