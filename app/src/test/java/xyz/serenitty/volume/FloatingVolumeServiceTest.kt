package xyz.serenitty.volume

import org.junit.Assert.assertEquals
import org.junit.Test

class FloatingVolumeServiceTest {
    @Test
    fun floatingSliderWidthUsesConfiguredFractionOfInsetSafeWidth() {
        assertEquals(160, floatingSliderWidth(320, 48, BarLength.SHORT))
        assertEquals(240, floatingSliderWidth(320, 48, BarLength.MEDIUM))
        assertEquals(320, floatingSliderWidth(320, 48, BarLength.FULL))
    }

    @Test
    fun floatingSliderWidthKeepsTheTouchTargetInANarrowWindow() {
        assertEquals(48, floatingSliderWidth(80, 48, BarLength.SHORT))
        assertEquals(48, floatingSliderWidth(0, 48, BarLength.FULL))
    }

    @Test
    fun edgeOffsetPlacesTheWindowWithinTheFreeTravel() {
        assertEquals(0, edgeOffset(0f, 1000, 200))
        assertEquals(400, edgeOffset(0.5f, 1000, 200))
        assertEquals(800, edgeOffset(1f, 1000, 200))
        // A saved position outside the range, or a window longer than the edge, stays on screen.
        assertEquals(800, edgeOffset(3f, 1000, 200))
        assertEquals(0, edgeOffset(0.5f, 100, 200))
    }

    @Test
    fun edgePositionInvertsTheOffsetAndClampsAMoveToTheEdge() {
        assertEquals(0.25f, edgePosition(200, 1000, 200), 0f)
        assertEquals(0f, edgePosition(-50, 1000, 200), 0f)
        assertEquals(1f, edgePosition(950, 1000, 200), 0f)
        assertEquals(0.5f, edgePosition(0, 200, 200), 0f)
        assertEquals(edgeOffset(0.25f, 1000, 200), edgeOffset(edgePosition(200, 1000, 200), 1000, 200))
    }

    @Test
    fun centeredOffsetKeepsAnExpandedPillOnScreen() {
        assertEquals(400, centeredOffset(500, 200, 1000))
        assertEquals(0, centeredOffset(50, 200, 1000))
        assertEquals(800, centeredOffset(990, 200, 1000))
        assertEquals(0, centeredOffset(50, 300, 200))
    }

    @Test
    fun aNarrowBarDropsThePercentageBadgeBeforeItShortensTheTrack() {
        // The narrowest bar is one 48 dp touch target: 132 px at 2.75x, with 33 px padding at each end.
        val narrowest = floatingSliderWidth(80, 132, BarLength.SHORT)
        assertEquals(0, barLabelSlot(narrowest, 33, 100, 132))
        assertEquals(0, barLabelSlot(297, 33, 100, 132))
        assertEquals(100, barLabelSlot(298, 33, 100, 132))
    }
}

