package com.wechatglass

import android.content.Context
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.preference.SliderPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.darkColorScheme
import top.yukonga.miuix.kmp.theme.lightColorScheme

class MiuixGlassSettingsView(
    context: Context,
    private val onConfigChanged: Runnable?,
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
                MiuixGlassSettingsPage(onConfigChanged)
            }
        }
    }
}

@Composable
private fun MiuixGlassSettingsPage(onConfigChanged: Runnable?) {
    val context = LocalContext.current
    val prefs = remember(context) {
        context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    }
    val scrollBehavior = MiuixScrollBehavior()

    var blur by remember {
        mutableIntStateOf(prefs.getInt(KEY_GLASS_BLUR, 12).coerceIn(0, 24))
    }
    var refraction by remember {
        mutableIntStateOf(prefs.getInt(KEY_GLASS_REFRACTION, 38).coerceIn(10, 60))
    }
    var amount by remember {
        mutableIntStateOf(prefs.getInt(KEY_GLASS_AMOUNT, 140).coerceIn(50, 200))
    }
    var wash by remember {
        mutableIntStateOf(prefs.getInt(KEY_GLASS_WASH, 51).coerceIn(0, 160))
    }

    fun commit(key: String, value: Int) {
        prefs.edit().putInt(key, value).apply()
        onConfigChanged?.run()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = "液态玻璃",
                subtitle = "外观与效果",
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
            item { SmallTitle("液态玻璃参数") }
            item {
                Card(insideMargin = PaddingValues(0.dp)) {
                    SliderPreference(
                        value = blur.toFloat(),
                        onValueChange = { blur = it.roundToInt().coerceIn(0, 24) },
                        title = "模糊",
                        valueText = blur.toString(),
                        valueRange = 0f..24f,
                        steps = 23,
                        onValueChangeFinished = { commit(KEY_GLASS_BLUR, blur) },
                    )
                    SliderPreference(
                        value = refraction.toFloat(),
                        onValueChange = { refraction = it.roundToInt().coerceIn(10, 60) },
                        title = "折射半径",
                        valueText = refraction.toString(),
                        valueRange = 10f..60f,
                        steps = 49,
                        onValueChangeFinished = { commit(KEY_GLASS_REFRACTION, refraction) },
                    )
                    SliderPreference(
                        value = amount.toFloat(),
                        onValueChange = { amount = it.roundToInt().coerceIn(50, 200) },
                        title = "折射强度",
                        valueText = amount.toString(),
                        valueRange = 50f..200f,
                        steps = 149,
                        onValueChangeFinished = { commit(KEY_GLASS_AMOUNT, amount) },
                    )
                    SliderPreference(
                        value = wash.toFloat(),
                        onValueChange = { wash = it.roundToInt().coerceIn(0, 160) },
                        title = "玻璃染色浓度",
                        valueText = wash.toString(),
                        valueRange = 0f..160f,
                        steps = 159,
                        onValueChangeFinished = { commit(KEY_GLASS_WASH, wash) },
                    )
                }
            }
            item {
                Text(
                    text = "全局参数：顶栏、底部导航、输入栏与面板同时生效",
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    fontSize = 13.sp,
                    color = MiuixTheme.colorScheme.onBackgroundVariant,
                )
            }
            item {
                Button(
                    onClick = {
                        blur = 12
                        refraction = 38
                        amount = 140
                        wash = 51
                        prefs.edit()
                            .putInt(KEY_GLASS_BLUR, blur)
                            .putInt(KEY_GLASS_REFRACTION, refraction)
                            .putInt(KEY_GLASS_AMOUNT, amount)
                            .putInt(KEY_GLASS_WASH, wash)
                            .apply()
                        onConfigChanged?.run()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Text("复原默认参数")
                }
            }
            item { SmallTitle("聊天页液态玻璃背景壁纸") }
            item {
                Text(
                    text = "已自动跟随微信聊天背景，无需手动选择",
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    fontSize = 13.sp,
                    color = MiuixTheme.colorScheme.onBackgroundVariant,
                )
            }
        }
    }
}

private const val KEY_GLASS_BLUR = "glass_blur_dp"
private const val KEY_GLASS_REFRACTION = "glass_refraction_dp"
private const val KEY_GLASS_AMOUNT = "glass_amount_pct"
private const val KEY_GLASS_WASH = "glass_wash_alpha"
