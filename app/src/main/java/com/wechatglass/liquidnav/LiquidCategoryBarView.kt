package com.wechatglass.liquidnav

import android.content.Context
import android.graphics.Color as AndroidColor
import android.util.Log
import android.view.View
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.findViewTreeSavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlin.math.abs

/**
 * Home-page category switch (好友 / 群聊 / 微信) rendered with AndroidLiquidGlass.
 * It lives inside WeChat's process, so it deliberately uses no module resources.
 */
class LiquidCategoryBarView(
    context: Context,
    private val backdrop: View,
    labels: Array<String>,
    initialMode: Int,
    initialNight: Boolean,
    private val accentColor: Int,
    private val selectedTextColor: Int,
    private val unselectedTextColor: Int
) : FrameLayout(context) {

    interface OnCategorySelected {
        fun onCategorySelected(index: Int)
    }

    var onCategorySelected: OnCategorySelected? = null

    private val labels = labels.copyOf()
    private val selectedIndex = mutableIntStateOf(initialMode)
    private val nightState = mutableStateOf(initialNight)
    private val composeView: ComposeView
    private val lifecycleOwner: CategoryLifecycleOwner?
    private val savedStateOwner: CategorySavedStateOwner?
    private val scrollListener = ViewTreeObserver.OnScrollChangedListener {
        composeView.invalidate()
    }

    init {
        setClipChildren(false)
        setClipToPadding(false)

        // WeChat's LauncherUI may already provide these (it uses AndroidX fragments).
        // If not, give Compose a stable host owner so WindowRecomposer can run.
        val root = backdrop.rootView
        val existingLifecycle = root.findViewTreeLifecycleOwner()
        if (existingLifecycle == null) {
            lifecycleOwner = CategoryLifecycleOwner()
            root.setViewTreeLifecycleOwner(lifecycleOwner)
        } else {
            lifecycleOwner = null
        }
        val existingSaved = root.findViewTreeSavedStateRegistryOwner()
        if (existingSaved == null) {
            savedStateOwner = CategorySavedStateOwner()
            root.setViewTreeSavedStateRegistryOwner(savedStateOwner)
        } else {
            savedStateOwner = null
        }
        Log.i("WeChatGlass", "HL category compose owners lifecycle="
                + (existingLifecycle != null) + " saved=" + (existingSaved != null))

        composeView = ComposeView(context).apply {
            setBackgroundColor(AndroidColor.TRANSPARENT)
            setViewCompositionStrategy(
                ViewCompositionStrategy.DisposeOnDetachedFromWindowOrReleasedFromPool
            )
        }
        addView(composeView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        composeView.setContent {
            val night = nightState.value
            val backdropState = remember { ContentViewBackdrop(backdrop) }
            LiquidBottomTabs(
                selectedTabIndex = selectedIndex.intValue,
                onTabSelected = { index ->
                    selectedIndex.intValue = index
                    onCategorySelected?.onCategorySelected(index)
                },
                backdrop = backdropState,
                tabsCount = labels.size,
                modifier = Modifier.fillMaxSize(),
                accentColor = Color(accentColor),
                containerColor = if (night) {
                    Color(0xFF121212).copy(0.4f)
                } else {
                    Color(0xFFFAFAFA).copy(0.4f)
                },
                isLightTheme = !night,
                height = 40.dp,
                pressedScale = 1.3f
            ) {
                val movingIndex = LocalLiquidBottomIndex.current()
                repeat(labels.size) { index ->
                    val active = abs(movingIndex - index) < 0.5f
                    val textColor = if (active) {
                        Color(selectedTextColor)
                    } else {
                        Color(unselectedTextColor)
                    }
                    LiquidBottomTab(
                        onClick = { selectedIndex.intValue = index }
                    ) {
                        BasicText(
                            text = labels[index],
                            style = TextStyle(
                                color = textColor,
                                fontSize = 13.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }

    fun mode(): Int = selectedIndex.intValue

    fun setMode(index: Int) {
        if (selectedIndex.intValue != index) {
            selectedIndex.intValue = index
        }
    }

    fun setNight(night: Boolean) {
        if (nightState.value != night) {
            nightState.value = night
        }
    }

    fun refreshBackdrop() {
        composeView.invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        backdrop.viewTreeObserver.addOnScrollChangedListener(scrollListener)
    }

    override fun onDetachedFromWindow() {
        backdrop.viewTreeObserver.removeOnScrollChangedListener(scrollListener)
        super.onDetachedFromWindow()
    }

    private class CategoryLifecycleOwner : LifecycleOwner {
        private val registry = LifecycleRegistry.createUnsafe(this)
        override val lifecycle: Lifecycle
            get() = registry

        init {
            registry.currentState = Lifecycle.State.RESUMED
        }
    }

    private class CategorySavedStateOwner : SavedStateRegistryOwner {
        private val controller = SavedStateRegistryController.create(this)
        private val registry = LifecycleRegistry.createUnsafe(this)
        override val savedStateRegistry: SavedStateRegistry
            get() = controller.savedStateRegistry
        override val lifecycle: Lifecycle
            get() = registry

        init {
            controller.performAttach()
            controller.performRestore(null)
            registry.currentState = Lifecycle.State.RESUMED
        }
    }
}
