package com.wearbuddy.nxym.presentation

import androidx.compose.runtime.staticCompositionLocalOf

/** 界面文案（中文 / English）。 */
interface LocalizedStrings {
    val copyTextLabel: String
    val copiedText: String
    val previewHtml: String
    val appName: String
    // 三页
    val tabTasks: String
    val tabProjects: String
    val tabSettings: String
    // 任务页
    val inputHint: String
    val newChat: String
    val connectFirst: String
    val startChat: String
    val emptyChatHint: String
    val jumpToLatest: String
    val taskCompleteNotifications: String
    val taskCompleted: String
    val historyUnavailable: String
    val emptyTasks: String
    val notLoggedInHint: String
    val loginNow: String
    val statusThinking: String
    val statusExecuting: String
    val statusWaitingInput: String
    val statusDone: String
    val statusFailed: String
    val statusStopped: String
    val send: String
    val creatingChat: String
    val sendingMessage: String
    val stop: String
    val retry: String
    val modelPickerTitle: String
    val modelCloudDefault: String
    val artifacts: String
    val artifactsTitle: String
    val artifactsEmpty: String
    val artifactTapToView: String
    val artifactTapToRetry: String
    val artifactSaved: String
    val askPrompt: String
    val askPermission: String
    val askConfirm: String
    val askOther: String
    val askAnswerHint: String
    val askAllowOnce: String
    val askAllowAlways: String
    val askRejectOnce: String
    val askRejectAlways: String
    val thoughtLabel: String
    val expandMessage: String
    val collapseMessage: String
    val expandThought: String
    val collapseThought: String
    // 云端产物 / 工作区
    val cloudArtifacts: String
    val browseWorkspace: String
    val workspaceTitle: String
    val workspaceEmpty: String
    val workspaceLoadFailed: String
    val workspaceParent: String
    val workspaceUpLevel: String
    // 输入页（发消息）
    val composeTitle: String
    val messageLabel: String
    val messageHint: String
    val chooseFile: String
    val imageLabel: String
    val paste: String
    // 项目页
    val addProjectTitle: String
    val addProjectButton: String
    val projectName: String
    val projectCommand: String
    val createProject: String
    val runProject: String
    val deleteProject: String
    val confirmDeleteProject: String
    val emptyProjects: String
    // 设置页
    val profileTitle: String
    val loginTitle: String
    val loginSubtitle: String
    val phonePlaceholder: String
    val codePlaceholder: String
    val getCode: String
    val submitLogin: String
    val qrLogin: String
    /** 登录页切换登录方式的标签。 */
    val loginByCode: String
    val loginByQr: String
    val qrLoginHint: String
    /** 扫码页重新生成二维码 / 重新启动中转页。 */
    val qrAgain: String
    /** 登录时效倒计时文案，`%s` 处填剩余时间。 */
    val loginRemaining: String
    val logout: String
    val planTitle: String
    val planUnknown: String
    val pointsTitle: String
    val pointsLeft: String
    val todayRequests: String
    val signInToView: String
    val theme: String
    val language: String
    val fontSize: String
    val ttsSetting: String
    val hapticsSetting: String
    val storageSetting: String
    // 应用内安装
    val installMethod: String
    val installAuto: String
    val installSilent: String
    val installSystem: String
    val installHarmony: String
    val adbLabel: String
    val adbTest: String
    val adbTesting: String
    val adbOk: String
    val adbFail: String
    val adbHint: String
    val adbDiagnose: String
    val shizukuLabel: String
    val shizukuAbsent: String
    val shizukuStopped: String
    val shizukuDenied: String
    val shizukuReady: String
    val shizukuGrant: String
    /** 系统安装器通道的前提：允许本应用安装未知来源。 */
    val unknownSources: String
    val unknownSourcesOn: String
    val unknownSourcesOff: String
    val unknownSourcesOpen: String
    // 会话管理 / Agent / 签到
    val sessionsTitle: String
    val sessionsEmpty: String
    val sessionsHint: String
    val archiveSession: String
    val deleteSession: String
    val confirmDeleteSession: String
    val agentsTitle: String
    val agentsEmpty: String
    val agentEnabled: String
    val agentDisabled: String
    val checkinTitle: String
    val checkinTodayDone: String
    val checkinTodayTodo: String
    val checkinStreak: String
    val checkinDaily: String
    val checkinClaim: String
    val checkinInactive: String
    val days: String
    val themeBlue: String
    val themeGreen: String
    val themePurple: String
    val themeAmber: String
    val themeRose: String
    val themeCoral: String
    val themeCyan: String
    val themeOrange: String
    val themeMint: String
    val themeIndigo: String
    // 引导与协议
    val welcomeTitle: String
    val welcomeSubtitle: String
    val nextStep: String
    val agreeAndContinue: String
    val agreementsHeader: String
    val userAgreementTitle: String
    val privacyPolicyTitle: String
    val legalNoticeTitle: String
    val unofficialDisclaimer: String
    val userAgreementBody: String
    val privacyPolicyBody: String
    val legalNoticeBody: String
    // 新版登录与输入子页
    val accountLabel: String
    val phoneInputHint: String
    val codeLabel: String
    val invalidPhone: String
    val missingCode: String
    val requestCodeFirst: String
    val codeInputHint: String
    val sendCode: String
    val confirm: String
    val enterPhoneTitle: String
    val enterCodeTitle: String
    // 会话长按操作
    val pinSession: String
    val unpinSession: String
    val renameSessionLabel: String
    val shareSession: String
    val shareCopied: String
    val aboutHeader: String
    val langZh: String
    val langEn: String
    val fontSmall: String
    val fontStandard: String
    val fontLarge: String
    val memoryBank: String
    val growthPlan: String
    val cloudTools: String
    val growthLevel: String
    val growthEnergy: String
    val growthProgress: String
    val growthNoTasks: String
    val growthLoadFailed: String
    val growthOpenWebsite: String
    val growthBrowserUnavailable: String
    val growthLocked: String
    val growthUnstarted: String
    val growthInProgress: String
    val growthCompleted: String
    val growthClaimed: String
    val notSupported: String
    // 关于
    val aboutApp: String
    val appIntroTitle: String
    val appIntro: String
    val appLicense: String
    val sourceRepository: String
    val developerList: String
    val developerRole: String
    /** 贡献者名单（自动从 PR / 提交里收集）。 */
    val contributorsTitle: String
    val contributorsEmpty: String
    val contributorsCommits: String
    val contributorsViewAll: String
    // 存储
    val storageTitle: String
    val storageCache: String
    val storageData: String
    val clearCache: String
    val cacheCleared: String
    // 通用
    val back: String
    val cancel: String
    val loading: String
    val networkOffline: String
}

private object ZhStrings : LocalizedStrings {
    override val copyTextLabel = "复制文字"
    override val copiedText = "已复制"
    override val previewHtml = "网页预览"
    override val appName = "Wearbuddy"
    override val tabTasks = "会话"
    override val tabProjects = "项目"
    override val tabSettings = "我的"
    override val inputHint = "询问任何事…"
    override val emptyTasks = "还没有会话"
    override val newChat = "新对话"
    override val connectFirst = "先连接模型服务"
    override val startChat = "发送第一条消息"
    override val emptyChatHint = "点击上方新对话，开始第一段对话。"
    override val jumpToLatest = "回到最新消息"
    override val taskCompleteNotifications = "任务完成通知"
    override val taskCompleted = "任务已完成"
    override val historyUnavailable = "会话暂未同步，正在重连"
    override val notLoggedInHint = "登录后即可下发云端任务"
    override val loginNow = "立即登录"
    override val statusThinking = "思考中"
    override val statusExecuting = "执行中"
    override val statusWaitingInput = "等待补充"
    override val statusDone = "已完成"
    override val statusFailed = "失败"
    override val statusStopped = "已中断"
    override val send = "发送"
    override val creatingChat = "正在创建对话…"
    override val sendingMessage = "正在发送消息…"
    override val stop = "停止"
    override val retry = "重试"
    override val modelPickerTitle = "选择模型"
    override val modelCloudDefault = "云端默认"
    override val artifacts = "产物文件"
    override val artifactsTitle = "产物中心"
    override val artifactsEmpty = "还没有产物\n完成的任务会在这里出现"
    override val artifactTapToView = "点击查看或下载"
    override val artifactTapToRetry = "点按重试"
    override val artifactSaved = "已保存到手表 Download"
    override val askPrompt = "云端需要你补充信息"
    override val askPermission = "云端请求你的许可"
    override val askConfirm = "确认"
    override val askOther = "其他"
    override val askAnswerHint = "输入答案"
    override val askAllowOnce = "允许一次"
    override val askAllowAlways = "总是允许"
    override val askRejectOnce = "拒绝一次"
    override val askRejectAlways = "总是拒绝"
    override val thoughtLabel = "思考过程"
    override val expandMessage = "展开消息"
    override val collapseMessage = "收起消息"
    override val expandThought = "展开思考过程"
    override val collapseThought = "收起思考过程"
    override val cloudArtifacts = "云端产物"
    override val browseWorkspace = "浏览工作区"
    override val workspaceTitle = "工作区目录"
    override val workspaceEmpty = "空目录"
    override val workspaceLoadFailed = "目录读取失败"
    override val workspaceParent = "上一级"
    override val workspaceUpLevel = "已到顶层"
    override val composeTitle = "发消息"
    override val messageLabel = "消息"
    override val messageHint = "输入消息"
    override val chooseFile = "选择文件"
    override val imageLabel = "图片"
    override val paste = "粘贴"
    override val addProjectTitle = "新建项目"
    override val addProjectButton = "添加项目"
    override val projectName = "项目名称"
    override val projectCommand = "命令"
    override val createProject = "创建项目"
    override val runProject = "运行"
    override val deleteProject = "删除"
    override val confirmDeleteProject = "删除该项目？"
    override val emptyProjects = "还没有项目\n点上方「添加项目」创建"
    override val profileTitle = "个人资料"
    override val loginTitle = "登录 WorkBuddy"
    override val loginSubtitle = "手机号 + 短信验证码"
    override val phonePlaceholder = "手机号"
    override val codePlaceholder = "验证码"
    override val getCode = "获取验证码"
    override val submitLogin = "登录"
    override val qrLogin = "扫码登录"
    override val loginByCode = "验证码"
    override val loginByQr = "扫码登录"
    override val qrLoginHint = "手机与手表连同一 WiFi，扫码后在手机上输入"
    override val qrAgain = "重新生成"
    override val loginRemaining = "剩余 %s"
    override val logout = "退出登录"
    override val planTitle = "版本"
    override val planUnknown = "体验版"
    override val pointsTitle = "积分"
    override val pointsLeft = "剩余"
    override val todayRequests = "今日请求"
    override val signInToView = "登录后查看"
    override val theme = "主题"
    override val language = "语言"
    override val fontSize = "字体大小"
    override val ttsSetting = "朗读设置"
    override val hapticsSetting = "触感反馈"
    override val storageSetting = "存储空间"
    override val installMethod = "安装方式"
    override val installAuto = "自动（优先 Shizuku）"
    override val installSilent = "Shizuku 静默安装"
    override val installSystem = "系统安装器（需确认）"
    override val installHarmony = "HarmonyOS（ADB）"
    override val adbLabel = "ADB 地址"
    override val adbTest = "测试连接"
    override val adbTesting = "连接中…"
    override val adbOk = "已连接"
    override val adbFail = "未连接"
    override val adbHint = "开发者选项 → 无线调试 / 本机调试（127.0.0.1:5555）"
    override val adbDiagnose = "安装体检（装不上时点这里）"
    override val shizukuLabel = "Shizuku 状态"
    override val shizukuAbsent = "未安装"
    override val shizukuStopped = "未运行"
    override val shizukuDenied = "未授权"
    override val shizukuReady = "已授权"
    override val shizukuGrant = "去授权"
    override val unknownSources = "允许安装未知应用"
    override val unknownSourcesOn = "已允许"
    override val unknownSourcesOff = "未允许"
    override val unknownSourcesOpen = "去开启"
    override val sessionsTitle = "会话管理"
    override val sessionsEmpty = "还没有云端会话"
    override val sessionsHint = "点选会话后可归档或删除"
    override val archiveSession = "归档会话"
    override val deleteSession = "删除会话"
    override val confirmDeleteSession = "删除后不可恢复，确定删除？"
    override val agentsTitle = "云端 Agent"
    override val agentsEmpty = "没有可用的云端 Agent"
    override val agentEnabled = "已启用"
    override val agentDisabled = "已停用"
    override val checkinTitle = "每日签到"
    override val checkinTodayDone = "今日已签到"
    override val checkinTodayTodo = "今日未签到"
    override val checkinStreak = "连续签到"
    override val checkinDaily = "每日积分"
    override val checkinClaim = "立即签到"
    override val checkinInactive = "当前没有签到活动"
    override val days = "天"
    override val themeBlue = "蓝色"
    override val themeGreen = "青绿"
    override val themePurple = "暮光紫"
    override val themeAmber = "琥珀金"
    override val themeRose = "樱花粉"
    override val themeCoral = "珊瑚红"
    override val themeCyan = "冰川青"
    override val themeOrange = "活力橙"
    override val themeMint = "薄荷绿"
    override val themeIndigo = "星夜靛"
    override val welcomeTitle = "欢迎使用"
    override val welcomeSubtitle = "腕上独立的第三方云端助手\n下滑并点击底部下一步开始使用"
    override val nextStep = "下一步"
    override val agreeAndContinue = "同意并继续"
    override val agreementsHeader = "用户协议"
    override val userAgreementTitle = "用户协议"
    override val privacyPolicyTitle = "隐私协议"
    override val legalNoticeTitle = "法律协议"
    override val unofficialDisclaimer = "免责声明：本软件为第三方个人独立开发的非官方客户端，与官方正式版没有任何关系。"
    override val userAgreementBody =
        "1. 性质声明：Wearbuddy 是由个人开发者独立编写的第三方非官方客户端，与官方正式版没有任何关系、从属或官方背书。\n\n" +
            "2. 使用规范：使用本应用连接云端服务时，请遵守相关平台的服务规则及所在地法律法规，不得用于违法违规用途。\n\n" +
            "3. 服务按现状提供：开源软件按「现状」免费提供，不对云端接口变更或网络波动导致的中断承担担保责任。"
    override val privacyPolicyBody =
        "1. 本地存储：您的登录 Cookie、会话偏好、置顶状态与缓存文件仅保存在您手表的本地应用私有存储空间中。\n\n" +
            "2. 无第三方收集：Wearbuddy 不设立任何开发者私服，不会收集、上传或共享您的手机号、登录凭证或对话内容。\n\n" +
            "3. 数据清理：您可随时在「我的」页面退出登录或清除缓存以移除本机保存的数据。"
    override val legalNoticeBody =
        "1. 非官方声明：本应用与 WorkBuddy 官方正式版没有任何关系。文中提及的服务名称仅用于说明兼容性。\n\n" +
            "2. 开源许可：本项目源代码基于 MIT 开源许可证发布，您可在遵守许可证条款的前提下自由审阅与使用。\n\n" +
            "3. 责任限制：因使用或无法使用本软件所产生的任何直接或间接风险由用户自行承担。"
    override val accountLabel = "账号"
    override val phoneInputHint = "点击输入手机号"
    override val codeLabel = "验证码"
    override val invalidPhone = "请输入 11 位手机号"
    override val missingCode = "请先输入验证码"
    override val requestCodeFirst = "请先获取验证码"
    override val codeInputHint = "点击输入验证码"
    override val sendCode = "发送验证码"
    override val confirm = "确认"
    override val enterPhoneTitle = "输入手机号"
    override val enterCodeTitle = "输入验证码"
    override val pinSession = "置顶会话"
    override val unpinSession = "取消置顶"
    override val renameSessionLabel = "重命名"
    override val shareSession = "分享会话"
    override val shareCopied = "分享内容已复制"
    override val aboutHeader = "关于软件"
    override val langZh = "中文"
    override val langEn = "English"
    override val fontSmall = "小"
    override val fontStandard = "标准"
    override val fontLarge = "大"
    override val memoryBank = "记忆库"
    override val growthPlan = "成长计划"
    override val cloudTools = "云端工具"
    override val growthLevel = "等级"
    override val growthEnergy = "能量"
    override val growthProgress = "已完成"
    override val growthNoTasks = "暂无成长任务"
    override val growthLoadFailed = "成长计划加载失败"
    override val growthOpenWebsite = "官网成长中心"
    override val growthBrowserUnavailable = "请在手机浏览器打开 WorkBuddy 成长中心"
    override val growthLocked = "未解锁"
    override val growthUnstarted = "未领取任务"
    override val growthInProgress = "进行中"
    override val growthCompleted = "已完成"
    override val growthClaimed = "奖励已领取"
    override val notSupported = "当前功能暂未支持"
    override val aboutApp = "关于 Wearbuddy"
    override val appIntroTitle = "应用介绍"
    override val appIntro =
        "Wearbuddy 是一个可独立运行在 Wear OS 手表上的第三方客户端。登录后，你可以在手表上发起云端会话、切换模型、查看进度并继续对话。\n\n" +
            "你也可以浏览工作区、预览或下载会话生成的文件。本软件与官方正式版没有任何关系。"
    override val appLicense = "本项目采用 MIT 开源许可证。"
    override val sourceRepository = "项目地址"
    override val developerList = "开发人员名单"
    override val developerRole = "开发者"
    override val contributorsTitle = "贡献者名单"
    override val contributorsEmpty = "还没有其他贡献者，欢迎在 GitHub 提 PR"
    override val contributorsCommits = "次提交"
    override val contributorsViewAll = "在 GitHub 查看全部"
    override val storageTitle = "存储空间"
    override val storageCache = "缓存"
    override val storageData = "数据"
    override val clearCache = "清除缓存"
    override val cacheCleared = "缓存已清除"
    override val back = "返回"
    override val cancel = "取消"
    override val loading = "加载中…"
    override val networkOffline = "未连接云端"
}

private object EnStrings : LocalizedStrings {
    override val copyTextLabel = "Copy text"
    override val copiedText = "Copied"
    override val previewHtml = "Preview HTML"
    override val appName = "Wearbuddy"
    override val tabTasks = "Chats"
    override val tabProjects = "Projects"
    override val tabSettings = "Me"
    override val inputHint = "Ask anything…"
    override val emptyTasks = "No chats yet"
    override val newChat = "New chat"
    override val connectFirst = "Connect your account first"
    override val startChat = "Send your first message"
    override val emptyChatHint = "Tap New chat above to start your first conversation."
    override val jumpToLatest = "Jump to latest message"
    override val taskCompleteNotifications = "Task completion notifications"
    override val taskCompleted = "Task completed"
    override val historyUnavailable = "Chat not synced. Reconnecting…"
    override val notLoggedInHint = "Sign in to dispatch cloud tasks"
    override val loginNow = "Sign in"
    override val statusThinking = "Thinking"
    override val statusExecuting = "Running"
    override val statusWaitingInput = "Waiting"
    override val statusDone = "Done"
    override val statusFailed = "Failed"
    override val statusStopped = "Stopped"
    override val send = "Send"
    override val creatingChat = "Creating chat…"
    override val sendingMessage = "Sending message…"
    override val stop = "Stop"
    override val retry = "Retry"
    override val modelPickerTitle = "Choose model"
    override val modelCloudDefault = "Cloud default"
    override val artifacts = "Artifacts"
    override val artifactsTitle = "Artifact center"
    override val artifactsEmpty = "No artifacts yet\nFiles from finished tasks appear here"
    override val artifactTapToView = "Tap to view or download"
    override val artifactTapToRetry = "Tap to retry"
    override val artifactSaved = "Saved in watch Download"
    override val askPrompt = "Cloud needs more info"
    override val askPermission = "Cloud needs your permission"
    override val askConfirm = "Confirm"
    override val askOther = "Other"
    override val askAnswerHint = "Enter an answer"
    override val askAllowOnce = "Allow once"
    override val askAllowAlways = "Always allow"
    override val askRejectOnce = "Reject once"
    override val askRejectAlways = "Always reject"
    override val thoughtLabel = "Thoughts"
    override val expandMessage = "Expand message"
    override val collapseMessage = "Collapse message"
    override val expandThought = "Expand thoughts"
    override val collapseThought = "Collapse thoughts"
    override val cloudArtifacts = "Cloud files"
    override val browseWorkspace = "Browse workspace"
    override val workspaceTitle = "Workspace"
    override val workspaceEmpty = "Empty folder"
    override val workspaceLoadFailed = "Couldn't read folder"
    override val workspaceParent = "Parent folder"
    override val workspaceUpLevel = "Top level"
    override val composeTitle = "Send message"
    override val messageLabel = "Message"
    override val messageHint = "Enter message"
    override val chooseFile = "Choose file"
    override val imageLabel = "Image"
    override val paste = "Paste"
    override val addProjectTitle = "New project"
    override val addProjectButton = "Add project"
    override val projectName = "Project name"
    override val projectCommand = "Command"
    override val createProject = "Create"
    override val runProject = "Run"
    override val deleteProject = "Delete"
    override val confirmDeleteProject = "Delete this project?"
    override val emptyProjects = "No projects yet\nTap Add above to create"
    override val profileTitle = "Profile"
    override val loginTitle = "Sign in WorkBuddy"
    override val loginSubtitle = "Phone + SMS code"
    override val phonePlaceholder = "Phone number"
    override val codePlaceholder = "SMS code"
    override val getCode = "Get code"
    override val submitLogin = "Sign in"
    override val qrLogin = "Scan to sign in"
    override val loginByCode = "Code"
    override val loginByQr = "Scan"
    override val qrLoginHint = "Same Wi-Fi as the phone; scan, then type on the phone"
    override val qrAgain = "Refresh"
    override val loginRemaining = "%s left"
    override val logout = "Sign out"
    override val planTitle = "Plan"
    override val planUnknown = "Trial"
    override val pointsTitle = "Points"
    override val pointsLeft = "Left"
    override val todayRequests = "Today"
    override val signInToView = "Sign in to view"
    override val theme = "Theme"
    override val language = "Language"
    override val fontSize = "Font size"
    override val ttsSetting = "Speak results"
    override val hapticsSetting = "Haptics"
    override val storageSetting = "Storage"
    override val installMethod = "Install method"
    override val installAuto = "Auto (Shizuku first)"
    override val installSilent = "Shizuku silent"
    override val installSystem = "System installer"
    override val installHarmony = "HarmonyOS (ADB)"
    override val adbLabel = "ADB address"
    override val adbTest = "Test"
    override val adbTesting = "Connecting…"
    override val adbOk = "Connected"
    override val adbFail = "Not connected"
    override val adbHint = "Developer options → Wireless debugging (127.0.0.1:5555)"
    override val adbDiagnose = "Install check (tap when install fails)"
    override val shizukuLabel = "Shizuku"
    override val shizukuAbsent = "Not installed"
    override val shizukuStopped = "Not running"
    override val shizukuDenied = "Not allowed"
    override val shizukuReady = "Allowed"
    override val shizukuGrant = "Allow"
    override val unknownSources = "Install unknown apps"
    override val unknownSourcesOn = "Allowed"
    override val unknownSourcesOff = "Blocked"
    override val unknownSourcesOpen = "Allow"
    override val sessionsTitle = "Sessions"
    override val sessionsEmpty = "No cloud sessions yet"
    override val sessionsHint = "Tap a session to archive or delete"
    override val archiveSession = "Archive session"
    override val deleteSession = "Delete session"
    override val confirmDeleteSession = "This cannot be undone. Delete?"
    override val agentsTitle = "Cloud agents"
    override val agentsEmpty = "No cloud agents available"
    override val agentEnabled = "Enabled"
    override val agentDisabled = "Disabled"
    override val checkinTitle = "Daily check-in"
    override val checkinTodayDone = "Checked in today"
    override val checkinTodayTodo = "Not checked in today"
    override val checkinStreak = "Streak"
    override val checkinDaily = "Daily credits"
    override val checkinClaim = "Check in"
    override val checkinInactive = "No check-in activity"
    override val days = "days"
    override val themeBlue = "Blue"
    override val themeGreen = "Green"
    override val themePurple = "Purple"
    override val themeAmber = "Amber"
    override val themeRose = "Rose"
    override val themeCoral = "Coral"
    override val themeCyan = "Cyan"
    override val themeOrange = "Orange"
    override val themeMint = "Mint"
    override val themeIndigo = "Indigo"
    override val welcomeTitle = "Welcome"
    override val welcomeSubtitle = "Independent third-party watch client.\nScroll down and tap Next to begin."
    override val nextStep = "Next"
    override val agreeAndContinue = "Agree & Continue"
    override val agreementsHeader = "Agreements"
    override val userAgreementTitle = "Terms of Use"
    override val privacyPolicyTitle = "Privacy Policy"
    override val legalNoticeTitle = "Legal Notice"
    override val unofficialDisclaimer = "Disclaimer: This software is an unofficial third-party client and has no affiliation whatsoever with the official release."
    override val userAgreementBody =
        "1. Unofficial Client: Wearbuddy is an independent third-party open-source client and has no affiliation, endorsement, or relationship with the official release.\n\n" +
            "2. Acceptable Use: Please comply with applicable laws and platform rules when using cloud features.\n\n" +
            "3. As-Is Software: Provided free of charge under the MIT license without warranty of uninterrupted cloud compatibility."
    override val privacyPolicyBody =
        "1. Local Storage Only: Session cookies, preferences, and cached files are stored exclusively on your watch.\n\n" +
            "2. Zero Telemetry: Wearbuddy operates no developer servers and never collects or transmits your account credentials or chats to third parties.\n\n" +
            "3. Data Removal: Sign out or clear cache anytime in Me -> Storage."
    override val legalNoticeBody =
        "1. Non-Affiliation: This app has no relationship whatsoever with the official release. Product names are referenced solely to describe compatibility.\n\n" +
            "2. Open Source: Released under the MIT License.\n\n" +
            "3. Liability: Use of this unofficial software is at your own discretion and risk."
    override val accountLabel = "Account"
    override val phoneInputHint = "Tap to enter phone"
    override val codeLabel = "Code"
    override val invalidPhone = "Enter an 11-digit number"
    override val missingCode = "Enter the SMS code"
    override val requestCodeFirst = "Request a code first"
    override val codeInputHint = "Tap to enter code"
    override val sendCode = "Send code"
    override val confirm = "Confirm"
    override val enterPhoneTitle = "Phone number"
    override val enterCodeTitle = "Verification code"
    override val pinSession = "Pin chat"
    override val unpinSession = "Unpin chat"
    override val renameSessionLabel = "Rename"
    override val shareSession = "Share chat"
    override val shareCopied = "Share link copied"
    override val aboutHeader = "About"
    override val langZh = "中文"
    override val langEn = "English"
    override val fontSmall = "Small"
    override val fontStandard = "Standard"
    override val fontLarge = "Large"
    override val memoryBank = "Memory bank"
    override val growthPlan = "Growth plan"
    override val cloudTools = "Cloud tools"
    override val growthLevel = "Level"
    override val growthEnergy = "Energy"
    override val growthProgress = "Completed"
    override val growthNoTasks = "No growth tasks yet"
    override val growthLoadFailed = "Couldn't load the growth plan"
    override val growthOpenWebsite = "Open Growth Center"
    override val growthBrowserUnavailable = "Open the WorkBuddy Growth Center in your phone browser"
    override val growthLocked = "Locked"
    override val growthUnstarted = "Not accepted"
    override val growthInProgress = "In progress"
    override val growthCompleted = "Completed"
    override val growthClaimed = "Reward claimed"
    override val notSupported = "Not available yet"
    override val aboutApp = "About Wearbuddy"
    override val appIntroTitle = "Introduction"
    override val appIntro =
        "Wearbuddy is an independent third-party Wear OS client. Sign in to start cloud chats, switch models, follow progress, and keep the conversation going from your watch.\n\n" +
            "Browse the workspace and preview or download generated files. This app has no affiliation with the official release."
    override val appLicense = "This project is released under the MIT License."
    override val sourceRepository = "Source repository"
    override val developerList = "Developers"
    override val developerRole = "Developer"
    override val contributorsTitle = "Contributors"
    override val contributorsEmpty = "No contributors yet — PRs are welcome"
    override val contributorsCommits = "commits"
    override val contributorsViewAll = "View all on GitHub"
    override val storageTitle = "Storage"
    override val storageCache = "Cache"
    override val storageData = "Data"
    override val clearCache = "Clear cache"
    override val cacheCleared = "Cache cleared"
    override val back = "Back"
    override val cancel = "Cancel"
    override val loading = "Loading…"
    override val networkOffline = "Cloud offline"
}

val LocalStrings = staticCompositionLocalOf<LocalizedStrings> { ZhStrings }

fun stringsOf(language: String): LocalizedStrings =
    if (language == "en") EnStrings else ZhStrings

fun LocalizedStrings.themeLabel(themeId: String): String = when (themeId) {
    com.wearbuddy.nxym.data.CloudSettings.THEME_GREEN -> themeGreen
    com.wearbuddy.nxym.data.CloudSettings.THEME_PURPLE -> themePurple
    com.wearbuddy.nxym.data.CloudSettings.THEME_AMBER -> themeAmber
    com.wearbuddy.nxym.data.CloudSettings.THEME_ROSE -> themeRose
    com.wearbuddy.nxym.data.CloudSettings.THEME_CORAL -> themeCoral
    com.wearbuddy.nxym.data.CloudSettings.THEME_CYAN -> themeCyan
    com.wearbuddy.nxym.data.CloudSettings.THEME_ORANGE -> themeOrange
    com.wearbuddy.nxym.data.CloudSettings.THEME_MINT -> themeMint
    com.wearbuddy.nxym.data.CloudSettings.THEME_INDIGO -> themeIndigo
    else -> themeBlue
}
