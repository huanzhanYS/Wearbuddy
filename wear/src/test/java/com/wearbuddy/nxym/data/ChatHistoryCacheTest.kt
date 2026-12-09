package com.wearbuddy.nxym.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** 已读对话的本地记录：写入、读回、最近使用时间与 7 天清理。 */
class ChatHistoryCacheTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val day = 24L * 60 * 60 * 1000
    private val now = 1_700_000_000_000L

    private fun cache(): ChatHistoryCache = ChatHistoryCache(temp.newFolder("chats"))

    private fun rows(vararg text: String) = text.mapIndexed { i, t ->
        if (i % 2 == 0) ChatMessage(ChatRole.USER, t) else ChatMessage(ChatRole.ASSISTANT, t)
    }

    @Test
    fun `saved messages can be read back`() {
        val cache = cache()
        val messages = listOf(
            ChatMessage(ChatRole.USER, "帮我看下这个仓库"),
            ChatMessage(ChatRole.THOUGHT, "先读 README"),
            ChatMessage(ChatRole.ASSISTANT, "看完了")
        )
        assertTrue(cache.save("p1", "conv-1", messages, now = now))
        assertEquals(messages, cache.load("p1", "conv-1"))
    }

    @Test
    fun `cache is isolated per account`() {
        val cache = cache()
        cache.save("p1", "conv-1", rows("a"), now = now)
        assertNull(cache.load("p2", "conv-1"))
        assertEquals(1, cache.usage("p1").conversations)
        assertEquals(0, cache.usage("p2").conversations)
    }

    @Test
    fun `empty message list is not written`() {
        val cache = cache()
        assertFalse(cache.save("p1", "conv-1", emptyList(), now = now))
        assertNull(cache.load("p1", "conv-1"))
    }

    @Test
    fun `repeated writes are throttled unless forced`() {
        val cache = cache()
        assertTrue(cache.save("p1", "conv-1", rows("一"), now = now))
        // 1.5 秒内重复写入被节流挡下
        assertFalse(cache.save("p1", "conv-1", rows("一", "二"), now = now + 500))
        assertEquals(1, cache.load("p1", "conv-1")?.size)
        // 强制写入（会话结束）立刻生效
        assertTrue(cache.save("p1", "conv-1", rows("一", "二"), force = true, now = now + 600))
        assertEquals(2, cache.load("p1", "conv-1")?.size)
    }

    @Test
    fun `overlong conversations keep the latest messages only`() {
        val cache = cache()
        val many = (1..700).map { ChatMessage(ChatRole.USER, "第 $it 条") }
        cache.save("p1", "conv-1", many, now = now)
        val kept = cache.load("p1", "conv-1").orEmpty()
        assertEquals(600, kept.size)
        assertEquals("第 101 条", kept.first().text)
        assertEquals("第 700 条", kept.last().text)
    }

    @Test
    fun `record untouched for more than seven days is pruned`() {
        val cache = cache()
        cache.save("p1", "conv-old", rows("旧对话"), now = now - 8 * day)
        cache.save("p1", "conv-new", rows("新对话"), force = true, now = now)

        assertEquals(1, cache.prune(now = now))
        assertNull(cache.load("p1", "conv-old"))
        assertEquals(1, cache.load("p1", "conv-new")?.size)
        assertEquals(1, cache.usage().conversations)
    }

    @Test
    fun `opening a conversation keeps its record alive`() {
        val cache = cache()
        cache.save("p1", "conv-1", rows("对话"), now = now - 6 * day)
        // 第 6 天又打开了一次：最近使用时间被刷新
        cache.touch("p1", "conv-1", now = now)

        assertEquals(0, cache.prune(now = now + day))
        assertEquals(1, cache.load("p1", "conv-1")?.size)
        // 再往后 8 天没有任何访问才会被清掉
        assertEquals(1, cache.prune(now = now + 8 * day))
    }

    @Test
    fun `prune leaves recent records and empties deleted accounts`() {
        val cache = cache()
        cache.save("p1", "a", rows("a"), now = now)
        cache.save("p1", "b", rows("b"), force = true, now = now)
        cache.save("p2", "c", rows("c"), force = true, now = now - 10 * day)

        assertEquals(1, cache.prune(now = now))
        assertEquals(2, cache.usage("p1").conversations)
        assertEquals(0, cache.usage("p2").conversations)
    }

    @Test
    fun `prune runs at most once a day`() {
        val cache = cache()
        cache.save("p1", "a", rows("a"), now = now - 9 * day)
        assertEquals(1, cache.pruneIfDue(now = now))
        cache.save("p1", "b", rows("b"), force = true, now = now - 9 * day)
        // 24 小时内不再巡检，过期记录先留着
        assertEquals(0, cache.pruneIfDue(now = now + 60 * 60 * 1000))
        assertEquals(1, cache.load("p1", "b")?.size)
        // 超过 24 小时后再巡检才清掉
        assertEquals(1, cache.pruneIfDue(now = now + day + 1))
        assertNull(cache.load("p1", "b"))
    }

    @Test
    fun `removed conversation disappears from cache`() {
        val cache = cache()
        cache.save("p1", "conv-1", rows("对话"), now = now)
        cache.remove("p1", "conv-1")
        assertNull(cache.load("p1", "conv-1"))
        assertEquals(0, cache.usage().conversations)
    }

    @Test
    fun `clear all wipes every account`() {
        val cache = cache()
        cache.save("p1", "a", rows("a"), now = now)
        cache.save("p2", "b", rows("b"), now = now)
        assertEquals(2, cache.clearAll())
        assertEquals(0, cache.usage().conversations)
        assertNull(cache.load("p1", "a"))
    }

    @Test
    fun `corrupted file is ignored instead of crashing`() {
        val cache = cache()
        cache.save("p1", "conv-1", rows("对话"), now = now)
        val file = File(temp.root, "chats/p1").listFiles()!!.first { it.name.endsWith(".json") }
        file.writeText("{ 这不是 JSON", Charsets.UTF_8)
        assertNull(cache.load("p1", "conv-1"))
    }

    @Test
    fun `retention boundary keeps exactly seven days`() {
        val cache = cache()
        cache.save("p1", "edge", rows("边界"), now = now - ChatHistoryCache.RETENTION_MS)
        assertEquals(0, cache.prune(now = now))
        assertEquals(1, cache.prune(now = now + 1))
    }
}
