package xyz.serenitty.volume

import android.content.Intent
import android.os.SystemClock
import android.provider.Settings
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.inspector.WindowInspector
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.ceil

@RunWith(AndroidJUnit4::class)
class FloatingLifecycleTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Test
    fun startWithoutOverlayAccessLeavesServiceOff() {
        assumeFalse(Settings.canDrawOverlays(context))
        ActivityScenario.launch(SettingsActivity::class.java).use { activity ->
            awaitFocus(activity)
            activity.onActivity { FloatingVolumeService.launch(it) }
            assertEquals(FloatingVolumeService.State.STOPPED, FloatingVolumeService.state)
        }
    }

    // Run on an unlocked test device with overlay access granted and -e exerciseFloatingSlider true.
    @Test
    @SdkSuppress(minSdkVersion = 29)
    fun explicitStartLiveDragExternalVolumeChangeAndStop() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("exerciseFloatingSlider") == "true")
        assumeTrue(Settings.canDrawOverlays(context))
        val media = MediaVolume(context)
        val before = media.read()
        assumeTrue(before.adjustable && before.limit == VolumeLimit.OFF && before.max - before.min >= 3)
        ActivityScenario.launch(SettingsActivity::class.java).use { activity ->
            awaitFocus(activity)
            try {
                assertEquals(FloatingVolumeService.State.STOPPED, FloatingVolumeService.state)
                activity.onActivity { FloatingVolumeService.launch(it) }
                await { FloatingVolumeService.state == FloatingVolumeService.State.RUNNING }
                assertEquals(before, media.read())
                instrumentation.runOnMainSync {
                    val view = WindowInspector.getGlobalWindowViews().filterIsInstance<FloatingVolumeView>().single()
                    val horizontal = ConfigStore.read(context).floatingEdge == FloatingEdge.BOTTOM
                    val rtl = view.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
                    val step = view.dragLength / (before.max - before.min)
                    // Travel in whole steps past this device's touch slop, so the move claims the drag.
                    val steps = ceil((ViewConfiguration.get(context).scaledTouchSlop + 1) / step).toInt()
                    val direction = if (before.current + 1 + steps <= before.max) 1 else -1
                    assumeTrue(before.current + (1 + steps) * direction in before.min..before.max)
                    val down = SystemClock.uptimeMillis()
                    // Along-edge travel that moves volume [count] steps in [direction].
                    fun travel(count: Int) = count * direction * step * if (horizontal && rtl) -1 else 1
                    fun touch(action: Int, along: Float) {
                        val x = view.width / 2f + if (horizontal) along else 0f
                        val y = view.height / 2f - if (horizontal) 0f else along
                        val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0)
                        try { view.dispatchTouchEvent(event) } finally { event.recycle() }
                    }
                    // Change volume before the overlay rereads it and before the finger goes down.
                    media.setFromDrag(before, before.current + direction)
                    touch(MotionEvent.ACTION_DOWN, 0f)
                    val start = media.read()
                    assertEquals("Touch down must not replay the cached level", before.current + direction, start.current)
                    val along = travel(steps)
                    touch(MotionEvent.ACTION_MOVE, along)
                    val dx = if (horizontal) along else 0f
                    val dy = if (horizontal) 0f else -along
                    assertEquals(start.relativeDragTarget(dx, dy, view.dragLength, horizontal, rtl), media.read().current)
                    assertEquals(before.current + (1 + steps) * direction, media.read().current)
                    // A change during this same drag must block the remaining move and lift.
                    media.setFromDrag(media.read(), before.current)
                    touch(MotionEvent.ACTION_MOVE, 0f)
                    touch(MotionEvent.ACTION_UP, 0f)
                    assertEquals("A stale drag must not overwrite the external change", before, media.read())
                }
            } finally {
                try {
                    context.stopService(Intent(context, FloatingVolumeService::class.java))
                    await { FloatingVolumeService.state == FloatingVolumeService.State.STOPPED }
                } finally {
                    media.setFromDrag(media.read(), before.current)
                }
            }
        }
    }

    private fun awaitFocus(activity: ActivityScenario<SettingsActivity>) = await {
        var focused = false
        activity.onActivity { focused = it.hasWindowFocus() }
        focused
    }

    private fun await(condition: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 5000
        while (!condition() && SystemClock.uptimeMillis() < end) SystemClock.sleep(40)
        assertTrue(condition())
    }
}
