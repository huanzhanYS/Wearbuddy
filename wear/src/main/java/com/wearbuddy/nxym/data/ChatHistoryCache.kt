package com.wearbuddy.nxym.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * 已读对话的本地记录缓存。
 *
 * 每次从云端读到某个会话的消息，就把它们落盘到 `files/chats/<账号>/<会话>.json`；
 * 下次打开同一会话时先展示本地内容，再在后台与云端对齐，弱网或临时离线也能回看。
 *
 * 缓存里记录「最近一次打开时间」：超过 [RETENTION_MS]（默认 7 天）没有再次打开的
 * 会话记录，会在应用启动或后台巡检时被自动删除，避免手表存储被长期占用。
 *
 * 存储实现只用 [File]（临时文件 + rename 原子替换），因此可以在普通 JVM 单测里直接验证。
 */
class ChatHistoryCache(private val root: File) {

    constructor(context: Context) : this(File(context.applicationContext.filesDir, ROOT_DIR))

    /** 缓存统计：会话条数与占用字节。 */
    data class Usage(val conversations: Int, val bytes: Long)

    private val lock = Any()

    /** 每个会话上一次真正写盘的时间，用于抑制流式输出期间的频繁写入。 */
    private val lastWriteAt = HashMap<String, Long>()

    /** 最近一次清理巡检的时间，避免每次启动都扫目录。 */
    private val lastPruneFile = File(root, PRUNE_MARKER)

    /** 读取会话缓存；没有缓存或内容损坏时返回 null。 */
    fun load(profileId: String, conversationId: String): List<ChatMessage>? {
        val json = readJson(fileOf(profileId, conversationId)) ?: return null
        val rows = json.optJSONArray(KEY_MESSAGES) ?: return null
        val messages = ArrayList<ChatMessage>(rows.length())
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            val role = runCatching { ChatRole.valueOf(row.optString(KEY_ROLE)) }.getOrNull() ?: continue
            val text = row.optString(KEY_TEXT)
            if (text.isNotEmpty()) messages += ChatMessage(role, text)
        }
        return messages.ifEmpty { null }
    }

    /**
     * 写入会话缓存。默认对同一会话做 [WRITE_THROTTLE_MS] 节流（流式输出时每片都会变），
     * 返回 false 表示这次被节流挡下，调用方可稍后再以 [force] 补齐。
     */
    fun save(
        profileId: String,
        conversationId: String,
        messages: List<ChatMessage>,
        force: Boolean = false,
        now: Long = System.currentTimeMillis()
    ): Boolean {
        if (messages.isEmpty()) return false
        val key = writeKey(profileId, conversationId)
        if (!takeSlot(key, now, WRITE_THROTTLE_MS, force)) return false
        val file = fileOf(profileId, conversationId)
        val kept = if (messages.size > MAX_MESSAGES) messages.takeLast(MAX_MESSAGES) else messages
        val payload = JSONObject()
            .put(KEY_VERSION, FORMAT_VERSION)
            .put(KEY_ID, conversationId)
            .put(KEY_UPDATED_AT, now)
            // 打开时间由 touch 维护，覆盖写入时不能把它冲掉。
            .put(KEY_ACCESSED_AT, readJson(file)?.optLong(KEY_ACCESSED_AT) ?: now)
            .put(KEY_MESSAGES, JSONArray().apply {
                kept.forEach { message ->
                    put(JSONObject().put(KEY_ROLE, message.role.name).put(KEY_TEXT, message.text))
                }
            })
        return writeFile(file, payload)
    }

    /** 打开会话时刷新「最近使用时间」，节流写入，供 7 天清理判断。 */
    fun touch(
        profileId: String,
        conversationId: String,
        now: Long = System.currentTimeMillis()
    ) {
        val file = fileOf(profileId, conversationId)
        if (!file.isFile) return
        if (!takeSlot("touch|${writeKey(profileId, conversationId)}", now, TOUCH_THROTTLE_MS, false)) return
        val json = readJson(file) ?: return
        writeFile(file, json.put(KEY_ACCESSED_AT, now))
    }

    fun remove(profileId: String, conversationId: String) {
        val file = fileOf(profileId, conversationId)
        runCatching { file.delete() }
        synchronized(lock) { lastWriteAt.keys.removeAll { it.endsWith("|$conversationId") } }
    }

    /**
     * 删除超过保留期的会话记录，返回删除的条数。[now] 可注入，便于测试。
     */
    fun prune(retentionMs: Long = RETENTION_MS, now: Long = System.currentTimeMillis()): Int {
        var removed = 0
        accounts().forEach { dir ->
            files(dir).forEach { file ->
                val accessed = readJson(file)?.optLong(KEY_ACCESSED_AT, 0L) ?: 0L
                if (isExpired(accessed, now, retentionMs) && runCatching { file.delete() }.getOrDefault(false)) {
                    removed++
                }
            }
            if (files(dir).isEmpty()) runCatching { dir.delete() }
        }
        writeFile(lastPruneFile, JSONObject().put("at", now))
        return removed
    }

    /** 到点才巡检清理，避免每次启动都扫一遍目录。 */
    fun pruneIfDue(
        retentionMs: Long = RETENTION_MS,
        intervalMs: Long = PRUNE_INTERVAL_MS,
        now: Long = System.currentTimeMillis()
    ): Int {
        val last = readJson(lastPruneFile)?.optLong("at", 0L) ?: 0L
        if (last > 0L && now - last < intervalMs) return 0
        return prune(retentionMs, now)
    }

    fun usage(profileId: String? = null): Usage {
        val dirs = if (profileId != null) listOf(folderOf(profileId)) else accounts()
        var count = 0
        var bytes = 0L
        dirs.forEach { dir ->
            files(dir).forEach {
                count++
                bytes += it.length()
            }
        }
        return Usage(count, bytes)
    }

    /** 清空全部账号的对话记录缓存，返回删除的条数。 */
    fun clearAll(): Int {
        var removed = 0
        accounts().forEach { dir ->
            removed += files(dir).size
            runCatching { dir.deleteRecursively() }
        }
        synchronized(lock) { lastWriteAt.clear() }
        return removed
    }

    // ---------- 内部 ----------

    /** 节流闸门：未到间隔且非强制时返回 false。 */
    private fun takeSlot(key: String, now: Long, intervalMs: Long, force: Boolean): Boolean =
        synchronized(lock) {
            val previous = lastWriteAt[key] ?: 0L
            if (!force && now - previous < intervalMs) false
            else {
                lastWriteAt[key] = now
                true
            }
        }

    private fun accounts(): List<File> = root.listFiles()?.filter { it.isDirectory }.orEmpty()

    private fun files(dir: File): List<File> =
        dir.listFiles()?.filter { it.isFile && it.name.endsWith(".json") }.orEmpty()

    private fun readJson(file: File): JSONObject? {
        if (!file.isFile) return null
        val raw = runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: return null
        return runCatching { JSONObject(raw) }.getOrNull()
    }

    /** 先写临时文件再 rename，避免进程被杀时留下半截 JSON。 */
    private fun writeFile(file: File, json: JSONObject): Boolean {
        val parent = file.parentFile ?: return false
        return runCatching {
            if (!parent.exists() && !parent.mkdirs()) return false
            val temp = File(parent, file.name + ".tmp")
            temp.writeText(json.toString(), Charsets.UTF_8)
            if (!temp.renameTo(file)) {
                file.delete()
                if (!temp.renameTo(file)) {
                    temp.delete()
                    return false
                }
            }
            true
        }.getOrDefault(false)
    }

    private fun writeKey(profileId: String, conversationId: String) = "$profileId|$conversationId"

    private fun fileOf(profileId: String, conversationId: String): File {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(conversationId.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
            .take(32)
        return File(folderOf(profileId), "$digest.json")
    }

    private fun folderOf(profileId: String): File {
        val safe = profileId.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "legacy" }
        return File(root, safe)
    }

    companion object {
        /** 缓存目录：应用私有 files 下，卸载或清除数据时一并移除。 */
        const val ROOT_DIR = "chats"

        /** 未被再次打开的会话记录保留 7 天。 */
        const val RETENTION_MS = 7L * 24 * 60 * 60 * 1000

        private const val PRUNE_MARKER = ".pruned"
        private const val PRUNE_INTERVAL_MS = 24L * 60 * 60 * 1000
        private const val WRITE_THROTTLE_MS = 1_500L
        private const val TOUCH_THROTTLE_MS = 10L * 60 * 1000

        /** 单个会话最多保留的消息条数，防止长会话把文件撑大。 */
        private const val MAX_MESSAGES = 600

        private const val FORMAT_VERSION = 1
        private const val KEY_VERSION = "v"
        private const val KEY_ID = "id"
        private const val KEY_UPDATED_AT = "updatedAt"
        private const val KEY_ACCESSED_AT = "accessedAt"
        private const val KEY_MESSAGES = "messages"
        private const val KEY_ROLE = "r"
        private const val KEY_TEXT = "t"
    }
}

/** 记录是否已过保留期：7 天内没有再打开过的会话记录需要删除。 */
internal fun isExpired(accessedAt: Long, now: Long, retentionMs: Long = ChatHistoryCache.RETENTION_MS): Boolean =
    accessedAt <= 0L || now - accessedAt > retentionMs
