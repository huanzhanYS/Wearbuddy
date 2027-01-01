package com.wearbuddy.nxym.data

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

class AccountIsolationTest {
    @Test fun credentialsMigrateToKeystoreAndLogoutErasesThem() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val profile = "vault-test-" + java.util.UUID.randomUUID()
        val name = "wearbuddy_account_$profile"
        val prefs = context.getSharedPreferences(name, 0)
        try {
            prefs.edit().putString("cookies", """[{"n":"session","v":"private-value","p":"/","e":0}]""").commit()
            val settings = CloudSettings(context, profile)
            assertEquals("session=private-value", settings.cookies.header("https://www.workbuddy.cn/console/accounts"))
            assertFalse(prefs.contains("cookies"))
            assertFalse(prefs.getString("cookies_encrypted", "")!!.contains("private-value"))
            settings.saveTokens(org.json.JSONObject().put("access_token", "private-access").put("refresh_token", "private-refresh"))
            settings.saveSession("13800000000")
            assertEquals("private-access", CloudSettings(context, profile).accessToken)
            assertFalse(prefs.getString("session_tokens", "")!!.contains("private-access"))
            settings.signOut()
            val restored = CloudSettings(context, profile)
            assertFalse(restored.isLoggedIn)
            assertFalse(restored.cookies.hasAny())
            assertEquals("", restored.refreshToken)
        } finally { context.deleteSharedPreferences(name) }
    }

    @Test fun pendingAccountDoesNotReplaceActiveAndSwitchingKeepsCookiesIsolated() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val registry = context.getSharedPreferences("wearbuddy_accounts", 0)
        val previousActive = registry.getString("active", null)
        val previousIds = registry.getStringSet("ids", emptySet())!!.toSet()
        val store = AccountStore(context)
        val first = store.create()
        val second = store.create()
        val expired = store.create()
        try {
            first.cookies.absorb(mapOf("Set-Cookie" to listOf("session=account-A; Path=/")), "https://www.workbuddy.cn/")
            first.saveSession("13800000001", "First")
            first.autoCheckin = true
            assertTrue(CloudSettings(context, first.profileId).autoCheckin)
            first.stoppedSessions = setOf("stopped-task")
            assertEquals(setOf("stopped-task"), CloudSettings(context, first.profileId).stoppedSessions)
            assertTrue(second.stoppedSessions.isEmpty())
            store.activate(first)
            assertEquals(first.profileId, CloudSettings(context).profileId)
            // A second account has its own empty login jar before it is activated.
            assertFalse(second.cookies.hasAny())
            assertEquals(first.profileId, CloudSettings(context).profileId)
            second.cookies.absorb(mapOf("Set-Cookie" to listOf("session=account-B; Path=/")), "https://www.workbuddy.cn/")
            second.saveSession("13800000002", "Second")
            assertFalse(second.autoCheckin)
            store.activate(second)
            assertEquals("session=account-B", CloudSettings(context).cookies.header("https://www.workbuddy.cn/console/accounts"))
            // A late response for A must never mutate B's jar.
            first.cookies.absorb(mapOf("Set-Cookie" to listOf("session=renewed-A; Path=/")), "https://www.workbuddy.cn/")
            assertEquals("session=account-B", CloudSettings(context).cookies.header("https://www.workbuddy.cn/console/accounts"))
            store.activate(first)
            assertEquals("session=renewed-A", CloudSettings(context).cookies.header("https://www.workbuddy.cn/console/accounts"))
            expired.saveSession("10000000000", "Expired")
            store.activate(expired)
            store.activate(first)
            val next = store.signOutCurrent(first)
            assertEquals(second.profileId, next.profileId)
            assertEquals(second.profileId, AccountStore.activeId(context))
            assertFalse(first.isLoggedIn)
            assertFalse(next.autoCheckin)
            assertTrue(CloudSettings(context).isLoggedIn)
            assertFalse(store.accounts().any { it.profileId == first.profileId })
            first.saveSession("13800000003", "New number")
            assertFalse(first.autoCheckin)
        } finally {
            registry.edit().putString("active", previousActive).putStringSet("ids", previousIds).commit()
            context.deleteSharedPreferences("wearbuddy_account_${first.profileId}")
            context.deleteSharedPreferences("wearbuddy_account_${second.profileId}")
            context.deleteSharedPreferences("wearbuddy_account_${expired.profileId}")
        }
    }
}
