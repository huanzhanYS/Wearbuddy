package com.wearbuddy.nxym.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 贡献者名单的解析：字段缺失、脏数据、重复、机器人混入都要能扛住。
 * 名单是从网上拉的，不能假设它永远格式正确。
 */
class ContributorsTest {

    private val sample = """
        {
          "version": 1,
          "updated": "2026-12-10T00:00:00Z",
          "author": {"login": "nxym", "name": "柠檬昼", "commits": 20},
          "contributors": [
            {"login": "bob", "name": "Bob", "prs": 0, "commits": 2},
            {"login": "alice", "name": "", "prs": 3, "commits": 9},
            {"login": "carol", "name": "Carol", "prs": 1, "commits": 1}
          ]
        }
    """.trimIndent()

    @Test fun parsesAuthorAndContributors() {
        val list = ContributorList.parse(sample)!!
        assertEquals("nxym", list.author!!.login)
        assertEquals("柠檬昼", list.author!!.displayName)
        assertEquals(listOf("alice", "carol", "bob"), list.people.map { it.login })
    }

    @Test fun missingNameFallsBackToLogin() {
        val list = ContributorList.parse(sample)!!
        // alice 没填昵称，显示 login
        assertEquals("alice", list.people.first().displayName)
        assertEquals("A", list.people.first().initial)
    }

    @Test fun chineseInitialIsFirstCharacter() {
        val person = Contributor(login = "nxym", name = "柠檬昼")
        assertEquals("柠", person.initial)
        assertEquals("柠檬昼", person.displayName)
    }

    @Test fun botsAreFilteredOut() {
        val json = """
            {"author": {"login": "nxym"}, "contributors": [
              {"login": "github-actions[bot]"},
              {"login": "dependabot"},
              {"login": "realperson", "commits": 1}
            ]}
        """.trimIndent()
        val list = ContributorList.parse(json)!!
        assertEquals(listOf("realperson"), list.people.map { it.login })
    }

    @Test fun duplicateLoginsAreMerged() {
        val json = """
            {"contributors": [
              {"login": "Alice", "commits": 3},
              {"login": "alice", "commits": 5},
              {"login": ""}
            ]}
        """.trimIndent()
        val list = ContributorList.parse(json)!!
        assertEquals(1, list.people.size)
    }

    @Test fun missingAuthorAndEmptyListAreAllowed() {
        val list = ContributorList.parse("""{"contributors": []}""")!!
        assertNull(list.author)
        assertTrue(list.people.isEmpty())
        assertTrue(list.isEmpty)

        val noAuthor = ContributorList.parse("""{"contributors": [{"login": "x"}]}""")!!
        assertNull(noAuthor.author)
        assertEquals(1, noAuthor.people.size)
        assertTrue(ContributorList.parse("""{}""")!!.isEmpty)
    }

    @Test fun brokenJsonReturnsNull() {
        assertNull(ContributorList.parse(""))
        assertNull(ContributorList.parse("not json"))
        assertNull(ContributorList.parse("[1,2,3]"))
    }

    @Test fun negativeCountsAreClamped() {
        val list = ContributorList.parse("""{"contributors": [{"login": "x", "prs": -3, "commits": -1}]}""")!!
        assertEquals(0, list.people.first().prs)
        assertEquals(0, list.people.first().commits)
    }

    @Test fun urlFallsBackToProfile() {
        val list = ContributorList.parse("""{"contributors": [{"login": "solo"}]}""")!!
        assertEquals("https://github.com/solo", list.people.first().url)
    }
}
