package xyz.serenitty.volume

import android.app.PendingIntent
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentSender
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.text.NumberFormat
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VolumePillWidgetViewsTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val level = VolumeLevel(2, 8, 5, true)
    private val stepped = SizeF(80f, 200f)

    @Test
    fun topAndBottomStepThroughExplicitImmutableBroadcastsAndTheMiddleOpensThePanel() {
        instrumentation.runOnMainSync {
            val sent = mutableListOf<IntentSender>()
            val host = object : ContextWrapper(context) {
                override fun startIntentSender(
                    intent: IntentSender,
                    fillInIntent: Intent?,
                    flagsMask: Int,
                    flagsValues: Int,
                    extraFlags: Int,
                    options: Bundle?,
                ) {
                    sent += intent
                }
            }
            val root = VolumePillWidget.views(context, VolumeConfig(), level, stepped).apply(host, FrameLayout(host))
            val open = root.findViewById<View>(R.id.widget_pill_open_band)
            val raise = root.findViewById<View>(R.id.widget_pill_raise)
            val lower = root.findViewById<View>(R.id.widget_pill_lower)
            // Only the middle band opens the panel, so D-pad focus never lands on an opener behind the step zones.
            assertEquals(setOf(raise, open, lower), clickTargets(root).filter { it.visibleInRoot() }.toSet())
            assertEquals(View.GONE, root.findViewById<View>(R.id.widget_pill_open).visibility)
            val percent = NumberFormat.getPercentInstance(context.resources.configuration.locales[0]).format(0.5)
            assertEquals(context.getString(R.string.widget_open_panel_with_level, percent), open.contentDescription.toString())
            assertEquals(context.getString(R.string.pill_widget_raise), raise.contentDescription.toString())
            assertEquals(context.getString(R.string.pill_widget_lower), lower.contentDescription.toString())

            fun broadcast(action: String) = requireNotNull(PendingIntent.getBroadcast(
                context, 0, Intent(context, VolumePillWidget::class.java).setAction(action),
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
            )).intentSender
            val panel = requireNotNull(PendingIntent.getActivity(
                context, 0, VolumeWidget.panelIntent(context, WidgetSettings(), pill = true),
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
            )).intentSender
            assertTrue(raise.performClick())
            assertTrue(lower.performClick())
            assertTrue(open.performClick())
            assertEquals(
                listOf(broadcast(VolumePillWidget.ACTION_RAISE), broadcast(VolumePillWidget.ACTION_LOWER), panel),
                sent,
            )
        }
    }

    @Test
    fun aSmallOrUnreportedWidgetOnlyOpensThePanelAndReapplyingRestoresTheSteps() {
        instrumentation.runOnMainSync {
            for (size in listOf(null, SizeF(0f, 0f), SizeF(80f, 120f))) {
                val root = VolumePillWidget.views(context, VolumeConfig(), level, size).apply(context, FrameLayout(context))
                val open = root.findViewById<View>(R.id.widget_pill_open)
                assertEquals(listOf(open), clickTargets(root).filter { it.visibleInRoot() })
                assertEquals(View.INVISIBLE, root.findViewById<View>(R.id.widget_pill_raise_hint).visibility)
                VolumePillWidget.views(context, VolumeConfig(), level, stepped).reapply(context, root)
                assertEquals(View.GONE, open.visibility)
                assertEquals(View.VISIBLE, root.findViewById<View>(R.id.widget_pill_steps).visibility)
                assertEquals(View.VISIBLE, root.findViewById<View>(R.id.widget_pill_raise_hint).visibility)
            }
        }
    }

    @Test
    fun withStepZonesOffTheWholePillOpensThePanelEvenWhenTheStepsWouldFit() {
        instrumentation.runOnMainSync {
            val off = WidgetSettings(stepZones = false)
            val root = VolumePillWidget.views(context, VolumeConfig(), level, stepped, settings = off).apply(context, FrameLayout(context))
            val open = root.findViewById<View>(R.id.widget_pill_open)
            assertEquals(listOf(open), clickTargets(root).filter { it.visibleInRoot() })
            assertEquals(View.INVISIBLE, root.findViewById<View>(R.id.widget_pill_raise_hint).visibility)
            assertEquals(View.INVISIBLE, root.findViewById<View>(R.id.widget_pill_lower_hint).visibility)
            VolumePillWidget.views(context, VolumeConfig(), level, stepped).reapply(context, root)
            assertEquals(View.GONE, open.visibility)
            assertEquals(View.VISIBLE, root.findViewById<View>(R.id.widget_pill_steps).visibility)
        }
    }

    @Test
    fun fillPercentageAndPaletteFollowTheLevelAndConfig() {
        instrumentation.runOnMainSync {
            val config = VolumeConfig(palette = Palette.AMOLED, dynamicAccents = false, showPercentage = true)
            val root = VolumePillWidget.views(context, config, level, stepped).apply(context, FrameLayout(context))
            val label = root.findViewById<View>(R.id.widget_pill_percentage_label)
            val fill = root.findViewById<ImageView>(R.id.widget_pill_fill)
            val text = root.findViewById<TextView>(R.id.widget_pill_percentage)
            assertEquals(PillGlyphs(stepped.height, percentHeightDp = null).fillLevel(0.5), fill.drawable.level)
            assertEquals(View.VISIBLE, label.visibility)
            assertEquals(NumberFormat.getPercentInstance(context.resources.configuration.locales[0]).format(0.5), text.text.toString())
            assertEquals(Color.BLACK, pixel(root.findViewById(R.id.widget_pill_track)))
            val colors = volumeColorScheme(Palette.AMOLED, dark = true, wallpaper = null)
            assertEquals(colors.primary.toArgb(), pixel(fill))
            assertEquals("The pebble sits inside the track", 0, Color.alpha(pixel(fill, x = 1)))

            val muted = level.copy(current = 2)
            VolumePillWidget.views(context, config.copy(showPercentage = false), muted, stepped).reapply(context, root)
            assertEquals(0, fill.drawable.level)
            assertEquals(View.GONE, label.visibility)
        }
    }

    @Test
    fun stepGlyphsMatchAndSwitchContrastWhereTheFillCoversThem() {
        instrumentation.runOnMainSync {
            val config = VolumeConfig(palette = Palette.AMOLED, dynamicAccents = false)
            val colors = volumeColorScheme(Palette.AMOLED, dark = true, wallpaper = null)
            val root = VolumePillWidget.views(context, config, level.copy(current = 2), stepped).apply(context, FrameLayout(context))
            val plus = root.findViewById<ImageView>(R.id.widget_pill_plus)
            val minus = root.findViewById<ImageView>(R.id.widget_pill_minus)
            val plusOnFill = root.findViewById<ImageView>(R.id.widget_pill_plus_on_fill)
            val minusOnFill = root.findViewById<ImageView>(R.id.widget_pill_minus_on_fill)
            // Both glyphs sit on the empty track, in the same style.
            assertEquals(listOf(plus, minus), listOf(plus, minus, plusOnFill, minusOnFill).filter { it.visibleInRoot() })
            assertEquals(colors.onSurface.toArgb(), pixel(minus))
            assertEquals(pixel(plus), pixel(minus))
            VolumePillWidget.views(context, config, level.copy(current = 8), stepped).reapply(context, root)
            assertEquals(listOf(plusOnFill, minusOnFill), listOf(plus, minus, plusOnFill, minusOnFill).filter { it.visibleInRoot() })
            assertEquals(colors.onPrimary.toArgb(), pixel(minusOnFill))
            assertEquals(colors.onPrimary.toArgb(), pixel(plusOnFill))
            // One step of six is already a round pebble under the minus, so it switches to the fill's color
            // while the plus stays on the track.
            VolumePillWidget.views(context, config, level.copy(current = 3), stepped).reapply(context, root)
            assertEquals(listOf(plus, minusOnFill), listOf(plus, minus, plusOnFill, minusOnFill).filter { it.visibleInRoot() })
            assertEquals(colors.onPrimary.toArgb(), pixel(minusOnFill))
        }
    }

    /** The color [image] draws at [x] on its middle row, laid out at 64 x 128 dp. */
    private fun pixel(image: ImageView, x: Int? = null): Int {
        val bitmap = Bitmap.createBitmap(dp(64), dp(128), Bitmap.Config.ARGB_8888)
        image.layout(0, 0, bitmap.width, bitmap.height)
        image.draw(Canvas(bitmap))
        return bitmap.getPixel(x ?: (bitmap.width / 2), bitmap.height / 2).also { bitmap.recycle() }
    }

    /** Whether this view and every parent up to the applied root are visible; the root is never attached. */
    private fun View.visibleInRoot(): Boolean = generateSequence(this) { it.parent as? View }.all { it.visibility == View.VISIBLE }

    private fun clickTargets(view: View): List<View> = buildList {
        if (view.hasOnClickListeners()) add(view)
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) addAll(clickTargets(view.getChildAt(index)))
        }
    }

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).roundToInt()
}
