package com.wechatglass.liquidnav

import android.view.View
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.Density
import com.kyant.backdrop.Backdrop

/**
 * Backdrop that samples the settings page views underneath the Compose navigation bar.
 * The settings pages stay native Android views; only the navigation bar is Compose.
 */
internal class ContentViewBackdrop(
    private val content: View
) : Backdrop {

    override val isCoordinatesDependent: Boolean = true

    override fun DrawScope.drawBackdrop(
        density: Density,
        coordinates: LayoutCoordinates?,
        layerBlock: (GraphicsLayerScope.() -> Unit)?
    ) {
        if (coordinates == null || !content.isAttachedToWindow) {
            return
        }
        val glass = coordinates.positionInWindow()
        val contentLocation = IntArray(2)
        content.getLocationInWindow(contentLocation)
        val dx = contentLocation[0] - glass.x
        val dy = contentLocation[1] - glass.y
        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            val save = native.save()
            native.translate(dx, dy)
            content.draw(native)
            native.restoreToCount(save)
        }
    }
}
