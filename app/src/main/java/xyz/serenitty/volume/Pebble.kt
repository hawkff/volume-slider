package xyz.serenitty.volume

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withClip
import kotlin.math.roundToInt

/** How far the pebble sits inside its groove, in pixels: flush on a thin bar, up to 5 dp on a fat pill. */
internal fun pebbleInset(thickness: Float, density: Float): Float =
    if (thickness < 16 * density) 0f else (thickness * 0.08f).coerceAtMost(5 * density)

/**
 * Length of the pebble along a groove [length] long and [thickness] thick, both already inset. Any level
 * above the minimum shows at least a round pebble; the rest of the groove covers the rest of the range.
 */
internal fun pebbleLength(fraction: Float, length: Float, thickness: Float): Float {
    if (fraction <= 0f || length <= 0f) return 0f
    val round = minOf(thickness, length)
    return round + fraction.coerceAtMost(1f) * (length - round)
}

/**
 * Draws a level as a lit pebble inside a round-ended groove, the same way in Compose and in plain Views.
 * One painter per view keeps drawing free of allocations while the level animates.
 */
internal class PebblePainter {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pebble = RectF()
    private val clip = Path()
    private var shader: Shader? = null
    private var shaderFrom = 0f
    private var shaderTo = 0f
    private var shaderHorizontal = false
    private var shaderColor = 0

    /**
     * [lit] adds the highlight across the pebble and a glow that grows with the level; [alpha] fades the
     * pebble, for the moment a mute empties the groove.
     */
    fun draw(
        canvas: Canvas,
        groove: RectF,
        fraction: Float,
        horizontal: Boolean,
        rtl: Boolean,
        density: Float,
        grooveColor: Int,
        fillColor: Int,
        lit: Boolean,
        alpha: Float = 1f,
    ) {
        val thickness = if (horizontal) groove.height() else groove.width()
        val radius = thickness / 2f
        paint.shader = null
        paint.clearShadowLayer()
        paint.color = grooveColor
        canvas.drawRoundRect(groove, radius, radius, paint)

        val inset = pebbleInset(thickness, density)
        val along = if (horizontal) groove.width() else groove.height()
        val length = pebbleLength(fraction, along - 2 * inset, thickness - 2 * inset)
        if (length <= 0f || alpha <= 0f) return
        when {
            !horizontal -> pebble.set(groove.left + inset, groove.bottom - inset - length, groove.right - inset, groove.bottom - inset)
            rtl -> pebble.set(groove.right - inset - length, groove.top + inset, groove.right - inset, groove.bottom - inset)
            else -> pebble.set(groove.left + inset, groove.top + inset, groove.left + inset + length, groove.bottom - inset)
        }
        paint.color = fillColor
        val opacity = Color.alpha(fillColor) * alpha.coerceAtMost(1f)
        paint.alpha = opacity.roundToInt()
        if (lit) {
            paint.shader = highlight(fillColor, horizontal)
            val glow = ColorUtils.setAlphaComponent(fillColor, (opacity * 0.4f).roundToInt())
            paint.setShadowLayer(thickness * 0.4f * fraction.coerceIn(0f, 1f), 0f, 0f, glow)
        }
        clip.rewind()
        clip.addRoundRect(groove, radius, radius, Path.Direction.CW)
        // The glow stays inside the groove.
        canvas.withClip(clip) { drawRoundRect(pebble, radius - inset, radius - inset, paint) }
    }

    /** Light falls across the pebble's thickness: from above when it lies flat, from the left when it stands. */
    private fun highlight(color: Int, horizontal: Boolean): Shader {
        val from = if (horizontal) pebble.top else pebble.left
        val to = if (horizontal) pebble.bottom else pebble.right
        shader?.let {
            if (shaderFrom == from && shaderTo == to && shaderHorizontal == horizontal && shaderColor == color) return it
        }
        val stops = intArrayOf(
            ColorUtils.blendARGB(color, Color.WHITE, 0.3f), color, ColorUtils.blendARGB(color, Color.BLACK, 0.12f),
        )
        shaderFrom = from
        shaderTo = to
        shaderHorizontal = horizontal
        shaderColor = color
        return (if (horizontal) LinearGradient(0f, from, 0f, to, stops, null, Shader.TileMode.CLAMP)
            else LinearGradient(from, 0f, to, 0f, stops, null, Shader.TileMode.CLAMP)).also { shader = it }
    }
}
