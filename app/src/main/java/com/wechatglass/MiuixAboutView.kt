package com.wechatglass

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.widget.FrameLayout
import android.view.ViewGroup
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.darkColorScheme
import top.yukonga.miuix.kmp.theme.lightColorScheme
import io.github.yingxingyswx_design.wechatglass.R

class MiuixAboutView(
    context: Context,
    private val version: String,
) : FrameLayout(context) {

    init {
        val compose = ComposeView(context)
        addView(compose, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        ))
        compose.setContent {
            val colors = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
            MiuixTheme(colors = colors) {
                MiuixAboutPage(version = version)
            }
        }
    }
}

@Composable
private fun MiuixAboutPage(version: String) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val activity = context.findActivity()
    val scrollBehavior = MiuixScrollBehavior()
    val prefs = remember(context) {
        context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    }
    var miuixEnabled by remember {
        mutableStateOf(Miuix.enabled(context))
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = "关于",
                expandable = false,
                scrollBehavior = scrollBehavior,
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = innerPadding.calculateTopPadding() + 8.dp,
                bottom = 132.dp,
            ),
        ) {
            item {
                Card(insideMargin = PaddingValues(16.dp)) {
                    Text(
                        text = "微信NewUI",
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        color = MiuixTheme.colorScheme.onBackground,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = version,
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onBackgroundVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "给微信换上 Material 3 Expressive 界面与液态玻璃的 LSPosed 模块。\n"
                            + "仅用于学习交流，修改微信界面存在封号风险。",
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        color = MiuixTheme.colorScheme.onBackgroundVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "本模块造成的任何后果，本模块开发者概不负责。\n"
                            + "部分选项需要重启微信",
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = MiuixTheme.colorScheme.error,
                    )
                }
            }

            item { SmallTitle("外观") }
            item {
                Card(insideMargin = PaddingValues(0.dp)) {
                    SwitchPreference(
                        title = "使用 Miuix 设计",
                        summary = "关闭时使用 Material Design 设计",
                        checked = miuixEnabled,
                        onCheckedChange = { on ->
                            miuixEnabled = on
                            prefs.edit().putBoolean(Miuix.KEY_STYLE, on).commit()
                            activity?.intent?.putExtra("show_about", true)
                            activity?.recreate()
                        },
                    )
                }
            }

            item { SmallTitle("调试") }
            item {
                Card(insideMargin = PaddingValues(0.dp)) {
                    ArrowPreference(
                        title = "调试功能",
                        summary = "复现bug，将日志交给开发者更容易修复",
                        onClick = {
                            context.startActivity(
                                android.content.Intent(context, DebugActivity::class.java)
                            )
                        },
                    )
                }
            }

            item { SmallTitle("更新") }
            item {
                Card(insideMargin = PaddingValues(0.dp)) {
                    ArrowPreference(
                        title = "检查更新",
                        summary = "检查 GitHub Release 是否有新版本",
                        onClick = { activity?.let { UpdateChecker.checkNowToast(it) } },
                    )
                    ArrowPreference(
                        title = "下载最新包",
                        summary = "从 GitHub Release 直接下载最新 APK",
                        onClick = { activity?.let { UpdateChecker.downloadLatest(it) } },
                    )
                }
            }

            item { SmallTitle("社区") }
            item {
                Card(insideMargin = PaddingValues(0.dp)) {
                    ArrowPreference(
                        title = "提交 Bug",
                        summary = "GitHub Issues",
                        onClick = { uriHandler.openUri(ISSUES_URL) },
                    )
                    ArrowPreference(
                        title = "加入 QQ 讨论群",
                        summary = "群号：$QQ_GROUP",
                        onClick = {
                            uriHandler.openUri(
                                "https://qm.qq.com/cgi-bin/qm/qr?group_code=$QQ_GROUP"
                            )
                        },
                    )
                    ArrowPreference(
                        title = "加入 Telegram 讨论群",
                        summary = "点击加入 Telegram 讨论群",
                        onClick = { uriHandler.openUri(TELEGRAM_URL) },
                    )
                }
            }

            item { SmallTitle("加入我们\n纯AI编程也可以") }
            item {
                Card(insideMargin = PaddingValues(0.dp)) {
                    ArrowPreference(
                        title = "加入开发QQ群",
                        summary = "群号：$DEV_QQ_GROUP",
                        onClick = { openQqGroup(context, DEV_QQ_GROUP) },
                    )
                }
            }

            item { SmallTitle("主要维护者") }
            item {
                ContributorCard(
                    listOf(
                        Contributor(
                            id = "liHeng-kairu",
                            title = "Paw",
                            handle = "@liHeng-kairu",
                            avatar = R.drawable.avatar_paw,
                            url = "https://github.com/liHeng-kairu",
                        ),
                    )
                )
            }

            item { SmallTitle("开发贡献者") }
            item {
                ContributorCard(
                    listOf(
                        Contributor("gunmu", "滚木", "开发贡献者", R.drawable.avatar_gunmu, null),
                        Contributor("gunfu", "滚服", "开发贡献者", R.drawable.avatar_gunfu, null),
                    )
                )
            }

            item { SmallTitle("组件贡献者") }
            item {
                ContributorCard(
                    listOf(
                        Contributor(
                            id = "Ujhhgtg/WeKit",
                            title = "WeKit",
                            handle = "Ujhhgtg",
                            avatar = R.drawable.avatar_wekit,
                            url = "https://github.com/Ujhhgtg/WeKit",
                        ),
                        Contributor(
                            id = "cwuom/WeKit",
                            title = "WeKit",
                            handle = "cwuom",
                            avatar = R.drawable.avatar_wekit_cwuom,
                            url = "https://github.com/cwuom/WeKit",
                        ),
                        Contributor(
                            id = "miuix",
                            title = "miuix",
                            handle = "",
                            avatar = R.drawable.avatar_miuix,
                            url = "https://github.com/compose-miuix-ui/miuix?utm_source",
                        ),
                        Contributor(
                            id = "material-components",
                            title = "material-components",
                            handle = "",
                            avatar = R.drawable.avatar_material_components,
                            url = "https://github.com/material-components/material-components-android?utm_source",
                        ),
                        Contributor(
                            id = "wechat-liquidglass",
                            title = "baka",
                            handle = "WeChat-LiquidGlass",
                            avatar = R.drawable.avatar_baka,
                            url = "https://github.com/liuran001/WeChat-LiquidGlass",
                        ),
                        Contributor(
                            id = "blur-engine",
                            title = "MrSluffy",
                            handle = "blur-engine",
                            avatar = R.drawable.avatar_mrsluffy,
                            url = "https://github.com/MrSluffy/blur-engine",
                        ),
                        Contributor(
                            id = "android-liquid-glass",
                            title = "Kyant",
                            handle = "Android Liquid Glass",
                            avatar = R.drawable.avatar_kyant,
                            url = "https://github.com/Kyant0/AndroidLiquidGlass",
                        ),
                    )
                )
            }

            item {
                Text(
                    text = "感谢所有为项目提供帮助的人和默默付出的开发者们\n"
                        + "由于一些原因未能列出部分项目与开发者",
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 28.dp, bottom = 8.dp),
                    fontSize = 12.sp,
                    color = MiuixTheme.colorScheme.onBackgroundVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

private data class Contributor(
    // Stable identity used by data/composition; title is display-only.
    val id: String,
    val title: String,
    val handle: String,
    val avatar: Int,
    val url: String?,
)

@Composable
private fun ContributorCard(items: List<Contributor>) {
    val uriHandler = LocalUriHandler.current
    Card(insideMargin = PaddingValues(8.dp)) {
        items.forEach { item ->
            key(item.id) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (item.url != null) {
                                Modifier.clickable { uriHandler.openUri(item.url) }
                            } else {
                                Modifier
                            }
                        )
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Image(
                        painter = painterResource(item.avatar),
                        contentDescription = null,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape),
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 14.dp),
                    ) {
                        Text(
                            text = item.title,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold,
                            color = MiuixTheme.colorScheme.onBackground,
                        )
                        if (item.handle.isNotEmpty()) {
                            Text(
                                text = item.handle,
                                fontSize = 13.sp,
                                color = MiuixTheme.colorScheme.onBackgroundVariant,
                            )
                        }
                    }
                    if (item.url != null) {
                        Text(
                            text = "›",
                            fontSize = 28.sp,
                            color = MiuixTheme.colorScheme.onBackgroundVariant,
                            modifier = Modifier.padding(horizontal = 6.dp),
                        )
                    }
                }
            }
        }
    }
}

private fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) {
            return current
        }
        current = current.baseContext
    }
    return null
}

private fun openQqGroup(context: Context, group: String) {
    try {
        val intent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse(
                "mqqapi://card/show_pslcard?src_type=internal&version=1&uin=" +
                    "$group&card_type=group&source=qrcode"
            )
        )
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        return
    } catch (_: Throwable) {
    }
    try {
        val intent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://qm.qq.com/cgi-bin/qm/qr?group_code=$group")
        )
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    } catch (_: Throwable) {
    }
}

private const val ISSUES_URL =
    "https://github.com/Xposed-Modules-Repo/io.github.yingxingyswx_design.wechatglass/issues"
private const val TELEGRAM_URL = "https://t.me/+FFsi7Ust7Oc4MWQx"
private const val QQ_GROUP = "2154041285"
private const val DEV_QQ_GROUP = "1033099951"
