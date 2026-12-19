package de.powerizzle.plan3room.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import de.powerizzle.plan3room.model.V
import kotlin.math.min

/** Maps plan coordinates (cm) to screen pixels: screen = world * scale + offset. */
class Camera {
    var scale by mutableFloatStateOf(1f)
    var offset by mutableStateOf(Offset.Zero)
    var viewSize by mutableStateOf(Size.Zero)
    var initialized = false

    fun toScreen(v: V) = Offset(v.x * scale + offset.x, v.y * scale + offset.y)
    fun toWorld(o: Offset) = V((o.x - offset.x) / scale, (o.y - offset.y) / scale)

    fun zoomAt(center: Offset, factor: Float) {
        val w = toWorld(center)
        scale = (scale * factor).coerceIn(0.02f, 40f)
        offset = Offset(center.x - w.x * scale, center.y - w.y * scale)
    }

    fun viewCenter(): V = toWorld(Offset(viewSize.width / 2, viewSize.height / 2))

    /** Fit the box (minX, minY, maxX, maxY) into the view; null shows a 6 m × 6 m area. */
    fun fit(bounds: FloatArray?, padding: Float) {
        if (viewSize.width <= 0f) return
        val b = bounds ?: floatArrayOf(0f, 0f, 600f, 600f)
        val w = (b[2] - b[0]).coerceAtLeast(100f)
        val h = (b[3] - b[1]).coerceAtLeast(100f)
        scale = min((viewSize.width - 2 * padding) / w, (viewSize.height - 2 * padding) / h).coerceIn(0.02f, 40f)
        val cx = (b[0] + b[2]) / 2
        val cy = (b[1] + b[3]) / 2
        offset = Offset(viewSize.width / 2 - cx * scale, viewSize.height / 2 - cy * scale)
        initialized = true
    }
}
