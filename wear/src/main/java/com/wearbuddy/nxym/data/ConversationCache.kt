package com.wearbuddy.nxym.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

internal data class CachedConversation(
    val id: String,
    val title: String,
    val status: TaskStatus,
    val revision: String?,
    val messages: List<ChatMessage>,
    val complete: Boolean
) {
    fun canReuse(remoteStatus: TaskStatus?, remoteRevision: String?, force: Boolean): Boolean =
        !force && complete && status !in setOf(TaskStatus.WORKING, TaskStatus.BLOCKED) &&
            remoteStatus !in setOf(TaskStatus.WORKING, TaskStatus.BLOCKED) &&
            (remoteRevision == null || revision == remoteRevision)
}

/** Private, bounded, compressed history. No cookies, session endpoints or bearer tokens are stored. */
internal class ConversationCache(
    root: File,
    profile: String,
    site: String,
    account: String,
    device: String,
    private val budgetBytes: Long = 32L * 1024 * 1024,
    private val maxEntries: Int = 100
) {
    private val directory = File(accountDirectory(root, profile), digest(JSONArray(listOf(site, account, device)).toString()))
    private val indexFile = File(directory, "index.json")
    private var index: JSONObject? = null
    private var closed = false
    private val forgotten = mutableSetOf<String>()

    private fun index(): JSONObject = index ?: runCatching {
        if (indexFile.length() > 256 * 1024) JSONObject() else JSONObject(indexFile.readText())
    }.getOrDefault(JSONObject()).also { index = it }

    @Synchronized fun tasks(): List<Task> = if (closed) emptyList() else index().keys().asSequence().mapNotNull { key ->
        val item = index().optJSONObject(key) ?: return@mapNotNull null
        if (!File(directory, "$key.gz").isFile) return@mapNotNull null
        runCatching { Task(item.getString("id"), item.getString("title"), TaskStatus.valueOf(item.getString("status")),
            ExecEnv.CLOUD, 0, 0) }.getOrNull()
    }.toList()

    @Synchronized fun read(id: String): CachedConversation? {
        if (closed) return null
        val key = digest(id)
        val file = File(directory, "$key.gz")
        if (!file.isFile) return null
        return runCatching {
            require(file.length() <= MAX_ENTRY_BYTES)
            val bytes = file.inputStream().use { raw -> GZIPInputStream(raw).use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val count = input.read(buffer)
                    if (count == -1) break
                    require(output.size() + count <= MAX_ENTRY_BYTES)
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            } }
            require(bytes.size <= MAX_ENTRY_BYTES)
            val json = JSONObject(String(bytes, Charsets.UTF_8))
            require(json.getInt("schema") == 1 && json.getString("id") == id)
            val rows = json.getJSONArray("messages")
            CachedConversation(id, json.getString("title"), TaskStatus.valueOf(json.getString("status")),
                json.optString("revision").takeIf { it.isNotBlank() },
                (0 until rows.length()).map { i ->
                    val row = rows.getJSONObject(i)
                    val attachments = row.getJSONArray("attachments")
                    ChatMessage(ChatRole.valueOf(row.getString("role")), row.getString("text"),
                        (0 until attachments.length()).map { j ->
                            val a = attachments.getJSONObject(j)
                            Artifact(a.getString("name"), a.getString("uri"), a.optString("mime").takeIf(String::isNotBlank),
                                a.optString("local").takeIf(String::isNotBlank))
                        })
                }, json.getBoolean("complete"))
        }.getOrElse { remove(id); null }
    }

    @Synchronized fun write(value: CachedConversation) {
        if (closed || value.id in forgotten) return
        val rows = JSONArray(value.messages.map { row ->
            JSONObject().put("role", row.role.name).put("text", row.text).put("attachments", JSONArray(row.attachments.map { a ->
                JSONObject().put("name", a.name).put("uri", a.uri).put("mime", a.mimeType.orEmpty()).put("local", a.localPath.orEmpty())
            }))
        })
        val json = JSONObject().put("schema", 1).put("id", value.id).put("title", value.title)
            .put("status", value.status.name).put("revision", value.revision.orEmpty()).put("complete", value.complete)
            .put("messages", rows).toString().toByteArray(Charsets.UTF_8)
        if (json.size > MAX_ENTRY_BYTES) { remove(value.id); return }
        directory.mkdirs()
        val key = digest(value.id)
        val target = File(directory, "$key.gz")
        val temporary = File(directory, "$key.tmp")
        try {
            temporary.outputStream().use { raw -> GZIPOutputStream(raw).use { it.write(json) } }
            replace(temporary, target)
            index().put(key, JSONObject().put("id", value.id).put("title", value.title).put("status", value.status.name))
            val files = directory.listFiles().orEmpty().filter { it.extension == "gz" }.sortedBy { it.lastModified() }
            var total = files.sumOf { it.length() }
            var count = files.size
            files.forEach { file ->
                if (total > budgetBytes || count > maxEntries) {
                    total -= file.length(); count--
                    file.delete(); index().remove(file.nameWithoutExtension)
                }
            }
            saveIndex()
        } finally { temporary.delete() }
    }

    @Synchronized fun remove(id: String) {
        if (closed) return
        val key = digest(id)
        File(directory, "$key.gz").delete()
        index().remove(key)
        if (directory.isDirectory) saveIndex()
    }

    @Synchronized fun close() { closed = true }

    @Synchronized fun forget(id: String) {
        forgotten.add(id)
        remove(id)
    }

    private fun saveIndex() {
        val temporary = File(directory, "index.tmp")
        try { temporary.writeText(index().toString()); replace(temporary, indexFile) }
        finally { temporary.delete() }
    }

    companion object {
        private const val MAX_ENTRY_BYTES = 8 * 1024 * 1024
        internal fun accountDirectory(root: File, profile: String) = File(root, digest(profile))
        private fun digest(value: String) = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        private fun replace(source: File, target: File) {
            try { Files.move(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE) }
            catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                Files.move(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        }
    }
}
