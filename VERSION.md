# 微信NewUI v1.4.6

- versionCode：`146`
- versionName：`1.4.6`
- Release tag：`v1.4.6`（个人原仓 / 个人镜像）；`146-1.4.6`（Xposed 模块仓）
- 更新属性：**不可跳过更新**
- APK：`wechat-glass-1.4.6.apk`
- 源码：`wechat-glass-1.4.6-source.zip`
- 作用域：仅 `com.tencent.mm`（微信）
- 发布形态：**正式版**

## 1.4.6 变更

修复了大量bug并增加了调试功能CLI模式

此次更新不可跳过

# 微信NewUI v1.4.6.b4

- versionCode：`146`
- versionName：`1.4.6.b4`
- Release tag：未发布（本地测试版，不发布 release）
- 更新属性：本地测试
- APK：`wechat-glass-1.4.6.b4.apk`
- 源码：`wechat-glass-1.4.6.b4-source.zip`
- 作用域：仅 `com.tencent.mm`（微信）
- 发布形态：**本地 Beta 测试版**（未发布）

## 1.4.6.b4 变更

- 修复 Material Design 模式下「我 → 服务 → 返回」后落到原生聊天页的问题：微信返回时不仅调用底栏 `setTo(0)`，还可能单独调用 Pager `setCurrentItem(0)`；现在在已有 Pager 拦截中同步保留原 Tab，避免底栏和 Pager 分裂。
- `HomeGlassHook` 在 Tab 已更新但 Pager 尚未跟上时延后重同步，不再让 Pager 的旧强信号立即覆盖底栏；恢复任务会校验并纠正 `getCurrentItem()`，日志输出 `MD pager fix`。
- `M3PageHost` 支持 Pager 引用重建、挂载完整性和附着状态校验，移除重复重试链；增加 `MD_MOUNT` / `MD pager rebind` / `MD resync` 诊断日志。
- 保留 b3 的事件驱动兜底、语音气泡、群聊发送者昵称和原生媒体误判修复。
- 未新增 Xposed Hook；继续使用已有 `LauncherUIBottomTabView.setTo` 和 Pager `setCurrentItem` 拦截。

# 微信NewUI v1.4.6.b3

- versionCode：`146`
- versionName：`1.4.6.b3`
- Release tag：未发布（本地测试版，不发布 release）
- 更新属性：本地测试
- APK：`wechat-glass-1.4.6.b3.apk`
- 源码：`wechat-glass-1.4.6.b3-source.zip`
- 作用域：仅 `com.tencent.mm`（微信）
- 发布形态：**本地 Beta 测试版**（未发布）

## 1.4.6.b3 变更

- 事件驱动兜底明确为 3000ms，并把兜底改成当前已 attach 行的强制全量重刷；修复列表发现依赖编译期 `RecyclerView` 类型、在 Tinker ClassLoader 下 `instanceof` 静默失败导致兜底不执行的问题。列表改为通用 `ViewGroup` 发现和处理。
- 增加预绑定缓冲区：未 attach 的绑定行进入 `pendingRows`，`OnPreDraw` 前提升并刷新；通过微信自身 ClassLoader 反射注册 attach / scroll 监听，滚动时保留上下 ±2 行缓冲。
- 事件链路增加 `enqueued/forced/soft/bind/consumed/failed/dropped/pending/attach/scroll/resyncs` 计数，verbose 或 debug 模式下每 3 秒输出摘要；`styleItem` 异常不再吞掉。
- 群聊气泡修复：按 `R.id.brc` 识别发送者昵称，`containsSenderName()` 改为递归检查；清理昵称自身及昵称外层容器上被误套的旧气泡并恢复原生状态。
- 群聊文本误判修复：排除头像同尺寸宿主子树内除头像外的伴随 `ImageView`，并排除 `MMNeat7extView` / `NeatTextView` / `X2CTextView` / `MMTextView` 等文本型 View，避免长文本行被误判为媒体。
- 语音消息修复：按反编译布局 `vv` / `xe` 中确认的 `R.id.brp` 识别语音气泡，即使带实时转写、播放中或原生 9-patch 已被清理也能定位；语音气泡与转写文本都套玻璃。
- 大量 CB 诊断日志和 ChatGlassHook 布局 dump 改为模块 verbose 才输出，减少正常使用时的日志开销。

# 微信NewUI v1.4.6.beta2

- versionCode：`146`
- versionName：`1.4.6.beta2`
- Release tag：未发布（本地测试版，不发布 release）
- 更新属性：本地测试
- APK：`wechat-glass-1.4.6.beta2.apk`
- 源码：`wechat-glass-1.4.6.beta2-source.zip`
- 作用域：仅 `com.tencent.mm`（微信）
- 发布形态：**本地 Beta 测试版**（未发布）

## 1.4.6.beta2 变更

- 聊天页气泡与玻璃刷新改为事件驱动：去掉 600ms 可见行轮询和 16ms 玻璃刷新循环；行绑定、RecyclerView 滚动/子视图进出、布局变化触发刷新，`OnPreDraw` 每帧前统一处理，可见范围上下 ±2 行缓冲；保留 5000ms 兜底轮询。
- 增加配置快照缓存和样式签名缓存，减少逐行读取配置和重复样式计算。
- 语音消息修复：正常语音消息套上液态玻璃气泡；带转文字语音去掉原生语音气泡及转文字原生绿色气泡；播放动画视图 `AnimImageView` 的原生 9-patch 背景在绘制前清理，避免播放瞬间闪烁；撤回标签移到液态玻璃外。
- 防撤回保留的撤回消息正常显示：修复自定义文本 View（`NeatTextView`/`MMNeat7extView`）被误判为空内容导致整行隐藏的问题。
- `ChatGlassHook` 去掉 600ms tick、250ms pill loop、150ms install 重试、1000ms/800ms footer 延时，改为布局/滚动事件驱动 + 5000ms 兜底。

# 微信NewUI v1.4.6beta

- versionCode：`146`
- versionName：`1.4.6beta`
- Release tag：未发布（本地测试版，不发布 release）
- 更新属性：本地测试
- APK：`wechat-glass-1.4.6beta.apk`
- 源码：`wechat-glass-1.4.6beta-source.zip`
- 作用域：仅 `com.tencent.mm`（微信）
- 发布形态：**本地 Beta 测试版**（未发布）

## 1.4.6beta 变更（进行中）

- 保留 1.4.5 之后的本地改动（防撤回 / 语音气泡等仍在处理），仅提升版本标记为 `1.4.6beta` / versionCode `146`，用于本地测试包。

# 微信NewUI v1.4.5

- versionCode：`145`
- versionName：`1.4.5.release`
- Release tag：`v1.4.5`（个人原仓 / 个人镜像）；`145-1.4.5.release`（Xposed 模块仓）
- 更新属性：**可跳过更新**
- APK：`wechat-glass-1.4.5.apk`
- 源码：`wechat-glass-1.4.5-source.zip`
- 作用域：仅 `com.tencent.mm`（微信）
- 发布形态：**正式版**

## 1.4.5 变更

- 增加了日志采集功能，更方便与开发者沟通与修复bug

# 微信NewUI v1.4.4

- versionCode：`144`
- versionName：`1.4.4.release`
- Release tag：`v1.4.4`（个人原仓 / 个人镜像）；`144-1.4.4.release`（Xposed 模块仓）
- 更新属性：**可跳过更新**
- APK：`wechat-glass-1.4.4.apk`
- 源码：`wechat-glass-1.4.4-source.zip`
- 作用域：仅 `com.tencent.mm`（微信）
- 发布形态：**正式版**

## 1.4.4 变更

- 防撤回关闭后，聊天页里已保留的撤回消息会隐藏并折叠占位；模块自建 SQLite 表不删除，重新开启后恢复显示。
- 修复聊天页使用自定义壁纸时，底部渐进模糊在首页/聊天页同属 LauncherUI 的 8.0.81 内嵌聊天场景下回正默认壁纸的问题。
- 会话分组开关改为「开启会话（好友、群聊）分组」，默认关闭；关闭时使用微信原生不分组列表，开启后按好友 / 群聊 / 微信分类；MD 自建列表保留「置顶 / 未置顶」小节。
- 注入检测改为启动期由注入代码注册配置/状态接收器，并主动发送状态；App 推送配置后读取微信侧实际配置刷新界面，修复微信正在使用却误报未注入的问题。
- 关于页「提交 Bug」入口改为 Xposed 模块仓的 GitHub Issues。
- 防撤回风险说明沿用：增加了防撤回功能，本地自建，未长时间测试确认几乎不封号。

# 微信NewUI v1.4.3-pre

- versionCode：`143`
- versionName：`1.4.3-pre`
- Release tag：`v1.4.3-pre`（个人原仓 / 个人镜像）；`143-1.4.3-pre`（Xposed 模块仓）
- 更新属性：**可跳过更新**
- APK：`wechat-glass-1.4.3-pre.apk`
- 源码：`wechat-glass-1.4.3-pre-source.zip`
- 作用域：仅 `com.tencent.mm`（微信）
- 发布形态：**Pre-Release**（预览版，非稳定版）

## 1.4.3-pre 变更

- 增加了防撤回功能，本地自建，未长时间测试确认几乎不封号
- 防撤回默认关闭，在 App「其他」页开启；开启前会显示红色警告确认。
- 消息气泡保留原样式，内容整体透明度降为 50%；文本、语音、图片等所有消息都在气泡外侧按接收方方向显示红色独立标签「（已撤回）」，标签同样为 50% 透明度。
- 防撤回只读取微信本地消息并写入模块自建 SQLite 表，不直接修改微信消息数据库。
- 保持旧版 1.3.14 / 1.4.0 / 1.4.1 / 1.4.2 Release 不删除。

# 微信NewUI v1.4.2

- versionCode：`142`
- versionName：`1.4.2.release`
- Release tag：`v1.4.2`
- 更新属性：**可跳过更新**
- APK：`wechat-glass-1.4.2.apk`
- 源码：`wechat-glass-1.4.2-source.zip`
- 作用域：仅 `com.tencent.mm`（微信）

## 1.4.2 变更

- 项目开源协议由 Apache-2.0 改为 GPL-3.0。
- 关于页组件贡献者新增 WeKit（`https://github.com/Ujhhgtg/WeKit` 与 `https://github.com/cwuom/WeKit` 两个版本），组件贡献者头像统一圆形裁剪。
- 保持旧版 1.3.14 / 1.4.0 / 1.4.1 Release 不删除。

# 微信NewUI v1.4.1

- versionCode：`141`
- versionName：`1.4.1.release`
- Release tag：`v1.4.1`
- APK：`wechat-glass-1.4.1.apk`
- 源码：`wechat-glass-1.4.1-source.zip`
- 作用域：仅 `com.tencent.mm`（微信）

## 1.4.1 变更

- 修复强制更新弹窗内容过长时底部按钮不可见、无法滚动的问题。
- 开启 Miuix 设计后，强制更新、警告、彩蛋弹窗全部使用 Miuix 风格。
- 关于页更新卡片新增「检查更新」按钮，结果用 Android Toast 提示。
- 「下载最新包」改为用系统 Intent 交给默认浏览器下载 APK。
- 保持旧版 1.3.14 / 1.4.0 Release 不删除。

# 微信NewUI v1.4.0

- versionCode：`140`
- versionName：`1.4.0.release`
- Release tag：`v1.4.0`
- APK：`wechat-glass-1.4.0.apk`
- 源码：`wechat-glass-1.4.0-source.zip`
- 作用域：仅 `com.tencent.mm`（微信）

## 1.4.0 变更

- App 接入 Miuix 0.9.5-rc06：关于页、液态玻璃设置页改为 Miuix Compose。
- 关于页组件致谢与链接更新：miuix、material-components、WeChat-LiquidGlass、blur-engine、Android Liquid Glass。
- Material 模式接入 Material Components 1.14.0，使用 Material 3 Expressive 主题、动画开关/滑块/按钮。
- 新增「统一分组会话列表」原生支持，移到「其他」页并提示需要重启微信。
- 修复原生选择器显示时机、宽度、状态栏颜色、冷启动高度、消息气泡分组与约束等问题。
- 组件贡献者头像与致谢、GitHub 所属名等同步更新。

# 微信NewUI v1.3.14

- versionCode：`22`
- versionName：`1.3.14.release`
- Release tag：`22-1.3.14.release`
- APK：`wechat-glass-1.3.14.apk`
- 源码：`wechat-glass-1.3.14-source.zip`
- 作用域：仅 `com.tencent.mm`（微信）

## 1.3.14 变更

- App 界面翻新为 Miuix 设计并作为默认风格，关于页可切换回 Material 3 Expressive。
- 新增悬浮液态玻璃导航栏，包含设置 / 关于两个页面、选中指示动画和页面切换动画。
- 新增关于页：应用信息、外观切换，以及主要维护者、开发贡献者、组件贡献者名单；贡献者头像为圆形，相关条目可点击跳转 GitHub。
- 设置页按分组拆分为独立卡片，放大卡片留白；红字提示移至关于页。
- 玻璃参数滑块、开关和导航图标跟随风格配色，导航选中图标改为黑色 / 深色。
- 更换 App 图标为白色猫头黑底，并支持 Android 13+ 主题图标（Monochrome）。
- 统一 Project README 中的 Material 3 Expressive 命名。

# 微信NewUI v1.3.13

- versionCode：`21`
- versionName：`1.3.13.release`
- Release tag：`21-1.3.13.release`
- APK：`wechat-glass-1.3.13.apk`
- 源码：`wechat-glass-1.3.13-source.zip`
- 作用域：仅 `com.tencent.mm`（微信）

## 1.3.13 变更

- 底栏服务入口改为 Material 钱包图标，点击直接打开微信「服务」页；顶部右上角原生加号保持不变。
- 打开服务页前记录来源 tab，返回后恢复原 tab，不再强制停留在「我」页。
- 「我」页个人资料卡和余额卡增加左右 16dp 边距。
- MD 通讯录页使用真实状态栏 inset，列表内容位于标题下方。
- 修复 8.0.81 置顶笔记入口：TaskBar 行改为按需扫描，点击时先触发原生下拉再打开置顶笔记。

# 微信NewUI v1.3.12

- versionCode：`20`
- versionName：`1.3.12.release`
- Release tag：`20-1.3.12.release`
- APK：`wechat-glass-1.3.12.apk`
- 源码：`wechat-glass-1.3.12-source.zip`
- 作用域：仅 `com.tencent.mm`（微信）

## 1.3.12 变更

- 增加了渐进模糊和导航栏加号。

# 微信NewUI v1.3.11

- versionCode：`19`
- versionName：`1.3.11.release`
- Release tag：`19-1.3.11.release`
- APK：`wechat-glass-1.3.11.apk`
- 源码：`wechat-glass-1.3.11-source.zip`
- 作用域：仅 `com.tencent.mm`（微信）

## 1.3.11 变更

### 修复

- **莫奈取色默认值不一致**：GUI 中「莫奈取色」默认关闭，但底层 `M3ColorScheme`
  的默认值仍是开启，导致关闭状态下仍使用系统动态色。现在底层默认也改为关闭，
  未设置时回落到微信绿主题色 `#07C160`。
- **消息气泡玻璃染色色板位置与开关**：色板行移到「液态玻璃消息气泡玻璃染色」
  正下方；染色关闭时色板变灰并禁止点击。
- **弹窗改为 M3E**：余额警告、检查更新等弹窗不再使用系统 `AlertDialog`，
  改为按 Material 3 Expressive 规范手绘的 28dp 圆角、`surfaceContainerHigh`
  容器、6dp elevation、`headlineSmall`/`bodyMedium`/`labelLarge` 文本样式弹窗。

# 微信NewUI v1.3.10

- versionCode：`18`
- versionName：`1.3.10.release`
- Release tag：`18-1.3.10.release`
- APK：`wechat-glass-1.3.10.apk`
- 源码：`wechat-glass-1.3.10-source.zip`
- 作用域：仅 `com.tencent.mm`（微信）

## 1.3.10 变更

### 修复

- **微信 Tinker 热修复导致全部 Hook 失效**：微信应用热修复后会用新的
  `DelegateLastClassLoader` 替换 `LoadedApk.mClassLoader`，之前装在旧
  classloader 上的 `LauncherUI` / `ChattingUI` 等 Hook 全部命中失败。现在模块
  启动后会监听 `LoadedApk.getClassLoader()`，发现 classloader 被替换后用新
  classloader 重新安装全部 Hook。
- 不新增任何 Hook 点，只重复安装现有 Hook；旧版 8.0.79 / 8.0.81 兼容逻辑不变。

# 微信NewUI v1.3.9

- versionCode：`17`
- versionName：`1.3.9.release`
- Release tag：`17-1.3.9.release`
- APK：`wechat-glass-1.3.9.apk`
- 源码：`wechat-glass-1.3.9-source.zip`
- 作用域：仅 `com.tencent.mm`（微信）

## 1.3.9 变更

### 微信 8.0.81 适配

- **资源 id 整体偏移**：聊天页 ActionBar、标题、菜单、ChatFooter、输入框等 id 改为
  运行时按资源名解析（`Ui.wechatId`），同时保留 8.0.79 的旧数值回退。
- **存储入口变化**：`ConversationIndex` 先按对象结构验证 `o61.i9` 的新存储入口
  （`.r()` / `.s()` / 数据库字段），失败才回退 8.0.79 的 `l51.i9`；数据库原始查询
  自动选择新 `C(String, String[])` 或旧 `A(String, Object[])`。
- **首页会话列表改为 RecyclerView**：识别 `ConversationRecyclerView`，自建 M3 首页、
  顶栏背景和分组入口都可在新列表上挂载；旧 `ConversationListView` 路径保持。
- **顶栏搜索/更多入口**：不再依赖会重新洗牌的右侧按钮组 id，改为在 Toolbar 里按
  结构寻找两个可点击图片按钮；图标在首次布局后再复制，避免出现空胶囊。
- **聊天页右上角“更多”**：按 44dp 圆形胶囊并居中到原生按钮，修复按钮过长。
- **Blur 控制器包名变化**：`ll5.*`（8.0.79）/ `bp5.*`（8.0.81）按完整类结构探测，
  探测失败不会误用同名无关类。
- **EdgeToEdgeWrapperLayout**：改用公开的 `getStatusBarStrategy` /
  `setStatusBarStrategy(ALWAYS_HIDE)`，兼容旧版字段回退。
- **聊天输入框**：输入框高度改由 `EditText` 的 `minHeight/padding` 驱动，不再强制
  改内层容器高度；多行时保持胶囊圆角半径，玻璃覆盖层随输入栏尺寸同步更新。

### 1.3.8 修复

- 输入框玻璃采集源改为 `ChattingContent`（壁纸 + 消息列表）。
- 壁纸缓存按位图对象/纯色变化节流刷新。

### 1.3.7 修复

- 聊天页手势条透明、输入栏按导航 inset 上抬。
- 修复聊天页反复横跳、AOSP 顶栏压进状态栏、顶栏玻璃比图标低一个 bar 高度。
- GUI 新增“去掉消息气泡描边”。

### 已知问题

- 首次进入聊天时输入框内层染色与多行圆角仍在打磨。
- WeChat 8.0.81 首页原生列表的 RecyclerView 适配器过滤（非 M3 自建页模式）尚未重写。

## 1.3.6 及更早

见 git 历史与各版本 Release note。
