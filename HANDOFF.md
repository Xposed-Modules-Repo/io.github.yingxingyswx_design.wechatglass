# 微信NewUI 1.4.6 交接文档（HANDOFF）

> 更新于 2026-12-26。当前 **v1.4.6 正式版**（不可跳过更新）；下一大版本目标为 **2.0.0**。
> 新窗口先读本文件、`VERSION.md`、`README.md`、`THIRD_PARTY_NOTICES.md`，再动代码。

## 0. 一句话现状

微信 8.0.79 / 8.0.81 LSPosed 模块，**v1.4.6 正式版**。App 侧已接入 Miuix 0.9.5-rc06 和 Material Components 1.14.0：Miuix 模式的关于页、液态玻璃设置页已改成 Miuix Compose；Material 模式已换成 Material 3 Expressive 主题和动画控件。微信侧保留 8.0.79 / 8.0.81 兼容实现，并新增默认关闭的本地自建防撤回；v1.4.5 新增日志采集与发送调试功能，v1.4.6 增加 ADB / PC 调试 CLI、关于页开发 QQ 群以及多项界面与 ROM 兼容性修复；2.0.0 准备继续做 Miuix 设计、自建消息列表、home / 通讯录 / 发现 / 我 页面重构和源码拆分。

## 0.1 本次会话交接（2026-12-26，上下文压缩后先看这里）

- **当前构建**：`1.4.6` / versionCode `146`；构建自动备份提交见本文件提交后的 `git log`。
  - `out/wechat-glass-1.4.6.apk`
  - `out/wechat-glass-1.4.6-source.zip`
  - 已安装设备 `c412785e` 的 user 0 / user 10，微信已重启。
- **用户已确认**：1.4.6.b4 修复了 MD 模式「我 → 服务 → 返回」的问题（原话“成了”）。不要回退 b3/b4 的 Pager、BottomTab、`M3PageHost` 修复。
- **设备边界**：用户明确允许每次编译后安装到手机（user 0 + user 10），随后只能强制停止微信并重新打开。**禁止截屏、录屏、UI 自动化/点击/翻页/导航等任何状态确认操作**。复现问题和抓日志由用户手动操作；模块只读取用户提供的日志（如 `/sdcard/Download/wechat_*.log`）分析。
- **服务返回问题的真实根因链**（不要再误判成单纯 MD 挂载失败）：
  1. 微信原生返回的是 `MoreTabUI`，Pager 通常也是 3；不是单纯的 Tab 栈丢失。
  2. 服务返回期间，底栏 `LauncherUIBottomTabView.setTo(0)` 被吞掉后，Pager 仍会单独执行 `setCurrentItem(0)`，出现 `sliding 3 -> 0`；底栏仍是 3、Pager 变成 0，最终露出原生聊天页。
  3. b4 在已有 `TabBarBridge` 的 Pager `setCurrentItem` 拦截中调用 `HomeGlassHook.tabToKeepOnProgrammaticPager(0)`，在 LauncherUI 仍 paused（`leftLauncherAt != 0`）时保留原 Tab，并把该检查放在 “already smooth” 快速路径之前，`setCurrentItem(0, true)` 也会被拦。
  4. 用户真正点击底部「微信」时 `leftLauncherAt == 0`，不拦截；不要把 `resumeGraceUntil` 改成无条件吞掉 `setTo(0)`。
  5. `HomeGlassHook.onBottomTab` 在 Pager 还没跟上的 Tab 回调中延后重同步；`mdResync` 会校验并纠正 `getCurrentItem()`，不是继续增加更多重试层。
- **b3/b4 其他已完成修复**：
  - 聊天气泡事件驱动仍保留 3000ms 全量兜底；列表发现改用通用 `ViewGroup`，修复 Tinker ClassLoader 下 `instanceof RecyclerView` 静默为假导致兜底不运行的问题。
  - `ChatBubbleStyler` 增加预绑定 `pendingRows`、pre-draw 提升、动态 attach/scroll 监听尝试、事件计数；大量 CB 诊断日志改为 verbose 才输出。
  - 群聊昵称：按反编译确认的 `R.id.brc`（0x7f0a10df）识别，`containsSenderName()` 递归检查，清理昵称及其祖先容器上的旧气泡。
  - 群聊文本误判：排除头像同尺寸宿主子树（MaskLayout 里伴随头像的 ImageView）和 `MMNeat7extView` / `NeatTextView` / `X2CTextView` / `MMTextView`。
  - 语音：按 `R.id.brp`（0x7f0a10f2，反编译布局 vv/xe）识别语音气泡，语音与转写都套玻璃；`OUR_BUBBLES` 登记和 `isOurBubble()` 已修复。
- **当前待确认问题**：
  - 桌面快捷方式（启动器）点进去后“先恢复会话，然后进桌面”：尚未定位，需先确认是闪退回手机系统桌面，还是跳到微信首页；如复现，留一份新的 `wechat_*.log`。
  - 四页来回切换卡顿：用户判断可能是手机低电量自动降频，等充电后复测；目前不要基于这次卡顿继续改代码。
  - 若充电后仍卡，优先审计性能可疑点：`mdResync` 在 `updateTabState()` 后仍额外直接调用一次 `pages.show(bottomTab)`，可能重复挂载/刷新；`onBottomTab` 同 Tab 或 Pager 未跟上时会安排 250/700/1200ms 重同步；`M3PageHost` 的 `show` 每次都会 mount/refresh。用户已提醒不要盲目堆定时器，先看日志计数再优化。
  - `media_bubble=false`（用户当前配置）时纯图片、表情包和部分媒体卡片保持原样是预期行为，不一定是故障。
- **日志核对要点**：
  - 最新日志是手机 `/sdcard/Download/wechat_*.log`；模块调试模式开、verbose 关。完整日志包含 `WeChatGlassHome`、`WeChatGlassPages`、`WeChatGlassTab` 三个 tag。
  - 服务返回链关键行：`WeChatGlass setTo(0) swallowed`、`WeChatGlassTab: pager setCurrentItem(0) kept at 3 during return`、`WeChatGlassHome: MD resync tab=3`、`WeChatGlassHome: MD pager fix 0 -> 3`、`WeChatGlassPages: MD_MOUNT ... refreshed=true intact=true`。
  - 22:25 的 beta2 日志里 `page_in MoreTabUI` 证明原生返回正确；22:25:22.831 的后续 `setTo(0)` 前有 22:25:22.778 的用户点击，属于真实操作，不能作为“程序化延迟 setTo(0)”证据。
  - 22:45 的 b3 日志里 `MD_MOUNT` 已成功但出现 `sliding 3 -> 0`，是 b4 拦截 Pager 的依据；之后用户确认 b4 修复。
- **不要重复踩的坑**：
  - 不要仅凭 `MD_MOUNT` 成功就断言页面显示正常；必须看 Pager 实际 `getCurrentItem()` 和底栏状态。
  - `M3PageHost.pageRoot()` 目前仍按 Pager 子节点下标取 root；没有日志证明拿错 root 前不要盲目改成标题/类名白名单。
  - `ChatBubbleStyler` 动态 attach/scroll 代理可能打 `attach=0/scroll=0`，但 `pendingRows`、pre-draw 和 3s 兜底仍在；不要恢复回 600ms 全量轮询。
  - 不要直接读写微信数据库；不要新增 Xposed Hook 未经批准；新增行为优先放在现有 hook 内。
- **构建/提交**：
  - `versionName` 必须是精确的 `1.4.6`，`versionCode` 为 `146`。
  - 构建：`GRADLE_USER_HOME=C:\dev-dependency\gradle-home`、`JAVA_HOME=C:\dev-dependency\jdk-17`，`.\gradlew.bat --offline --no-daemon :app:assembleRelease :app:sourceZip`。
  - 自动备份提交信息必须追加 ` -ipt`，例如 `build: 自动备份 1.4.6 @ ... -ipt`。
  - 用户要源码时通常把 `out/wechat-glass-<version>-source.zip` 推到 `/sdcard/Download/`。

## 1. 当前版本与仓库

- versionCode：`146`
- versionName：`1.4.6`
- 发布形态：正式版（不可跳过更新）
- 本地产物：
  - `out/wechat-glass-1.4.6.apk`
  - `out/wechat-glass-1.4.6-source.zip`
- 项目许可证：**GPL-3.0**（2026-12-24 起；原 Apache-2.0），见 `LICENSE`
- GitHub 所属人：`liHeng-kairu`
- 仓库名保持不变：
  - 个人源码：`liHeng-kairu/WeChat-NewUI-paw`
  - 个人镜像：`liHeng-kairu/io.github.yingxingyswx_design.wechatglass`
  - Xposed 官方：`Xposed-Modules-Repo/io.github.yingxingyswx_design.wechatglass`
- 本地主项目：`C:\codes\projects\wechat_NewUI_kairu`
- 本地备份仓库：`C:\git\wechat_NewUI_kairu`
- 设备反编译资料：`decompiled/`（约 2.27 GB，不进入构建和发布包）：
  - `decompiled/wechat_8.0.81/base.apk`
  - `decompiled/wechat_8.0.81/apktool/`
  - `decompiled/wechat_8.0.81/apktool_res/`
  - `decompiled/docs/`：微信 UI / 顶栏 / 导航栏等分析文档
  - `decompiled/jadx/`：`device_*` 与 `jadx_*` 单类反编译文件

### 1.4.6 Release 状态

- 个人原仓库：`v1.4.6`，APK + 源码包
- 个人镜像仓库：`v1.4.6`，APK
- Xposed 仓库：`146-1.4.6`，APK
  - 这是 Xposed 仓按 `versionCode-versionName` 规范生成的标签
  - 发布形态为正式版，更新属性为 **不可跳过更新**
  - Release 正文末尾包含 `此次更新不可跳过`，更新检查同时兼容旧标记 `此更新不可跳过`
- 防撤回风险说明沿用：`增加了防撤回功能，本地自建，未长时间测试确认几乎不封号`
- **旧版 Release 在三个仓库都保留，不要删除。**

## 2. 三条硬规则（用户明确要求，不能绕过）

1. **每次编译成功后必须提交到 `C:\git\wechat_NewUI_kairu` 备份**
   - `assembleRelease` / `build.ps1` 会自动调用 `publish.ps1`。
   - 如果用其它方式编译或只跑了部分任务，必须手动补：
     `.\publish.ps1 -Message "..."`
2. **任何新增 Hook 必须先经用户明确批准**
   - 包括新增 `findAndHookMethod`、扩大现有 hook 范围、`hookAllMethods`、修改方法语义、hook 全局/系统类、触碰消息/账号/DB/网络/支付。
   - 提方案要写清：目标类与方法 → 为什么必须 hook → 不 hook 的替代方案 → 封号风险评估。
   - 只读 UI 属性、纯本地绘制、**已有 hook** 内增加分支不算新增 hook，但要在回复里说明。
3. **找实际对象，不找名字**
   - 类名、资源 id、混淆字段名只能作为进入对象图的入口。
   - 拿到对象后用对象关系与框架 API：`getAdapter()`、`getItem()`、`performItemClick()`、`getChildAt()`、`instanceof`、结构校验。
   - 不要新增基于 `className.contains("...")`、硬编码 id、标题文字、JADX 字段名的行为判断。

补充限制：

- 不要直接读写微信数据库；防撤回只通过微信原生消息 API 读取消息，并写入模块自建 SQLite 表；聊天记录在 Android 本地通常是加密的，导入导出文件也不是明文 SQLite。
- 网络下载、依赖下载需要用户批准；开发依赖统一放在 `C:\dev-dependency`。
- 每次 adb 操作前先 `adb devices`；设备掉线就停下报告，不要空等/重试。
- **设备操作边界（2026-12-26 用户明确）**：编译后只允许安装到 user 0 / user 10，然后强制停止微信并重新打开。**禁止截屏、录屏、UI 自动化、模拟点击、翻页、导航等任何确认设备状态的操作**。复现与抓日志由用户手动操作；模块只读取用户提供的日志做分析。
- 诊断优先看日志和对象状态，不要依赖图片识别。

## 3. 环境

- 设备：`c412785e`，测试 user 0 / user 10 都要安装
- 微信：8.0.81，`com.tencent.mm`
- Android SDK：`C:\dev-dependency\android-sdk`
- Gradle 用户目录：`C:\dev-dependency\gradle-home`
- 构建：AGP 9.4.1、Gradle 9.8.2、Kotlin Compose 插件 2.4.21、Java 11 target
- App 依赖：
  - Miuix `0.9.5-rc06`
  - Material Components `1.14.0`
  - AndroidLiquidGlass `backdrop` 2.0.2 / `shapes` 1.2.1
  - Miuix 使用 `Theme.Material3Expressive.DayNight.NoActionBar` 作为基础主题
- 设备实际微信 APK 副本：`C:\dev-dependency\wechat-base-device-8.0.81.apk`

构建命令：

```powershell
cd C:\codes\projects\wechat_NewUI_kairu
$env:GRADLE_USER_HOME = 'C:\dev-dependency\gradle-home'
.\gradlew.bat --offline --no-daemon :app:assembleRelease
```

## 4. 当前架构

项目是 Java + Kotlin Compose 混合 App，同时包含注入微信进程的 Xposed 代码。

### 入口与核心 Hook

- `HookEntry.java`
  - LSPosed / Xposed API 82 入口
  - 安装 LauncherUI、ChattingUI、日夜间、资源、ActionBar 等 hook
  - 新增 hook 前必须先拿批准
- `HomeGlassHook.java`（很大，约 156 KB）
  - 首页玻璃、顶栏、分类选择器、会话列表布局、状态栏、统一列表、几何校准
- `ChatGlassHook.java`（很大，约 134 KB）
  - 聊天页玻璃、顶栏、底部面板、输入栏、状态栏、聊天页生命周期
- `ChatBubbleStyler.java`（很大，约 130 KB）
  - 消息气泡、时间标签、表情/媒体样式
- `HookEntry.java` 启动后安装 `HookConfig` 接收器
  - 不再等首页 / 聊天 Hook attach；WeChat 主进程 Application 出现后即注册配置与状态接收器
  - 注册后主动发送一次 `STATE`，配置变更后 App 会延迟查询实际配置，避免“微信在用但未注入”误报
- `AntiRevokeHook.java` / `AntiRevokeStore.java`
  - 防撤回 Hook：只读 `j9.S3` 原始消息，写入模块自建 SQLite 表，不修改微信消息表
  - 目标 Hook：`o61.u.d`（撤回消费）、`kr5.g.h`（消息行绑定）
  - 适配 8.0.81：运行时字段是 `nr5.d.d` -> `us5.a.b`，不是 JADX 显示的 `f406478d` / `f508156b`
  - 所有消息保留原气泡、整体透明度 50%，气泡外侧按接收方方向显示红色独立标签「（已撤回）」
- `HookConfig.java` / `SettingsActivity.java`
  - 配置键 `anti_revoke`，默认关闭；App「其他」页「启用防撤回」，开启前显示红色风险确认
- `HomeConversationFilter.java`
  - 首页会话过滤、统一会话列表、分类模式
  - 同时支持两套 8.0.81 混淆结构：
    - 设备实际：`eu5.x` adapter / `eu5.m` data source / `zt5.e`
    - 另一套构件：`oq5.v` / `oq5.l` / `iq5.e`
  - 设备实际 item：`zt5.a0`，会话字段 `f567500d`，用户名方法 `w()`
- `ConversationIndex.java`
  - 首页好友/群聊/系统分类只读索引
  - 不写微信存储
- `FilteredConversationAdapter.java`
  - 8.0.79 ListView 过滤包装
- `UpdateChecker.java`
  - GitHub Release 更新检查
  - 最新版本 Toast、可跳过更新 Toast、不可跳过弹窗
  - 强制标记：Release 正文包含 `此次更新不可跳过`（同时兼容旧标记 `此更新不可跳过`）

### 自建页面

- `HomeCategoryPage.java`
  - App 自建会话列表（M3 风格）
- `M3PageHost.java` / `M3PageBase.java`
  - 自建通讯录 / 发现 / 我 页面宿主
- `M3ContactsPage.java` / `M3GridPage.java`
  - 通讯录页、发现页 / 我页的 M3 页面
- `M3Slider.java` / `M3Switch.java` / `M3SwitchCore.java`
  - 旧自绘 Material 控件
  - Material 1.4.0 接入后，`M3Switch` 是包装：
    - Miuix 模式：`M3SwitchCore` 自绘
    - Material 模式：真正的 `MaterialSwitch`
- `m3/`
  - `M3ColorScheme`、`M3Theme`、`M3Type`、`M3Motion`、`M3EDialog` 等自定义 M3 token
- `liquidtab/`、`liquidnav/`、`liquid/`
  - AndroidLiquidGlass / WeChat-LiquidGlass 相关底部导航、玻璃绘制、背板采样

### App 设置页

- `SettingsActivity.java`（约 80 KB）
  - 设置页外壳、4 个页面、配置广播、状态回传
  - 页面：
    - 液态玻璃
    - Material Design
    - 其他
    - 关于（旧 `AboutPageView` fallback）
  - 「其他」页「开启会话（好友、群聊）分组」默认关闭，使用微信原生不分组列表；开启后按好友 / 群聊 / 微信分类，需要重启微信
  - 「其他」页新增「启用防撤回」，默认关闭，开启前显示红色风险警告
  - 消息气泡总开关关闭时，媒体/尾巴/玻璃/染色/描边/时间等子项不可开启
  - 已移除“操作”里的检查更新按钮
- `MiuixGlassSettingsView.kt`
  - Miuix 模式的液态玻璃页，Compose + Miuix `SliderPreference`
- `MiuixAboutView.kt`
  - Miuix 模式的关于页，Compose + Miuix `Scaffold` / `TopAppBar` / `SwitchPreference` / `ArrowPreference`
- 目前 Miuix 模式只切了「关于」「液态玻璃」两页；Material Design / 其他页仍是 Java 旧页面，底部导航仍是 AndroidLiquidGlass。
- 目前 Material 模式使用 Material 3 Expressive 主题，`M3Switch`、设置按钮、玻璃滑块已换为真实 Material Components；其余卡片/页面仍是旧的 Java 布局。

### 更新与发布

- `build.ps1`：旧的 aapt2 / javac / d8 / apksigner 离线回退
- `publish.ps1`：镜像源码到备份仓、提交、生成快照
- `app/build.gradle.kts`：Gradle 构建、自动备份
- 版本一致性：`app/build.gradle.kts` 与 `ModuleVersion.java` 必须同时改
- Release 附件：
  - 个人原仓库：APK + source zip
  - 个人镜像 / Xposed：APK

## 5. 1.4.0 已完成内容

- Miuix 依赖落地，关于页和液态玻璃设置页改 Miuix Compose。
- 关于页组件贡献者更新：
  - miuix / YuKongA
  - material-components / Google
  - baka / WeChat-LiquidGlass
  - MrSluffy / blur-engine
  - Kyant / Android Liquid Glass
- 关于页头像、页尾致谢、GitHub 用户名链接更新。
- Material Components 1.14.0 + Theme.Material3Expressive，Material 模式开关/按钮/滑块接入实际组件。
- 项目统一 Apache-2.0，三个仓库都加入 `LICENSE` 并更新 README（已于 2026-12-24 改为 GPL-3.0）。
- 原生 8.0.81 统一会话列表支持，选择器可见性/宽度修复，状态栏与冷启动高度修复。
- 更新检查改为：
  - 冷启动一次
  - 最新版 Toast：`此版本已经是最新版本`
  - 可跳过版 Toast：`发现新版本，可前往“关于”点击“下载最新包”更新`
  - 强制版本：标题 `此更新修复恶性bug，不可跳过`，仅一个 `下载最新包` 按钮，不可关闭
  - Release 正文末尾必须带 `此次更新不可跳过`（更新检查兼容旧标记 `此更新不可跳过`）
- 下载改为 release APK 直链、公共下载目录、浏览器下载页。
- 项目路径迁移到 `C:\codes\projects\wechat_NewUI_kairu`；备份仓迁移到 `C:\git\wechat_NewUI_kairu`。

## 6. 已知问题 / 注意点

- Miuix 重构只是第一阶段，Material Design / 其他页和底部导航还未切 Miuix。
- Xposed 仓的最新 1.4.6 Release 标签为 `146-1.4.6`，个人原 / 个人镜像为 `v1.4.6`。
- 旧版 Release 三仓都保留，不要删。
- Miuix 模式目前是 Compose，Material 模式是 Java View；同一设置控件同时存在两套实现，后续需要统一/拆分。
- `HomeGlassHook`、`ChatGlassHook`、`ChatBubbleStyler`、`SettingsActivity` 都是超大文件，2.0.0 必须拆。
- 微信 8.0.81 有两套混淆结构，必须保持兼容：
  - 设备实际 `zt5.e` / `eu5.m` / `eu5.x`
  - 另一套 `iq5.e` / `oq5.l` / `oq5.v`
- 会话分组默认关闭；开启后需要重启微信才能稳定显示分类。统一列表 / 不分组是默认路径。
- 最近已修复（回归时优先看）：
  - 1.4.6：MD 自建会话列表长按微信原生菜单（含群聊与无障碍锚点）、输入栏高度与玻璃高度、MD 状态栏背景；新增 ADB / PC 调试 CLI；关于页新增开发 QQ 群
  - 1.4.6：ColorOS 群聊识别/数据源兼容、OriginOS 索引重试、HyperOS 作用域检测增强（均无故障样本日志，属保守修复，仍需实机验证）
  - 1.4.6.b4：MD 模式「我 → 服务 → 返回」问题（Pager/BottomTab 状态同步）
  - 1.4.6.b3：群聊昵称被套气泡、群聊文本误判为媒体、语音气泡识别
  - 1.4.6.b2/b3：语音带转写、播放闪屏、正常语音无气泡
- 当前待确认/风险：
  - 桌面快捷方式启动后“先恢复会话，然后进桌面”待确认（闪退回系统桌面还是跳微信首页）
  - 四页切换卡顿疑似低电量降频，待充电后复测
  - 底栏 AGSL 高光在软件采样路径会被安全跳过
  - 微信升级后混淆名/结构变化可能整体失效
- 更新器目前根据 Release 标签中的数字解析版本；`146-1.4.6` 会被解析为 `146`，和当前 versionCode 146 对齐。稳定版更新检查读取 `releases/latest`。
- 防撤回为预览功能，未长时间测试确认几乎不封号；默认关闭，开启前必须确认红色警告。
- 关闭防撤回后，聊天页里已保留的撤回消息会隐藏并折叠占位，模块自建 SQLite 表不删除；重新开启后恢复显示。
- MD 自建会话列表长按菜单已接入微信原生监听器；若目标会话不在原生 Adapter 已加载数据中，仍可能无法弹出（已加分类刷新/索引重试，待更多样本验证）。

## 6.1 微信 8.0.81 绘制结构与层级（重点）

> 以下是运行时结构说明，不是资源名白名单。8.0.81 的混淆类和资源 id 会随构建变化，进入对象图后必须用对象关系校验。

### 总体层级

```text
DecorView
└─ FitSystemWindowLayoutView / EdgeToEdge 包装层
   └─ ActionBarOverlayLayout
      ├─ ActionBarContainer            ← Activity 级顶栏，和 content 是兄弟
      └─ ContentFrameLayout
         └─ FirstScreenFrameLayout
            └─ CustomViewPager
               ├─ MainUI               ← 微信页 / 会话列表
               ├─ MvvmAddressUIFragment ← 通讯录
               ├─ FindMoreFriendsUI    ← 发现
               └─ MoreTabUI            ← 我
```

- 顶栏是 Activity 级别的，四个 tab 共用；切换 tab 主要换 `CustomViewPager` 内容，不重建整个顶栏。
- `ActionBarContainer` 与内容区是兄弟层级，不属于列表内容，也不属于某个 Fragment。
- 8.0.81 的主页原生会话列表是 `ConversationRecyclerView`，不是 8.0.79 的 `ConversationListView`；不要再假设 `iq5.a1` 存在。
- 主页有原生 `TaskBarContainer`（小程序面板等）和底部 `LauncherUIBottomTabView`，两者是不同层次；`TaskBarContainer` 的每一行在展开时懒创建，不能提前强扫。
- 聊天页在 8.0.81 可能由 `LauncherUI` 直接承载（内嵌聊天），不一定是独立 `ChattingUI`；不要只凭 Activity 类名判断“当前是首页还是在聊天”。

### 主页会话列表的对象链

设备实际 8.0.81：

```text
ConversationRecyclerView
└─ adapter eu5.x
   └─ data source eu5.m
      └─ base zt5.e
         └─ item zt5.a0
```

另一套 8.0.81 构建：

```text
ConversationRecyclerView
└─ adapter oq5.v
   └─ data source oq5.l
      └─ base iq5.e
         └─ item ...（以运行时 instanceof 校验为准）
```

- 8.0.81 的两套类必须同时兼容：`zt5.e / eu5.m / eu5.x` 和 `iq5.e / oq5.l / oq5.v`。
- 原生列表接数据时应从 adapter / data source 的对象关系进入，不能靠类名直接判断条目类型。
- 过滤发生在 data source 的 `g` 方法附近；不要 eager resolve 混淆请求类，可能对应 dex 尚未加载。现有代码用 `hookAllMethods` + 参数个数校验，避免 `ClassNotFoundException`。
- 原生列表的 RecyclerView 已经在原生 header 下方开始，8.0.81 下 `listTopInset()` 返回 0；不要再加上状态栏 + 8dp，否则冷启动/切换时整列会下沉。
- 自建首页列表显示时，原生列表可能被设为 `INVISIBLE` 但仍在底层绘制，玻璃采样和位置判断仍要保留它；不要因为 `isShown()==false` 就删除或丢弃。
- 选择器出现时机要等原生 header/列表 layout 完成；开启“会话（好友、群聊）分组”需要重启微信后才能稳定生效，默认不分组。

### 聊天页与内嵌聊天层级

```text
ChattingUI（或 LauncherUI 内嵌聊天）
└─ ChattingUIFragment
   └─ ChattingUILayout
      ├─ 顶栏 / ActionBar
      ├─ 消息列表（ScrollControlRecyclerView / RecyclerView）
      ├─ ChatFooter / 输入行 / EditText
      └─ 表情 / 更多面板
```

- 判定聊天页要同时接受：
  - 独立 `ChattingUI` 的聊天列表；
  - `LauncherUI` 内嵌聊天（当前 `HomeGlassHook` 有 `EMBEDDED_CHAT` 分支；`ChatBubbleStyler` 对 `LauncherUI` 也挂轮询）。
- 内嵌聊天时，首页的悬浮顶栏要隐藏，并清理 LauncherUI 的状态栏 scrim，否则会盖住聊天页顶部的渐进模糊。
- 聊天消息列表优先按 `ScrollControlRecyclerView` 之类结构入口找，但要用 `instanceof ViewGroup`、子项数量、位置校验；不要按“标题文字/条目文字”识别。
- 消息 item 是运行时 `new` / `addView` / adapter 绑定的，同一个消息类型可能有多个渲染器；`getIdentifier` 经常返回错误 id，JADX 字段名也会变。
- 消息气泡样式必须跟 adapter 的 bind/回收一起看：WeChat 会在 bind 时重绑背景和文字，必须在每次绑定后恢复我们的样式，不能只在首次 attach 时设置。
- 输入区 8.0.81 的 id/字段变了；如果旧 id 找不到，应退回到真实 `EditText` 的父容器。不要强制改 input wrapper 的高度，8.0.81 的输入背景自带 insets，强改会压变形 tint 层。
- 8.0.81 的 footer 高度和可见 input row 高度可能相差约 38px；玻璃底边用可见 input row 计算，`footerHeight - inputRowHeight`，不要用旧的负 margin/固定值。
- 聊天底部同时处理状态栏、导航栏 insets；聊天页 wallpaper 可以画到导航栏后面，但输入行必须抬起来。

### 8.0.81 容易踩的资源与签名坑

- 资源 id / 资源名只是进入对象图的提示，不能作为行为分支；8.0.81 已确认发生过：
  - 输入框 wrapper id 变化；
  - 首页右侧工具按钮图标在第一次 layout 之后才绑定；
  - 菜单触摸区域变宽；
  - `TaskBarContainer` 行懒创建；
  - `WeChatBlurBar` 的混淆包名从 8.0.79 的 `ll5.*` 变成 8.0.81 的 `bp5.*`。
- 不要写 `View.setAlpha(double)` 之类不存在的签名；`alpha` 只有 `float` 版本。之前已有 hook 因此出现 `NoSuchMethodError`，反射前先核对真实参数类型。
- 8.0.81 的首页顶部仍可能出现“旧 bar 看起来还在，但当前 `ActionBarContainer` 已移除/隐藏”的状态；必须同时校验 `ActionBarContainer` 父链、可见性、位置和尺寸，不能只看一个 view。
- 顶栏/导航栏的颜色和 scrim 会在 resume、tab 切换、滚动时重画；不要只做一次性设置，要在现有 tick/已有 hook 中重复校验。
- `LauncherUI` / `ChattingUI` 的 edge-to-edge 包裹、状态栏透明、导航栏颜色是几层叠加的；几何问题优先打日志记录 `getLocationOnScreen`、`getHeight()`、padding、可见性、父链，再改代码，不靠截图猜。
- 微信 8.0.81 的首页和聊天页可能使用不同构建变体，class/field 名存在两套；新代码必须至少在设备实际 `zt5/eu5` 和另一套 `iq5/oq5` 下各验证一次。
- 新逻辑入口要先问：当前对象是原生列表、内嵌聊天、独立聊天、TaskBar 还是顶栏？层级判定错误会导致整页错位或把首页样式套到聊天页。

## 7. 2.0.0 方向

用户已明确：下一大版本是 **2.0.0**，开新窗口做微信侧 Miuix 设计。范围：

1. 微信侧 Miuix 设计
   - 不再只是修改原生 View，而是逐步替换/重建微信的首页、通讯录、发现、我页、聊天页。
2. 消息数据层
   - 聊天页历史消息读取：只读、运行时微信对象/接口，不写数据库。
   - 之前已讨论：Android 微信本地消息库通常是加密的；聊天记录导出不是明文 SQLite。
   - 用户说实时新消息已有实现，但本仓库暂未定位到独立模块；新窗口开始前先确认其代码来源。
3. 聊天页自建消息列表
   - 历史消息 + 实时新消息接入自建消息列表。
   - Miuix 风格气泡、图片/视频/语音/表情/撤回/系统消息等类型要单独设计。
4. home / 通讯录 / 发现 / 我 各种重构
   - 页面、数据源、动画、统一视觉。
5. 维护性
   - 拆源码：建议按 `hook`、`home`、`chat`、`data/conversation`、`data/message`、`ui/miuix`、`ui/material`、`settings`、`liquid` 分包。
   - 把 150 KB 级 Hook 拆成“入口 / UI 识别 / 几何 / 数据适配 / 动画”多文件。
   - 先立 feature switch / 回退开关，避免 bug 指数级爆发时整机不可用。
   - 保留旧实现直到新实现通过回归，不要一次删除所有旧代码。

2.0.0 建议工作顺序：

1. 先冻结 1.4.0 现状并建 2.0.0 分支 / 新窗口。
2. 盘点微信对象图、消息数据接口、现有全部 hook。
3. 先拆数据层和对象适配层，再接 UI。
4. Miuix 视觉先做首页和聊天页，再做通讯录/发现/我。
5. 每步只替换一个页面/一类消息，保留旧路径回退。
6. 强制更新标记留在 release 正文最后；发布前确认旧 1.3.14 不被删除。

## 8. 新窗口首先做什么

1. 读本文件、`README.md`、`VERSION.md`、`THIRD_PARTY_NOTICES.md`。
2. 检查 `git -C C:\git\wechat_NewUI_kairu status` 和三个远端 Release，确认没有未提交/未推送改动。
3. 确认 2.0.0 新分支和 feature switch。
4. 研究微信侧消息层前，先写清“新增 hook 方案 + 风险 + 替代方案”给用户批准。
5. 源码拆分先做目录设计，不要直接大改 `HomeGlassHook` / `ChatGlassHook` 核心逻辑。

## 9. 组件许可

本项目自身使用 GPL-3.0。第三方组件及许可：

- WeKit（GPL-3.0）：<https://github.com/Ujhhgtg/WeKit>、<https://github.com/cwuom/WeKit>
- Miuix（Apache-2.0）：<https://github.com/compose-miuix-ui/miuix?utm_source>
- Material Components（Apache-2.0）：<https://github.com/material-components/material-components-android?utm_source>
- WeChat-LiquidGlass（MIT）：<https://github.com/liuran001/WeChat-LiquidGlass>
- blur-engine（Apache-2.0）：<https://github.com/MrSluffy/blur-engine>
- AndroidLiquidGlass（Apache-2.0）：<https://github.com/Kyant0/AndroidLiquidGlass>

完整声明见 `THIRD_PARTY_NOTICES.md`。
