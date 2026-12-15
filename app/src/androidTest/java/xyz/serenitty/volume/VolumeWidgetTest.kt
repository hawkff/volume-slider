package xyz.serenitty.volume

import android.app.PendingIntent
import android.content.ComponentName
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentSender
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VolumeWidgetTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Test
    fun stripScalesWithHostWidthWithoutGrowingTaller() {
        instrumentation.runOnMainSync {
            val config = VolumeConfig(dynamicAccents = false)
            val level = VolumeLevel(0, 8, 4, true)
            val root = VolumeWidget.views(context, config, level).apply(context, FrameLayout(context))
            val lengths = listOf(BarLength.SHORT to 0.5f, BarLength.MEDIUM to 0.75f, BarLength.FULL to 1f)
            val thicknesses = listOf(BarThickness.ULTRA_THIN to 4, BarThickness.SLIM to 10, BarThickness.REGULAR to 20)
            for ((length, fraction) in lengths) {
                for ((thickness, height) in thicknesses) {
                    for ((width, hostHeight) in listOf(112 to 48, 360 to 112)) {
                        for (showPercentage in listOf(false, true)) {
                            val sized = config.copy(barLength = length, barThickness = thickness, showPercentage = showPercentage)
                            VolumeWidget.views(context, sized, level).reapply(context, root)
                            root.measure(exact(dp(width)), exact(dp(hostHeight)))
                            root.layout(0, 0, dp(width), dp(hostHeight))
                            val open = root.findViewById<View>(R.id.widget_open)
                            val surface = root.findViewById<View>(R.id.widget_background)
                            val rail = root.findViewById<View>(R.id.widget_rail)
                            val track = root.findViewById<View>(R.id.widget_rail_back)
                            val strip = open.parent as View
                            assertTrue(abs(strip.width - dp(width) * fraction) <= 1f)
                            assertTrue(abs(strip.left + strip.right - root.width) <= 1)
                            assertEquals(strip.width, open.width)
                            assertEquals(dp(48), open.height)
                            assertTrue(open.width >= dp(48))
                            assertEquals(dp(24), surface.width)
                            assertEquals(dp(24), surface.height)
                            assertEquals(dp(height), track.height)
                            assertEquals(dp(height), rail.height)
                            assertEquals(strip.width - dp(16) - 3 * dp(4), rail.width)
                            if (showPercentage) {
                                val label = root.findViewById<View>(R.id.widget_percentage_label)
                                assertTrue(label.bottom <= (track.parent as View).top)
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    fun railRendersFromLayoutStartAndClearsOnReapply() {
        instrumentation.runOnMainSync {
            val config = VolumeConfig(dynamicAccents = false)
            val min = VolumeLevel(min = 2, max = 8, current = 2, adjustable = true)
            val surface = context.getColor(R.color.widget_surface)
            val accent = context.getColor(R.color.widget_accent)
            for (direction in listOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
                val root = VolumeWidget.views(context, config, min).apply(context, FrameLayout(context)) as ViewGroup
                root.layoutDirection = direction
                val rail = root.findViewById<View>(R.id.widget_rail)
                fun railPixels(): List<Int> {
                    root.measure(exact(dp(200)), exact(dp(48)))
                    root.layout(0, 0, dp(200), dp(48))
                    val bounds = Rect(0, 0, rail.width, rail.height)
                    root.offsetDescendantRectToMyCoords(rail, bounds)
                    val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
                    root.draw(Canvas(bitmap))
                    val inset = dp(2)
                    val offsets = listOf(inset, rail.width / 2 - inset, rail.width / 2 + inset, rail.width - 1 - inset)
                    return offsets.map { offset ->
                        val x = if (direction == View.LAYOUT_DIRECTION_LTR) {
                            bounds.left + offset
                        } else {
                            bounds.right - 1 - offset
                        }
                        bitmap.getPixel(x, bounds.centerY())
                    }.also { bitmap.recycle() }
                }

                val empty = List(4) { surface }
                assertEquals(empty, railPixels())
                VolumeWidget.views(context, config, min.copy(current = 5)).reapply(context, root)
                assertEquals(listOf(accent, accent, surface, surface), railPixels())
                VolumeWidget.views(context, config, min.copy(current = 8)).reapply(context, root)
                assertEquals(List(4) { accent }, railPixels())
                VolumeWidget.views(context, config, min.copy(max = 2, adjustable = false)).reapply(context, root)
                assertEquals(empty, railPixels())
                assertEquals(
                    context.getString(R.string.widget_open_panel_no_level),
                    root.findViewById<View>(R.id.widget_open).contentDescription.toString(),
                )
                VolumeWidget.views(context, config, min).reapply(context, root)
                assertEquals(empty, railPixels())
            }
        }
    }

    @Test
    fun percentageReappliesWithoutStaleTextOrFill() {
        instrumentation.runOnMainSync {
            val locale = Locale.forLanguageTag("ar-EG")
            val localized = context.createConfigurationContext(Configuration(context.resources.configuration).apply {
                setLocale(locale)
                fontScale = 2f
            })
            val format = NumberFormat.getPercentInstance(locale)
            val hidden = VolumeConfig(dynamicAccents = false, barLength = BarLength.SHORT, barThickness = BarThickness.REGULAR)
            val shown = hidden.copy(showPercentage = true)
            val middle = VolumeLevel(min = 2, max = 8, current = 5, adjustable = true)
            val root = VolumeWidget.views(localized, hidden, middle).apply(localized, FrameLayout(localized))
            root.layoutDirection = View.LAYOUT_DIRECTION_RTL
            val label = root.findViewById<View>(R.id.widget_percentage_label)
            val text = root.findViewById<TextView>(R.id.widget_percentage)
            val rail = root.findViewById<ImageView>(R.id.widget_rail)
            val open = root.findViewById<View>(R.id.widget_open)
            assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS, label.importantForAccessibility)

            fun assertState(fill: Int?, showPercentage: Boolean) {
                val percent = fill?.let { format.format(it / 10_000.0) }
                val visible = showPercentage && percent != null
                assertEquals(if (visible) View.VISIBLE else View.GONE, label.visibility)
                assertEquals(if (visible) percent else "", text.text.toString())
                assertEquals(fill ?: 0, rail.drawable.level)
                val description = if (percent == null) localized.getString(R.string.widget_open_panel_no_level)
                    else localized.getString(R.string.widget_open_panel_with_level, percent)
                assertEquals(description, open.contentDescription.toString())
            }

            assertState(5_000, false)
            VolumeWidget.views(localized, shown, middle).reapply(localized, root)
            assertState(5_000, true)
            VolumeWidget.views(localized, shown, middle.copy(current = 8, adjustable = false)).reapply(localized, root)
            assertState(10_000, true)
            root.measure(exact(dp(112)), exact(dp(48)))
            root.layout(0, 0, dp(112), dp(48))
            assertEquals(0, label.left)
            assertEquals(1, text.layout.lineCount)
            assertEquals(text.text.length, text.layout.getLineEnd(0))
            assertTrue(text.layout.getLineWidth(0) <= text.width - text.paddingLeft - text.paddingRight)

            VolumeWidget.views(localized, shown, middle.copy(max = 2, current = 2, adjustable = false)).reapply(localized, root)
            assertState(null, true)
            VolumeWidget.views(localized, shown, middle).reapply(localized, root)
            assertState(5_000, true)
            VolumeWidget.views(localized, hidden, middle.copy(current = 2)).reapply(localized, root)
            assertState(0, false)
        }
    }

    @Test
    fun onlyClickOpensExplicitImmutablePanelIntent() {
        val intent = VolumeWidget.panelIntent(context, WidgetSettings(), pill = false)
        assertEquals(ComponentName(context, VolumeActivity::class.java), intent.component)
        assertTrue(intent.getBooleanExtra("xyz.serenitty.volume.extra.WIDGET_PANEL", false))
        // A strip with nothing stored opens the full panel in its own horizontal orientation.
        assertEquals(WidgetOpens.FULL_PANEL.name, intent.getStringExtra(EXTRA_WIDGET_OPENS))
        assertEquals(WidgetOrientation.HORIZONTAL.name, intent.getStringExtra(EXTRA_WIDGET_ORIENTATION))

        instrumentation.runOnMainSync {
            val sent = mutableListOf<IntentSender>()
            val host = recordingHost(sent)
            val level = VolumeLevel(2, 8, 5, true)
            val root = VolumeWidget.views(context, VolumeConfig(), level).apply(host, FrameLayout(host))
            val open = root.findViewById<ImageButton>(R.id.widget_open)
            assertEquals(listOf(open), clickTargets(root))
            val percent = NumberFormat.getPercentInstance(context.resources.configuration.locales[0]).format(0.5)
            assertEquals(context.getString(R.string.widget_open_panel_with_level, percent), open.contentDescription.toString())
            assertTrue(open.isFocusable)
            val pending = PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)
            assertNotNull(pending)
            assertTrue(open.performClick())
            assertEquals(listOf(pending!!.intentSender), sent)
        }
    }

    @Test
    fun eachWidgetOpensThePanelThroughItsOwnTokenWithItsOwnSettings() {
        val compact = WidgetSettings(opens = WidgetOpens.COMPACT_STRIP, orientation = WidgetOrientation.APP_SETTING)
        val intent = VolumeWidget.panelIntent(context, compact, pill = false)
        assertEquals(WidgetOpens.COMPACT_STRIP.name, intent.getStringExtra(EXTRA_WIDGET_OPENS))
        assertEquals(WidgetOrientation.APP_SETTING.name, intent.getStringExtra(EXTRA_WIDGET_ORIENTATION))
        assertEquals(
            WidgetOrientation.VERTICAL.name,
            VolumeWidget.panelIntent(context, WidgetSettings(), pill = true).getStringExtra(EXTRA_WIDGET_ORIENTATION),
        )

        instrumentation.runOnMainSync {
            val sent = mutableListOf<IntentSender>()
            val host = recordingHost(sent)
            val level = VolumeLevel(2, 8, 5, true)
            val first = VolumeWidget.views(context, VolumeConfig(), level, FIRST_ID, compact).apply(host, FrameLayout(host))
            val second = VolumeWidget.views(context, VolumeConfig(), level, SECOND_ID).apply(host, FrameLayout(host))
            val pill = VolumePillWidget.views(context, VolumeConfig(), level, null, PILL_ID).apply(host, FrameLayout(host))
            assertTrue(first.findViewById<View>(R.id.widget_open).performClick())
            assertTrue(second.findViewById<View>(R.id.widget_open).performClick())
            assertTrue(pill.findViewById<View>(R.id.widget_pill_open).performClick())

            fun token(id: Int, settings: WidgetSettings, pill: Boolean) = requireNotNull(PendingIntent.getActivity(
                context, id, VolumeWidget.panelIntent(context, settings, pill),
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
            )).intentSender
            assertEquals(
                listOf(token(FIRST_ID, compact, false), token(SECOND_ID, WidgetSettings(), false), token(PILL_ID, WidgetSettings(), true)),
                sent,
            )
            assertEquals("Each widget needs its own token", 3, sent.toSet().size)
        }
    }

    private fun recordingHost(sent: MutableList<IntentSender>) = object : ContextWrapper(context) {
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

    private companion object {
        // Ids no launcher has allocated; the tokens only exist inside this test process.
        const val FIRST_ID = 90_001
        const val SECOND_ID = 90_002
        const val PILL_ID = 90_003
    }

    private fun clickTargets(view: View): List<View> = buildList {
        if (view.hasOnClickListeners()) add(view)
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) addAll(clickTargets(view.getChildAt(index)))
        }
    }

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).roundToInt()

    private fun exact(value: Int): Int = View.MeasureSpec.makeMeasureSpec(value, View.MeasureSpec.EXACTLY)
}
