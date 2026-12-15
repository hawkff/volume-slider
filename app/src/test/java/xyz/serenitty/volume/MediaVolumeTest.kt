package xyz.serenitty.volume

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class MediaVolumeTest {
    @Test
    fun displayPercentUsesTheMediaRangeAndNeverInventsALevel() {
        val level = VolumeLevel(min = 2, max = 8, current = 5, adjustable = true)
        assertEquals("50%", level.percent(Locale.US))
        assertEquals("0%", level.copy(current = 0).percent(Locale.US))
        assertEquals("100%", level.copy(current = 10).percent(Locale.US))
        assertEquals("53%", VolumeLevel(0, 15, 8, true).percent(Locale.US))
        assertNull(level.copy(max = 2).percent(Locale.US))
    }

    @Test
    fun dragStartedOnHeadphonesCannotReplayItsLevelOnAQuieterSpeaker() {
        val headphones = VolumeLevel(0, 15, 12, true)
        val speaker = headphones.copy(current = 2)

        assertEquals(11, headphones.dragTarget(headphones, 11))
        assertNull(speaker.dragTarget(headphones, 11))
    }

    @Test
    fun dragCannotContinueAfterAnOutputSwapAtTheSameLevel() {
        val headphones = VolumeLevel(0, 15, 12, true, MediaOutput(listOf(7)))
        val speaker = headphones.copy(output = MediaOutput(listOf(2)))

        assertNull(speaker.dragTarget(headphones, 11))
        assertFalse(speaker.copy(current = 11).confirms(headphones, 11))
        assertTrue(headphones.copy(current = 11).confirms(headphones, 11))
        assertFalse(headphones.copy(current = 10).confirms(headphones, 11))
        assertFalse(headphones.copy(current = 11, adjustable = false).confirms(headphones, 11))
    }

    @Test
    fun changingTheRangeDuringAWriteStopsTheDrag() {
        val start = VolumeLevel(0, 15, 5, true)
        assertFalse(start.copy(current = 6, max = 10).confirms(start, 6))
        assertFalse(start.copy(current = 6, min = 1).confirms(start, 6))
    }

    @Test
    fun olderAndroidRouteSwapWithTheSameDevicesBlocksTheDrag() {
        val speaker = VolumeLevel(0, 15, 8, true, MediaOutput(listOf(2, 9), legacyRoute = "Phone|0|0"))
        val headphones = speaker.copy(output = MediaOutput(listOf(2, 9), legacyRoute = "Headphones|0|0"))

        assertNull(headphones.dragTarget(speaker, 9))
        assertFalse(speaker.output.certain)
        assertTrue(MediaOutput(listOf(2)).certain)
    }

    @Test
    fun relativeDragMovesUpForLouderAndSpansTheRangeOverTheFullLength() {
        val level = VolumeLevel(0, 15, 5, true)

        assertEquals(5, level.relativeDragTarget(dx = 300f, dy = 0f, length = 300f, horizontal = false, rtl = false))
        assertEquals(7, level.relativeDragTarget(0f, dy = -40f, length = 300f, horizontal = false, rtl = false))
        assertEquals(3, level.relativeDragTarget(0f, dy = 40f, length = 300f, horizontal = false, rtl = false))
        assertEquals(15, level.copy(current = 0).relativeDragTarget(0f, -300f, 300f, horizontal = false, rtl = false))
        assertEquals(0, level.copy(current = 15).relativeDragTarget(0f, 300f, 300f, horizontal = false, rtl = false))
    }

    @Test
    fun relativeDragClampsToTheRangeAndIgnoresAnEmptyLength() {
        val level = VolumeLevel(2, 8, 5, true)

        assertEquals(8, level.relativeDragTarget(0f, -1000f, 100f, horizontal = false, rtl = false))
        assertEquals(2, level.relativeDragTarget(0f, 1000f, 100f, horizontal = false, rtl = false))
        assertEquals(5, level.relativeDragTarget(0f, -50f, 0f, horizontal = false, rtl = false))
    }

    @Test
    fun horizontalRelativeDragFollowsTheLayoutDirection() {
        val level = VolumeLevel(0, 10, 5, true)

        assertEquals(7, level.relativeDragTarget(dx = 20f, dy = -90f, length = 100f, horizontal = true, rtl = false))
        assertEquals(3, level.relativeDragTarget(dx = 20f, dy = -90f, length = 100f, horizontal = true, rtl = true))
        assertEquals(8, level.relativeDragTarget(dx = -30f, dy = 0f, length = 100f, horizontal = true, rtl = true))
    }

    @Test
    fun writableTargetClampsToTheMediaRange() {
        val volume = VolumeLevel(min = 2, max = 8, current = 5, adjustable = true)

        assertEquals(2, volume.writableTarget(0))
        assertEquals(8, volume.writableTarget(10))
    }

    @Test
    fun writableTargetSkipsFixedAndUnchangedVolume() {
        val fixed = VolumeLevel(min = 2, max = 8, current = 5, adjustable = false)
        val atMinimum = VolumeLevel(min = 2, max = 8, current = 2, adjustable = true)

        assertNull(fixed.writableTarget(6))
        assertNull(atMinimum.writableTarget(0))
    }
}
