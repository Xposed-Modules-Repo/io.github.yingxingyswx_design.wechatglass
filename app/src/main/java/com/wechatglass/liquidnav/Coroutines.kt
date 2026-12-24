package com.wechatglass.liquidnav

import kotlinx.coroutines.android.awaitFrame as awaitAndroidFrame

internal suspend fun awaitFrame() {
    awaitAndroidFrame()
}
