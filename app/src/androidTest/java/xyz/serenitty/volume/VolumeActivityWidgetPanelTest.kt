package xyz.serenitty.volume

import android.content.Context
import android.graphics.Rect
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VolumeActivityWidgetPanelTest {
    @Test
    fun widgetIntentShowsSliderInTheWidgetsOrientation() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("volume_panel", Context.MODE_PRIVATE)
        val key = "horizontal_slider"
        val original = if (prefs.contains(key)) prefs.getBoolean(key, false) else null
        try {
            for (saved in listOf(false, true)) {
                prefs.edit().putBoolean(key, saved).apply()
                val cases = listOf(
                    VolumeWidget.panelIntent(context, WidgetSettings(), pill = true) to false,
                    VolumeWidget.panelIntent(context, WidgetSettings(), pill = false) to true,
                    VolumeWidget.panelIntent(context, WidgetSettings(orientation = WidgetOrientation.APP_SETTING), pill = true) to saved,
                )
                for ((intent, horizontal) in cases) {
                    ActivityScenario.launch<VolumeActivity>(intent).use {
                        val slider = Rect().also { awaitVisibleSlider().getBoundsInScreen(it) }
                        assertTrue(
                            "Expected ${if (horizontal) "wide" else "tall"} slider, found $slider",
                            if (horizontal) slider.width() > slider.height() else slider.height() > slider.width(),
                        )
                    }
                }
            }
        } finally {
            val editor = prefs.edit()
            if (original == null) editor.remove(key) else editor.putBoolean(key, original)
            editor.apply()
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 30)
    fun compactPanelKeepsItsRangeAndAnnouncesTheSelectedReadout() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val original = ConfigStore.read(context)
        val media = MediaVolume(context)
        try {
            for (showPercentage in listOf(false, true)) {
                ConfigStore.write(context, original.copy(showPercentage = showPercentage))
                val compact = WidgetSettings(opens = WidgetOpens.COMPACT_STRIP)
                ActivityScenario.launch<VolumeActivity>(VolumeWidget.panelIntent(context, compact, pill = false)).use {
                    awaitVisibleSlider { slider ->
                        val level = media.read()
                        val steps = if (level.max > level.min) {
                            context.getString(R.string.panel_level_description, level.current, level.max)
                        } else context.getString(R.string.panel_volume_fixed)
                        val percentage = level.percent(context.resources.configuration.locales[0])
                        val value = if (showPercentage) percentage ?: steps else steps
                        val expected = if (level.limit == VolumeLimit.OFF || level.max <= level.min) value else {
                            val cap = level.limit.level(level.min, level.max)
                            val maximum = if (showPercentage) {
                                level.copy(current = cap).percent(context.resources.configuration.locales[0])
                            } else cap.toString()
                            context.getString(R.string.panel_level_limited, value, maximum)
                        }
                        expected == slider.stateDescription?.toString() && level.current.toFloat() == slider.rangeInfo.current
                    }
                }
            }
        } finally {
            ConfigStore.write(context, original)
        }
    }

    private fun awaitVisibleSlider(matches: (AccessibilityNodeInfo) -> Boolean = { true }): AccessibilityNodeInfo {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val label = context.getString(R.string.panel_media_volume)
        val automation = instrumentation.uiAutomation
        val deadline = SystemClock.uptimeMillis() + 5_000
        while (SystemClock.uptimeMillis() < deadline) {
            val root = automation.rootInActiveWindow
            if (root != null && root.packageName?.toString() == context.packageName) {
                root.findVisibleSlider(label)?.let { if (matches(it)) return it }
            }
            SystemClock.sleep(40)
        }
        error("No matching media slider within five seconds")
    }

    private fun AccessibilityNodeInfo.findVisibleSlider(label: String): AccessibilityNodeInfo? {
        if (isVisibleToUser && rangeInfo != null && contentDescription?.toString() == label &&
            !Rect().also { getBoundsInScreen(it) }.isEmpty
        ) return this
        for (index in 0 until childCount) {
            getChild(index)?.findVisibleSlider(label)?.let { return it }
        }
        return null
    }
}
