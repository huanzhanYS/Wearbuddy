package com.wearbuddy.nxym.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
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
 */
class CloudTaskRepository internal constructor(
    private val settings: CloudSettings,
    private val cacheEnabled: () -> Boolean = { true },
    private val harmony: () -> HarmonyOptions = { HarmonyOptions() }
) : TaskRepository {

    private val client = WorkBuddyCloudClient(settings)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cache = ConversationCache(settings.historyCacheRoot, settings.profileId, settings.baseUrl,
        settings.accountHint, settings.selectedDeviceId)
    private val revisions = ConcurrentHashMap<String, String>()
    private val cached = java.util.Collections.synchronizedMap(object : LinkedHashMap<String, CachedConversation>(8, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedConversation>?): Boolean = size > 8
    })
    private val cacheWrites = ConcurrentHashMap<String, Job>()
    private val completeHistory = ConcurrentHashMap.newKeySet<String>()
    private val historyLocks = ConcurrentHashMap<String, kotlinx.coroutines.sync.Mutex>()
    @Volatile private var closed = false
    @Volatile private var visibleConversation: String? = null
    private val pollers = ConcurrentHashMap<String, Job>()
    private val refreshing = java.util.concurrent.atomic.AtomicBoolean(false)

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
        client.batchStreamUpdates = { harmony().let { it.enabled && it.batchStreamUpdates } }
        client.onStreamChanged = { id, snapshot ->
            if (snapshot.status?.isTerminal() == true) completeHistory.add(id) else {
                completeHistory.remove(id)
                cached.computeIfPresent(id) { _, value -> value.copy(complete = false) }
            }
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
            queueCache(id)
        }
        scope.launch {
            val saved = if (cacheEnabled()) runCatching { cache.tasks() }.getOrDefault(emptyList()) else emptyList()
            _tasks.update { current -> current + saved.filter { old -> current.none { it.id == old.id } } }
            refreshSessions()
        }
        scope.launch { healthLoop() }
    }

    override suspend fun dispatch(prompt: String, env: ExecEnv, attachments: List<Artifact>): String =
        withContext(Dispatchers.IO) {
            val model = currentModel()
            val conversation = client.createConversation(prompt, model)
            conversation.session?.let { sessions[conversation.id] = it }
            val task = Task(
                id = conversation.id,
                title = conversation.title ?: prompt,
                status = TaskStatus.WORKING,
                env = env,
                doneSteps = 0,
                totalSteps = 0
            )
            _tasks.update { tasks -> listOf(task) + tasks.filterNot { it.id == task.id } }
            startPolling(conversation.id)
            // create 里的 prompt 只用来生成会话标题，首轮指令必须通过 ACP session/prompt 下发。
            deliver(conversation.id) {
                val session = sessionOf(conversation.id)
                applyModel(conversation.id, session)
                if (conversation.id !in stoppedIds) client.sendPrompt(session, prompt, attachments)
            }
            conversation.id
        }

    override suspend fun reply(id: String, prompt: String, attachments: List<Artifact>) = withContext(Dispatchers.IO) {
        handledAsks.remove(id)
        setStopped(id, false)
        updateTask(id) { it.copy(status = TaskStatus.WORKING, error = null, ask = null) }
        completeHistory.remove(id)
        persistCache(id)
        startPolling(id)
        deliver(id) {
            val session = sessionOf(id)
            applyModel(id, session)
            client.sendPrompt(session, prompt, attachments)
        }
    }

    override suspend fun answerAsk(id: String, ask: AskQuestion, picks: Map<String, AskPick>?) = withContext(Dispatchers.IO) {
        check(_tasks.value.firstOrNull { it.id == id }?.ask == ask) { "这条提问已更新" }
        val replyAsMessage = picks != null && ask.rpcId == null && ask.requestId == null
        if (!replyAsMessage) client.resolveInterruption(sessionOf(id), ask, picks)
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
        if (replyAsMessage) {
            deliver(id) { client.sendPrompt(sessionOf(id), ask.answerText(picks)) }
        }
    }

    override suspend fun uploadAttachment(name: String, mimeType: String, bytes: ByteArray): Artifact =
        withContext(Dispatchers.IO) { client.uploadFile(name, mimeType, bytes) }

    override suspend fun downloadArtifact(artifact: Artifact, conversationId: String?): ByteArray =
        withContext(Dispatchers.IO) { client.downloadArtifact(artifact, conversationId) }

    override suspend fun cachedHistory(id: String): List<ChatMessage> = withContext(Dispatchers.IO) {
        if (!cacheEnabled()) return@withContext emptyList()
        val entry = cached[id] ?: runCatching { cache.read(id) }.getOrNull()?.also { cached[id] = it }
        entry?.messages.orEmpty().also { messages ->
            if (messages.isNotEmpty()) updateTask(id) { if (it.messages.isEmpty()) it.copy(messages = messages) else it }
        }
    }

    override suspend fun loadHistory(id: String, forceRefresh: Boolean): List<ChatMessage> = withContext(Dispatchers.IO) {
        val lock = historyLocks.getOrPut(id) { kotlinx.coroutines.sync.Mutex() }
        lock.lock()
        try {
            val entry = if (cacheEnabled()) cached[id] ?: cache.read(id)?.also { cached[id] = it } else null
            val taskStatus = _tasks.value.firstOrNull { it.id == id }?.status
            if (!forceRefresh && client.hasLink(id) &&
                (taskStatus?.isTerminal() != true || client.streamSnapshot(id)?.status?.isTerminal() == true)) {
                return@withContext client.loadHistory(id, sessions[id])
            }
            var remote: WorkBuddyCloudClient.RemoteConversation? = null
            val result = readConversationHistory(entry, forceRefresh, checkVersion = {
                remote = client.getConversation(id)
                remote?.revision?.let { revisions[id] = it }
                ConversationVersion(remote?.status?.toTaskStatusOrNull(), remote?.revision)
            }, downloadHistory = {
                if (forceRefresh || taskStatus?.isTerminal() == true) client.releaseLink(id)
                val replayed = !client.hasLink(id)
                val messages = client.loadHistory(id, remote?.session ?: sessions[id])
                updateTask(id) { it.copy(messages = messages,
                    status = TaskStates.resolve(remote?.status?.toTaskStatusOrNull(), client.streamSnapshot(id)?.status) ?: it.status) }
                if (replayed && _tasks.value.firstOrNull { it.id == id }?.status?.isTerminal() == true) completeHistory.add(id)
                persistCache(id)
                if (_tasks.value.firstOrNull { it.id == id }?.status?.isTerminal() == true) releaseUnusedLinks()
                messages
            })
            if (result.fromCache) completeHistory.add(id)
            result.messages
        } finally { lock.unlock() }
    }

    override fun isHistoryComplete(id: String): Boolean = id in completeHistory

    fun setVisibleConversation(id: String?) {
        visibleConversation = id
        scope.launch { releaseUnusedLinks() }
    }

    private fun releaseUnusedLinks() {
        val options = harmony()
        val retain = if (!foregroundFlow.value && options.backgroundPaused)
            _tasks.value.filter { it.status == TaskStatus.BLOCKED }.mapTo(mutableSetOf()) { it.id } else
            _tasks.value.filter { it.status == TaskStatus.WORKING || it.status == TaskStatus.BLOCKED ||
                (it.id == visibleConversation && it.id !in completeHistory) ||
                (it.status.isTerminal() && it.id !in completeHistory && client.hasLink(it.id)) }.mapTo(mutableSetOf()) { it.id }
        client.releaseLinksExcept(retain)
    }

    private fun queueCache(id: String) {
        if (closed || !cacheEnabled()) return
        if (_tasks.value.firstOrNull { it.id == id }?.status?.isTerminal() == true) {
            cacheWrites.remove(id)?.cancel()
            scope.launch { persistCache(id); releaseUnusedLinks() }
        } else if (cacheWrites[id]?.isActive != true) {
            cacheWrites[id] = scope.launch { delay(2_000); persistCache(id) }
        }
    }

    private fun persistCache(id: String) {
        if (closed || !cacheEnabled()) return
        val task = _tasks.value.firstOrNull { it.id == id } ?: return
        if (task.messages.isEmpty() && id !in completeHistory) return
        val value = CachedConversation(id, task.title, task.status, revisions[id], task.messages,
            task.status.isTerminal() && id in completeHistory)
        cached[id] = value
        runCatching { cache.write(value) }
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

    suspend fun pinSession(id: String, pinned: Boolean) = withContext(Dispatchers.IO) {
        client.pinConversation(id, pinned)
    }

    suspend fun shareSession(id: String, title: String, messages: List<ChatMessage>): String =
        withContext(Dispatchers.IO) {
            client.shareConversation(id, title, messages)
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
        _tasks.update { list -> list.filterNot { it.id == id } }
        cacheWrites.remove(id)?.cancel()
        cached.remove(id)
        revisions.remove(id)
        completeHistory.remove(id)
        cache.forget(id)
        pollers.remove(id)?.cancel()
        sessions.remove(id)
        setStopped(id, false)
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
        completeHistory.remove(id)
        persistCache(id)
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
        closed = true
        cache.close()
        client.closeAllLinks()
        scope.cancel()
    }

    override fun setForeground(foreground: Boolean) {
        foregroundFlow.value = foreground
        if (!foreground && harmony().enabled) scope.launch { releaseUnusedLinks() }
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
            if (id in stoppedIds) return@launch
            try {
                withContext(Dispatchers.IO) { call() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: java.io.IOException) {
                // A lost response does not mean the accepted task stopped on the server.
                updateTask(id) { if (it.status.isTerminal()) it else it.copy(error = "连接中断，正在重新同步云端进度") }
            } catch (e: Exception) {
                updateTask(id) {
                    if (it.status.isTerminal()) it else it.copy(status = TaskStatus.FAILED,
                        error = "指令下发失败：" + (e.message ?: e.javaClass.simpleName).take(60))
                }
            }
        }
    }

    private suspend fun refreshList() {
        runCatching { client.listConversations() }
            .onSuccess { remote ->
                remote.forEach { item -> item.revision?.let { revisions[item.id] = it } }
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
                if (settings.extremeSaver || harmony().backgroundPaused) {
                    foregroundFlow.first { it }
                    val wentBackground = withTimeoutOrNull(backoff) { foregroundFlow.first { !it } }
                    if (wentBackground != null) continue
                } else {
                    delay(when {
                        !foregroundFlow.value && harmony().backgroundThrottled -> 60_000L
                        harmony().enabled && client.hasLink(id) -> 30_000L
                        else -> backoff
                    })
                }
                if (!foregroundFlow.value && (settings.extremeSaver || harmony().backgroundPaused)) continue

                val remote = runCatching { client.getConversation(id) }.getOrNull()
                if (remote == null) {
                    backoff = (backoff * 2).coerceAtMost(maxPollInterval())
                    continue
                }
                val stream = client.streamSnapshot(id)?.takeIf { client.hasLink(id) }
                val polledStatus = remote.status.toTaskStatusOrNull()
                val remoteStatus = reconciledStatus(id, polledStatus, stream, remote.ask)
                remote.revision?.let { revisions[id] = it }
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
                if (now?.isTerminal() == true) queueCache(id)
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
        val stillHandled = handled != null && when {
            remoteAsk == null -> true
            remoteAsk.requestId != null -> remoteAsk.requestId == handled.requestId
            remoteAsk.items.all { it.question.isBlank() && it.options.isEmpty() } -> true
            else -> remoteAsk.items == handled.items
        }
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
    }
}
