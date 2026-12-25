package com.wechatglass.liquidnav

import android.content.Context
import android.graphics.Color as AndroidColor
import android.view.View
import android.widget.FrameLayout
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs

/**
 * Generic AndroidLiquidGlass tab bar. The debug menu uses two tabs
 * (WeChat / module App) and swaps independent pages underneath.
 */
class LiquidTabBarView(
    context: Context,
    private val content: View,
    private val labels: Array<String>,
    private val icons: IntArray,
    private val activeColor: Int,
    private val inactiveColor: Int,
    private val accentColor: Int,
    private val containerColor: Int,
    private val lightTheme: Boolean
) : FrameLayout(context) {

    interface OnTabSelected {
        fun onTabSelected(index: Int)
    }

    var onTabSelected: OnTabSelected? = null

    private val selectedIndex = mutableIntStateOf(0)
    private val composeView: ComposeView

    init {
        setClipChildren(false)
        setClipToPadding(false)
        composeView = ComposeView(context).apply {
            setBackgroundColor(AndroidColor.TRANSPARENT)
            setViewCompositionStrategy(
                ViewCompositionStrategy.DisposeOnDetachedFromWindowOrReleasedFromPool
            )
        }
        addView(composeView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        composeView.setContent {
            val active = Color(activeColor)
            val inactive = Color(inactiveColor)
            val backdrop = remember { ContentViewBackdrop(content) }
            LiquidBottomTabs(
                selectedTabIndex = selectedIndex.intValue,
                onTabSelected = { index ->
                    selectedIndex.intValue = index
                    onTabSelected?.onTabSelected(index)
                },
                backdrop = backdrop,
                tabsCount = labels.size,
                modifier = Modifier.fillMaxSize(),
                accentColor = Color(accentColor),
                containerColor = Color(containerColor),
                isLightTheme = lightTheme
            ) {
                val movingIndex = LocalLiquidBottomIndex.current()
                repeat(labels.size) { index ->
                    val selected = abs(movingIndex - index) < 0.5f
                    val itemColor = if (selected) active else inactive
                    LiquidBottomTab(
                        onClick = { selectedIndex.intValue = index }
                    ) {
                        Image(
                            painter = painterResource(icons[index]),
                            contentDescription = labels[index],
                            colorFilter = ColorFilter.tint(itemColor),
                            modifier = Modifier.size(22.dp)
                        )
                        BasicText(
                            text = labels[index],
                            style = TextStyle(
                                color = itemColor,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Medium
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }

    fun setSelected(index: Int) {
        if (selectedIndex.intValue != index) {
            selectedIndex.intValue = index
        }
    }

    fun refreshBackdrop() {
        composeView.invalidate()
    }
}
