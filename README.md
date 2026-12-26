# 微信NewUI（io.github.yingxingyswx_design.wechatglass）

给微信 8.0.79 / 8.0.81 换上 **Material 3 Expressive 界面**与**液态玻璃**：
通讯录 / 发现 / 我 三页完全自建，首页与聊天页是 GPU 实时模糊的玻璃。

> 仅用于学习交流。修改微信界面及使用防撤回存在**封号风险**，请自行评估、自行承担。
> 模块以界面改造为主；防撤回功能会读取微信本地消息并写入模块自建表，不直接修改微信消息数据库。

## 美化了什么

- **首页顶栏**：微信原生标题栏换成悬浮液态玻璃胶囊（扫一扫 / 搜索 / 加号），
  暗夜模式自动切换深色玻璃。
- **首页会话分组（默认关闭）**：在「其他」页开启后，顶栏左侧出现「好友 / 群聊 / 微信」切换，选中态绿色胶囊，带弹簧动画与长按拖拽；默认关闭时使用微信原生不分组列表。
- **首页会话列表**：可选 M3E 自建列表，默认按微信原生顺序平铺显示；可选手动开启
  好友 / 群聊 / 微信分组。含头像、时间排序、消息类型预览与实时未读角标；
  长按转发微信原生会话菜单（不写数据库）。
- **通讯录页**：自建单列 + A–Z 分区 + 右侧字母索引，点按进入微信原生资料页。
- **发现页**：2 列卡片网格，条目与图标全部取自微信对象；微信「发现页管理」里
  开启/关闭的入口会实时反映。
- **我页**：资料卡（头像形状跟随「圆形头像」开关）+ 2 列入口卡片 + 余额卡片。
- **聊天页**：顶栏胶囊、表情面板与「+」面板同样玻璃化；消息气泡按 M3 重绘，
  时间标签显示在气泡下方。
- **防撤回（预览，默认关闭）**：在「其他」页开启并确认红色风险警告后，
  被撤回消息保留原气泡，内容透明度 50%，气泡外侧按接收方方向显示红色独立标签
  「（已撤回）」；只读取微信本地消息并写入模块自建表。
- **底部导航**：整合 [WeChat-LiquidGlass](https://github.com/liuran001/WeChat-LiquidGlass)（MIT）
  的液态玻璃底栏、水滴选中态与拖拽/弹簧动效；只作用于微信，QQ 不受影响。

## 设计规范

完整的 Material 3 Expressive 规范、颜色/排版/形状/动效 token、四个主页面的布局蓝图与
分轮验收标准见 [docs/M3E设计规范.md](docs/M3E设计规范.md)。

## 环境

- Android 12+（玻璃依赖 `RenderEffect`，更低版本自动退回普通背景）
- LSPosed（Zygisk / Riru 均可）
- 微信 `com.tencent.mm` 8.0.79 / 8.0.81
- 同时安装本模块 App 用于配置（开关、强制停止/打开微信）
- 模块 App 需要获得 **Root 权限**；在 LSPosed 中启用本模块并勾选微信作用域

## 使用

1. 安装 APK，在 LSPosed 中启用模块并勾选微信；
2. 强制停止微信后重新打开；
3. 打开模块 App 按需开启「液态玻璃」与「Material Design」；
4. 首页顶栏出现三段切换器、底部出现玻璃导航即生效。

## 配置项

- **运行状态**：App 顶部显示 Root、LSPosed 是否已注入微信、原模块是否仍勾选微信。
- **开启液态玻璃**：总开关。
- **聊天页液态玻璃背景壁纸**：已自动跟随微信聊天背景，手动选择按钮保留但**已停用**。
- **开启 Material Design（实验）**：接管通讯录 / 发现 / 我 三页与首页会话列表；
  关闭则保持微信原生界面（更稳定）。
- **开启会话（好友、群聊）分组**：默认关闭，使用微信原生不分组列表；开启后按好友 / 群聊 / 微信分类，需要重启微信。
- **开启圆形头像 / 媒体和表情包使用消息气泡 / 每条消息显示时间**：均依赖 Material Design。
- **开启余额卡片显示**：依赖 Material Design；被动采样，开启前有红色二次确认。
- **启用防撤回（默认关闭）**：在「其他」页开启，开启前显示红色风险警告。只读取微信本地消息并写入模块自建 SQLite 表，不直接修改微信消息数据库；消息保留原气泡，内容透明度 50%，气泡外侧按接收方方向显示红色独立标签「（已撤回）」。关闭后已保留的撤回消息会从聊天页隐藏并折叠占位，自建表不删除。当前主要适配微信 8.0.81，未长时间测试确认几乎不封号。
- **强制停止微信 / 打开微信**：改完配置后快速重启微信。
- **冲突检测**：检测已安装的 `WeChat-LiquidGlass`；有 root 时只移除它的微信作用域，
  保留 QQ 等其它作用域；没有 root 时只提示，不全局停用。

## 调试与日志

- 关于页 → 调试功能，分为「微信调试」和「模块App调试」两个独立页面。
- 微信调试模式会自动开启微信内部全量日志；需要重启微信才能完整生效。
- 日志保存到公共 Download 目录，文件名为
  `wechat_微信版本_年月日时分秒_时长s.log` 和
  `newUI_模块版本_年月日时分秒_时长s.log`，文件头包含手机系统、ROM 与 Android 版本信息。
- 支持通过 Android 文件选择器或「最新日志」选择日志，并发送到 QQ 群、Telegram 群或邮箱。
- 详细设计见 [docs/调试微信与分析日志技术文档.md](docs/调试微信与分析日志技术文档.md)。

### ADB / PC 调试 CLI

调试功能里有两个**默认关闭**的开关：

- 微信调试页 →「微信调试CLI接口」，需要先开启「启用微信调试模式」；
- 模块 App 调试页 →「模块CLI调试接口」，需要先开启「启用模块调试」。

CLI 使用导出广播接收器，并要求发送方持有 `android.permission.DUMP`，
因此只有 `adb shell` / root / 系统可以调用，普通 App 不能调用。命令格式：

```powershell
adb shell am broadcast --user 0 `
  -a com.wechatglass.cli.WECHAT `
  -p io.github.yingxingyswx_design.wechatglass `
  --es cmd status

adb shell am broadcast --user 0 `
  -a com.wechatglass.cli.MODULE `
  -p io.github.yingxingyswx_design.wechatglass `
  --es cmd status
```

结果会在 `am broadcast` 的 `Broadcast completed: result=..., data="..."` 中返回，
同时写入 logcat 标签 `WeChatGlassCLI`。

**微信调试 CLI 命令：**

```text
status
ping
capture [5..100]        # 先强制停止并重新打开微信，再采集微信日志
capture-now [5..100]    # 不重启微信，直接采集当前日志
dump                    # 发送界面/对象日志请求；是否包含正文跟随当前设置
help
```

**模块 App CLI 命令：**

```text
status
ping
capture [5..100]        # 采集模块 App 自身日志
verbose on|off          # 切换模块详细日志
help
```

`capture` 返回的是将要生成的日志文件路径；采集完成后文件位于公共 Download 目录。

## 构建

推荐 Gradle（Android Studio 可直接打开本工程）：

```powershell
.\gradlew.bat :app:assembleRelease
```

- AGP 9.4.1 / Gradle 9.8.2，JDK 17，compileSdk 36 / minSdk 24 / targetSdk 34；
- `local.properties` 指向本机 Android SDK（已在 `.gitignore` 中）；
- 编译成功后自动执行 `publish.ps1`，把源码提交并快照到备份仓库；
- 产物：`out/wechat-glass-<version>.apk` 与 `out/wechat-glass-<version>-source.zip`。

旧的 `build.ps1`（aapt2 + javac + d8 + zipalign + apksigner）保留作离线回退，
同样会在成功后自动备份：

```powershell
.\build.ps1 -DebugSigning
```

## 组件贡献者

| 组件 | 作者 / 组织 | 仓库 | 许可 |
|---|---|---|---|
| WeKit | Ujhhgtg | <https://github.com/Ujhhgtg/WeKit> | GPL-3.0 |
| WeKit | cwuom | <https://github.com/cwuom/WeKit> | GPL-3.0 |
| Miuix | compose-miuix-ui / YuKongA | <https://github.com/compose-miuix-ui/miuix?utm_source> | Apache-2.0 |
| Material Components | Google / material-components | <https://github.com/material-components/material-components-android?utm_source> | Apache-2.0 |
| WeChat-LiquidGlass | baka / liuran001 | <https://github.com/liuran001/WeChat-LiquidGlass> | MIT |
| blur-engine | MrSluffy | <https://github.com/MrSluffy/blur-engine> | Apache-2.0 |
| AndroidLiquidGlass | Kyant | <https://github.com/Kyant0/AndroidLiquidGlass> | Apache-2.0 |

第三方组件的完整许可与版权声明见
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。

特别感谢 [WeKit（维护版）](https://github.com/Ujhhgtg/WeKit) 与 [WeKit（上游原版）](https://github.com/cwuom/WeKit) 提供的消息数据层、实时监听与原生发送/删除参考实现。

## 开源协议

本项目使用 [GNU General Public License v3.0](LICENSE)（GPL-3.0）。

## 已知问题

- 从「服务」等原生页面返回后，首页可能掉回微信原生列表。
- 群聊仍有少量成员昵称被套上消息气泡。
- 底栏的 AGSL 高光在微信 `BlurView` 的软件采样路径下会自动跳过（否则 `RuntimeShader` 会抛
  `Software rendering doesn't support RuntimeShader`），因此部分截图里材质会偏平；这是有意的安全降级。
- 微信升级后混淆名或界面结构变化时可能失效。
- 防撤回为预览功能，当前主要适配微信 8.0.81；未长时间测试确认几乎不封号，请自行评估账号风险。
- Material Design 自建会话列表暂未转发长按原生会话二级菜单。
