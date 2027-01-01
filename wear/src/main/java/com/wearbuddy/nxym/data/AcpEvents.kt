package com.wearbuddy.nxym.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader

/** SSE frames may contain several data lines, comments, and empty keepalive frames. */
internal fun readSse(reader: BufferedReader, receive: (String) -> Unit) {
    val data = StringBuilder()
    fun flush() {
        if (data.isNotEmpty()) {
            receive(data.toString())
            data.setLength(0)
        }
    }
    while (true) {
        val line = reader.readLine() ?: break
        if (line.isEmpty()) flush()
        else if (line.startsWith("data:")) {
            if (data.isNotEmpty()) data.append('\n')
            data.append(line.substring(5).removePrefix(" "))
        }
    }
    flush()
}

internal data class AcpSnapshot(
    val messages: List<ChatMessage>,
    val files: List<Artifact>,
    val status: TaskStatus? = null,
    val error: String? = null,
    val ask: AskQuestion? = null
)

/** A reducer shared by history replay and the live stream; never exposes mutable buffers. */
internal class AcpEvents(private val sessionId: String, private val conversationId: String = sessionId) {
    private val messages = mutableListOf<ChatMessage>()
    private val files = linkedMapOf<String, Artifact>()
    private var status: TaskStatus? = null
    private var error: String? = null
    private var ask: AskQuestion? = null
    private val resolvedAsks = mutableSetOf<String>()
    private val answeredRpcIds = mutableSetOf<Any>()
    private var boundary = true
    private var expectedUserEcho: String? = null
    private val toolIndices = mutableMapOf<String, Int>()

    @Synchronized fun snapshot() = AcpSnapshot(
        messages.toList(), files.values.toList(), status, error, ask
    )

    @Synchronized fun hasUrgentUpdate(): Boolean = status != TaskStatus.WORKING || ask != null

    @Synchronized fun beginTurn(text: String, attachments: List<Artifact> = emptyList()) {
        status = TaskStatus.WORKING
        error = null
        ask = null
        resolvedAsks.clear()
        answeredRpcIds.clear()
        messages += ChatMessage(ChatRole.USER, text, attachments)
        expectedUserEcho = text
        boundary = true
    }

    @Synchronized fun finishTurn(result: JSONObject?, failure: JSONObject? = null) {
        if (failure != null) {
            status = TaskStatus.FAILED
            error = failure.optString("message").ifBlank { "云端执行失败" }
        } else if (result?.has("stopReason") == true) {
            if (result.optString("stopReason") == "end_turn" &&
                status in setOf(TaskStatus.FAILED, TaskStatus.STOPPED)) return
            status = when (result.optString("stopReason")) {
                "cancelled", "canceled" -> TaskStatus.STOPPED
                "refusal" -> TaskStatus.FAILED
                else -> TaskStatus.DONE
            }
        }
        if (status in setOf(TaskStatus.DONE, TaskStatus.FAILED, TaskStatus.STOPPED)) ask = null
        boundary = true
    }

    @Synchronized fun showAsk(question: AskQuestion): Boolean {
        if (question.requestId in resolvedAsks || question.rpcId in answeredRpcIds) return false
        if (ask?.rpcId != null && question.rpcId == null) return false
        ask = question
        status = TaskStatus.BLOCKED
        boundary = true
        return true
    }

    @Synchronized fun resolveAsk(question: AskQuestion, answer: String, messageIndex: Int = messages.size) {
        question.requestId?.let(resolvedAsks::add)
        question.rpcId?.let(answeredRpcIds::add)
        if (ask == question) ask = null
        if (ask == null && status == TaskStatus.BLOCKED) status = TaskStatus.WORKING
        if (answer.isNotBlank()) {
            val index = messageIndex.coerceAtMost(messages.size)
            if (index == messages.size) boundary = true
            messages.add(index, ChatMessage(ChatRole.USER, answer))
            toolIndices.replaceAll { _, position -> if (position >= index) position + 1 else position }
        }
    }

    private fun updateStatus(next: TaskStatus?) {
        when (next) {
            TaskStatus.DONE, TaskStatus.FAILED, TaskStatus.STOPPED -> {
                ask = null
                status = next
            }
            null -> Unit
            else -> if (ask == null) status = next
        }
    }

    @Synchronized fun accept(root: JSONObject, replaying: Boolean): Boolean {
        var method = root.optString("method")
        var params = root.optJSONObject("params") ?: return false
        if (method == "extNotification") {
            method = params.optString("method")
            params = params.optJSONObject("params") ?: return false
        }
        val target = params.optString("sessionId")
        if (target.isNotBlank() && target != sessionId && target != conversationId) return false
        if (method == "session/endTurn") {
            if (!replaying) finishTurn(JSONObject().put("stopReason", params.optString("stopReason").ifBlank { "end_turn" }))
            return true
        }
        if (method == ACP_QUESTION) return !replaying && parseAsk(params)?.let(::showAsk) == true
        if (method == "_codebuddy.ai/artifact") {
            val artifact = params.optJSONObject("artifact") ?: return false
            val uri = artifact.optString("uri")
            if (uri.isBlank()) return false
            if (params.optString("event") == "deleted") files.remove(uri)
            else files[uri] = artifactOf(artifact, uri).let {
                it.copy(downloadUrl = it.downloadUrl ?: params.optString("url").takeIf { url -> url.isNotBlank() })
            }
            return true
        }
        if (method != "session/update" && method != "sessionUpdate") return false
        val update = params.optJSONObject("update") ?: return false
        val kind = update.optString("sessionUpdate")
        val meta = update.optJSONObject("_meta")
        val cb = meta?.optJSONObject("codebuddy.ai")
        val history = replaying || meta?.optString("codebuddy.ai/mode") == "history" ||
            cb?.optString("mode") == "history"
        if (meta?.optBoolean("codebuddy.ai/isSubAgent") == true || cb?.optBoolean("isSubAgent") == true) return false
        val role = when (kind) {
            "user_message_chunk" -> ChatRole.USER
            "agent_message_chunk", "assistant_message_chunk" -> ChatRole.ASSISTANT
            "agent_thought_chunk" -> ChatRole.THOUGHT
            else -> null
        }
        if (role != null) {
            val content = update.opt("content")
            if (role != ChatRole.USER) collectLinks(content)
            val text = textOf(content, hidePromptContext = role == ChatRole.USER)
            if (role == ChatRole.USER && expectedUserEcho != null) {
                val remaining = expectedUserEcho!!
                if (remaining.startsWith(text)) {
                    expectedUserEcho = remaining.removePrefix(text).takeIf { it.isNotEmpty() }
                    return true
                }
                expectedUserEcho = null
            }
            val last = messages.lastOrNull()
            // A server can echo the file blocks after the complete text of our own prompt.
            if (!history && boundary && role == ChatRole.USER && text.isEmpty() &&
                last?.role == ChatRole.USER && last.attachments.isNotEmpty()) return true
            val attachments = if (role == ChatRole.USER || role == ChatRole.ASSISTANT) {
                messageFiles(content).ifEmpty {
                    if (role == ChatRole.USER) messageFiles(cb?.optJSONObject("extra")?.opt("sourceContentBlocks"))
                    else emptyList()
                }
            } else emptyList()
            // Whitespace-only chunks and messages containing just files are both significant.
            if (text.isNotEmpty() || attachments.isNotEmpty()) {
                if (!boundary && last?.role == role) {
                    messages[messages.lastIndex] = last.copy(
                        text = last.text + text,
                        attachments = if (attachments.isEmpty()) last.attachments
                            else (last.attachments + attachments).distinctBy { it.uri }
                    )
                } else messages += ChatMessage(role, text, attachments)
                boundary = false
            }
            return true
        }
        if (kind == "session_info_update") {
            val state = meta?.optString("codebuddy.ai/status")?.takeIf { it.isNotBlank() }
                ?: cb?.optString("status")
            if (!history && meta?.optBoolean("codebuddy.ai/isSnapshot") != true && cb?.optBoolean("isSnapshot") != true) {
                updateStatus(state?.let(TaskStates::parse))
            }
            if (state == "completed") boundary = true
            return true
        }
        if (kind == "state_update") {
            if (!history) updateStatus(TaskStates.parse(update.optString("currentState")))
            boundary = true
            return true
        }
        // File links may also arrive in completed tool output, before the final answer.
        if (kind == "tool_call" || kind == "tool_call_update") {
            collectLinks(update.opt("content"))
            val id = update.optString("toolCallId")
            val title = update.optString("title").ifBlank { update.optString("toolName") }
            val toolStatus = update.optString("status")
            val toolName = update.optString("toolName").ifBlank { update.optString("name") }.ifBlank { title }
            val finished = toolStatus in setOf("completed", "failed", "executed", "cancelled", "canceled")
            if (!history && toolName.filter(Char::isLetterOrDigit).equals("AskUserQuestion", ignoreCase = true) && !finished) {
                val input = update.optJSONObject("rawInput") ?: update.optJSONObject("args")
                val question = input?.let { parseAsk(it) }
                if (question != null) return showAsk(question.copy(requestId = id.ifBlank { question.requestId }))
            }
            if (!history && finished && id.isNotBlank() && ask?.requestId == id) {
                ask?.let { resolveAsk(it, "") }
            }
            val index = toolIndices[id]
            val previous = index?.let { messages[it].text.substringBefore('\n') }
            if (title.isNotBlank() || previous != null) {
                val label = title.ifBlank { previous.orEmpty() }
                val indicator = when (toolStatus) {
                    "completed" -> "✓"
                    "failed" -> "✕"
                    "pending", "in_progress" -> "…"
                    else -> ""
                }
                val message = ChatMessage(ChatRole.TOOL, label + if (indicator.isBlank()) "" else "\n$indicator")
                if (index != null) messages[index] = message
                else {
                    if (id.isNotBlank()) toolIndices[id] = messages.size
                    messages += message
                }
                boundary = true
            }
            return true
        }
        return false
    }

    private fun messageFiles(node: Any?): List<Artifact> = when (node) {
        is JSONArray -> (0 until node.length()).flatMap { messageFiles(node.opt(it)) }.distinctBy { it.uri }
        is JSONObject -> when (node.optString("type")) {
            "resource_link", "resource", "image" -> {
                val source = node.optJSONObject("resource") ?: node
                val mime = source.optString("mimeType")
                val uri = source.optString("uri").ifBlank { source.optString("url") }
                val sandbox = source.optJSONObject("_meta")?.optJSONObject("codebuddy.ai")?.optString("sandboxPath")
                val path = sandbox?.let(ArtifactKeys::sandboxPath)
                when {
                    path != null -> listOf(artifactOf(source, uri.ifBlank { path }).copy(uri = "file://$path"))
                    uri.isNotBlank() -> listOf(artifactOf(source, uri))
                    mime.startsWith("image/") && source.optString("data").isNotBlank() ->
                        listOf(Artifact(source.optString("name").ifBlank { "image." + mime.substringAfter('/') },
                            "data:$mime;base64," + source.optString("data"), mime))
                    else -> emptyList()
                }
            }
            else -> messageFiles(node.opt("content"))
        }
        else -> emptyList()
    }

    private fun collectLinks(node: Any?) {
        when (node) {
            is JSONObject -> {
                val uri = node.optString("uri")
                if (node.optString("type") == "resource_link" && (uri.startsWith("agent://") || uri.startsWith("file:///workspace/") || uri.startsWith("file:///root/"))) {
                    files[uri] = artifactOf(node, uri)
                }
                node.keys().forEach { collectLinks(node.opt(it)) }
            }
            is JSONArray -> (0 until node.length()).forEach { collectLinks(node.opt(it)) }
            is String -> Regex("""agent://(?:files/)?[^\s"'\\()\[\]{}<>]+""").findAll(node).forEach {
                val uri = ArtifactKeys.trimTail(it.value)
                if (uri !in files) files[uri] = Artifact(uri.substringAfterLast('/'), uri)
            }
        }
    }

    private fun artifactOf(o: JSONObject, uri: String) = Artifact(
        name = sequenceOf(o.optString("title"), o.optString("name"), uri.substringAfterLast('/'))
            .firstOrNull { it.isNotBlank() } ?: "产物文件",
        uri = uri,
        mimeType = o.optString("mimeType").ifBlank { o.optString("mime_type") }.takeIf { it.isNotBlank() },
        downloadUrl = o.optString("url").ifBlank { o.optString("download_url") }.takeIf { it.isNotBlank() }
    )

    private fun textOf(node: Any?, hidePromptContext: Boolean): String = when (node) {
        is String -> node
        is JSONObject -> when {
            hidePromptContext && node.optJSONObject("_meta")?.has("codebuddy.ai/hiddenPromptContext") == true -> ""
            node.optString("type") in setOf("image", "resource_link", "resource") -> ""
            node.has("text") -> node.optString("text")
            else -> textOf(node.opt("content"), hidePromptContext)
        }
        is JSONArray -> (0 until node.length()).joinToString("") { textOf(node.opt(it), hidePromptContext) }
        else -> ""
    }
}
