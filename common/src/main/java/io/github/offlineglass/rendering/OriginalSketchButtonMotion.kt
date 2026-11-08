package io.github.offlineglass.rendering

import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.util.fastCoerceAtMost
import androidx.compose.ui.util.lerp
import com.zeaze.tianyinwallpaper.catalog.components.LiquidButtonStyle
import com.zeaze.tianyinwallpaper.catalog.utils.InteractiveHighlight
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tanh

// Only the signature/imports are native bridge code. The body is copied byte-for-byte.
internal fun GraphicsLayerScope.applyOriginalSketchButtonMotion(
    interactiveHighlight: InteractiveHighlight,
    style: LiquidButtonStyle = LiquidButtonStyle.Default,
) {
                        val width = size.width
                        val height = size.height
                        val progress = interactiveHighlight.pressProgress
                        val scale = lerp(1f, 1f + style.pressedExpansion.toPx() / size.height, progress)
                        val maxOffset = size.minDimension
                        val offset = interactiveHighlight.offset
                        translationX = maxOffset * tanh(style.dragInitialDerivative * offset.x / maxOffset)
                        translationY = maxOffset * tanh(style.dragInitialDerivative * offset.y / maxOffset)
                        val maxDragScale = style.pressedExpansion.toPx() / size.height
                        val offsetAngle = atan2(offset.y, offset.x)
                        scaleX = scale +
                            maxDragScale * abs(cos(offsetAngle) * offset.x / size.maxDimension) *
                            (width / height).fastCoerceAtMost(1f)
                        scaleY = scale +
                            maxDragScale * abs(sin(offsetAngle) * offset.y / size.maxDimension) *
                            (height / width).fastCoerceAtMost(1f)
}
