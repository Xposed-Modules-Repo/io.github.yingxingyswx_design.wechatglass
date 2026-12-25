# 新对话交接：Miuix 重构所需的 UI 与数据层分析

> 来源：本轮聊天归档 `dsh-session-session-bfd2141a-7415-462e-bb60-58935ce8eb81.zip`，并对照当前仓库 `v1.4.4`（versionCode 144）源码与现有分析文档整理。
> 目标：给新对话做 **微信侧 Miuix 重构**，避免重复反编译和重复踩 8.0.81 的坑。
> 重要结论：当前仓库的 **Miuix 只用于模块 App 的「关于」「液态玻璃」两页**；微信侧仍是 Java + 原生 View hook / M3 自建 View，微信侧 Miuix 尚未实现。

---

## 1. 当前基线

- 版本：`1.4.4.release`，versionCode `144`。
- 作用域：`com.tencent.mm`，微信 8.0.79 / 8.0.81；8.0.81 是当前设备基线。
- 技术栈：Java Xposed 注入代码 + Kotlin Compose 模块 App；App 侧依赖 Miuix `0.9.5-rc06`、Material Components `1.14.0`、AndroidLiquidGlass `backdrop 2.0.2`。
- 微信侧现状：
  - 首页：`HomeGlassHook` + `HomeCategoryPage`（自建会话列表）+ `HomeConversationFilter`。
  - 通讯录/发现/我：`M3PageHost` 挂载 `M3ContactsPage` / `M3GridPage`（仅 `HookConfig.nativeList=false` 时显示）。
  - 聊天：`ChatGlassHook`、`ChatBubbleStyler`；防撤回 `AntiRevokeHook` / `AntiRevokeStore`。
  - 底部导航/液体玻璃：`liquidtab/`、`liquidnav/`、`liquid/`。
- App 侧现状：
  - 设置页 `SettingsActivity` 的「关于」「液态玻璃」已 Miuix Compose；
  - 「Material Design」「其他」仍是 Java 旧页面；
  - App 的 `Miuix.enabled()` / `ui_miuix` 只控制 App 设置页风格，不等于微信侧 Miuix 开关。
- 微信侧 Miuix 需要新开关/新分支；不要直接复用 `ui_miuix` 而意外改变 App 外观。

## 2. 微信 8.0.81 UI 对象图（关键锚点）

### 2.1 全局壳层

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

- 顶栏是 Activity 级、四个 tab 共用；切 tab 主要换 `CustomViewPager` 内容。
- 旧版 TopBar 分析（8.0.79）仍有参考价值：`ActionBarContainer` 同时被 `WindowDecorActionBar`、`TaskBarAnimController`、`MoreTabUI`、`HomeUI` 多套状态机改可见性；不能只做一次 `GONE`。
- `FrostedContentView` 是原生模糊容器；当前 `HomeGlassHook`/`ChatGlassHook` 的玻璃与底栏叠加仍依赖它和 `Backdrop` 采样。
- 8.0.81 聊天页可能由 `LauncherUI` 直接承载（内嵌聊天），不能只凭 `ChattingUI` 类名判断。

### 2.2 首页/会话

设备实际 8.0.81：

```text
ConversationRecyclerView
└─ adapter eu5.x
   └─ data source eu5.m
      └─ base zt5.e
         └─ item zt5.a0
```

另一套 8.0.81 构建需兼容：

```text
ConversationRecyclerView
└─ adapter oq5.v
   └─ data source oq5.l
      └─ base iq5.e
```

- 8.0.81 的主页原生列表是 `ConversationRecyclerView`，不是 8.0.79 的 `ConversationListView`。
- 自建首页列表显示时，原生列表可能被设为 `INVISIBLE` 但仍在底层绘制；玻璃采样/位置判断要保留它。
- 原生 `TaskBarContainer`（小程序面板）按行懒创建，不能提前强扫；它不是底部导航。
- 原生筛选发生在 data source 的 `g` 方法附近；不要 eager resolve 混淆请求类，可能对应 dex 未加载。
- 现有 `HomeConversationFilter` 兼容两套结构；新实现应沿用“进入对象图后校验”的方式，不要硬编码条目类名。
- 当前 MD 自建会话列表暂未转发长按原生二级菜单，这是已知限制。

### 2.3 通讯录

- 旧文档 8.0.79 的通讯录锚点 `su3.y1` / `bq5.g` **在 8.0.81 已不存在**，需要重新定位。
- 8.0.81 原生结构仍包括 `MvvmAddressUIFragment`、`WxRecyclerView`、`AlphabetScrollBar`、`AddressLiveList`。
- 当前 `M3ContactsPage` 不走原 adapter 拆数据，而用 `ConversationIndex` 只读 SQL + 原生点击转发，这是更稳的路线。
- `ConversationIndex` 读 `rcontact` / `rconversation` / `userinfo`；`rcontact` 有 `pyInitial` / `quanPin`，按原生拼音首字母分区，显示优先备注。
- 局限：`ConversationIndex.load()` 只加载一次；`refresh()` 目前只重读 `rconversation`，联系人新增/改名/备注变化不会自动刷新。
- 自己 username 可从 `userinfo`（`id=2, type=3`）取，通讯录要排除自己。
- 打开联系人资料页：`com.tencent.mm.plugin.profile.ui.ContactInfoUI`（`Contact_User` 传 username）。

### 2.4 发现 / 我

- 列表对象：`PullDownListView`；adapter：`com.tencent.mm.ui.base.preference.g0`。
- 9 个/13 个 Preference 对象：包括 `FriendSnsPreference`、`AccountInfoPreference`、`MoreTabSnsPreference`、`NormalIconPreference`、`PreferenceSmallCategory` 等；8.0.81 仍能找到。
- `getTitle()/getSummary()/getIcon()` 返回 null；标题读字段 `h`，图标读 `i`，行布局读 `F`。
- 必须跳过 `PreferenceSmallCategory`，不要把空隙当可点行。
- 点击用 `list.performItemClick(row,pos,adapter.getItemId(pos))`，不要硬编码 Intent。
- “我”页资料卡可从 index 0 的 `AccountInfoPreference` 读 username/微信号/昵称/头像；点击同样用 `performItemClick`。
- 发现/我的二级页面（朋友圈、扫一扫、钱包、设置等）保持原生，不纳入本轮 Miuix 页面替换范围。

### 2.5 聊天页

```text
ChattingUI（或 LauncherUI 内嵌聊天）
└─ ChattingUIFragment
   └─ ChattingUILayout
      ├─ 顶栏 / ActionBar
      ├─ 消息列表（ScrollControlRecyclerView / MMChattingListView）
      ├─ ChatFooter / 输入行 / EditText
      └─ 表情 / 更多面板
```

- 8.0.81 消息 item 绑定方法：`kr5.g.h(p16.s0 holder, p16.c item, int, int, boolean, List)`。
- 运行时模型字段：`nr5.d.d` → `us5.a`，再到 `us5.a.b` = `com.tencent.mm.storage.i9`；JADX 显示的 `f406478d` / `f508156b` 不是运行时字段名，必须用 `readField` 沿类层级查找并保留 fallback。
- 文本内容视图：`com.tencent.mm.ui.widget.MMNeat7extView`（继承 NeatTextView，不是普通 TextView）。
- 语音 holder：`com.tencent.mm.ui.chatting.viewitems.yq`；语音时长文本在 `R.id.bkl`，格式 `R.string.fdw = "%d\""`；语音“正文”实际是音频数据，不是文本。
- `ChattingItemContainer`（`viewitems.kh`，继承 RelativeLayout）在 8.0.81 仍存在；“bkj 是固定 XML 气泡”是 8.0.79 的旧结论，8.0.81 不能照搬。
- 消息 item/文本大量在运行时创建，静态资源 id 不稳定；必须在 bind/回收后重刷样式，不能只在首次 attach 时设置。
- 底栏：8.0.81 的 footer 高度与可见 input row 高度可能相差约 38px；玻璃底边按可见 input row 计算，不要用旧固定值。
- 输入区旧 id 失效时回退到真实 `EditText` 的父容器；不要强改 input wrapper 高度。
- 相关既有实现：`ChatGlassHook`、`ChatBubbleStyler`、`AntiRevokeHook`；防撤回独立标签逻辑可作为“原生 View 装饰”参考。

## 3. 消息数据层（8.0.81 实际对象图）

### 3.1 角色与入口

| 角色 | 8.0.81 实际类 | 说明 |
|---|---|---|
| 消息模型 | `com.tencent.mm.storage.i9` | 继承 `oz0.q3` → `tm.d8` → `el5.f0`；有 `getMsgId()`、`getType()`、`getCreateTime()` 等 |
| 消息存储 | `com.tencent.mm.storage.j9` | 日志 tag `MicroMsg.MsgInfoStorage` |
| 存储逻辑/入口 | `o61.*` | `o61.i9` 是现有 `ConversationIndex` 用的会话/联系人存储入口，**不是消息模型 `storage.i9`** |
| 实时事件 | `com.tencent.mm.autogen.events.*` / `it3.h0` | `ChatMsgNotifyEvent`、`ReceiveMsgEvent`、`DeleteMsgEvent` 等 |
| 聊天列表桥 | `com.tencent.mm.ui.chatting.adapter.k` | `MicroMsg.ChattingDataAdapterV3` |

**注意重名**：`com.tencent.mm.storage.i9` 是消息模型；`o61.i9` 是存储入口。两者不能混用。

### 3.2 读取消息

```java
Object msgStore = XposedHelpers.callMethod(o61.i9.b(), "v"); // 实际为 storage.j9
```

`j9` 主要查询：

| 方法 | 语义 |
|---|---|
| `a8(talker, limit)` | 最近 N 条，按 createTime 倒序 |
| `d3(talker, beforeTime, limit)` | 早于指定时间的 N 条，适合向上翻页 |
| `d9(talker, start, end, types, limit, asc)` | 时间区间 + 类型过滤 + 排序 |
| `G8(talker, limit)` | 最近 N 条接收消息 |
| `e8(talker, isSend, limit)` | 按收发方向取最近 N 条 |
| `S3(talker, msgSvrId)` | 按服务器 msgSvrId 查单条 |
| `O3(talker, createTime)` / `R3(talker,msgSeq)` | 按创建时间 / msgSeq 查单条 |
| `H3(talker, bizClientMsgId)` | 消息去重/回执 |
| `S9(talker)` | 会话消息数 |
| `V5(talker)` | 图片/视频/相册计数 |
| `O2(table)` | 某张消息表全量（参数是表名） |

`i9` 关键 getter：`N0()` talker、`j()` 正文、`getType()` 类型、`getMsgId()`、`G0()` msgSvrId、`E0()` msgSeq、`getCreateTime()`、`M0()` status、`C0()` isSend、`B0()` 图片路径、`T0()` 翻译、`K0()` reserved。

**类型决定正文语义**：文本 `j()` 是普通文本；图片/语音/视频/引用/小程序/系统消息是不同结构，自建 Miuix 消息列表必须按 `getType()` 分开设计，不能统一当文本。

### 3.3 实时消息

- 原生注册：`j9.q1(it3.h0 listener, Looper looper)`。
- 原生注销：`j9.qd(it3.h0 listener)`。
- 回调：`F0(it3.m0 storage, it3.l0 event)`。
- `it3.l0`：`f346259a` talker、`f346260b` = `"insert"` / `"update"` / `"delete"`、`f346261c` = `ArrayList<i9>`，另带批量计数/删除计数。
- 微信聊天适配器 `ChattingDataAdapter` 就是靠这个事件刷新；模块 **当前没有** 数据层实时监听，只有 `ChatBubbleStyler` 约 600ms、`HomeGlassHook` 约 2.5s 的 UI 轮询。
- 若 Miuix 自建消息列表需要真正的实时更新，这是首选链路；但注册自己的 `it3.h0` 属于新增消息数据监听，按规则要先给用户方案和风险并获批准。
- 注意主线程回调、按 talker 过滤、及时注销、不要持有 Activity 强引用。

### 3.4 发送消息（真实网络）

- 8.0.81 原生 UI 的文本发送主路径是：

```text
ChatFooter.O1.s
→ SendTextComponent
→ SendTextTask framework
→ jj0.c.a (SendTextLogic)
→ TextMsgFeatureService / SendTextTask
→ 本地插入 + sendNormalCgi + markMsgSuccess
```

- `jj0.c.a(String toUserName, String content, int type, int flag, Map map, String quoteField1, String quoteField2, tg6.l callback)` 可作为数据层 `sendText` 的首选入口；type 用 `o61.e2.D(talker)` 计算。
- 原生实测：`NetSceneSendMsg` 0 次，`SendTextLogic` / `SendTextTask` 正常触发；**不要**把旧的 `i81.s0 + NetSceneQueue` 当作文本发送主路径。
- `j9.Dc` / `s71.b` 只是本地写入/测试消息，不是真实发送；直接本地写入会出现“本地有、服务器无”的脏数据。
- 如果接线仍然只有原生聊天页，可临时用 `ChatFooter.O1.s(text, ...)` 桥接，但这绑定当前会话，不适合作为长期数据层 API。
- 发送属于新增消息写入/网络行为；新对话若要做，必须单独确认风险与范围。

### 3.5 删除

- 原生底层：`j9.I1(talker,msgSvrId)`（单条）；`j9.N1(talker)`（整会话）；`j9.O1(talker,time)`（按时间）；`j9.x1(table,time)`（按表/时间）。
- 上层：`o61.ba.j(talker,msgSvrId)`（单条并清理扩展/触发事件）；`o61.ba.n(talker)`（整会话）；`o61.ca` / `o61.ea`（按时间并清理 FTS）。
- `j9.rd(i9)` 是改 status 为 4，`j9.cf(talker)` 是更新未读状态，**都不是删除**。
- 没有找到按本地 `msgId` 删除单条的公开入口；现有删除维度是 msgSvrId、talker、时间。

### 3.6 防撤回实现（已有，可作例子）

- 只读入口：撤回前用 `j9.S3(talker,msgSvrId)` 读原消息。
- 拦截点：`o61.u.d`（撤回消费）before；读原消息并写模块自建 SQLite 表成功后才 `param.setResult(null)`。
- UI 绑定：`kr5.g.h` after；运行时字段 `nr5.d.d` → `us5.a.b` → `i9`。
- 自建表：`AntiRevokeStore`（`wechatglass_antirevoke.db` / `recalled_messages`），不写微信消息数据库。
- 关闭防撤回后：聊天页隐藏已保留消息并折叠占位；**不删除自建 SQLite 表**。
- 防撤回默认关闭；开启前红色风险确认；这是高风险功能，不要在新 Miuix 重构中默认启用。

## 4. 8.0.81 与旧文档的差异（新对话必看）

旧文档 `三页对象锚点.md`、`微信聊天页MD化分析.md` 主要基于 8.0.79，以下在 8.0.81 已变化：

- 通讯录旧锚点 `su3.y1` / `bq5.g` 不存在；需重新定位 8.0.81 adapter。
- 首页是 `ConversationRecyclerView`，不是 `ConversationListView`。
- 聊天 item 绑定应优先看 `kr5.g.h` 和 `ChattingItemContainer`，不要假设固定 `bkj`/`bkl`。
- 聊天页可能是 `LauncherUI` 内嵌聊天，不一定独立 `ChattingUI`。
- 8.0.81 有两套首页混淆结构（`zt5/eu5` 与 `iq5/oq5`），新代码至少两种都要考虑。
- `WeChatBlurBar` 混淆包从 8.0.79 的 `ll5.*` 变为 8.0.81 的 `bp5.*`；资源 id/类名会变，不要硬编码。
- 旧的“2 分钟本地记录未写入”结论已被真机推翻：消息落库是即时的，2 分钟是发送方撤回窗口；防撤回必须在 `o61.u.d` 覆盖原行之前取快照。

## 5. Miuix 新对话建议的落点

### 5.1 先定范围

建议把微信侧 Miuix 作为 **独立 feature switch** 和渐进替换，不直接替换现有全部页面：

1. 先做通讯录 / 发现 / 我（数据与点击转发相对清楚，风险低）。
2. 再做首页自建会话列表（需要会话数据源、过滤、未读、点击/长按）。
3. 最后做聊天页自建消息列表（消息类型多、输入区/发送/媒体最复杂）。

### 5.2 Compose 接入方式（待真机验证）

- 当前模块 App 的 Miuix 页面已经使用 `ComposeView` + `MiuixTheme`（见 `MiuixAboutView.kt` / `MiuixGlassSettingsView.kt`）。
- 微信侧可在 `M3PageHost` 的页面容器中放 `ComposeView`，保留原生列表作为数据/点击源；但需要验证：
  - WeChat Activity 的 lifecycle/saved-state owner 与 Compose 组合；
  - 与 `FrostedContentView`、原生列表 `INVISIBLE`、液体玻璃采样/模糊的层级关系；
  - 切 tab 导致页面对象重建时重新挂载。
- Miuix 组件是 Compose 组件；若只是照搬现有 Java `M3ContactsPage` / `M3GridPage` 的 View 结构，不是真正的 Miuix。建议新页面容器统一为 Compose，点击/数据仍走原生对象桥。
- 不要修改微信 `ActionBarContainer` 的全局状态机来“做标题栏”；Miuix 页面可以像现有自建页一样在页内容区覆盖/自带标题，但必须处理 `ActionBarOverlayLayout` 的 content inset。

### 5.3 数据层建议

- 先把 `ConversationIndex` 提取为可复用只读数据接口，明确联系人和会话刷新策略；Miuix 通讯录/首页都可用。
- 再建 `MessageStore`（只读）：`latest/older/msgBySvrId`，使用 `j9.a8/d3/S3`；不要读加密 SQLite。
- 若需要实时列表，再批准接入 `j9.q1(it3.h0, Looper)`；不要用 UI 轮询假装数据层实时。
- 发送先用 `jj0.c.a`；在自建聊天页真正有输入框之前，不要急着接发送。
- 防撤回已有实现，不要在新 Miuix 列表里重复造一套；若新消息列表需要显示已撤回标签，复用 `AntiRevokeStore` / 标签逻辑，但保持只读、自建表不删除。
- 先做只读；任何发送、删除、写消息、注册新 listener 都要单独审批。

### 5.4 维护性

- `HomeGlassHook`、`ChatGlassHook`、`ChatBubbleStyler`、`SettingsActivity` 已是 100KB+ 大文件；Miuix 重构应同时拆包：
  - `hook/`、`home/`、`contacts/`、`discover/`、`me/`、`chat/`、`data/`、`ui/miuix/`、`ui/material/`、`settings/`。
- 新功能先 feature switch，保留旧路径回退；不要一次删除旧实现。
- 每次成功构建仍必须自动备份到 `C:\git\wechat_NewUI_kairu`。

## 6. 风险与项目硬规则

1. 任何新增 Hook（新增 `findAndHookMethod`、扩大现有 hook 范围、hook 全局/系统类、消息/账号/DB/网络/支付）必须先明确批准；说明目标类/方法、必要性、替代方案、封号风险。
2. 不直接读写微信数据库；读取走微信原生对象/API；防撤回的只读快照写模块自建 SQLite。
3. 找实际对象，不找名字；类名/资源 id/混淆字段名只作为入口，拿到对象后用 `getAdapter()`、`getItem()`、`performItemClick()`、`instanceof` 等校验。
4. 每次 adb 操作先 `adb devices`；设备 `c412785e`，user 0 Paw / user 10 Kairu；测试版两个用户都安装。
5. 构建：`GRADLE_USER_HOME=C:\dev-dependency\gradle-home`、`JAVA_HOME=C:\dev-dependency\jdk-17`，命令 `.\gradlew.bat --offline --no-daemon :app:assembleRelease`；源码包 `:app:sourceZip`。
6. 诊断优先日志和对象状态；不要依赖截图猜测。
7. 不改支付/账号/网络；除非新需求明确批准。

## 7. 必读文件

- `HANDOFF.md`：当前架构、8.0.81 绘制结构、风险、2.0.0 方向。
- `docs/微信8.0.81消息数据层调查.md`：消息模型/存储/读取/实时/写入删除/防撤回详细 API。
- `docs/微信TopBar与UI架构总报告.md`：旧 8.0.79 TopBar 状态机（仍有参考价值）。
- `docs/三页对象锚点.md`：通讯录/发现/我的对象锚点与点击转发（注意 8.0.81 差异）。
- `docs/微信聊天页MD化分析.md`：聊天页 MD 化路线（旧 8.0.79 结论，8.0.81 需按新绑定复核）。
- `docs/M3E设计规范.md`：现有 M3E 视觉 token（Miuix 可参照布局/圆角/间距，但颜色/控件按 Miuix）。
- `README.md` / `VERSION.md`：当前版本与功能说明。

## 8. 可以直接贴到新对话的开场提示词

```text
我在做微信NewUI 2.0.0 的微信侧 Miuix 重构，基线是 v1.4.4（versionCode 144），项目在 C:\codes\projects\wechat_NewUI_kairu。

请先读 docs/Miuix_UI与数据层交接.md、HANDOFF.md、docs/微信8.0.81消息数据层调查.md，再开始。不要重复反编译/重复调查已经确认的 8.0.81 对象图。

范围：先做通讯录/发现/我，再做首页自建会话列表，最后做聊天页；保留现有 Material/原生路径和 feature switch，不强删旧实现。
要求：
- Miuix 是 Compose，微信侧页面容器用 ComposeView + MiuixTheme；数据/点击优先复用原生对象桥（ConversationIndex、原生 adapter/Preference、performItemClick）。
- 微信侧 Miuix 使用独立开关，不复用 App 的 ui_miuix。
- 任何新增 Hook、消息发送/删除/写入/实时监听先给方案和风险，等我批准。
- 不要直接读写微信 SQLite；防撤回只写模块自建 SQLite。
- 每次构建成功自动备份到 C:\git\wechat_NewUI_kairu。
- 先给实施方案和改动范围，不要先大改 HomeGlassHook/ChatGlassHook。
```
