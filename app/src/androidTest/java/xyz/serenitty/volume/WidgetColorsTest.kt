package xyz.serenitty.volume

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Build
import android.util.SizeF
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WidgetColorsTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Test
    fun hostCanReinflateTheSameViewsForDayAndNightWithoutContactingProvider() {
        instrumentation.runOnMainSync {
            val level = VolumeLevel(2, 8, 5, false)
            val blackColors = volumeColorScheme(Palette.AMOLED, dark = true, wallpaper = null)
            for (dynamic in listOf(false, true)) {
                val config = VolumeConfig(dynamicAccents = dynamic, showPercentage = true)
                val material = VolumeWidget.views(context, config, level)
                val black = VolumeWidget.views(context, config.copy(palette = Palette.AMOLED), level)
                for (mode in listOf(Configuration.UI_MODE_NIGHT_NO, Configuration.UI_MODE_NIGHT_YES)) {
                    val config = Configuration(context.resources.configuration).apply {
                        uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or mode
                    }
                    val host = context.createConfigurationContext(config)
                    val parent = FrameLayout(host)
                    val materialStrip = material.apply(host, parent)
                    val blackStrip = black.apply(host, parent)
                    val wallpaper = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && dynamic
                    val surface = if (wallpaper) R.color.widget_wallpaper_surface else R.color.widget_surface
                    val onSurface = if (wallpaper) R.color.widget_wallpaper_on_surface else R.color.widget_on_surface
                    val rail = if (wallpaper) R.color.widget_wallpaper_accent else R.color.widget_accent
                    assertEquals(host.getColor(surface), pixel(materialStrip.findViewById(R.id.widget_background)))
                    assertEquals(host.getColor(surface), pixel(materialStrip.findViewById(R.id.widget_rail_back)))
                    assertEquals(host.getColor(rail), pixel(materialStrip.findViewById(R.id.widget_rail), x = 32))
                    assertEquals(host.getColor(surface), pixel(materialStrip.findViewById(R.id.widget_percentage_background)))
                    assertEquals(host.getColor(onSurface), materialStrip.findViewById<TextView>(R.id.widget_percentage).currentTextColor)
                    assertEquals(Color.BLACK, pixel(blackStrip.findViewById(R.id.widget_background)))
                    assertEquals(Color.BLACK, pixel(blackStrip.findViewById(R.id.widget_rail_back)))
                    assertEquals(Color.BLACK, pixel(blackStrip.findViewById(R.id.widget_percentage_background)))
                    assertEquals(blackColors.onSurface.toArgb(), blackStrip.findViewById<TextView>(R.id.widget_percentage).currentTextColor)
                    val blackAccent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && dynamic) {
                        host.getColor(android.R.color.system_accent1_200)
                    } else {
                        blackColors.primary.toArgb()
                    }
                    assertEquals(blackAccent, pixel(blackStrip.findViewById(R.id.widget_rail), x = 32))
                }
            }
        }
    }

    @Test
    fun hostReinflatesThePillWithItsOwnDayAndNightColorsForTrackFillAndGlyphs() {
        instrumentation.runOnMainSync {
            // Half volume: the fill covers the minus glyph and the percentage but not the plus glyph.
            val level = VolumeLevel(2, 8, 5, true)
            for (dynamic in listOf(false, true)) {
                val config = VolumeConfig(dynamicAccents = dynamic, showPercentage = true)
                val pill = VolumePillWidget.views(context, config, level, SizeF(80f, 200f))
                for (mode in listOf(Configuration.UI_MODE_NIGHT_NO, Configuration.UI_MODE_NIGHT_YES)) {
                    val night = Configuration(context.resources.configuration).apply {
                        uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or mode
                    }
                    val host = context.createConfigurationContext(night)
                    val root = pill.apply(host, FrameLayout(host))
                    val wallpaper = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && dynamic
                    fun color(plain: Int, fromWallpaper: Int) = host.getColor(if (wallpaper) fromWallpaper else plain)
                    val onSurface = color(R.color.widget_on_surface, R.color.widget_wallpaper_on_surface)
                    val onAccent = color(R.color.widget_on_accent, R.color.widget_wallpaper_on_accent)
                    assertEquals(color(R.color.widget_surface, R.color.widget_wallpaper_surface), pixel(root.findViewById(R.id.widget_pill_track)))
                    assertEquals(onSurface, pixel(root.findViewById(R.id.widget_pill_plus)))
                    assertEquals(onAccent, pixel(root.findViewById(R.id.widget_pill_minus_on_fill)))
                    assertEquals(onAccent, root.findViewById<TextView>(R.id.widget_pill_percentage_on_fill).currentTextColor)
                }
            }
        }
    }

    private fun pixel(image: ImageView, x: Int = 64): Int {
        val bitmap = Bitmap.createBitmap(128, 24, Bitmap.Config.ARGB_8888)
        image.layoutDirection = View.LAYOUT_DIRECTION_LTR
        image.layout(0, 0, bitmap.width, bitmap.height)
        image.draw(Canvas(bitmap))
        return bitmap.getPixel(x, bitmap.height / 2).also { bitmap.recycle() }
    }
}
