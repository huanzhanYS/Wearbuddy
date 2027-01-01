package com.wearbuddy.nxym.data

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ConversationCacheTest {
    @get:Rule val files = TemporaryFolder()
    private fun store(profile: String = "account-a", account: String = "13800000001", device: String = "",
        site: String = "https://www.workbuddy.cn", maxEntries: Int = 100, budget: Long = 32L * 1024 * 1024) =
        ConversationCache(files.root, profile, site, account, device, budget, maxEntries)
    private fun conversation(id: String = "chat/with?unsafe=path") = CachedConversation(id, "一段对话", TaskStatus.DONE, "revision-1",
        listOf(ChatMessage(ChatRole.USER, "问题"), ChatMessage(ChatRole.THOUGHT, "完整思考\n".repeat(1000)),
            ChatMessage(ChatRole.TOOL, "工具结果"), ChatMessage(ChatRole.ASSISTANT, "完整答案", listOf(
                Artifact("报告.txt", "agent://files/workspace/report.txt", "text/plain", "/private/report.txt", "https://temporary.invalid/token")))), true)

    @Test fun `restart restores the full conversation including thoughts roles and attachments`() {
        val value = conversation()
        val first = store()
        first.write(value)
        first.close()
        val restarted = store()
        val restored = restarted.read(value.id)!!
        assertEquals(value.copy(messages = value.messages.map { row -> row.copy(attachments = row.attachments.map { it.copy(downloadUrl = null) }) }), restored)
        assertEquals(listOf(value.id), restarted.tasks().map { it.id })
        assertTrue(files.root.walkTopDown().filter { it.extension == "gz" }.sumOf { it.length() } < value.messages.sumOf { it.text.toByteArray().size })
    }

    @Test fun `identical conversation ids never cross profile site account or computer boundaries`() {
        val value = conversation()
        store().write(value)
        assertNull(store(profile = "account-b").read(value.id))
        assertNull(store(account = "13800000002").read(value.id))
        assertNull(store(device = "computer-a").read(value.id))
        assertNull(store(site = "https://other.invalid").read(value.id))
        assertNotNull(store().read(value.id))
    }

    @Test fun `completed unchanged history reuses cache but changed active partial and forced history do not`() {
        val value = conversation()
        assertTrue(value.canReuse(TaskStatus.DONE, "revision-1", false))
        assertTrue(value.canReuse(TaskStatus.DONE, null, false))
        assertFalse(value.canReuse(TaskStatus.DONE, "revision-2", false))
        assertFalse(value.canReuse(TaskStatus.WORKING, "revision-1", false))
        assertFalse(value.canReuse(TaskStatus.BLOCKED, "revision-1", false))
        assertFalse(value.canReuse(TaskStatus.DONE, "revision-1", true))
        assertFalse(value.copy(complete = false).canReuse(TaskStatus.DONE, "revision-1", false))
        assertFalse(value.copy(status = TaskStatus.WORKING).canReuse(TaskStatus.DONE, "revision-1", false))
    }

    @Test fun `damaged cache is discarded and can be replaced by a fresh download`() {
        val value = conversation()
        store().write(value)
        files.root.walkTopDown().first { it.extension == "gz" }.writeText("interrupted write")
        val reopened = store()
        assertNull(reopened.read(value.id))
        assertTrue(reopened.tasks().isEmpty())
        reopened.write(value)
        assertNotNull(store().read(value.id))
    }

    @Test fun `eviction bounds the number of cached conversations and compressed bytes`() {
        val bounded = store(maxEntries = 2)
        repeat(5) { bounded.write(conversation("chat-$it")) }
        assertEquals(2, store().tasks().size)
        assertEquals(2, files.root.walkTopDown().count { it.extension == "gz" })
        val tiny = store(profile = "small", budget = 1)
        tiny.write(conversation())
        assertTrue(tiny.tasks().isEmpty())
    }

    @Test fun `removal and closing prevent deleted or signed out history from reappearing`() {
        val cache = store()
        cache.write(conversation())
        cache.remove(conversation().id)
        assertNull(store().read(conversation().id))
        cache.forget("deleted")
        cache.write(conversation("deleted"))
        assertNull(store().read("deleted"))
        cache.close()
        cache.write(conversation())
        assertNull(store().read(conversation().id))
    }

    @Test fun `Harmony adaptation is opt in and independent switches only apply after enabling`() {
        val defaults = HarmonyOptions()
        assertFalse(defaults.enabled)
        assertFalse(defaults.motionReduced)
        assertFalse(defaults.backgroundPaused)
        assertFalse(defaults.backgroundThrottled)
        val enabled = defaults.copy(enabled = true)
        assertTrue(enabled.motionReduced)
        assertTrue(enabled.backgroundThrottled)
        assertFalse(enabled.backgroundPaused)
        assertTrue(enabled.copy(pauseInBackground = true).backgroundPaused)
        assertFalse(enabled.copy(reduceMotion = false).motionReduced)
    }
}
