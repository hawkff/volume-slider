package xyz.serenitty.volume

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.roundToInt

@RunWith(AndroidJUnit4::class)
class FloatingVolumeViewTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val speaker = VolumeLevel(0, 15, 5, true, MediaOutput(listOf(2), devices = listOf(OutputDevice("Phone speaker"))))

    private class FakeVolume(var level: VolumeLevel) : VolumeAccess {
        val writes = mutableListOf<Int>()
        override fun read() = level
        override fun setFromDrag(expected: VolumeLevel, level: Int): VolumeLevel? {
            val target = read().dragTarget(expected, level) ?: return null
            writes += target
            this.level = this.level.copy(current = target)
            return read().takeIf { it.confirms(expected, target) }
        }
    }

    private class RecordingHost : FloatingVolumeView.Host {
        var expands = 0
        var touches = 0
        var moveEnds = 0
        var moveStarts = 0
        override fun expand() { expands++ }
        override fun collapse() = Unit
        override fun touchStarted() { touches++ }
        override fun touchEnded() { touches-- }
        override fun startMove() { moveStarts++ }
        override fun moveBy(pixels: Int) = Unit
        override fun endMove(commit: Boolean) { moveEnds++ }
    }

    private fun FloatingVolumeView.place(config: VolumeConfig, available: Int) {
        showAppearance(config)
        val (along, across) = windowSize(available, expanded = false)
        val horizontal = config.floatingEdge == FloatingEdge.BOTTOM
        val w = if (horizontal) along else across
        val h = if (horizontal) across else along
        measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        layout(0, 0, w, h)
        showState(expanded = false, handleCenter = along / 2)
    }

    private fun View.touch(action: Int, x: Float, y: Float) {
        val now = SystemClock.uptimeMillis()
        val event = MotionEvent.obtain(now, now, action, x, y, 0)
        try { dispatchTouchEvent(event) } finally { event.recycle() }
    }

    /** A two-finger event; the first finger stays at [x], [y] and the second rests beside it. */
    private fun View.twoFingers(action: Int, x: Float, y: Float) {
        val now = SystemClock.uptimeMillis()
        val properties = Array(2) { id -> MotionEvent.PointerProperties().apply { this.id = id; toolType = MotionEvent.TOOL_TYPE_FINGER } }
        val coords = Array(2) { i -> MotionEvent.PointerCoords().apply { this.x = x; this.y = y + i } }
        val event = MotionEvent.obtain(now, now, action or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 2,
            properties, coords, 0, 0, 1f, 1f, 0, 0, 0, 0)
        try { dispatchTouchEvent(event) } finally { event.recycle() }
    }

    private val slop get() = android.view.ViewConfiguration.get(context).scaledTouchSlop.toFloat()

    @Test
    fun handleSizeKeepsTheTouchWidthAndOpacityOnlyChangesThePaint() {
        instrumentation.runOnMainSync {
            val view = FloatingVolumeView(context, VolumeController(FakeVolume(speaker)), RecordingHost())
            for (size in HandleSize.entries) {
                for (opacity in HandleOpacity.entries) {
                    view.place(VolumeConfig(handleSize = size, handleOpacity = opacity), available = 2000)
                    assertEquals(context.dp(size.lengthDp), view.height)
                    assertEquals(context.dp(24), view.width)
                    val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                    view.draw(Canvas(bitmap))
                    val alpha = Color.alpha(bitmap.getPixel(view.width - context.dp(6), view.height / 2))
                    bitmap.recycle()
                    assertEquals(opacity.alpha, alpha / 255f, 0.01f)
                }
            }
        }
    }

    @Test
    fun aSwipeOnTheHandleExpandsAndMovesVolumeFromWhereItWasAtTouchDown() {
        instrumentation.runOnMainSync {
            val media = FakeVolume(speaker)
            val host = RecordingHost()
            val view = FloatingVolumeView(context, VolumeController(media), host)
            view.place(VolumeConfig(), available = 2000)
            val x = view.width / 2f
            val y = view.height / 2f
            view.touch(MotionEvent.ACTION_DOWN, x, y)
            assertEquals("Touch-down writes nothing", emptyList<Int>(), media.writes)
            // Three steps of travel up the pill raise the level by three from where the touch began.
            view.touch(MotionEvent.ACTION_MOVE, x, y - view.dragLength * 3 / 15)
            assertEquals(8, media.level.current)
            assertTrue(host.expands > 0)
            view.touch(MotionEvent.ACTION_UP, x, y - view.dragLength * 3 / 15)
            assertEquals(0, host.touches)
        }
    }

    @Test
    fun onlyACompletedDragUsesTheReleasePosition() {
        instrumentation.runOnMainSync {
            for (end in listOf(MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL)) {
                val media = FakeVolume(speaker)
                val view = FloatingVolumeView(context, VolumeController(media), RecordingHost())
                view.place(VolumeConfig(), available = 2000)
                val x = view.width / 2f
                val y = view.height / 2f
                val step = view.dragLength / 15
                view.touch(MotionEvent.ACTION_DOWN, x, y)
                view.touch(MotionEvent.ACTION_MOVE, x, y - 2 * step)
                view.touch(end, x, y - 3 * step)
                assertEquals(if (end == MotionEvent.ACTION_UP) listOf(7, 8) else listOf(7), media.writes)
            }
        }
    }

    @Test
    fun theBarReservesRoomForThePercentageAndATapWritesNothing() {
        instrumentation.runOnMainSync {
            val media = FakeVolume(speaker)
            val host = RecordingHost()
            val view = FloatingVolumeView(context, VolumeController(media), host)
            val bar = VolumeConfig(floatingStyle = FloatingStyle.BAR, floatingEdge = FloatingEdge.BOTTOM)
            val width = (320 * context.resources.displayMetrics.density).roundToInt()
            view.place(bar, width)
            val full = view.dragLength
            view.place(bar.copy(showPercentage = true), width)
            assertTrue(view.dragLength < full)
            view.touch(MotionEvent.ACTION_DOWN, view.width / 2f, view.height / 2f)
            view.touch(MotionEvent.ACTION_UP, view.width / 2f, view.height / 2f)
            assertEquals(emptyList<Int>(), media.writes)
            assertEquals(0, host.expands)
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 30)
    fun theBarAnnouncesBothTheSystemLevelAndTheLimit() {
        instrumentation.runOnMainSync {
            // An 80% limit on an eight-step stream stops at 6/8 (75%).
            val capped = speaker.copy(max = 8, current = 5, limits = mapOf(speaker.output.devices.single() to VolumeLimit.HIGH))
            val view = FloatingVolumeView(context, VolumeController(FakeVolume(capped)), RecordingHost())
            val bar = VolumeConfig(floatingStyle = FloatingStyle.BAR)
            view.place(bar, available = 2000)
            val steps = context.getString(R.string.panel_level_description, 5, 8)
            assertEquals(context.getString(R.string.panel_level_limited, steps, "6"), view.stateDescription)
            view.showAppearance(bar.copy(showPercentage = true))
            val locale = context.resources.configuration.locales[0]
            val maxPercent = java.text.NumberFormat.getPercentInstance(locale).format(0.75)
            assertEquals(context.getString(R.string.panel_level_limited, capped.percent(locale), maxPercent), view.stateDescription)
        }
    }

    @Test
    fun theBarStopsOfferingForwardStepsAtTheLimit() {
        instrumentation.runOnMainSync {
            val media = FakeVolume(speaker.copy(limits = mapOf(speaker.output.devices.single() to VolumeLimit.LOW)))
            val view = FloatingVolumeView(context, VolumeController(media), RecordingHost())
            view.place(VolumeConfig(floatingStyle = FloatingStyle.BAR), available = 2000)
            assertTrue(view.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null))
            val node = view.createAccessibilityNodeInfo()
            assertEquals(6f, node.rangeInfo.max, 0f)
            assertFalse(node.actionList.contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD))
            assertFalse(view.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null))
            assertEquals(listOf(6), media.writes)
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 30)
    fun rejectedAccessibilityStepAnnouncesTheCurrentLevel() {
        instrumentation.runOnMainSync {
            val media = FakeVolume(speaker)
            val view = FloatingVolumeView(context, VolumeController(media), RecordingHost())
            view.place(VolumeConfig(floatingStyle = FloatingStyle.BAR), available = 2000)
            media.level = speaker.copy(current = 8)
            assertFalse(view.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null))
            assertTrue(media.writes.isEmpty())
            assertEquals(context.getString(R.string.panel_level_description, 8, 15), view.stateDescription)
        }
    }

    @Test
    fun theCollapsedHandleOnlyOpensAndTheExpandedPillStepsAndMutes() {
        instrumentation.runOnMainSync {
            val media = FakeVolume(speaker)
            val host = RecordingHost()
            val view = FloatingVolumeView(context, VolumeController(media), host)
            view.place(VolumeConfig(), available = 2000)
            val collapsed = view.createAccessibilityNodeInfo()
            assertNull(collapsed.rangeInfo)
            assertTrue(collapsed.isClickable)
            assertFalse(view.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null))
            assertTrue(view.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null))
            assertEquals(1, host.expands)
            assertEquals("Opening writes nothing", emptyList<Int>(), media.writes)

            view.showState(expanded = true, handleCenter = view.height / 2)
            val expanded = view.createAccessibilityNodeInfo()
            assertNotNull(expanded.rangeInfo)
            assertTrue(view.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null))
            assertTrue(view.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null))
            assertTrue(view.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null))
            assertEquals(listOf(6, 0, 6), media.writes)
        }
    }

    @Test
    fun aSwipeAwayFromTheEdgeOpensThePillAndTheSameFingerThenDrags() {
        instrumentation.runOnMainSync {
            val media = FakeVolume(speaker)
            val host = RecordingHost()
            val view = FloatingVolumeView(context, VolumeController(media), host)
            view.place(VolumeConfig(), available = 2000)
            val x = view.width / 2f
            val y = view.height / 2f
            val inward = x - 2 * slop
            view.touch(MotionEvent.ACTION_DOWN, x, y)
            view.touch(MotionEvent.ACTION_MOVE, inward, y)
            assertTrue(host.expands > 0)
            assertEquals(emptyList<Int>(), media.writes)
            // Along-edge travel past the inward movement now drives volume from where it was at touch-down.
            val up = maxOf(view.dragLength * 3 / 15, 4 * slop)
            view.touch(MotionEvent.ACTION_MOVE, inward, y - up)
            assertEquals(speaker.relativeDragTarget(inward - x, -up, view.dragLength, false, false), media.level.current)
            view.touch(MotionEvent.ACTION_UP, inward, y - up)
        }
    }

    @Test
    fun aSecondFingerOrAReleaseBeyondSlopIsNotATap() {
        instrumentation.runOnMainSync {
            val media = FakeVolume(speaker)
            val host = RecordingHost()
            val view = FloatingVolumeView(context, VolumeController(media), host)
            view.place(VolumeConfig(), available = 2000)
            val x = view.width / 2f
            val y = view.height / 2f
            view.touch(MotionEvent.ACTION_DOWN, x, y)
            view.twoFingers(MotionEvent.ACTION_POINTER_DOWN, x, y)
            view.twoFingers(MotionEvent.ACTION_POINTER_UP, x, y)
            view.touch(MotionEvent.ACTION_UP, x, y)
            assertEquals(0, host.expands)

            view.touch(MotionEvent.ACTION_DOWN, x, y)
            view.touch(MotionEvent.ACTION_UP, x - 3 * slop, y)
            assertEquals(0, host.expands)
            assertEquals(emptyList<Int>(), media.writes)
        }
    }

    @Test
    fun alongEdgeTravelShorterThanTheInwardTravelStillDrags() {
        instrumentation.runOnMainSync {
            val media = FakeVolume(speaker)
            val view = FloatingVolumeView(context, VolumeController(media), RecordingHost())
            view.place(VolumeConfig(), available = 2000)
            val x = view.width / 2f
            val y = view.height / 2f
            val inward = x - dp(80)
            view.touch(MotionEvent.ACTION_DOWN, x, y)
            view.touch(MotionEvent.ACTION_MOVE, inward, y)
            view.touch(MotionEvent.ACTION_MOVE, inward, y - dp(40))
            assertEquals(speaker.relativeDragTarget(inward - x, -dp(40), view.dragLength, false, false), media.level.current)
            assertTrue(media.level.current > speaker.current)
            view.touch(MotionEvent.ACTION_UP, inward, y - dp(40))
        }
    }

    @Test
    fun movingPastSlopInAnyDirectionEndsTheTapEvenWithoutADrag() {
        instrumentation.runOnMainSync {
            val host = RecordingHost()
            val view = FloatingVolumeView(context, VolumeController(FakeVolume(speaker)), host)
            view.place(VolumeConfig(), available = 2000)
            val x = view.width / 2f
            val y = view.height / 2f
            // Diagonal: each axis stays within slop, the distance does not.
            val step = 0.8f * slop
            view.touch(MotionEvent.ACTION_DOWN, x, y)
            view.touch(MotionEvent.ACTION_MOVE, x - step, y - step)
            view.touch(MotionEvent.ACTION_UP, x, y)
            assertEquals(0, host.expands)
        }
    }

    @Test
    fun aCancelledGestureNeitherWritesNorEndsAMove() {
        instrumentation.runOnMainSync {
            val media = FakeVolume(speaker)
            val host = RecordingHost()
            val view = FloatingVolumeView(context, VolumeController(media), host)
            view.place(VolumeConfig(), available = 2000)
            val x = view.width / 2f
            val y = view.height / 2f
            view.touch(MotionEvent.ACTION_DOWN, x, y)
            view.cancelGesture()
            view.touch(MotionEvent.ACTION_MOVE, x, y - view.dragLength / 2)
            view.touch(MotionEvent.ACTION_UP, x, y - view.dragLength / 2)
            assertEquals(emptyList<Int>(), media.writes)
            assertEquals(0, host.moveEnds)
            assertEquals(0, host.expands)
            assertEquals(0, host.touches)
        }
    }

    @Test
    fun aSecondFingerEndsADragForTheRestOfTheTouch() {
        instrumentation.runOnMainSync {
            val media = FakeVolume(speaker)
            val view = FloatingVolumeView(context, VolumeController(media), RecordingHost())
            view.place(VolumeConfig(), available = 2000)
            val x = view.width / 2f
            val y = view.height / 2f
            val step = view.dragLength / 15
            view.touch(MotionEvent.ACTION_DOWN, x, y)
            view.touch(MotionEvent.ACTION_MOVE, x, y - 2 * step)
            val written = media.writes.toList()
            assertTrue(written.isNotEmpty())
            view.twoFingers(MotionEvent.ACTION_POINTER_DOWN, x, y - 2 * step)
            view.touch(MotionEvent.ACTION_MOVE, x, y - 6 * step)
            view.touch(MotionEvent.ACTION_UP, x, y - 6 * step)
            assertEquals(written, media.writes)
        }
    }

    @Test
    fun aRepositionCancelledByARotationIsNeitherSavedNorRestoredWhenTheFingerLifts() {
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            val host = RecordingHost()
            lateinit var view: FloatingVolumeView
            scenario.onActivity { activity ->
                view = FloatingVolumeView(activity, VolumeController(FakeVolume(speaker)), host)
                view.showAppearance(VolumeConfig())
                val (along, across) = view.windowSize(2000, expanded = false)
                // Attached, so the long press fires on its own after its delay.
                activity.addContentView(view, FrameLayout.LayoutParams(across, along))
                view.showState(expanded = false, handleCenter = along / 2)
            }
            instrumentation.waitForIdleSync()
            instrumentation.runOnMainSync { view.touch(MotionEvent.ACTION_DOWN, view.width / 2f, view.height / 2f) }
            SystemClock.sleep(800)
            instrumentation.waitForIdleSync()
            assertEquals(1, host.moveStarts)
            instrumentation.runOnMainSync {
                view.touch(MotionEvent.ACTION_MOVE, view.width / 2f, view.height / 2f + dp(40))
                // The service does this at once on a configuration change; its relayout is still queued when the finger lifts.
                view.cancelGesture()
                view.touch(MotionEvent.ACTION_UP, view.width / 2f, view.height / 2f + dp(40))
            }
            assertEquals("Nothing is saved under the new orientation or put back", 0, host.moveEnds)
        }
    }

    private fun dp(value: Int): Float = value * context.resources.displayMetrics.density
}
