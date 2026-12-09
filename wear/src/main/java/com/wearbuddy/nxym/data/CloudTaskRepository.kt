package com.wearbuddy.nxym.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

/**
 * 云端任务数据源：手表脱离手机，直接调用 WorkBuddy「云上模式」。
 * 对话内容通过 ACP 实时更新；REST 轮询用于同步列表和恢复连接后的状态。
 *
 * 读过的对话会写入 [ChatHistoryCache]：再次打开同一会话时先显示本地记录、
 * 后台再与云端对齐（[loadHistory]），超过 7 天没再打开的记录由缓存自行清理。
 */
class CloudTaskRepository(
    private val settings: CloudSettings,
    context: Context
) : TaskRepository {

    private val appContext = context.applicationContext
    private val historyCache = ChatHistoryCache(appContext)
    private val client = WorkBuddyCloudClient(settings)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pollers = ConcurrentHashMap<String, Job>()
    private val refreshing = java.util.concurrent.atomic.AtomicBoolean(false)

    /** 正在后台与云端对齐历史的会话，避免轮询期间重复发起回放。 */
    private val syncingHistory = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    private var lastRefreshAt = 0L

    private val foregroundFlow = MutableStateFlow(true)

    private val sessions = ConcurrentHashMap<String, WorkBuddyCloudClient.Session>()

    private val serverModels = ConcurrentHashMap<String, String>()
    private val handledAsks = ConcurrentHashMap<String, AskQuestion>()

    private val stoppedIds = ConcurrentHashMap.newKeySet<String>().apply { addAll(settings.stoppedSessions) }

    private val _tasks = MutableStateFlow<List<Task>>(emptyList())
    override val tasks: StateFlow<List<Task>> = _tasks.asStateFlow()

    private val _connected = MutableStateFlow(false)
    override val connected: StateFlow<Boolean> = _connected.asStateFlow()

    private val _cloudError = MutableStateFlow<String?>(null)
    override val cloudError: StateFlow<String?> = _cloudError.asStateFlow()

    private val _sessionExpired = MutableStateFlow(false)
    override val sessionExpired: StateFlow<Boolean> = _sessionExpired.asStateFlow()

    private val _modelError = MutableStateFlow<String?>(null)
    override val modelError: StateFlow<String?> = _modelError.asStateFlow()

    override fun clearModelError() {
        _modelError.value = null
    }

    init {
        client.onStreamChanged = { id, snapshot ->
            updateTask(id) { task ->
                val status = TaskStates.resolve(null, snapshot.status, id in stoppedIds) ?: task.status
                task.copy(
                    messages = snapshot.messages,
                    status = status,
                    ask = if (status == TaskStatus.BLOCKED) snapshot.ask ?: task.ask else null,
                    error = snapshot.error ?: task.error?.takeIf { status == TaskStatus.FAILED },
                    unread = task.unread || (status != task.status && status == TaskStatus.DONE),
                    result = mergeResult(task.result, snapshot.files)
                )
            }
            // 流式输出期间每片都会回调，写盘由缓存自行节流；进入终态时强制落盘。
            val status = TaskStates.resolve(null, snapshot.status, id in stoppedIds)
            persistHistory(id, snapshot.messages, force = status?.isTerminal() == true)
        }
        scope.launch { refreshSessions() }
        scope.launch { healthLoop() }
        // 启动时清理超过保留期的对话记录（24 小时内只扫一次）。
        scope.launch { runCatching { historyCache.pruneIfDue() } }
    }

    override suspend fun dispatch(prompt: String, env: ExecEnv, attachments: List<Artifact>): String =
        withContext(Dispatchers.IO) {
            val model = currentModel()
            val conversation = client.createConversation(prompt, model)
            val session = conversation.session ?: client.fetchSession(conversation.id)
            sessions[conversation.id] = session
            val task = Task(
                id = conversation.id,
                title = conversation.title ?: prompt,
                status = TaskStatus.WORKING,
                env = env,
                doneSteps = 0,
                totalSteps = 0
            )
            _tasks.update { listOf(task) + it }
            startPolling(conversation.id)
            // create 里的 prompt 只用来生成会话标题，首轮指令必须通过 ACP session/prompt 下发。
            deliver(conversation.id) {
                applyModel(conversation.id, session)
                client.sendPrompt(session, prompt, attachments)
            }
            conversation.id
        }

    override suspend fun reply(id: String, prompt: String, attachments: List<Artifact>) = withContext(Dispatchers.IO) {
        handledAsks.remove(id)
        setStopped(id, false)
        updateTask(id) { it.copy(status = TaskStatus.WORKING, error = null, ask = null) }
        startPolling(id)
        deliver(id) {
            val session = sessionOf(id)
            applyModel(id, session)
            client.sendPrompt(session, prompt, attachments)
        }
    }

    override suspend fun answerAsk(id: String, ask: AskQuestion, picks: Map<String, AskPick>?) = withContext(Dispatchers.IO) {
        check(_tasks.value.firstOrNull { it.id == id }?.ask == ask) { "这条提问已更新" }
        client.resolveInterruption(sessionOf(id), ask, picks)
        handledAsks[id] = ask
        val stopped = picks == null && ask.rpcId == null
        if (stopped) setStopped(id, true)
        updateTask(id) { task ->
            if (task.ask == ask) task.copy(
                status = if (stopped) TaskStatus.STOPPED else TaskStatus.WORKING,
                ask = null, unread = false, error = null
            )
            else if (stopped && task.status == TaskStatus.WORKING) task.copy(status = TaskStatus.STOPPED)
            else task
        }
        startPolling(id)
    }

    override suspend fun uploadAttachment(name: String, mimeType: String, bytes: ByteArray): Artifact =
        withContext(Dispatchers.IO) { client.uploadFile(name, mimeType, bytes) }

    override suspend fun downloadArtifact(artifact: Artifact, conversationId: String?): ByteArray =
        withContext(Dispatchers.IO) { client.downloadArtifact(artifact, conversationId) }

    /**
     * 读取会话记录，三级取数：
     * 1. 连接还活着 → 直接拿实时快照（最新），顺手落盘；
     * 2. 连接已断开但本地有记录 → 立刻返回本地记录，并在后台重新回放与云端对齐；
     * 3. 首次打开（本地没有记录）→ 走网络回放，成功后写入本地。
     *
     * 这样重进会话不必等整段历史回放，弱网或临时离线也能看到读过的内容。
     */
    override suspend fun loadHistory(id: String): List<ChatMessage> = withContext(Dispatchers.IO) {
        val live = client.streamSnapshot(id)?.takeIf { client.hasLink(id) }?.messages.orEmpty()
        if (live.isNotEmpty()) {
            persistHistory(id, live)
            return@withContext live
        }
        val cached = historyCache.load(settings.profileId, id).orEmpty()
        if (cached.isNotEmpty()) {
            historyCache.touch(settings.profileId, id)
            syncHistoryInBackground(id)
            return@withContext cached
        }
        val messages = client.loadHistory(id)
        persistHistory(id, messages, force = true)
        messages
    }

    /** 把已读到的消息写入本地记录，供下次秒开；写盘由缓存层节流。 */
    private fun persistHistory(id: String, messages: List<ChatMessage>, force: Boolean = false) {
        if (messages.isEmpty()) return
        if (historyCache.save(settings.profileId, id, messages, force)) return
        // 被节流挡下时补一次延迟写入，保证流式输出结束后磁盘上是完整内容。
        if (!force && syncingHistory.contains("flush:$id")) return
        syncingHistory.add("flush:$id")
        scope.launch {
            delay(HISTORY_FLUSH_DELAY)
            val latest = _tasks.value.firstOrNull { it.id == id }?.messages.orEmpty()
                .ifEmpty { messages }
            runCatching { historyCache.save(settings.profileId, id, latest, force = true) }
            syncingHistory.remove("flush:$id")
        }
    }

    /** 本地已有记录时，在后台补一次云端回放，把新消息合并进界面与缓存。 */
    private fun syncHistoryInBackground(id: String) {
        if (!syncingHistory.add(id)) return
        scope.launch {
            try {
                val messages = runCatching { client.loadHistory(id) }.getOrNull().orEmpty()
                if (messages.isEmpty()) return@launch
                updateTask(id) { it.copy(messages = messages) }
                persistHistory(id, messages, force = true)
            } finally {
                syncingHistory.remove(id)
            }
        }
    }

    override suspend fun listWorkspaceDir(id: String, path: String): List<SandboxEntry> =
        withContext(Dispatchers.IO) {
            fun list(session: WorkBuddyCloudClient.Session): List<SandboxEntry> {
                val endpoint = session.dataEndpoint?.takeIf { it.isNotBlank() }
                    ?: throw IllegalStateException("会话缺少沙箱文件服务地址")
                return SandboxFiles.listDir(endpoint, session.token, path)
            }
            fun refresh() = client.fetchSession(id).also { sessions[id] = it }

            val cached = sessionOf(id)
            if (cached.dataEndpoint.isNullOrBlank()) return@withContext list(refresh())
            try {
                list(cached)
            } catch (e: SandboxFiles.ListFailure) {
                if (e.status !in setOf(401, 403, 404)) throw e
                val renewed = refresh()
                if (renewed.dataEndpoint == cached.dataEndpoint && renewed.token == cached.token) throw e
                list(renewed)
            }
        }

    override suspend fun listModels(): List<RemoteModel> =
        withContext(Dispatchers.IO) { client.listModels(settings.enterpriseId) }

    override suspend fun remoteModel(id: String): String? =
        withContext(Dispatchers.IO) { runCatching { client.getConversation(id)?.model }.getOrNull() }

    suspend fun searchSessions(title: String): List<String> = withContext(Dispatchers.IO) {
        val matches = client.listConversations(size = 50, title = title)
        _tasks.update { current ->
            val known = current.mapTo(mutableSetOf()) { it.id }
            current + matches.filter { known.add(it.id) }.map { it.toTask(ExecEnv.CLOUD) }
        }
        matches.map { it.id }
    }

    internal suspend fun ensureConversation(id: String): Boolean = withContext(Dispatchers.IO) {
        if (_tasks.value.any { it.id == id }) return@withContext true
        val task = client.getConversation(id)?.toTask(ExecEnv.CLOUD) ?: return@withContext false
        _tasks.update { list -> if (list.any { it.id == id }) list else list + task }
        true
    }

    suspend fun renameSession(id: String, title: String) = withContext(Dispatchers.IO) {
        client.renameConversation(id, title)
        updateTask(id) { it.copy(title = title) }
    }

    override suspend fun archiveTask(id: String) = withContext(Dispatchers.IO) {
        client.archiveConversation(id)
        forget(id)
    }

    override suspend fun deleteTask(id: String) = withContext(Dispatchers.IO) {
        client.deleteConversation(id)
        forget(id)
    }

    override suspend fun listAgents(): List<RemoteAgent> =
        withContext(Dispatchers.IO) { client.listAgents() }

    override suspend fun checkinStatus(): CheckinInfo =
        withContext(Dispatchers.IO) { client.checkinStatus() }

    override suspend fun claimCheckin(): CheckinInfo =
        withContext(Dispatchers.IO) { client.claimCheckin() }

    private fun forget(id: String) {
        pollers.remove(id)?.cancel()
        sessions.remove(id)
        setStopped(id, false)
        // 会话已删除/归档，本地记录也随之丢弃。
        historyCache.remove(settings.profileId, id)
        _tasks.update { list -> list.filterNot { it.id == id } }
    }

    override fun applyModelNow(id: String) {
        scope.launch { runCatching { applyModel(id, sessionOf(id)) } }
    }

    override fun stop(id: String) {
        pollers.remove(id)?.cancel()
        setStopped(id, true)
        updateTask(id) { it.copy(status = TaskStatus.STOPPED, unread = false, ask = null) }
        scope.launch {
            repeat(2) { attempt ->
                if (runCatching { client.cancelTurn(sessionOf(id)) }.isSuccess) return@launch
                if (attempt == 0) {
                    sessions.remove(id)
                    delay(500)
                }
            }
        }
    }

    override suspend fun retry(id: String) = withContext(Dispatchers.IO) {
        handledAsks.remove(id)
        val prompt = _tasks.value.firstOrNull { it.id == id }?.title.orEmpty()
        setStopped(id, false)
        updateTask(id) { it.copy(status = TaskStatus.WORKING, error = null) }
        startPolling(id)
        deliver(id) {
            val session = sessionOf(id)
            applyModel(id, session)
            client.sendPrompt(session, prompt)
        }
    }

    override fun markRead(id: String) {
        updateTask(id) { it.copy(unread = false) }
    }

    override fun markDownloaded(taskId: String, uri: String, localPath: String) {
        updateTask(taskId) { t ->
            val files = t.result?.files.orEmpty().map { if (it.uri == uri) it.copy(localPath = localPath) else it }
            t.copy(result = t.result?.copy(files = files))
        }
    }

    fun close() {
        client.closeAllLinks()
        scope.cancel()
    }

    override fun setForeground(foreground: Boolean) {
        foregroundFlow.value = foreground
    }

    override suspend fun refreshSessions() = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (now - lastRefreshAt < REFRESH_MIN_INTERVAL) return@withContext
        if (!refreshing.compareAndSet(false, true)) return@withContext
        lastRefreshAt = now
        try {
            refreshList()
        } finally {
            refreshing.set(false)
        }
    }

    // ---------- 内部 ----------

    private fun sessionOf(id: String): WorkBuddyCloudClient.Session =
        sessions[id] ?: client.fetchSession(id).also { sessions[id] = it }

    private fun currentModel(): String =
        settings.selectedModel.ifBlank { WorkBuddyCloudClient.DEFAULT_MODEL }

    private fun applyModel(id: String, session: WorkBuddyCloudClient.Session) {
        if (!client.hasLink(id)) serverModels.remove(id)
        val model = currentModel()
        if (serverModels[id] == model) return
        runCatching { client.setModel(session, model) }
            .onSuccess {
                serverModels[id] = model
                _modelError.value = null
            }
            .onFailure { e ->
                val msg = e.message.orEmpty()
                _modelError.value = if (msg.contains("service info not found") || msg.contains("400")) {
                    "云端不支持「$model」，请重新选择模型"
                } else {
                    "模型设置失败：" + msg.take(60)
                }
            }
    }

    private fun deliver(id: String, call: () -> Unit) {
        scope.launch {
            try {
                withContext(Dispatchers.IO) { call() }
            } catch (e: java.io.IOException) {
                // A lost response does not mean the accepted task stopped on the server.
                updateTask(id) { it.copy(error = "连接中断，正在重新同步云端进度") }
            } catch (e: Exception) {
                updateTask(id) {
                    it.copy(status = TaskStatus.FAILED,
                        error = "指令下发失败：" + (e.message ?: e.javaClass.simpleName).take(60))
                }
            }
        }
    }

    private suspend fun refreshList() {
        runCatching { client.listConversations() }
            .onSuccess { remote ->
                markHealthy()
                if (remote.isNotEmpty()) {
                    _tasks.update { local -> merge(local, remote) }
                }
                _tasks.value
                    .filter { it.status == TaskStatus.WORKING && !pollers.containsKey(it.id) }
                    .forEach { startPolling(it.id) }
            }
            .onFailure { markUnhealthy(it) }
    }

    private suspend fun healthLoop() {
        while (scope.isActive) {
            if (!_connected.value) {
                foregroundFlow.first { it }
                runCatching { client.listConversations(size = 1) }
                    .onSuccess { markHealthy() }
                    .onFailure { markUnhealthy(it) }
            }
            delay(HEALTH_INTERVAL)
            client.trimLinks(LINK_IDLE_TTL)
            // 长时间挂后台时也能按保留期清理对话记录（内部 24 小时节流）。
            runCatching { historyCache.pruneIfDue() }
        }
    }

    private fun markHealthy() {
        _connected.value = true
        _cloudError.value = null
    }

    private fun markUnhealthy(error: Throwable) {
        _connected.value = false
        _cloudError.value = when (error) {
            is SessionExpiredException -> {
                _sessionExpired.value = true
                "登录已过期，请重新登录"
            }
            is java.net.UnknownHostException, is java.net.ConnectException -> "网络不可用，请检查手表网络"
            is java.net.SocketTimeoutException -> "请求超时，请稍后重试"
            is javax.net.ssl.SSLException -> "网络连接不安全，请检查网络"
            else -> (error.message ?: error.javaClass.simpleName).take(80)
        }
    }

    private fun startPolling(id: String) {
        pollers.remove(id)?.cancel()
        pollers[id] = scope.launch {
            var backoff = INITIAL_POLL_INTERVAL
            while (isActive) {
                if (settings.extremeSaver) {
                    foregroundFlow.first { it }
                    val wentBackground = withTimeoutOrNull(backoff) { foregroundFlow.first { !it } }
                    if (wentBackground != null) continue
                } else {
                    delay(backoff)
                }

                val remote = runCatching { client.getConversation(id) }.getOrNull()
                if (remote == null) {
                    backoff = (backoff * 2).coerceAtMost(maxPollInterval())
                    continue
                }
                val stream = client.streamSnapshot(id)?.takeIf { client.hasLink(id) }
                val polledStatus = remote.status.toTaskStatusOrNull()
                val remoteStatus = reconciledStatus(id, polledStatus, stream, remote.ask)
                if (remoteStatus == TaskStatus.WORKING) remote.session?.let { sessions[id] = it }
                updateTask(id) { t ->
                    val status = remoteStatus?.takeUnless {
                        t.status == TaskStatus.STOPPED && it == TaskStatus.WORKING
                    } ?: t.status
                    t.copy(
                        status = status,
                        title = remote.title ?: t.title,
                        error = if (status == TaskStatus.FAILED) (t.error ?: "云端执行失败") else t.error,
                        unread = status == TaskStatus.DONE || status == TaskStatus.FAILED ||
                            (status == TaskStatus.BLOCKED && t.ask == null),
                        ask = if (status == TaskStatus.BLOCKED) (stream?.ask ?: remote.ask ?: t.ask) else null,
                        result = if (status == TaskStatus.DONE) cloudResult(remote, t.result)
                            else mergeResult(t.result, remote.artifacts)
                    )
                }
                val now = _tasks.value.firstOrNull { it.id == id }?.status
                if (now == null || now.isTerminal()) return@launch
                backoff = (backoff * 2).coerceAtMost(maxPollInterval())
            }
        }
    }

    private fun cloudResult(
        remote: WorkBuddyCloudClient.RemoteConversation,
        prev: TaskResult?
    ): TaskResult {
        val downloaded = prev?.files.orEmpty()
            .mapNotNull { f -> f.localPath?.let { f.uri to it } }
            .toMap()
        val files = (prev?.files.orEmpty() + remote.artifacts).distinctBy { it.uri }.map { a ->
            downloaded[a.uri]?.let { a.copy(localPath = it) } ?: a
        }
        val points = buildList {
            add("任务已在云端完成")
            if (files.isNotEmpty()) add("已产出 ${files.size} 个文件")
        }
        return TaskResult(points = points, files = files)
    }

    private fun mergeResult(prev: TaskResult?, incoming: List<Artifact>): TaskResult? {
        if (incoming.isEmpty()) return prev
        val filesByUri = prev?.files.orEmpty().associateByTo(linkedMapOf()) { it.uri }
        incoming.forEach { file ->
            filesByUri[file.uri] = file.copy(localPath = filesByUri[file.uri]?.localPath ?: file.localPath)
        }
        val files = filesByUri.values.toList()
        return TaskResult(prev?.points.orEmpty(), files)
    }

    private fun TaskStatus.isTerminal() =
        this == TaskStatus.DONE || this == TaskStatus.FAILED || this == TaskStatus.STOPPED

    private fun maxPollInterval(): Long =
        if (settings.extremeSaver) SAVER_MAX_POLL_INTERVAL else MAX_POLL_INTERVAL

    private fun updateTask(id: String, transform: (Task) -> Task) {
        _tasks.update { list -> list.map { if (it.id == id) transform(it) else it } }
    }

    private fun reconciledStatus(
        id: String,
        remoteStatus: TaskStatus?,
        stream: AcpSnapshot?,
        remoteAsk: AskQuestion?,
        stopped: Boolean = id in stoppedIds
    ): TaskStatus? {
        if (stopped) return TaskStatus.STOPPED
        if (stream?.ask != null) return TaskStatus.BLOCKED
        val handled = handledAsks[id]
        val stillHandled = handled != null &&
            (remoteAsk?.requestId == null || remoteAsk.requestId == handled.requestId)
        val status = if (remoteStatus == TaskStatus.BLOCKED && stillHandled) TaskStatus.WORKING else remoteStatus
        return TaskStates.resolve(status, stream?.status)
    }

    private fun merge(local: List<Task>, remote: List<WorkBuddyCloudClient.RemoteConversation>): List<Task> {
        val remoteIds = remote.map { it.id }.toSet()
        val localById = local.associateBy { it.id }
        val merged = remote.map { conversation ->
            val r = conversation.toTask(ExecEnv.CLOUD)
            val l = localById[r.id] ?: return@map r
            val remoteStatus = TaskStates.parse(conversation.status)
            val keepStopped = r.id in stoppedIds || (l.status == TaskStatus.STOPPED && remoteStatus == TaskStatus.WORKING)
            val stream = client.streamSnapshot(r.id)
            val status = reconciledStatus(r.id, remoteStatus, stream, r.ask, keepStopped)
                ?: l.status
            r.copy(
                status = status,
                ask = if (status == TaskStatus.BLOCKED) stream?.ask ?: r.ask ?: l.ask else null,
                result = r.result ?: l.result,
                messages = l.messages,
                unread = if (keepStopped) false else r.unread
            )
        }
        return merged + local.filter { it.id !in remoteIds }
    }

    private fun WorkBuddyCloudClient.RemoteConversation.toTask(env: ExecEnv): Task {
        val status = TaskStates.resolve(this.status.toTaskStatusOrNull() ?: TaskStatus.DONE, null, id in stoppedIds)!!
        return Task(
            id = id,
            title = title ?: "云端任务",
            status = status,
            env = env,
            doneSteps = 0,
            totalSteps = 0,
            error = if (status == TaskStatus.FAILED) "云端执行失败" else null,
            ask = if (status == TaskStatus.BLOCKED) ask else null,
            result = if (status == TaskStatus.DONE) cloudResult(this, null) else null
        )
    }

    private fun String.toTaskStatusOrNull(): TaskStatus? = TaskStates.parse(this)

    @Synchronized private fun setStopped(id: String, stopped: Boolean) {
        if (stopped) stoppedIds.add(id) else stoppedIds.remove(id)
        settings.stoppedSessions = stoppedIds.toSet()
    }

    private companion object {
        const val INITIAL_POLL_INTERVAL = 2_000L
        const val MAX_POLL_INTERVAL = 8_000L
        const val SAVER_MAX_POLL_INTERVAL = 30_000L
        const val HEALTH_INTERVAL = 60_000L
        const val LINK_IDLE_TTL = 15 * 60_000L
        const val REFRESH_MIN_INTERVAL = 15_000L

        /** 被节流的写入延迟补齐的时间。 */
        const val HISTORY_FLUSH_DELAY = 2_000L
    }
}
