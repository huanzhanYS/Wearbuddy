package com.wearbuddy.nxym.vm

import android.app.Application
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.wearbuddy.nxym.data.ChatMessage
import com.wearbuddy.nxym.data.ChatRole
import com.wearbuddy.nxym.data.Artifact
import com.wearbuddy.nxym.data.AskPick
import com.wearbuddy.nxym.data.AskQuestion
import com.wearbuddy.nxym.data.CheckinInfo
import com.wearbuddy.nxym.data.CloudSettings
import com.wearbuddy.nxym.data.CloudCommand
import com.wearbuddy.nxym.data.CloudDestination
import com.wearbuddy.nxym.data.CloudEntry
import com.wearbuddy.nxym.data.CloudTool
import com.wearbuddy.nxym.data.GrowthTask
import com.wearbuddy.nxym.data.loadCloudPage
import com.wearbuddy.nxym.data.runCloudCommand
import com.wearbuddy.nxym.data.CloudTaskRepository
import com.wearbuddy.nxym.data.ExecEnv
import com.wearbuddy.nxym.data.NativeLogin
import com.wearbuddy.nxym.data.OfflineTaskRepository
import com.wearbuddy.nxym.data.Project
import com.wearbuddy.nxym.data.ProjectStore
import com.wearbuddy.nxym.data.RemoteAgent
import com.wearbuddy.nxym.data.RemoteModel
import com.wearbuddy.nxym.data.SandboxEntry
import com.wearbuddy.nxym.data.SessionExpiredException
import com.wearbuddy.nxym.data.SessionValidity
import com.wearbuddy.nxym.data.SessionValidity.ExpiryLevel
import com.wearbuddy.nxym.data.ApkInstaller
import com.wearbuddy.nxym.data.ChatHistoryCache
import com.wearbuddy.nxym.data.InstallLog
import com.wearbuddy.nxym.data.InstallMode
import com.wearbuddy.nxym.data.InstallPreferences
import com.wearbuddy.nxym.data.LoginBridge
import com.wearbuddy.nxym.data.ShizukuAccess
import com.wearbuddy.nxym.data.Task
import com.wearbuddy.nxym.data.TaskRepository
import com.wearbuddy.nxym.data.TaskStatus
import com.wearbuddy.nxym.data.UsageSnapshot
import com.wearbuddy.nxym.data.WorkBuddyCloudClient
import com.wearbuddy.nxym.presentation.TaskNotifications
import com.wearbuddy.nxym.presentation.stringsOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.util.Locale
import java.io.File
import java.security.MessageDigest

fun artifactPreviewKey(taskId: String?, uri: String) = "${taskId.orEmpty()}|$uri"

data class ArtifactPreview(val loading: Boolean = true, val text: String? = null,
    val localPath: String? = null, val error: String? = null, val publicUri: String? = null)

/** 输入页里待发送的附件（图片 / 文件），发送时才读取字节并上传云端。 */
data class PendingAttachment(val name: String, val uri: String, val mimeType: String)

/** 工作区目录浏览状态：当前路径 + 目录条目。 */
data class WorkspaceState(
    val taskId: String,
    val path: String = "/workspace",
    val entries: List<SandboxEntry> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    /** 逐层记录进入的子目录，返回上一级时使用。 */
    val stack: List<String> = emptyList()
)

/** 覆盖在三分页之上的子页面（进入新页面，不参与左右翻页）。 */
sealed interface Overlay {
    data object NewChat : Overlay
    data class TaskDetail(val id: String) : Overlay
    data class Compose(val taskId: String?) : Overlay
    data object AddProject : Overlay
    data object ModelPicker : Overlay
    data object Login : Overlay
    data object Accounts : Overlay
    data object About : Overlay
    data object Storage : Overlay
    data object Artifacts : Overlay
    data object Sessions : Overlay
    data object Agents : Overlay
    data object Checkin : Overlay
    data object Credits : Overlay
    data object GrowthPlan : Overlay
    data object CloudTools : Overlay
    data object Workspace : Overlay
}

internal data class CloudModule(
    val destination: CloudDestination,
    val returnTo: Overlay,
    val entry: CloudEntry? = null
) : Overlay

/** 登录页的两种登录方式：短信验证码 / 扫码（手机当键盘）。 */
enum class LoginMethod { CODE, QR }

/** 原生登录（手机号 + 短信验证码）表单状态。 */
data class LoginForm(
    val phone: String = "",
    val code: String = "",
    val sending: Boolean = false,
    val countdown: Int = 0,
    val submitting: Boolean = false,
    val error: String? = null
)

/**
 * 扫码登录弹窗状态。[url] 是二维码里的地址，[status] 取 [LoginBridge] 的常量。
 */
data class QrLoginState(
    val visible: Boolean = false,
    val url: String = "",
    val host: String = "",
    val port: Int = 0,
    val status: String = "",
    val message: String = "",
    val countdown: Int = 0
)

data class UiState(
    val overlay: Overlay? = null,
    val tasks: List<Task> = emptyList(),
    val hasDraftChat: Boolean = false,
    val connected: Boolean = false,
    val cloudError: String? = null,
    val loggedIn: Boolean = false,
    /** 本次登录凭据的截止时间，0 表示未登录 / 无记录。 */
    val loginExpiresAt: Long = 0L,
    /** 非空表示要弹「登录即将过期」开屏提醒；等级越高剩的时间越少。 */
    val loginAlert: ExpiryLevel? = null,
    /** 登录页当前选中的登录方式。 */
    val loginMethod: LoginMethod = LoginMethod.CODE,
    /** 扫码登录（登录页内的一种方式）。 */
    val qrLogin: QrLoginState = QrLoginState(),
    val nickname: String = "",
    val avatarUrl: String = "",
    val phone: String = "",
    /** 任务页输入框草稿。 */
    val draft: String = "",
    /** 任务详情页追问草稿。 */
    val replyDraft: String = "",
    val busy: Boolean = false,
    val toast: String? = null,
    // 积分
    val usage: UsageSnapshot? = null,
    val usageLoading: Boolean = false,
    // 模型
    val models: List<RemoteModel> = emptyList(),
    val modelsLoading: Boolean = false,
    val modelsError: String? = null,
    val selectedModel: String = "",
    val cloudModel: String? = null,
    /** 模型选择页的来处：任务 ID 表示从任务详情打开，选择后回到详情。 */
    val modelPickerReturnId: String? = null,
    // 会话详情
    val history: List<ChatMessage> = emptyList(),
    val historyLoading: Boolean = false,
    val historySyncFailed: Boolean = false,
    val historyBusy: Boolean = false,
    val artifactPreviews: Map<String, ArtifactPreview> = emptyMap(),
    // 工作区目录浏览
    val workspace: WorkspaceState? = null,
    // 项目
    val projects: List<Project> = emptyList(),
    // Agent 总览 / 每日签到
    val agents: List<RemoteAgent> = emptyList(),
    val agentsLoading: Boolean = false,
    val agentsError: String? = null,
    val checkin: CheckinInfo? = null,
    val checkinLoading: Boolean = false,
    val checkinError: String? = null,
    // 偏好设置
    val themeColor: String = CloudSettings.THEME_BLUE,
    val language: String = CloudSettings.LANG_ZH,
    val fontScale: String = CloudSettings.FONT_STANDARD,
    val ttsEnabled: Boolean = false,
    val hapticsEnabled: Boolean = true,
    /** 实验性：全局液态玻璃（半透明卡片 + 流动背景）。 */
    val glassEnabled: Boolean = false,
    /** 是否已允许本应用安装未知来源（系统安装器通道的前提）。 */
    val unknownSourcesAllowed: Boolean = true,
    /** 应用内安装方式：auto / silent / harmony / system。 */
    val installMode: String = InstallMode.AUTO.key,
    /** Shizuku 状态：absent / stopped / denied / ready。 */
    val shizukuState: String = "absent",
    /** HarmonyOS 模式的 adbd 地址（默认本机 5555）。 */
    val adbHost: String = "127.0.0.1",
    val adbPort: Int = 5555,
    /** 测试连接的结果说明（哪些地址、什么原因），失败时显示在安装方式对话框里。 */
    val adbDetail: String = "",
    /** ADB 试连状态：unknown / testing / ok / fail。 */
    val adbState: String = "unknown",
    // 登录表单
    val login: LoginForm = LoginForm()
) {
    val activeTaskId: String? get() = (overlay as? Overlay.TaskDetail)?.id
    val activeTask: Task? get() = tasks.firstOrNull { it.id == activeTaskId }
    val modelLabel: String
        get() = selectedModel.takeIf { it.isNotBlank() }
            ?.let { id -> models.firstOrNull { it.id == id }?.name?.takeIf { it.isNotBlank() } ?: id }
            ?: WorkBuddyCloudClient.DEFAULT_MODEL
}

class AppViewModel(app: Application) : AndroidViewModel(app) {

    private var settings = CloudSettings(app)
    private val accountStore = com.wearbuddy.nxym.data.AccountStore(app)
    private var loginSettings: CloudSettings? = null
    private val projectStore = ProjectStore(app)

    /** 安装方式偏好（设备级，不随账号变化）。 */
    private val installPrefs = InstallPreferences(app)

    /** 已读对话的本地记录，打开会话时先用它铺满界面。 */
    private val chatCache = ChatHistoryCache(app)

    private val _ui = MutableStateFlow(
        UiState(
            loggedIn = settings.isLoggedIn,
            loginExpiresAt = if (settings.isLoggedIn) settings.sessionExpiresAt else 0L,
            nickname = settings.nickname,
            phone = settings.accountHint,
            selectedModel = settings.selectedModel,
            themeColor = settings.themeColor,
            language = settings.language,
            fontScale = settings.fontScale,
            ttsEnabled = settings.ttsEnabled,
            hapticsEnabled = settings.hapticsEnabled,
            glassEnabled = settings.glassEnabled,
            unknownSourcesAllowed = com.wearbuddy.nxym.data.InstallGate.allowed(app),
            installMode = installPrefs.mode.key,
            shizukuState = ShizukuAccess.state(app).name.lowercase(),
            adbHost = installPrefs.adbHost,
            adbPort = installPrefs.adbPort,
            projects = projectStore.load()
        )
    )
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    private var repo: TaskRepository = buildRepo()

    private var foregroundNow = true
    private var prevStatus: Map<String, TaskStatus> = emptyMap()
    private var toastJob: Job? = null
    private var countdownJob: Job? = null
    private var historyJob: Job? = null
    private var usageJob: Job? = null
    private var profileJob: Job? = null
    private var repoJobs: MutableList<Job> = mutableListOf()

    /** 本次登录流程（发码 → 提交）必须共用同一个 Keycloak 会话。 */
    private var loginFlow: NativeLogin? = null

    private val speech = SpeechManager(app)
    private val notifications = TaskNotifications(app)

    init {
        bindRepo()
        // 已登录时启动即刷新积分（版本 / 积分卡片）
        if (settings.isLoggedIn) loadUsage()
        // 启动即按保留期清理已读对话的本地记录，未登录时同样执行（内部 24 小时节流）。
        viewModelScope.launch(Dispatchers.IO) { runCatching { chatCache.pruneIfDue() } }
        // Shizuku 探测涉及 binder，放到后台线程。
        viewModelScope.launch(Dispatchers.IO) { refreshShizukuState() }
    }

    override fun onCleared() {
        speech.shutdown()
        (repo as? CloudTaskRepository)?.close()
        super.onCleared()
    }

    private fun buildRepo(): TaskRepository =
        if (settings.isLoggedIn) CloudTaskRepository(settings, getApplication<Application>()) else OfflineTaskRepository()

    private fun bindRepo() {
        profileJob?.cancel()
        repoJobs.forEach { it.cancel() }
        repoJobs = mutableListOf()
        _ui.update {
            it.copy(
                loggedIn = settings.isLoggedIn,
                loginExpiresAt = if (settings.isLoggedIn) settings.sessionExpiresAt else 0L,
                nickname = settings.nickname,
                phone = settings.accountHint,
                avatarUrl = "",
                connected = repo.connected.value,
                cloudError = repo.cloudError.value,
                hasDraftChat = settings.isLoggedIn && settings.hasDraftChat,
                draft = "",
                replyDraft = "",
                tasks = repo.tasks.value
            )
        }
        if (settings.isLoggedIn) {
            val account = settings.accountHint
            profileJob = viewModelScope.launch {
                val profile = withContext(Dispatchers.IO) {
                    runCatching { WorkBuddyCloudClient(settings).fetchAccountProfile() }.getOrNull()
                }
                if (profile != null && settings.isLoggedIn && settings.accountHint == account) {
                    if (profile.nickname.isNotBlank()) settings.nickname = profile.nickname
                    _ui.update { it.copy(nickname = settings.nickname, avatarUrl = profile.avatarUrl) }
                }
            }
        }
        repoJobs += viewModelScope.launch { repo.connected.collect { c -> _ui.update { it.copy(connected = c) } } }
        repoJobs += viewModelScope.launch { repo.cloudError.collect { e -> _ui.update { it.copy(cloudError = e) } } }
        repoJobs += viewModelScope.launch {
            repo.sessionExpired.collect { expired -> if (expired) onSessionExpired() }
        }
        repoJobs += viewModelScope.launch {
            repo.modelError.collect { msg ->
                if (!msg.isNullOrBlank()) {
                    showToast(msg)
                    repo.clearModelError()
                }
            }
        }
        repoJobs += viewModelScope.launch { repo.tasks.collect { list -> handleTasks(list) } }
    }

    private fun handleTasks(list: List<Task>) {
        val prev = prevStatus
        list.forEach { t ->
            val before = prev[t.id]
            if ((before == TaskStatus.WORKING || before == TaskStatus.BLOCKED) && t.status == TaskStatus.DONE) {
                notifications.show(settings.profileId, t.id, t.title, settings.language)
            }
            if (before != null && before != t.status && t.id == _ui.value.activeTaskId) {
                if (t.status == TaskStatus.DONE && _ui.value.ttsEnabled) {
                    speakTaskResult(t)
                }
            }
        }
        _ui.update { state ->
            val active = list.firstOrNull { it.id == state.activeTaskId }
            val messages = active?.messages.orEmpty()
            state.copy(tasks = list,
                history = messages.takeIf { it.isNotEmpty() } ?: state.history,
                historyLoading = state.historyLoading && messages.isEmpty(),
                historyBusy = state.historyBusy && active?.status == TaskStatus.WORKING)
        }
        prevStatus = list.associate { it.id to it.status }
    }

    // ---------- 任务 ----------

    fun openNewChat() {
        if (!settings.isLoggedIn) { openLogin(); return }
        settings.hasDraftChat = true
        _ui.update { it.copy(overlay = Overlay.NewChat, hasDraftChat = true) }
    }

    fun setDraft(text: String) = _ui.update { it.copy(draft = text) }

    fun setReplyDraft(text: String) = _ui.update { it.copy(replyDraft = text) }

    /** 任务页发送：创建会话并进入详情页（自动进入「思考中」状态）。 */
    fun sendTask(text: String = _ui.value.draft) {
        val prompt = text.trim()
        if (prompt.isBlank() || _ui.value.busy) return
        _ui.update { it.copy(busy = true) }
        val fromDraft = _ui.value.overlay == Overlay.NewChat
        viewModelScope.launch {
            runCatching { repo.dispatch(prompt, ExecEnv.CLOUD) }
                .onSuccess { id ->
                    if (fromDraft) settings.hasDraftChat = false
                    _ui.update {
                        it.copy(
                            busy = false,
                            draft = "",
                            hasDraftChat = settings.hasDraftChat,
                            historySyncFailed = false,
                            history = listOf(ChatMessage(ChatRole.USER, prompt)),
                            historyLoading = false,
                            historyBusy = true,
                            overlay = Overlay.TaskDetail(id)
                        )
                    }
                    startHistoryWatcher(id)
                }
                .onFailure { e ->
                    _ui.update { it.copy(busy = false, toast = e.message ?: "下发失败") }
                    clearToastLater()
                }
        }
    }

    fun openTask(id: String) {
        _ui.update {
            it.copy(
                overlay = Overlay.TaskDetail(id),
                history = it.tasks.firstOrNull { task -> task.id == id }?.messages.orEmpty(),
                historyLoading = true,
                historySyncFailed = false,
                historyBusy = false,
                replyDraft = "",
                cloudModel = null
            )
        }
        repo.markRead(id)
        primeHistoryFromCache(id)
        startHistoryWatcher(id)
        refreshCloudModel(id)
    }

    /** 打开会话时先铺上本地已读记录，避免重进会话时对着空白等整段历史回放。 */
    private fun primeHistoryFromCache(id: String) {
        val profile = settings.profileId
        viewModelScope.launch {
            val cached = withContext(Dispatchers.IO) {
                runCatching { chatCache.load(profile, id) }.getOrNull()
            }.orEmpty()
            // 期间切换了账号或已经拿到实时消息，就不再覆盖界面。
            if (cached.isEmpty() || settings.profileId != profile) return@launch
            _ui.update {
                if (it.activeTaskId != id || it.history.isNotEmpty()) it
                else it.copy(history = cached, historyLoading = false)
            }
        }
    }

    internal fun openCompletedTask(profileId: String, taskId: String) {
        if (profileId != settings.profileId) switchAccount(profileId)
        if (profileId != settings.profileId) return
        if (!settings.isLoggedIn) {
            openLogin()
            return
        }
        val source = repo as? CloudTaskRepository ?: return
        viewModelScope.launch {
            val found = runCatching { source.ensureConversation(taskId) }.getOrDefault(false)
            if (source !== repo) return@launch
            if (found) {
                _ui.update { it.copy(tasks = source.tasks.value) }
                openTask(taskId)
            } else {
                showToast(stringsOf(settings.language).historyUnavailable)
            }
        }
    }

    /** 详情页追问。 */
    fun sendReply(text: String = _ui.value.replyDraft) {
        val id = _ui.value.activeTaskId ?: return
        val prompt = text.trim()
        if (prompt.isBlank()) return
        _ui.update {
            it.copy(
                replyDraft = "",
                history = it.history + ChatMessage(ChatRole.USER, prompt),
                historyBusy = true
            )
        }
        viewModelScope.launch {
            withContext(Dispatchers.IO) { runCatching { repo.reply(id, prompt) } }
        }
    }

    fun stopActiveTask() {
        val id = _ui.value.activeTaskId ?: return
        repo.stop(id)
        _ui.update { it.copy(toast = "已中断任务") }
        clearToastLater()
    }

    /** 打开「发消息」输入页：taskId=null 表示新建任务，否则是详情页追问。 */
    fun openCompose(taskId: String? = null) {
        _ui.update { it.copy(overlay = Overlay.Compose(taskId)) }
    }

    /** 输入页发送：先上传附件，再新建 / 追问，文字与附件一并送出。 */
    fun submitCompose(taskId: String?, text: String, attachments: List<PendingAttachment>) {
        val prompt = text.trim()
        if ((prompt.isBlank() && attachments.isEmpty()) || _ui.value.busy) return
        _ui.update { it.copy(busy = true) }
        viewModelScope.launch {
            val uploaded = runCatching {
                val resolver = getApplication<Application>().contentResolver
                attachments.map { att ->
                    val bytes = withContext(Dispatchers.IO) {
                        resolver.openInputStream(Uri.parse(att.uri))?.use { it.readBytes() }
                            ?: throw IllegalStateException("无法读取 ${att.name}")
                    }
                    repo.uploadAttachment(att.name, att.mimeType, bytes)
                }
            }
            uploaded
                .onSuccess { artifacts ->
                    val userText = prompt.ifBlank { "[附件]" }
                    if (taskId == null) {
                        val dispatchPrompt = prompt.ifBlank { artifacts.firstOrNull()?.name ?: "新任务" }
                        runCatching { repo.dispatch(dispatchPrompt, ExecEnv.CLOUD, artifacts) }
                            .onSuccess { id ->
                                settings.hasDraftChat = false
                                _ui.update {
                                    it.copy(
                                        busy = false,
                                        draft = "",
                                        hasDraftChat = false,
                                        historySyncFailed = false,
                                        history = listOf(ChatMessage(ChatRole.USER, userText)),
                                        historyLoading = false,
                                        historyBusy = true,
                                        overlay = Overlay.TaskDetail(id)
                                    )
                                }
                                startHistoryWatcher(id)
                            }
                            .onFailure { e ->
                                _ui.update { it.copy(busy = false, toast = e.message ?: "下发失败") }
                                clearToastLater()
                            }
                    } else {
                        _ui.update {
                            it.copy(
                                busy = false,
                                overlay = Overlay.TaskDetail(taskId),
                                replyDraft = "",
                                history = it.history + ChatMessage(ChatRole.USER, userText),
                                historyBusy = true
                            )
                        }
                        startHistoryWatcher(taskId)
                        viewModelScope.launch {
                            withContext(Dispatchers.IO) { runCatching { repo.reply(taskId, prompt, artifacts) } }
                        }
                    }
                }
                .onFailure { e ->
                    _ui.update { it.copy(busy = false, toast = e.message ?: "附件上传失败") }
                    clearToastLater()
                }
        }
    }

    fun retryActiveTask() {
        val id = _ui.value.activeTaskId ?: return
        viewModelScope.launch { runCatching { repo.retry(id) } }
    }

    fun loadArtifactPreview(artifact: Artifact, taskId: String? = _ui.value.activeTaskId) {
        val key = artifactPreviewKey(taskId, artifact.uri)
        val sourceRepo = repo
        val profileId = settings.profileId
        val previous = _ui.value.artifactPreviews[key]
        if (previous?.loading == true) return
        _ui.update { it.copy(artifactPreviews = it.artifactPreviews + (key to ArtifactPreview())) }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching {
                val context = getApplication<Application>()
                // The public download may have been deleted while the in-memory preview stayed open.
                if (previous?.localPath != null && java.io.File(previous.localPath).isFile && previous.publicUri != null &&
                    runCatching { context.contentResolver.openFileDescriptor(Uri.parse(previous.publicUri), "r")
                        ?.use { true } == true }.getOrDefault(false)) return@runCatching previous
                val bytes = com.wearbuddy.nxym.data.ArtifactDownloads.cachedBytes(context, profileId, key, artifact.name)
                    ?: sourceRepo.downloadArtifact(artifact, taskId)
                val saved = com.wearbuddy.nxym.data.ArtifactDownloads.save(context, profileId, key, artifact.name, artifact.mimeType, bytes)
                val file = saved.previewFile
                val name = artifact.name
                if (taskId != null) sourceRepo.markDownloaded(taskId, artifact.uri, file.absolutePath)
                val extension = name.substringAfterLast('.', "").lowercase()
                val text = if (artifact.mimeType?.startsWith("text/") == true || extension in setOf(
                    "txt", "md", "csv", "tsv", "json", "xml", "html", "htm", "log", "yaml", "yml", "kt", "py", "js", "css"
                )) bytes.toString(Charsets.UTF_8) else null
                ArtifactPreview(loading = false, text = text, localPath = file.absolutePath, publicUri = saved.publicUri.toString())
            } }
            val preview = result.getOrElse { ArtifactPreview(loading = false, error = it.message ?: "文件加载失败") }
            if (settings.profileId != profileId) return@launch
            _ui.update { it.copy(artifactPreviews = it.artifactPreviews + (key to preview)) }
        }
    }

    // ---------- 工作区目录浏览 ----------

    /** 从任务详情打开工作区目录，默认从 /workspace 开始。 */
    fun openWorkspaceBrowser() {
        val id = _ui.value.activeTaskId ?: return
        _ui.update {
            it.copy(
                overlay = Overlay.Workspace,
                workspace = WorkspaceState(taskId = id, path = "/workspace", loading = true)
            )
        }
        loadWorkspaceDir("/workspace", pushStack = false)
    }

    /** 打开子目录。 */
    fun openWorkspaceChild(entry: SandboxEntry) {
        val ws = _ui.value.workspace ?: return
        val target = entry.path.trimEnd('/')
        if (target == ws.path || !target.startsWith(ws.path)) return
        loadWorkspaceDir(target, pushStack = true)
    }

    /** 返回上一级目录。 */
    fun openWorkspaceParent() {
        val ws = _ui.value.workspace ?: return
        val parent = ws.stack.lastOrNull() ?: "/workspace"
        val rest = ws.stack.dropLast(1)
        loadWorkspaceDir(parent, pushStack = false, presetStack = rest)
    }

    fun retryWorkspaceDir() {
        val ws = _ui.value.workspace ?: return
        loadWorkspaceDir(ws.path, pushStack = false, presetStack = ws.stack)
    }

    private fun loadWorkspaceDir(path: String, pushStack: Boolean, presetStack: List<String>? = null) {
        val current = _ui.value.workspace ?: return
        val stack = when {
            presetStack != null -> presetStack
            pushStack -> current.stack + current.path
            else -> current.stack
        }
        _ui.update {
            it.copy(workspace = (it.workspace ?: current).copy(
                path = path, entries = emptyList(), loading = true, error = null, stack = stack
            ))
        }
        val taskId = current.taskId
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { repo.listWorkspaceDir(taskId, path) }
            }
            _ui.update { state ->
                val ws = state.workspace
                if (ws?.taskId != taskId || ws.path != path) state
                else state.copy(workspace = ws.copy(
                    entries = result.getOrElse { emptyList() },
                    loading = false,
                    error = result.exceptionOrNull()?.let { e -> e.message ?: e.javaClass.simpleName }
                ))
            }
        }
    }

    /** 回答云端抛出的 askuser 问题。 */
    fun answerAsk(ask: AskQuestion, picks: Map<String, AskPick>?) {
        val id = _ui.value.activeTaskId ?: return
        if (_ui.value.busy || _ui.value.activeTask?.ask != ask) return
        if (picks != null && picks.values.all { it.isEmpty }) return
        _ui.update { it.copy(busy = true) }
        viewModelScope.launch {
            runCatching { repo.answerAsk(id, ask, picks) }
                .onSuccess { _ui.update { it.copy(busy = false) } }
                .onFailure { e ->
                    _ui.update { it.copy(busy = false, toast = e.message ?: "应答失败") }
                    clearToastLater()
                }
        }
    }

    /** 详情页复用实时连接，定期检查并恢复已断开的连接。 */
    private fun startHistoryWatcher(id: String) {
        historyJob?.cancel()
        historyJob = viewModelScope.launch {
            var retryDelay = HISTORY_REFRESH_INTERVAL
            while (isActive && _ui.value.activeTaskId == id) {
                if (foregroundNow) {
                    val synced = refreshHistoryOnce(id)
                    retryDelay = if (synced) HISTORY_REFRESH_INTERVAL else (retryDelay * 2).coerceAtMost(30_000L)
                }
                delay(retryDelay)
            }
        }
    }

    fun retryHistory() {
        _ui.value.activeTaskId?.let { startHistoryWatcher(it) }
    }

    private suspend fun refreshHistoryOnce(id: String): Boolean {
        if (!settings.isLoggedIn) return false
        val source = repo
        val result = withContext(Dispatchers.IO) { runCatching { source.loadHistory(id) } }
        _ui.update {
            if (source !== repo || it.activeTaskId != id) return@update it
            val current = it.activeTask
            it.copy(
                history = current?.messages?.takeIf { rows -> rows.isNotEmpty() }
                    ?: result.getOrNull()?.takeIf { rows -> rows.isNotEmpty() } ?: it.history,
                historyLoading = false,
                historySyncFailed = result.isFailure,
                historyBusy = it.historyBusy && current?.status == TaskStatus.WORKING
            )
        }
        return result.isSuccess
    }

    private fun refreshCloudModel(id: String) {
        viewModelScope.launch {
            val model = withContext(Dispatchers.IO) {
                runCatching { repo.remoteModel(id) }.getOrNull()
            }
            _ui.update { it.copy(cloudModel = model) }
        }
    }

    // ---------- 模型 ----------

    /** 打开模型选择：记住来处，选择后回到原来的页面（任务页或任务详情）。 */
    fun openModelPicker() {
        val fromDetail = _ui.value.activeTaskId
        _ui.update {
            it.copy(
                overlay = Overlay.ModelPicker,
                modelsLoading = true,
                modelsError = null,
                modelPickerReturnId = fromDetail
            )
        }
        loadModels()
    }

    fun loadModels() {
        if (!settings.isLoggedIn) {
            _ui.update { it.copy(modelsLoading = false, modelsError = "请先登录") }
            return
        }
        _ui.update { it.copy(modelsLoading = true, modelsError = null) }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { repo.listModels() } }
            result
                .onSuccess { list ->
                    if (list.isNotEmpty() && list.none { it.id == settings.selectedModel }) {
                        settings.selectedModel = list
                            .firstOrNull { it.id == WorkBuddyCloudClient.DEFAULT_MODEL }?.id
                            ?: list.first().id
                    }
                    _ui.update {
                        it.copy(
                            models = list,
                            modelsLoading = false,
                            selectedModel = settings.selectedModel,
                            modelsError = if (list.isEmpty()) "云端没有返回可选模型" else null
                        )
                    }
                }
                .onFailure { e ->
                    _ui.update { it.copy(modelsLoading = false, modelsError = e.message ?: "模型列表获取失败") }
                }
        }
    }

    fun chooseModel(id: String) {
        settings.selectedModel = id
        val returnId = _ui.value.modelPickerReturnId
        _ui.update {
            it.copy(
                selectedModel = id,
                overlay = returnId?.let { overlayId -> Overlay.TaskDetail(overlayId) } ?: Overlay.NewChat,
                modelPickerReturnId = null
            )
        }
        if (returnId != null) {
            repo.applyModelNow(returnId)
            refreshCloudModel(returnId)
            startHistoryWatcher(returnId)
        }
        showToast("已切换模型")
    }

    // ---------- 项目 ----------

    fun openAddProject() = _ui.update { it.copy(overlay = Overlay.AddProject) }

    fun addProject(name: String, command: String) {
        if (name.isBlank() || command.isBlank()) return
        val project = projectStore.add(name, command)
        _ui.update { it.copy(projects = projectStore.load(), overlay = null, toast = "已创建「${project.name}」") }
        clearToastLater()
    }

    fun deleteProject(id: String) {
        projectStore.remove(id)
        _ui.update { it.copy(projects = projectStore.load(), toast = "已删除项目") }
        clearToastLater()
    }

    fun runProject(id: String) {
        val project = _ui.value.projects.firstOrNull { it.id == id } ?: return
        sendTask(project.command)
    }

    // ---------- 积分 ----------

    fun loadUsage() {
        if (!settings.isLoggedIn) return
        if (_ui.value.usageLoading) return
        _ui.update { it.copy(usageLoading = true) }
        usageJob?.cancel()
        usageJob = viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { WorkBuddyCloudClient(settings).fetchUsage() }
            }
            result
                .onSuccess { snap -> _ui.update { it.copy(usage = snap, usageLoading = false) } }
                .onFailure { e ->
                    if (e is SessionExpiredException) onSessionExpired()
                    _ui.update { it.copy(usageLoading = false, toast = e.message?.take(60) ?: "积分加载失败") }
                    clearToastLater()
                }
        }
    }

    // ---------- 登录 ----------

    fun savedAccounts() = accountStore.accounts()

    fun openAccounts() { _ui.update { it.copy(overlay = Overlay.Accounts) } }

    fun addAccount() {
        openLogin()
        loginSettings = accountStore.create()
        _ui.update { it.copy(login = LoginForm()) }
    }

    fun switchAccount(id: String) {
        val next = accountStore.accounts().firstOrNull { it.profileId == id } ?: return
        if (next.profileId == settings.profileId) {
            if (!settings.isLoggedIn) openLogin()
            return
        }
        viewModelScope.coroutineContext.cancelChildren()
        (repo as? CloudTaskRepository)?.close()
        historyJob?.cancel()
        usageJob?.cancel()
        profileJob?.cancel()
        countdownJob?.cancel()
        loginFlow = null
        loginSettings = null
        settings = next
        accountStore.activate(next)
        prevStatus = emptyMap()
        _ui.update { UiState(overlay = Overlay.Accounts, projects = projectStore.load(),
            selectedModel = settings.selectedModel, themeColor = settings.themeColor,
            language = settings.language, fontScale = settings.fontScale,
            ttsEnabled = settings.ttsEnabled, hapticsEnabled = settings.hapticsEnabled,
            glassEnabled = settings.glassEnabled) }
        repo = buildRepo()
        bindRepo()
        if (settings.isLoggedIn) loadUsage() else openLogin()
    }

    fun openLogin() {
        loginSettings = null
        loginFlow = null
        countdownJob?.cancel()
        releaseBridge()
        _ui.update {
            it.copy(
                overlay = Overlay.Login,
                loginMethod = LoginMethod.CODE,
                qrLogin = QrLoginState(),
                login = LoginForm(phone = if (it.loggedIn) it.phone else "")
            )
        }
    }

    /** 登录页顶部切换登录方式：切到扫码就起中转页，切回验证码就关掉端口。 */
    fun setLoginMethod(method: LoginMethod) {
        if (_ui.value.loginMethod == method) return
        when (method) {
            LoginMethod.CODE -> {
                releaseBridge()
                _ui.update { it.copy(loginMethod = method, qrLogin = QrLoginState()) }
            }
            LoginMethod.QR -> {
                _ui.update { it.copy(loginMethod = method) }
                openQrLogin()
            }
        }
    }

    fun setLoginPhone(value: String) =
        _ui.update { it.copy(login = it.login.copy(phone = value.filter { c -> c.isDigit() }.take(11), error = null)) }

    fun setLoginCode(value: String) =
        _ui.update { it.copy(login = it.login.copy(code = value.filter { c -> c.isDigit() }.take(6), error = null)) }

    fun cancelLogin() {
        countdownJob?.cancel()
        loginFlow = null
        stopQrLogin()
        _ui.update { it.copy(overlay = null, login = LoginForm(), loginMethod = LoginMethod.CODE) }
    }

    // ---------- 扫码登录 ----------

    private var loginBridge: LoginBridge? = null
    private var qrExpireJob: Job? = null
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    /**
     * 起一个局域网中转页并把地址画成二维码：手机扫码后当键盘用，
     * 真正的登录仍然由手表侧的 [NativeLogin] 完成，登录态也落在手表本地。
     */
    fun openQrLogin() {
        releaseBridge()
        val bridge = LoginBridge(
            onSendCode = { phone -> mainHandler.post { qrSendCode(phone) } },
            onVerify = { phone, code -> mainHandler.post { qrVerify(phone, code) } },
            onCancel = { mainHandler.post { stopQrLogin() } }
        )
        val session = bridge.start()
        if (session == null) {
            _ui.update {
                it.copy(
                    loginMethod = LoginMethod.QR,
                    qrLogin = QrLoginState(
                        visible = true,
                        status = LoginBridge.STATUS_ERROR,
                        message = "手表没连上 WiFi，扫码登录需要手表和手机在同一个网络"
                    )
                )
            }
            return
        }
        loginBridge = bridge
        _ui.update {
            it.copy(
                loginMethod = LoginMethod.QR,
                qrLogin = QrLoginState(
                    visible = true,
                    url = session.url,
                    host = session.host,
                    port = session.port,
                    status = LoginBridge.STATUS_WAIT
                )
            )
        }
        qrExpireJob = viewModelScope.launch {
            delay(QR_LOGIN_TIMEOUT_MS)
            loginBridge?.setStatus(LoginBridge.STATUS_CLOSED)
            releaseBridge()
            // 保留 CLOSED 状态，让页面提示「已失效，点下面重新生成」，
            // 而不是清空成默认值后误显示成「先连 WiFi」。
            _ui.update { it.copy(qrLogin = QrLoginState(status = LoginBridge.STATUS_CLOSED)) }
        }
    }

    /** 停掉扫码登录的中转页，释放监听端口并清空二维码状态。 */
    fun stopQrLogin() {
        releaseBridge()
        _ui.update { if (it.qrLogin == QrLoginState()) it else it.copy(qrLogin = QrLoginState()) }
    }

    private fun releaseBridge() {
        qrExpireJob?.cancel()
        qrExpireJob = null
        loginBridge?.stop()
        loginBridge = null
    }

    private fun qrSendCode(phone: String) {
        val flow = NativeLogin(loginSettings ?: settings).also { loginFlow = it }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { flow.sendCode(phone) } }
            result.onSuccess { seconds ->
                if (seconds == NativeLogin.ALREADY_SIGNED_IN) {
                    loginFlow = null
                    finishQrLogin(phone, "已用现有会话登录成功")
                } else {
                    val wait = seconds.coerceIn(1, 120)
                    loginBridge?.setStatus(LoginBridge.STATUS_CODE_SENT, "", wait)
                    _ui.update {
                        it.copy(qrLogin = it.qrLogin.copy(status = LoginBridge.STATUS_CODE_SENT, message = "", countdown = wait))
                    }
                }
            }.onFailure { e -> qrFail(e.message ?: "验证码发送失败") }
        }
    }

    private fun qrVerify(phone: String, code: String) {
        val flow = loginFlow
        if (flow == null) {
            qrFail("请先在手机上获取验证码")
            return
        }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { flow.submit(phone, code) } }
            result.onSuccess { account ->
                loginFlow = null
                finishQrLogin(account)
            }.onFailure { e -> qrFail(e.message ?: "登录失败，请重试") }
        }
    }

    /** 成功：先让手机页面看到「已登录」，再关弹窗并切到主界面。 */
    private suspend fun finishQrLogin(account: String, toastText: String? = null) {
        loginBridge?.setStatus(LoginBridge.STATUS_DONE)
        _ui.update { it.copy(qrLogin = it.qrLogin.copy(status = LoginBridge.STATUS_DONE, message = "")) }
        delay(QR_DONE_DELAY_MS)
        releaseBridge()
        applySignedIn(account, toastText)
    }

    private fun qrFail(text: String) {
        loginBridge?.setStatus(LoginBridge.STATUS_ERROR, text)
        _ui.update { it.copy(qrLogin = it.qrLogin.copy(status = LoginBridge.STATUS_ERROR, message = text)) }
    }

    /** 第一步：请求短信验证码，成功后开始倒计时。 */
    fun sendLoginCode() {
        val form = _ui.value.login
        if (form.sending || form.countdown > 0) return
        if (form.phone.length != 11) {
            _ui.update { it.copy(login = form.copy(error = "请输入 11 位手机号")) }
            return
        }
        val flow = NativeLogin(loginSettings ?: settings).also { loginFlow = it }
        _ui.update { it.copy(login = form.copy(sending = true, error = null)) }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { flow.sendCode(form.phone) } }
            android.util.Log.w(
                "WB-LOGIN",
                "sendCode phone=***" + form.phone.takeLast(4) +
                    " ok=" + result.isSuccess + " err=" + (result.exceptionOrNull()?.let { it.javaClass.simpleName + ": " + it.message } ?: "-")
            )
            result
                .onSuccess { seconds ->
                    if (seconds == NativeLogin.ALREADY_SIGNED_IN) {
                        countdownJob?.cancel()
                        loginFlow = null
                        _ui.update { it.copy(login = LoginForm()) }
                        applySignedIn(form.phone, "已用现有会话登录成功")
                    } else {
                        _ui.update { it.copy(login = it.login.copy(sending = false, countdown = seconds.coerceIn(1, 120))) }
                        startCountdown()
                    }
                }
                .onFailure { e ->
                    _ui.update {
                        it.copy(login = it.login.copy(sending = false, countdown = 60, error = e.message ?: "验证码发送失败"))
                    }
                    startCountdown()
                }
        }
    }

    /** 第二步：提交验证码换取会话。 */
    fun submitLogin() {
        val form = _ui.value.login
        if (form.submitting) return
        if (form.code.length < 4) {
            _ui.update { it.copy(login = form.copy(error = "请输入短信验证码")) }
            return
        }
        val flow = loginFlow
        if (flow == null) {
            _ui.update { it.copy(login = form.copy(error = "请先获取验证码")) }
            return
        }
        _ui.update { it.copy(login = form.copy(submitting = true, error = null)) }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { flow.submit(form.phone, form.code) } }
            result
                .onSuccess { account ->
                    countdownJob?.cancel()
                    loginFlow = null
                    _ui.update { it.copy(login = LoginForm()) }
                    applySignedIn(account)
                }
                .onFailure { e ->
                    _ui.update { it.copy(login = it.login.copy(submitting = false, error = e.message ?: "登录失败，请重试")) }
                }
        }
    }

    fun logout() {
        stopQrLogin()
        viewModelScope.coroutineContext.cancelChildren()
        loginSettings = null
        loginFlow = null
        countdownJob?.cancel()
        settings.signOut()
        (repo as? CloudTaskRepository)?.close()
        repo = buildRepo()
        bindRepo()
        _ui.update {
            it.copy(
                overlay = null,
                login = LoginForm(),
                loggedIn = false,
                loginExpiresAt = 0L,
                usage = null,
                projects = projectStore.load(),
                artifactPreviews = emptyMap(),
                history = emptyList(),
                toast = "已退出登录"
            )
        }
        clearToastLater()
    }

    private fun onSessionExpired() {
        stopQrLogin()
        settings.markSessionExpired()
        (repo as? CloudTaskRepository)?.close()
        repo = buildRepo()
        bindRepo()
        _ui.update { it.copy(overlay = null, login = LoginForm(), loggedIn = false, loginExpiresAt = 0L) }
        showToast("登录已过期，请重新登录")
    }

    private suspend fun applySignedIn(account: String, toastText: String? = null) {
        loginSettings?.let { candidate ->
            val loginJob = kotlinx.coroutines.currentCoroutineContext()[Job]
            viewModelScope.coroutineContext[Job]?.children?.filter { it != loginJob }?.forEach { it.cancel() }
            historyJob?.cancel()
            usageJob?.cancel()
            profileJob?.cancel()
            _ui.update { UiState(themeColor = settings.themeColor, language = settings.language,
                fontScale = settings.fontScale, ttsEnabled = settings.ttsEnabled,
                hapticsEnabled = settings.hapticsEnabled, glassEnabled = settings.glassEnabled,
                projects = projectStore.load()) }
            candidate.themeColor = _ui.value.themeColor
            candidate.language = _ui.value.language
            candidate.fontScale = _ui.value.fontScale
            settings = candidate
            loginSettings = null
        }
        accountStore.activate(settings)
        (repo as? CloudTaskRepository)?.close()
        repo = buildRepo()
        bindRepo()
        _ui.update {
            it.copy(
                overlay = null,
                login = LoginForm(),
                loginMethod = LoginMethod.CODE,
                qrLogin = QrLoginState(),
                loggedIn = true,
                loginExpiresAt = settings.sessionExpiresAt,
                toast = toastText ?: "登录成功，已直连 WorkBuddy 云端"
            )
        }
        clearToastLater()
        loadUsage()
    }

    private fun startCountdown() {
        countdownJob?.cancel()
        countdownJob = viewModelScope.launch {
            while (_ui.value.login.countdown > 0) {
                delay(1000)
                _ui.update { it.copy(login = it.login.copy(countdown = (it.login.countdown - 1).coerceAtLeast(0))) }
            }
        }
    }

    // ---------- 偏好设置 ----------

    fun setThemeColor(color: String) {
        settings.themeColor = color
        _ui.update { it.copy(themeColor = color) }
    }

    fun setLanguage(language: String) {
        settings.language = language
        _ui.update { it.copy(language = language) }
    }

    fun setFontScale(scale: String) {
        settings.fontScale = scale
        _ui.update { it.copy(fontScale = scale) }
    }

    fun setTtsEnabled(enabled: Boolean) {
        settings.ttsEnabled = enabled
        _ui.update { it.copy(ttsEnabled = enabled) }
        if (enabled) speech.warmUp()
    }

    fun setHapticsEnabled(enabled: Boolean) {
        settings.hapticsEnabled = enabled
        _ui.update { it.copy(hapticsEnabled = enabled) }
    }

    /** 去系统设置允许本应用安装未知来源；打开后回前台会自动刷新状态。 */
    fun openUnknownSourcesSettings() {
        val jump = com.wearbuddy.nxym.data.InstallGate.openSettings(getApplication())
        if (!jump.opened) showToast("这台手表打不开「未知来源」设置页，请改用 HarmonyOS ADB 模式")
    }

    /** 实验性开关：全局液态玻璃。立即生效，无需重启。 */
    fun setGlassEnabled(enabled: Boolean) {
        settings.glassEnabled = enabled
        _ui.update { it.copy(glassEnabled = enabled) }
    }

    // ---------- 应用内安装 ----------

    fun setInstallMode(mode: String) {
        val parsed = InstallMode.of(mode)
        installPrefs.mode = parsed
        _ui.update { it.copy(installMode = parsed.key) }
    }

    /** 每次进设置页重新探测：Shizuku 可能刚启动或刚被系统停掉。 */
    fun refreshShizukuState() {
        val state = when (ShizukuAccess.state(getApplication())) {
            ShizukuAccess.State.ABSENT -> "absent"
            ShizukuAccess.State.STOPPED -> "stopped"
            ShizukuAccess.State.DENIED -> "denied"
            ShizukuAccess.State.READY -> "ready"
        }
        _ui.update { it.copy(shizukuState = state) }
    }

    fun requestShizukuPermission() {
        ShizukuAccess.requestPermission { refreshShizukuState() }
    }

    /** HarmonyOS 模式：试连本机 adbd，结果直接显示在安装方式对话框里。 */
    fun testAdbConnection() {
        if (_ui.value.adbState == "testing") return
        val host = installPrefs.adbHost
        val port = installPrefs.adbPort
        _ui.update { it.copy(adbState = "testing", adbDetail = "") }
        viewModelScope.launch {
            val (ok, detail) = withContext(Dispatchers.IO) {
                ApkInstaller.probeAdb(getApplication(), host, port)
            }
            _ui.update { it.copy(adbState = if (ok) "ok" else "fail", adbDetail = detail) }
        }
    }

    /**
     * 安装体检：装不上时用来回答「到底是哪一层拦的」。
     *
     * 连上 adbd 后把调用身份、pm 是否存在、未知来源/ADB 校验/安装确认三个开关的当前值、
     * 安装器冻结状态、存储余量一次问清楚，摘要显示在对话框里，完整报告写进
     * `Download/Wearbuddy/install-check.txt`。
     */
    fun diagnoseInstall() {
        if (_ui.value.adbState == "testing") return
        val host = installPrefs.adbHost
        val port = installPrefs.adbPort
        _ui.update { it.copy(adbState = "testing", adbDetail = "") }
        viewModelScope.launch {
            val app = getApplication<Application>()
            val (ok, report) = withContext(Dispatchers.IO) {
                ApkInstaller.diagnose(app, host, port)
            }
            if (ok) withContext(Dispatchers.IO) {
                InstallLog.write(app, "地址：$host:$port\n\n$report", InstallLog.DIAG_FILE)
            }
            _ui.update { it.copy(adbState = if (ok) "diag" else "fail", adbDetail = report) }
        }
    }

    // ---------- 导航 / 生命周期 ----------

    fun openAbout() = _ui.update { it.copy(overlay = Overlay.About) }

    fun openStorage() = _ui.update { it.copy(overlay = Overlay.Storage) }

    fun openArtifacts() {
        _ui.update { it.copy(overlay = Overlay.Artifacts) }
        viewModelScope.launch { repo.refreshSessions() }
    }

    fun openSessions() {
        _ui.update { it.copy(overlay = Overlay.Sessions) }
        viewModelScope.launch { repo.refreshSessions() }
    }

    internal suspend fun searchSessions(query: String): List<String> =
        (repo as? CloudTaskRepository)?.searchSessions(query) ?: emptyList()

    internal fun renameSession(id: String, title: String) {
        val cloud = repo as? CloudTaskRepository ?: return
        val normalized = title.trim().take(100)
        if (normalized.isBlank()) return
        mutateConversation("会话已重命名") { cloud.renameSession(id, normalized) }
    }

    internal fun pinnedSessions(): Set<String> = settings.pinnedSessions

    internal fun toggleSessionPin(id: String): Set<String> {
        val pinned = settings.pinnedSessions
        return (if (id in pinned) pinned - id else pinned + id).also { settings.pinnedSessions = it }
    }

    fun openAgents() {
        _ui.update { it.copy(overlay = Overlay.Agents) }
        loadAgents()
    }

    fun openCheckin() {
        _ui.update { it.copy(overlay = Overlay.Checkin) }
        loadCheckin()
    }

    /** 积分明细：从设置页积分卡进入，进页面即刷新一次用量。 */
    fun openCredits() {
        _ui.update { it.copy(overlay = Overlay.Credits) }
        loadUsage()
    }

    // ---------- 登录时效提醒 ----------

    /**
     * 开屏检查登录时效：剩不到 3 天 / 1 天 / 12 小时时提醒。
     * 同一份凭据只在跨到更紧急的一档时再弹，记录存在 [CloudSettings.expiryNotice]；
     * 重新登录或换账号后截止时间变化，会重新计算。
     */
    private fun maybeAlertLoginExpiry() {
        val state = _ui.value
        if (!state.loggedIn) return
        val expiresAt = state.loginExpiresAt
        val level = SessionValidity.level(expiresAt)
        if (!SessionValidity.shouldNotify(level, settings.expiryNotice, expiresAt)) return
        settings.expiryNotice = SessionValidity.noticeRecord(level, expiresAt)
        _ui.update { it.copy(loginAlert = level) }
    }

    /** 关掉开屏提醒；界面随后再继续检查更新，保证提醒排在更新弹窗前面。 */
    fun dismissLoginAlert() = _ui.update { it.copy(loginAlert = null) }

    fun openGrowthPlan() = _ui.update { it.copy(overlay = Overlay.GrowthPlan) }

    fun openCloudTools() = _ui.update { it.copy(overlay = Overlay.CloudTools) }

    private val _cloudRevisions = MutableStateFlow<Map<CloudTool, Int>>(emptyMap())
    internal val cloudRevisions = _cloudRevisions.asStateFlow()
    private val cloudWrite = Mutex()

    internal fun openCloudTool(tool: CloudTool, parent: CloudEntry? = null) = _ui.update {
        it.copy(overlay = CloudModule(CloudDestination(tool, parent), it.overlay ?: Overlay.CloudTools))
    }

    internal fun openCloudEntry(destination: CloudDestination, entry: CloudEntry) = _ui.update {
        val parent = it.overlay as? CloudModule ?: return@update it
        it.copy(overlay = CloudModule(destination, parent, entry))
    }

    internal suspend fun loadCloudTool(destination: CloudDestination, cursor: String?, query: String) =
        withContext(Dispatchers.IO) { WorkBuddyCloudClient(settings).loadCloudPage(destination, cursor, query) }

    internal suspend fun runCloudAction(tool: CloudTool, entry: CloudEntry?, command: CloudCommand) {
        viewModelScope.async {
            check(cloudWrite.tryLock())
            try {
                withContext(Dispatchers.IO) {
                    WorkBuddyCloudClient(settings).runCloudCommand(tool, entry, command)
                }
            } finally {
                // Refresh after a failure too: a timed-out response may follow a successful write.
                _cloudRevisions.update { it + (tool to ((it[tool] ?: 0) + 1)) }
                cloudWrite.unlock()
            }
        }.await()
    }

    suspend fun fetchGrowthPlan() = withContext(Dispatchers.IO) {
        WorkBuddyCloudClient(settings).fetchGrowthPlan()
    }

    internal suspend fun updateGrowthTask(task: GrowthTask) = withContext(Dispatchers.IO) {
        WorkBuddyCloudClient(settings).updateGrowthTask(task)
    }

    fun archiveTask(id: String) = mutateConversation("会话已归档") { repo.archiveTask(id) }

    fun deleteTask(id: String) = mutateConversation("会话已删除") { repo.deleteTask(id) }

    private fun mutateConversation(done: String, call: suspend () -> Unit) {
        if (_ui.value.busy) return
        _ui.update { it.copy(busy = true) }
        viewModelScope.launch {
            runCatching { call() }
                .onSuccess {
                    _ui.update { it.copy(busy = false, toast = done) }
                    clearToastLater()
                }
                .onFailure { e ->
                    _ui.update { it.copy(busy = false, toast = e.message ?: "操作失败") }
                    clearToastLater()
                }
        }
    }

    fun loadAgents() {
        if (_ui.value.agentsLoading) return
        _ui.update { it.copy(agentsLoading = true, agentsError = null) }
        viewModelScope.launch {
            runCatching { repo.listAgents() }
                .onSuccess { list -> _ui.update { it.copy(agentsLoading = false, agents = list) } }
                .onFailure { e ->
                    _ui.update { it.copy(agentsLoading = false, agentsError = e.message ?: "加载失败") }
                }
        }
    }

    fun loadCheckin() {
        if (_ui.value.checkinLoading || !_ui.value.loggedIn) return
        _ui.update { it.copy(checkinLoading = true, checkinError = null) }
        viewModelScope.launch {
            runCatching { repo.checkinStatus() }
                .onSuccess { info -> _ui.update { it.copy(checkinLoading = false, checkin = info) } }
                .onFailure { e ->
                    _ui.update { it.copy(checkinLoading = false, checkinError = e.message ?: "签到状态加载失败") }
                }
        }
    }

    /** 设置页展示签到状态用：已加载过就不重复请求。 */
    fun loadCheckinIfNeeded() {
        if (_ui.value.checkin != null) return
        loadCheckin()
    }

    fun claimCheckin() {
        if (_ui.value.checkinLoading || !_ui.value.loggedIn) return
        _ui.update { it.copy(checkinLoading = true, checkinError = null) }
        viewModelScope.launch {
            runCatching { repo.claimCheckin() }
                .onSuccess { info ->
                    _ui.update { it.copy(checkinLoading = false, checkin = info, toast = "签到成功") }
                    clearToastLater()
                    loadUsage()
                }
                .onFailure { e ->
                    _ui.update { it.copy(checkinLoading = false, checkinError = e.message ?: "签到失败") }
                }
        }
    }

    fun closeOverlay() {
        // 离开登录页：顺手关掉扫码中转页，别让端口一直开着。
        if (_ui.value.overlay == Overlay.Login) releaseBridge()
        if (_ui.value.overlay == Overlay.Login && (_ui.value.login.sending || _ui.value.login.submitting)) return
        loginSettings = null
        historyJob?.cancel()
        val state = _ui.value
        if (state.overlay is CloudModule) {
            _ui.update { it.copy(overlay = state.overlay.returnTo) }
            return
        }
        val parent = when (val child = state.overlay) {
            Overlay.ModelPicker -> state.modelPickerReturnId?.let(Overlay::TaskDetail) ?: Overlay.NewChat
            is Overlay.Compose -> child.taskId?.let(Overlay::TaskDetail) ?: Overlay.NewChat
            Overlay.Workspace -> state.workspace?.taskId?.let(Overlay::TaskDetail) ?: Overlay.NewChat
            else -> null
        }
        if (parent != null) {
            _ui.update {
                it.copy(
                    overlay = parent,
                    modelPickerReturnId = null,
                    workspace = if (state.overlay is Overlay.Workspace) null else it.workspace
                )
            }
            if (parent is Overlay.TaskDetail) startHistoryWatcher(parent.id)
        } else {
            _ui.update {
                it.copy(overlay = null, history = emptyList(), replyDraft = "", modelPickerReturnId = null,
                    loginMethod = LoginMethod.CODE, qrLogin = QrLoginState(),
                    workspace = if (state.overlay is Overlay.Workspace) null else it.workspace)
            }
        }
    }

    fun clearToast() = _ui.update { it.copy(toast = null) }

    fun setForeground(foreground: Boolean) {
        foregroundNow = foreground
        repo.setForeground(foreground)
        if (foreground) {
            // 刚从系统设置回来时，安装权限可能已经变了，重新读一次。
            val allowed = com.wearbuddy.nxym.data.InstallGate.allowed(getApplication())
            if (allowed != _ui.value.unknownSourcesAllowed) {
                _ui.update { it.copy(unknownSourcesAllowed = allowed) }
            }
            // 回到前台顺带看一眼登录时效，跨过 3 天 / 1 天 / 12 小时阈值时补一次提醒。
            maybeAlertLoginExpiry()
            viewModelScope.launch { repo.refreshSessions() }
        }
    }

    // ---------- 内部 ----------

    private fun speakTaskResult(task: Task) {
        val last = _ui.value.history.lastOrNull { it.role == ChatRole.ASSISTANT }?.text
        val spoken = last?.take(200) ?: "任务「${task.title}」已完成"
        speech.speak(spoken)
    }

    private fun showToast(text: String) {
        _ui.update { it.copy(toast = text) }
        clearToastLater()
    }

    private fun clearToastLater() {
        toastJob?.cancel()
        toastJob = viewModelScope.launch {
            delay(4000)
            _ui.update { it.copy(toast = null) }
        }
    }

    companion object {
        /** 二维码有效期：超过这个时间手机页面失效，需重新生成。 */
        private const val QR_LOGIN_TIMEOUT_MS = 5 * 60 * 1000L
        /** 登录成功后停留一会儿，让手机页面轮询到「已登录」。 */
        private const val QR_DONE_DELAY_MS = 1_500L
        /** 详情页打开期间回拉历史的间隔。 */
        private const val HISTORY_REFRESH_INTERVAL = 3_000L
    }
}

/**
 * 系统级 TTS 封装：朗读任务完成结果。
 * 手表上没有引擎时静默失败，不影响任何流程。
 */
class SpeechManager(context: Context) {

    private var tts: TextToSpeech? = null
    @Volatile
    private var ready = false

    init {
        runCatching {
            tts = TextToSpeech(context.applicationContext) { status ->
                ready = status == TextToSpeech.SUCCESS && runCatching {
                    tts?.language = Locale.CHINA
                }.isSuccess
            }
        }
    }

    fun warmUp() { /* 初始化已在 constructor 里完成 */ }

    fun speak(text: String) {
        if (!ready) return
        runCatching {
            tts?.setSpeechRate(1.0f)
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "wb-result")
        }
    }

    fun shutdown() {
        runCatching { tts?.stop() }
        runCatching { tts?.shutdown() }
        tts = null
        ready = false
    }
}
