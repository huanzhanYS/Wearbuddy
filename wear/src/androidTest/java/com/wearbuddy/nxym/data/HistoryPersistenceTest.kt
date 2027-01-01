package com.wearbuddy.nxym.data

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class HistoryPersistenceTest {
    @Test fun conversationCacheSwitchControlsReadsWithoutHarmonyAndKeepsExistingFiles() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val preference = HistoryCacheSettings(context)
        val before = preference.enabled
        val account = CloudSettings(context, "cache-switch-test-" + UUID.randomUUID())
        account.baseUrl = "https://127.0.0.1:1"
        account.accountHint = "cache-switch-test"
        val disk = ConversationCache(account.historyCacheRoot, account.profileId, account.baseUrl, account.accountHint, "")
        val value = CachedConversation("chat", "缓存测试", TaskStatus.DONE, "1",
            listOf(ChatMessage(ChatRole.THOUGHT, "已下载的思考"), ChatMessage(ChatRole.ASSISTANT, "已下载的回复")), true)
        var repository: CloudTaskRepository? = null
        try {
            preference.enabled = true
            disk.write(value)
            val source = CloudTaskRepository(account, cacheEnabled = { HistoryCacheSettings(context).enabled })
            repository = source
            kotlinx.coroutines.runBlocking {
                assertEquals(value.messages, source.cachedHistory("chat"))
                preference.enabled = false
                assertFalse(HistoryCacheSettings(context).enabled)
                assertTrue(source.cachedHistory("chat").isEmpty())
                assertEquals(value, disk.read("chat"))
                HistoryCacheSettings(context).enabled = true
                assertEquals(value.messages, source.cachedHistory("chat"))
            }
        } finally {
            repository?.close()
            preference.enabled = before
            account.signOut()
            context.deleteSharedPreferences("wearbuddy_account_${account.profileId}")
        }
    }

    @Test fun androidStorageRestoresThoughtsAndSignOutRemovesOnlyThatAccountsHistory() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val first = CloudSettings(context, "history-test-" + UUID.randomUUID())
        val second = CloudSettings(context, "history-test-" + UUID.randomUUID())
        first.accountHint = "first"
        second.accountHint = "second"
        fun cache(settings: CloudSettings) = ConversationCache(settings.historyCacheRoot, settings.profileId,
            settings.baseUrl, settings.accountHint, settings.selectedDeviceId)
        val value = CachedConversation("chat", "问题", TaskStatus.DONE, "1",
            listOf(ChatMessage(ChatRole.THOUGHT, "完整思考过程".repeat(100)), ChatMessage(ChatRole.ASSISTANT, "完整回复")), true)
        try {
            cache(first).write(value)
            cache(second).write(value.copy(title = "第二个账号"))
            assertEquals(value, cache(first).read("chat"))
            assertEquals("第二个账号", cache(second).read("chat")?.title)
            first.signOut()
            assertTrue(cache(first).tasks().isEmpty())
            assertEquals("第二个账号", cache(second).read("chat")?.title)
        } finally {
            first.signOut(); second.signOut()
            context.deleteSharedPreferences("wearbuddy_account_${first.profileId}")
            context.deleteSharedPreferences("wearbuddy_account_${second.profileId}")
        }
    }

    @Test fun adaptationOptionsSurviveRestartAndDoNotChangeAccountPreferences() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = HarmonySettings(context)
        val before = store.read()
        val account = CloudSettings(context, "harmony-test-" + UUID.randomUUID())
        try {
            account.themeColor = CloudSettings.THEME_ROSE
            account.hapticsEnabled = false
            val options = HarmonyOptions(enabled = true, reduceMotion = false, pauseInBackground = true)
            store.write(options)
            assertEquals(options, HarmonySettings(context).read())
            assertEquals(CloudSettings.THEME_ROSE, account.themeColor)
            assertFalse(account.hapticsEnabled)
        } finally {
            store.write(before)
            context.deleteSharedPreferences("wearbuddy_account_${account.profileId}")
        }
    }
}
