# Wearbuddy（柠檬昼 定制版）

独立运行在 Wear OS 上的 WorkBuddy 客户端，使用官方 Wear Compose Material 3 / Material 3 Expressive 组件。

本仓库派生自 [Oride-it/Wearbuddy](https://github.com/Oride-it/Wearbuddy)（MIT），包名为
`com.wearbuddy.nxym`，可与原版同时安装、互不影响。本项目地址：
[huanzhanYS/Wearbuddy](https://github.com/huanzhanYS/Wearbuddy)。

## 功能

- 云端会话、任务、产物下载与本地预览。
- **已读对话本地留存**：读过的会话记录写入本机，重进会话立刻铺满界面，不用等整段历史回放；弱网或临时离线也能回看。
- **7 天自动清理**：超过 7 天没有再打开的会话记录自动删除，也可在「我的 → 存储空间」手动清空。
- 多账号保存与切换，独立 Cookie 存储。
- 内置文件夹和图片选择器，无需系统文件管理器；安装并运行 [Shizuku](https://shizuku.rikka.app/) 时，上传文件会自动申请授权，可浏览 `/sdcard` 及受系统限制的目录。
- **应用内安装更新**：Shizuku 已授权时用 shell 身份执行 `pm install -r -d -t` 静默完成，无需在手表上点确认；HarmonyOS 手表可走内置 ADB 通道自连安装；没有以上条件时退回 `PackageInstaller` 会话 / 系统安装器，安装失败会自动降级并给出中文原因。
- GitHub Release 更新检测、更新说明、下载进度与系统安装；安装包下载后保存到 `Download/Wearbuddy/`。
- 所有列表页（任务、项目、设置、会话、产物、账号、存储、关于、Agent、签到、成长计划、云工具、模型选择、登录、新建项目、发消息）统一使用 `TransformingLazyColumn` + `SurfaceTransformation`：卡片滑到中央放大、靠近边缘缩小，标题栏保持不缩放。
- 实体表冠（旋转表圈）滚动做了焦点修复：子页面返回、文字输入结束、应用回到前台时都会把焦点交还给列表，不再出现“表冠偶尔推不动”的情况。
- 「我的」资料卡显示登录时效倒计时（剩余 X 天 X 小时，每 30 秒刷新，剩余不足 3 天变红提示）。
- 开屏时检查登录时效：剩余不足 3 天 / 1 天 / 12 小时各提醒一次，可直接跳去登录；这条提醒排在检查更新之前。
- **登录页两种方式**：标题下方一排「验证码 / 扫码」分段切换，同一页面内换内容，不需要跳到单独的扫码页；
  验证码方式下已填的手机号、验证码和倒计时在切换后都保留。
- **实验性功能**：「我的」页有一栏带「实验」徽章的开关，目前是 **全局液态玻璃**——打开后卡片、按钮、弹窗变成半透明磨砂，
  背景换成缓慢流动的主题色光斑（顶部时钟与底部文字额外压暗保证可读）；关闭时不绘制背景层，零开销。
- **扫码登录**：切到「扫码」，手表显示二维码，手机扫码后在网页里输入手机号和验证码，手表自动完成登录；
  二维码过期可点「重新生成」，旧令牌同时作废。
  手表在本机起临时 HTTP 服务（地址带一次性令牌，离开页面或 5 分钟后立即关闭），登录动作与登录态都在手表本地完成，
  只是把「打字」挪到手机上。手表需与手机连同一个 WiFi（走蓝牙共享网络时手表没有 WLAN 地址，会提示先连 WiFi）。

## 对话记录缓存

| 项目 | 说明 |
| --- | --- |
| 存放位置 | 应用私有目录 `files/chats/<账号>/`，按账号隔离 |
| 写入时机 | 会话连接实时推送时（1.5 秒节流）、历史回放成功后 |
| 读取顺序 | 活跃连接 → 本地记录（立即展示，后台对齐云端）→ 首次打开走网络回放 |
| 保留期 | 最近一次打开起 7 天，超期在启动或后台巡检时删除（24 小时内最多扫一次） |
| 手动清理 | 「我的 → 存储空间 → 清除对话记录 / 清除缓存」 |

删除或归档云端会话时，对应的本地记录同步移除。单个会话最多保留最近 600 条消息，避免长会话撑大手表存储。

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
