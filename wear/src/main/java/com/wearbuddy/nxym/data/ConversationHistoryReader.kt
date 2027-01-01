package com.wearbuddy.nxym.data

import kotlinx.coroutines.CancellationException

internal data class ConversationVersion(val status: TaskStatus?, val revision: String?)
internal data class HistoryRead(val messages: List<ChatMessage>, val fromCache: Boolean)

/** Only a version check is needed to reopen a complete, unchanged conversation. */
internal fun readConversationHistory(
    cached: CachedConversation?,
    forceRefresh: Boolean,
    checkVersion: () -> ConversationVersion?,
    downloadHistory: () -> List<ChatMessage>
): HistoryRead {
    if (cached != null && !forceRefresh) {
        val version = try { checkVersion() }
        catch (cancel: CancellationException) { throw cancel }
        catch (failure: Exception) {
            if (cached.complete) return HistoryRead(cached.messages, true)
            throw failure
        }
        if (cached.canReuse(version?.status, version?.revision, false)) return HistoryRead(cached.messages, true)
    }
    return HistoryRead(downloadHistory(), false)
}
