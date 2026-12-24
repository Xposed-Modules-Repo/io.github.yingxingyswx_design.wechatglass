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
import io.github.yingxingyswx_design.wechatglass.R
import kotlin.math.abs

/**
 * Compose host for the settings app's bottom navigation. The navigation surface and
 * its drag/selected effects are rendered with AndroidLiquidGlass 2.0.2; the settings
 * pages themselves stay Java views and are sampled through [ContentViewBackdrop].
 */
class LiquidBottomNavView(
    context: Context,
    private val content: View,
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
            val labels = arrayOf("液态玻璃", "Material", "其他", "关于")
            val icons = intArrayOf(
                R.drawable.ic_glass,
                R.drawable.ic_material,
                R.drawable.ic_other,
                R.drawable.ic_info
            )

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

    /** Re-samples the Java page content after scrolling or switching pages. */
    fun refreshBackdrop() {
        composeView.invalidate()
    }
}
