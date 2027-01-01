package com.wearbuddy.nxym.data

import kotlinx.coroutines.CancellationException
import org.junit.Assert.*
import org.junit.Test

class ConversationHistoryReaderTest {
    private val messages = listOf(ChatMessage(ChatRole.THOUGHT, "长思考过程".repeat(1000)), ChatMessage(ChatRole.ASSISTANT, "答案"))
    private val saved = CachedConversation("conversation", "问题", TaskStatus.DONE, "v1", messages, true)

    @Test fun `reopening unchanged cached history checks metadata without downloading thoughts again`() {
        var versionChecks = 0
        var fullDownloads = 0
        repeat(10) {
            val result = readConversationHistory(saved, false,
                { versionChecks++; ConversationVersion(TaskStatus.DONE, "v1") },
                { fullDownloads++; error("Full history must not be requested") })
            assertEquals(messages, result.messages)
            assertTrue(result.fromCache)
        }
        assertEquals(10, versionChecks)
        assertEquals(0, fullDownloads)
    }

    @Test fun `cloud changes and manual refresh load the new complete history`() {
        val updated = messages + ChatMessage(ChatRole.USER, "另一个设备的新消息")
        var fullDownloads = 0
        val changed = readConversationHistory(saved, false, { ConversationVersion(TaskStatus.DONE, "v2") },
            { fullDownloads++; updated })
        assertEquals(updated, changed.messages)
        assertFalse(changed.fromCache)
        val forced = readConversationHistory(saved, true, { error("Manual refresh does not need a metadata check") },
            { fullDownloads++; updated })
        assertEquals(updated, forced.messages)
        assertEquals(2, fullDownloads)
    }

    @Test fun `offline completed history stays readable and incomplete history is not mistaken for complete`() {
        val offline = readConversationHistory(saved, false, { throw java.io.IOException("offline") }, { error("offline replay") })
        assertEquals(messages, offline.messages)
        try {
            readConversationHistory(saved.copy(complete = false), false,
                { throw java.io.IOException("offline") }, { error("offline replay") })
            fail("An incomplete live snapshot must remain eligible for a later retry")
        } catch (_: java.io.IOException) { }
    }

    @Test fun `live tasks and missing caches still connect for current messages`() {
        var downloads = 0
        readConversationHistory(saved, false, { ConversationVersion(TaskStatus.WORKING, "v1") }, { downloads++; messages })
        readConversationHistory(null, false, { error("No cached version") }, { downloads++; messages })
        assertEquals(2, downloads)
    }

    @Test fun `leaving a page does not swallow cancellation as an offline cache hit`() {
        try {
            readConversationHistory(saved, false, { throw CancellationException("left page") }, { error("cancelled") })
            fail("Cancellation must propagate")
        } catch (_: CancellationException) { }
    }
}
