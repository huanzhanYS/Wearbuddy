# Wearbuddy（柠檬昼 定制版）

独立运行在 Wear OS 上的 WorkBuddy 客户端，使用官方 Wear Compose Material 3 / Material 3 Expressive 组件。

本仓库派生自 [Oride-it/Wearbuddy](https://github.com/Oride-it/Wearbuddy)（MIT），包名为
`com.wearbuddy.nxym`，可与原版同时安装、互不影响。本项目地址：
[huanzhanYS/Wearbuddy](https://github.com/huanzhanYS/Wearbuddy)。

## 功能

- 云端会话、任务、产物下载与本地预览。
- **首次启动引导与协议**：首次打开展示欢迎页与用户协议、隐私协议及非官方声明；未登录直接进入登录页。
- **登录**：手机号 + 短信验证码（胶囊输入入口 + 独立输入子页，服务器要求时拉起应用内安全验证），以及内置的**扫码登录**（手机与手表同一 WiFi，手机扫码后在网页里输入，登录仍在本机完成）。
- **对话页**：Markdown 标题、列表、引用、代码块与表格按格式显示；长消息可展开收起；附件（图片 / 文件）带预览与移除，重新打开会话仍可看到。
- **会话管理**：长按会话可置顶、分享、重命名、归档、复制标题或删除；首页精简为「会话」与「我的」两页。
- **本地对话缓存**（原版 1.0.24）：本地压缩快照保存正文、思考和工具消息及附件引用，重启可读；按站点、账号、电脑隔离；「我的 → 触感反馈」下方的「对话缓存」独立开关，默认开启。
- **HarmonyOS 适配**（原版 1.0.24）：独立开关控制减少动画、关闭提示模糊、简化生成中排版、降低后台同步与实时刷新频率，默认关闭。
- 多账号保存与切换，独立 Cookie 存储（Keystore 加密、支持令牌刷新与退出清理）。
- 10 款主题色、全局底部圆弧返回按钮、可选 HarmonyOS 适配。
- 内置文件夹和图片选择器（按时间排序、长按多选）；安装并运行 [Shizuku](https://shizuku.rikka.app/) 时，上传文件会自动申请授权，可浏览 `/sdcard` 及受系统限制的目录。
- **应用内安装更新**：Shizuku 已授权时静默安装；HarmonyOS 手表走内置 ADB 通道自连安装（四步策略 + 安装体检 + 日志落盘）；否则退回 `PackageInstaller` 会话 / 系统安装器，失败自动降级并给出中文原因。
- GitHub Release 更新检测、更新说明、下载进度与系统安装；安装包下载后另存一份到 `Download/Wearbuddy/`。
- **派生版定制**：
  - 版本号四段式 `主.次.修订.构建`，应用内检测更新同时兼容三段与四段版本号；
  - 「我的」资料卡显示登录时效倒计时；开屏在剩余不足 3 天 / 1 天 / 12 小时时各提醒一次，排在检查更新之前；
  - 积分卡可点进**积分明细**页（总量 / 剩余 / 已用，每个积分包的状态、到期时间与进度条，重复包名不再撞 key）；
  - 实体表冠焦点修复（从子页面 / 输入页返回后自动交还焦点）；
  - 崩溃日志落盘 `Download/Wearbuddy/crash-last.txt`；
  - 「关于」页展示**贡献者名单**（自动从 PR / 提交收集，作者卡用名单昵称）。
- 本版已移除实验性的「全局液态玻璃」，界面恢复原版样式。

## 对话记录缓存

| 项目 | 说明 |
| --- | --- |
| 存放位置 | 应用私有且不参与备份的目录，按站点、账号、电脑隔离 |
| 内容 | 用户、思考、工具、回复和附件引用的完整压缩快照 |
| 读取顺序 | 本地快照（已完成且云端版本未变不再回放）→ 首次 / 版本变化 / 手动刷新时联网加载 |
| 预算 | 每个隔离目录最多 100 个对话、32 MiB；单条解压上限 8 MiB，超预算淘汰旧条目 |
| 清理 | 退出账号删除该档案历史；归档、删除会话同步移除缓存 |
| 开关 | 「我的 → 触感反馈」下方「对话缓存」，默认开启，所有手表可用 |

删除或归档云端会话时，对应的本地记录同步移除。

## 安装

从本仓库 Releases 下载名称为 `Wearbuddy-v版本号-release.apk` 的正式安装包。
首次安装含更新功能的版本后，后续正式版本可通过应用启动检查或“我的 → 检测更新”获取。
下载包会验证 SHA-256、包名、版本和签名，并另存一份到 `Download/Wearbuddy/`。
安装方式可在「我的 → 安装方式」里选：

| 方式 | 行为 |
| --- | --- |
| 自动（默认） | Shizuku 可用时静默安装，否则用系统安装器 |
| Shizuku 静默安装 | 只走 `pm install`，系统不弹确认框；未授权时提示去授权 |
| HarmonyOS（ADB） | 自连手表 adbd（无线调试 5555），推到 `/data/local/tmp` 后 `pm install`，无需电脑；华为手表会先临时冻结「应用安装器」绕过校验，装完自动恢复 |
| 系统安装器 | 始终弹出系统确认界面 |

系统安装器需要「允许安装未知应用」。这条权限在手表上不好找，所以应用会：
标准页 → 华为手机管家「未知来源」→ 华为「纯净模式」→ 安全设置 → 应用设置 → 设置首页
逐个尝试，打开第一个真实存在的页面；一个都没有时明确提示改用 ADB，而不是让用户反复点安装。
被拦下时更新弹窗会直接给「去开启安装权限」和「改用 ADB 安装」两个按钮。

HarmonyOS 模式参考 WearOS 工具箱的做法，内置了一个精简 ADB 客户端。首次使用前请在手表上
打开「设置 → 开发者选项 → 无线调试」，并在弹窗里允许调试授权；之后应用会记住密钥。
华为手表还会在安装期间临时禁用 `com.android.packageinstaller`（自带的「应用安装器」），
否则系统会以「不允许通过 adb 安装应用」拒绝；安装结束会立即恢复，请勿在安装过程中强制结束应用。
部分华为手表只监听 WLAN 地址，应用会在 loopback 失败后自动改试本机 WLAN IP。

部分 Wear OS 设备没有系统安装器或未知来源授权页面，这种设备建议装好 Shizuku 后用静默通道。

## 构建

需要 JDK 25、Android SDK 37.0（sdkmanager 包名 `platforms;android-37.0`）和 Android SDK Build Tools 36.0.0。

```sh
./gradlew :wear:testDebugUnitTest :wear:assembleDebug
```

正式版使用 `keystore.properties.example` 中的字段配置本机 `keystore.properties`，或设置对应的
`WEARBUDDY_STORE_FILE`、`WEARBUDDY_STORE_PASSWORD`、`WEARBUDDY_KEY_ALIAS`、`WEARBUDDY_KEY_PASSWORD` 环境变量。

```sh
./gradlew :wear:testDebugUnitTest :wear:assembleRelease
```

正式版开启 R8 混淆、代码优化/收缩及资源压缩。私钥和密码不在仓库中；自行签名的构建不能覆盖安装官方签名版。

## 版本号与更新说明

版本号采用 `主.次.修订.构建` 四段式（例如 `1.0.0.1`），每次发版递增最后一段，`versionCode`
同步加一。应用内检查更新同时兼容原版的三段版本号，四段之间按段比较、缺失段按 0 处理。

每个版本必须有独立的 `docs/releases/版本号.md`，正文固定分两块，便于看清楚哪些是原版能力、
哪些是本仓库的改动：

```md
## 继承（来自原版，未作改动）
- ……原版已有、本版只是沿用或适配的功能

## 更新（本版自行修改）
- ……本版新增或改动的行为
```

发布 Release 时把该文件作为更新说明（`--notes-file`），应用内「检测更新」直接展示这段文字。

## 后续发布

**推送 `main` 即发版**，不需要本地打包、也不需要手动打标签：

1. 改 `wear/build.gradle.kts` 的 `versionCode` / `versionName`；
2. 新增 `docs/releases/版本号.md`（没有就用简短模板）；
3. `git push origin main`。

`.github/workflows/release.yml` 会跑单测、用 Secrets 里的密钥签名打包、
生成 `SHA256SUMS`，读取 `versionName` 生成 `v版本号` 标签并创建或覆盖 Release。
同版本重复推送会**覆盖**该 Release 的资产（适合改了代码忘升版本的情况），
标题、说明与 `--latest` 一起更新。

需要配置的加密 Secrets：

- `ANDROID_KEYSTORE_BASE64`：正式版 JKS 的 Base64；
- `ANDROID_STORE_PASSWORD`、`ANDROID_KEY_ALIAS`、`ANDROID_KEY_PASSWORD`。

签名必须始终与最初版本一致，否则老用户无法覆盖安装。
更新源在 `wear/build.gradle.kts` 的 `UPDATE_REPOSITORY` 中配置，当前为 `huanzhanYS/Wearbuddy`；
Fork 后请改成自己的仓库（名单地址与更新检查都会跟着变）。

### 贡献者名单

`contributors.json` 由 `.github/workflows/contributors.yml` 自动维护：每次推送 `main`
（含 PR 合入）和每周一都会调 GitHub API，把**所有提过 PR 的人**和**推过代码的人**合并、
去掉机器人、按 PR 数与提交数排序，变化时以 `[skip ci]` 提交回去。

本地也可以手动跑：

```bash
GH_TOKEN=$(gh auth token) python scripts/collect_contributors.py --repo huanzhanYS/Wearbuddy
```

这份文件会：

- 在打包时拷进 APK 的 `assets/`，断网也能看到名单；
- 被客户端启动时从 `raw.githubusercontent.com` 拉取最新版并缓存；
- 显示在「我的 → 关于 → 贡献者名单」，作者单独一张卡，其余按贡献排序，
  手表上最多铺 20 位，底部链接到 GitHub 贡献者页。

发布流程与应用内检查更新完全对应：应用读 `releases/latest` 的 `tag_name`、资产名、
`digest`（SHA-256）与大小，下载后校验包名、`versionCode` 和签名证书，一致才交给系统安装。

手动发布等价于：`python scripts/prepare_release.py --tag v版本号` 之后
`gh release create v版本号 dist/Wearbuddy-v版本号-release.apk dist/SHA256SUMS --notes-file docs/releases/版本号.md --latest`。

## 说明

非 WorkBuddy 官方应用。云端协议依赖服务端兼容性；账户凭据仅保存在本机应用私有目录。
项目不包含任何使用者的账号、Cookie、签名私钥或本地配置。

## 许可证

MIT，见 LICENSE。原项目版权归 Oride-it 所有，本派生版保留原许可证并在其基础上修改。
