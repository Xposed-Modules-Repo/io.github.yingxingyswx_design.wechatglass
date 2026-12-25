# 微信NewUI 1.4.5 交接文档（HANDOFF）

> 更新于 2026-12-25。当前 **v1.4.5 正式版**；下一大版本目标为 **2.0.0**。
> 新窗口先读本文件、`VERSION.md`、`README.md`、`THIRD_PARTY_NOTICES.md`，再动代码。

## 0. 一句话现状

微信 8.0.79 / 8.0.81 LSPosed 模块，**v1.4.5 正式版**。App 侧已接入 Miuix 0.9.5-rc06 和 Material Components 1.14.0：Miuix 模式的关于页、液态玻璃设置页已改成 Miuix Compose；Material 模式已换成 Material 3 Expressive 主题和动画控件。微信侧保留 8.0.79 / 8.0.81 兼容实现，并新增默认关闭的本地自建防撤回；v1.4.5 新增日志采集与发送调试功能；2.0.0 准备继续做 Miuix 设计、自建消息列表、home / 通讯录 / 发现 / 我 页面重构和源码拆分。

## 1. 当前版本与仓库

- versionCode：`145`
- versionName：`1.4.5.release`
- 发布形态：正式版（可跳过更新）
- 本地产物：
  - `out/wechat-glass-1.4.5.apk`
  - `out/wechat-glass-1.4.5-source.zip`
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

### 1.4.5 Release 状态

- 个人原仓库：`v1.4.5`，APK + 源码包
- 个人镜像仓库：`v1.4.5`，APK
- Xposed 仓库：`145-1.4.5.release`，APK
  - 这是 Xposed 仓按 `versionCode-versionName` 规范生成的标签
  - 发布形态为正式版，更新属性为 **可跳过更新**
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
  - 强制标记：Release 正文包含 `此更新不可跳过`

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
  - Release 正文末尾必须带 `此更新不可跳过`
- 下载改为 release APK 直链、公共下载目录、浏览器下载页。
- 项目路径迁移到 `C:\codes\projects\wechat_NewUI_kairu`；备份仓迁移到 `C:\git\wechat_NewUI_kairu`。

## 6. 已知问题 / 注意点

- Miuix 重构只是第一阶段，Material Design / 其他页和底部导航还未切 Miuix。
- Xposed 仓的最新 1.4.5 Release 标签为 `145-1.4.5.release`，个人原 / 个人镜像为 `v1.4.5`。
- 旧版 Release 三仓都保留，不要删。
- Miuix 模式目前是 Compose，Material 模式是 Java View；同一设置控件同时存在两套实现，后续需要统一/拆分。
- `HomeGlassHook`、`ChatGlassHook`、`ChatBubbleStyler`、`SettingsActivity` 都是超大文件，2.0.0 必须拆。
- 微信 8.0.81 有两套混淆结构，必须保持兼容：
  - 设备实际 `zt5.e` / `eu5.m` / `eu5.x`
  - 另一套 `iq5.e` / `oq5.l` / `oq5.v`
- 会话分组默认关闭；开启后需要重启微信才能稳定显示分类。统一列表 / 不分组是默认路径。
- 未完全解决/需要继续验证的旧问题：
  - 从「服务」等原生页面返回首页有时掉回微信原生列表
  - 群聊少量成员昵称可能被套上消息气泡
  - 底栏 AGSL 高光在软件采样路径会被安全跳过
  - 微信升级后混淆名/结构变化可能整体失效
- 更新器目前根据 Release 标签中的数字解析版本；`145-1.4.5.release` 会被解析为 `145`，和当前 versionCode 145 对齐。稳定版更新检查读取 `releases/latest`。
- 防撤回为预览功能，未长时间测试确认几乎不封号；默认关闭，开启前必须确认红色警告。
- 关闭防撤回后，聊天页里已保留的撤回消息会隐藏并折叠占位，模块自建 SQLite 表不删除；重新开启后恢复显示。
- MD 自建会话列表暂未转发长按原生会话二级菜单。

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
