package com.wearbuddy.nxym.data

import android.content.Context
import com.wearbuddy.nxym.BuildConfig
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** 名单里的一个人。`name` 可能是空的（GitHub 上没填昵称），显示时退回 login。 */
data class Contributor(
    val login: String,
    val name: String = "",
    val url: String = "",
    val avatar: String = "",
    val prs: Int = 0,
    val commits: Int = 0
) {
    val displayName: String get() = name.trim().ifBlank { login }

    /** 头像位置用的首字：中文取第一个字，英文取首字母。 */
    val initial: String get() = displayName.trim().take(1).uppercase().ifBlank { "?" }
}

/**
 * 一份完整的名单：作者单独放，其余按贡献排序。
 * EMPTY 用于一切读取失败的场景，界面上就是"没有名单"，不会崩。
 */
data class Contributors(
    val author: Contributor? = null,
    val people: List<Contributor> = emptyList()
) {
    val isEmpty: Boolean get() = author == null && people.isEmpty()

    companion object {
        val EMPTY = Contributors()
    }
}

/**
 * 名单的读取与解析。
 *
 * 三级来源，逐级降级：
 *  1. 网络（GitHub raw，main 分支最新）——成功就写缓存；
 *  2. 缓存（上次成功拉到的）；
 *  3. APK 内置（打包时从仓库根拷进 assets）。
 *
 * 这样"从没联过网"也有名单，"名单更新了但还没发版"也能看到新人。
 */
object ContributorList {

    private const val CACHE = "contributors_cache"
    private const val CACHE_KEY = "json"
    private const val TIMEOUT_MS = 6_000

    /** `huanzhanYS/Wearbuddy` → raw 地址。 */
    val remoteUrl: String
        get() = "https://raw.githubusercontent.com/${BuildConfig.UPDATE_REPOSITORY}/main/contributors.json"

    /** 解析名单。字段缺失一律给默认值，绝不让一条脏数据把整个名单搞没。 */
    fun parse(json: String): Contributors? {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return null
        val author = root.optJSONObject("author")?.let(::person)
        val array = root.optJSONArray("contributors") ?: return Contributors(author, emptyList())

        val seen = mutableSetOf<String>()
        val people = mutableListOf<Contributor>()
        for (index in 0 until array.length()) {
            val person = array.optJSONObject(index)?.let(::person) ?: continue
            if (!isHuman(person.login)) continue
            // 同一个人可能出现两次（改过用户名 / 手工合并过名单），按 login 去重
            if (!seen.add(person.login.lowercase())) continue
            people.add(person)
        }
        // 服务端已经排过序，这里再排一次：本地手改过的文件也不会乱
        return Contributors(author, people.sortedWith(ORDER))
    }

    private fun person(obj: JSONObject): Contributor? {
        val login = obj.optString("login").trim()
        if (login.isBlank()) return null
        return Contributor(
            login = login,
            name = obj.optString("name").trim(),
            url = obj.optString("url").ifBlank { "https://github.com/$login" },
            avatar = obj.optString("avatar"),
            prs = obj.optInt("prs", 0).coerceAtLeast(0),
            commits = obj.optInt("commits", 0).coerceAtLeast(0)
        )
    }

    /** 机器人不算贡献者；`github-actions` 之类不该出现在"感谢名单"里。 */
    private fun isHuman(login: String): Boolean {
        val lower = login.lowercase()
        return lower.isNotBlank() && !lower.endsWith("[bot]") &&
            lower !in setOf("github-actions", "dependabot", "renovate", "web-flow", "codecov")
    }

    private val ORDER = compareByDescending<Contributor> { it.prs }
        .thenByDescending { it.commits }
        .thenBy { it.login.lowercase() }

    /** APK 内置的那份（打包时从仓库根拷进 assets）。没有就返回空。 */
    fun builtIn(context: Context): Contributors = runCatching {
        context.assets.open("contributors.json").bufferedReader().use { parse(it.readText()) }
    }.getOrNull() ?: Contributors.EMPTY

    /** 缓存优先，但人数比内置少时用内置（避免旧缓存把新版本自带的人盖掉）。 */
    fun cached(context: Context): Contributors {
        val builtIn = builtIn(context)
        val raw = context.getSharedPreferences(CACHE, Context.MODE_PRIVATE)
            .getString(CACHE_KEY, null) ?: return builtIn
        val parsed = parse(raw) ?: return builtIn
        return if (parsed.people.size >= builtIn.people.size) parsed else builtIn
    }

    /** 从 GitHub 拉最新；失败返回 null，界面继续用缓存/内置，不报错。 */
    suspend fun refresh(context: Context): Contributors? = withContext(Dispatchers.IO) {
        val json = runCatching { download(remoteUrl) }.getOrNull() ?: return@withContext null
        val parsed = parse(json) ?: return@withContext null
        context.getSharedPreferences(CACHE, Context.MODE_PRIVATE)
            .edit().putString(CACHE_KEY, json).apply()
        parsed
    }

    private fun download(url: String): String {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            requestMethod = "GET"
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "Wearbuddy/${BuildConfig.VERSION_NAME}")
        }
        return try {
            if (connection.responseCode !in 200..299) error("HTTP ${connection.responseCode}")
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }
}
