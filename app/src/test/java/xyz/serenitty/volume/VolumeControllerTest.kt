package xyz.serenitty.volume

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VolumeControllerTest {
    private val phone = OutputDevice("Phone speaker")
    private val speaker = VolumeLevel(0, 15, 5, true, MediaOutput(listOf(2)))
    private val headphones = speaker.copy(output = MediaOutput(listOf(9)))

    private class FakeVolume(var level: VolumeLevel) : VolumeAccess {
        val writes = mutableListOf<Int>()
        var refuse = false
        override fun read() = level
        override fun setFromDrag(expected: VolumeLevel, level: Int): VolumeLevel? {
            if (refuse) return null
            val target = read().dragTarget(expected, level) ?: return null
            writes += target
            this.level = this.level.copy(current = target)
            return read().takeIf { it.confirms(expected, target) }
        }
    }

    @Test
    fun keyStepFromAStaleShownLevelWritesNothingOnTheNewOutput() {
        val media = FakeVolume(speaker)
        val controller = VolumeController(media)
        val shown = controller.level
        media.level = headphones
        controller.forget()
        // The pill has not recomposed yet and still shows the speaker level.
        controller.step(shown, 1)
        controller.set(shown, 9)
        assertEquals(emptyList<Int>(), media.writes)

        controller.step(controller.level, 1)
        assertEquals(listOf(6), media.writes)
    }

    @Test
    fun muteTapIsCancelledWhenTheOutputChangedDuringThePress() {
        val media = FakeVolume(speaker.copy(current = 12))
        val controller = VolumeController(media)
        val press = controller.startDrag()
        media.level = headphones.copy(current = 12)
        controller.toggleMute(press)
        assertEquals(emptyList<Int>(), media.writes)

        controller.toggleMute(controller.startDrag())
        assertEquals(listOf(0), media.writes)
    }

    @Test
    fun anOutputChangeCancelsTheDragUntilTheNextTouch() {
        val media = FakeVolume(speaker)
        val controller = VolumeController(media)
        val drag = controller.startDrag()
        assertTrue(controller.dragTo(drag, 6))
        controller.forget()
        assertFalse(controller.dragTo(drag, 7))
        assertEquals(listOf(6), media.writes)

        val next = controller.startDrag()
        assertTrue(controller.dragTo(next, 7))
    }

    @Test
    fun echoesOfTheDragsOwnStepsKeepItAliveEvenWhenLate() {
        val media = FakeVolume(speaker)
        val controller = VolumeController(media)
        val drag = controller.startDrag()
        assertTrue(controller.dragTo(drag, 6))
        assertTrue(controller.dragTo(drag, 7))
        controller.hint(6) // The first step's broadcast arrives after the second step.
        assertTrue(controller.dragTo(drag, 8))
        controller.hint(7)
        controller.hint(8)
        assertTrue(controller.dragTo(drag, 9))
        // Each echo counts once: a second 6 is someone else's.
        controller.hint(6)
        assertFalse(controller.dragTo(drag, 10))
        assertEquals(listOf(6, 7, 8, 9), media.writes)
    }

    @Test
    fun theUnmutedBroadcastOfADragLeavingTheMinimumKeepsItAlive() {
        val media = FakeVolume(speaker.copy(current = 0))
        val controller = VolumeController(media)
        val drag = controller.startDrag()
        assertTrue(controller.dragTo(drag, 1))
        controller.hint(null)
        controller.hint(1)
        assertTrue(controller.dragTo(drag, 2))
        assertEquals(listOf(1, 2), media.writes)
    }

    @Test
    fun anUnmatchedBroadcastEqualToTheShownLevelCancelsTheDrag() {
        val media = FakeVolume(speaker)
        val controller = VolumeController(media)
        val drag = controller.startDrag()
        // Another app went 5 -> 6 -> 5 and Android delivered only the last broadcast.
        controller.hint(5)
        assertFalse(controller.dragTo(drag, 7))
        assertEquals(emptyList<Int>(), media.writes)
    }

    @Test
    fun aDelayedBroadcastOfAnEarlierOwnWriteKeepsTheMutedLevel() {
        val media = FakeVolume(speaker)
        val controller = VolumeController(media)
        assertTrue(controller.dragTo(controller.startDrag(), 8))
        controller.toggleMute()
        controller.hint(8) // The drag's broadcast arrives after the mute.
        controller.hint(0)
        controller.toggleMute()
        assertEquals(listOf(8, 0, 8), media.writes)
    }

    @Test
    fun anOutsideBroadcastWhileMutedForgetsTheMutedLevel() {
        val media = FakeVolume(speaker)
        val controller = VolumeController(media)
        assertTrue(controller.dragTo(controller.startDrag(), 8))
        controller.toggleMute()
        controller.hint(4)
        controller.toggleMute()
        assertEquals(listOf(8, 0, 1), media.writes)
    }

    @Test
    fun aFailedUnmuteKeepsTheMutedLevelForTheRetry() {
        val media = FakeVolume(speaker)
        val controller = VolumeController(media)
        assertTrue(controller.dragTo(controller.startDrag(), 8))
        controller.toggleMute()
        media.refuse = true
        controller.toggleMute()
        media.refuse = false
        controller.toggleMute()
        assertEquals(listOf(8, 0, 8), media.writes)
    }

    @Test
    fun aRejectedStepDoesNotHideAnOutsideChangeToTheSameValue() {
        val media = FakeVolume(speaker)
        val controller = VolumeController(media)
        val shown = controller.level
        media.level = headphones
        controller.forget()
        controller.step(shown, 1) // Rejected at 6: the shown level is stale.

        val drag = controller.startDrag()
        assertEquals(5, drag.start.current)
        // Another app moves 5 -> 6 -> 5 before any reread; only the broadcasts show it.
        controller.hint(6)
        controller.hint(5)
        assertFalse(controller.dragTo(drag, 7))
        assertEquals(emptyList<Int>(), media.writes)
    }

    @Test
    fun noWriteHappensWhileTheHostDisallowsIt() {
        val media = FakeVolume(speaker)
        var allowed = false
        val controller = VolumeController(media, mayWrite = { allowed })
        val drag = controller.startDrag()
        assertFalse(controller.dragTo(drag, 6))
        controller.step(controller.level, 1)
        controller.toggleMute()
        assertEquals(emptyList<Int>(), media.writes)

        allowed = true
        controller.step(controller.level, 1)
        assertEquals(listOf(6), media.writes)
    }

    @Test
    fun aDragAcceptsOnlyBroadcastsOfItsOwnAcknowledgedLevel() {
        val media = FakeVolume(speaker)
        val controller = VolumeController(media)
        assertTrue(controller.dragTo(controller.startDrag(), 8))
        media.level = media.level.copy(current = 5)
        controller.invalidate()
        val drag = controller.startDrag()
        assertEquals(5, drag.start.current)
        controller.hint(8) // Our old write's broadcast, or someone else's 8: either way the drag stops.
        controller.hint(5)
        assertFalse(controller.dragTo(drag, 6))

        assertTrue(controller.dragTo(controller.startDrag(), 6))
        media.level = media.level.copy(current = 7)
        controller.invalidate()
        val next = controller.startDrag()
        controller.hint(6)
        controller.hint(7)
        assertFalse(controller.dragTo(next, 8))
        assertEquals(listOf(8, 6), media.writes)
    }

    @Test
    fun aBroadcastWithoutAValueCancelsTheDrag() {
        val media = FakeVolume(speaker)
        val controller = VolumeController(media)
        val drag = controller.startDrag()
        controller.hint(null)
        assertFalse(controller.dragTo(drag, 6))
        assertEquals(emptyList<Int>(), media.writes)
    }

    @Test
    fun anOutsideReturnToAnOwnValueWhileMutedForgetsTheMutedLevel() {
        val media = FakeVolume(speaker)
        val controller = VolumeController(media)
        assertTrue(controller.dragTo(controller.startDrag(), 8))
        controller.hint(8) // Consumes the drag's own broadcast.
        controller.toggleMute()
        controller.hint(0) // Consumes the mute's own broadcast.
        // Another app goes 0 -> 8 -> 0 before any reread.
        controller.hint(8)
        controller.hint(0)
        controller.toggleMute()
        assertEquals(listOf(8, 0, 1), media.writes)
    }

    @Test
    fun anUnmatchedBroadcastEqualToTheShownLevelCancelsAMutePress() {
        val media = FakeVolume(speaker)
        val controller = VolumeController(media)
        val press = controller.startDrag()
        // Someone else's round trip can end on the level the press saw; only our own echo is harmless.
        controller.hint(press.start.current)
        controller.toggleMute(press)
        assertEquals(emptyList<Int>(), media.writes)
    }

    @Test
    fun unmuteAfterAnUnobservedIntervalGoesOneStepAboveTheMinimum() {
        val media = FakeVolume(speaker.copy(current = 9))
        val controller = VolumeController(media)
        controller.toggleMute(controller.startDrag())
        controller.hint(0)
        // The floating slider was hidden: nothing saw what happened to the volume in between.
        controller.forget()
        controller.toggleMute(controller.startDrag())
        assertEquals(listOf(0, 1), media.writes)
    }

    @Test
    fun anEchoOfAWriteBeforeAnUnobservedIntervalCancelsALaterMutePress() {
        val media = FakeVolume(speaker)
        val controller = VolumeController(media)
        assertTrue(controller.dragTo(controller.startDrag(), 8))
        // Hidden before the broadcast arrived; afterwards nobody can tell it from someone else's 8.
        controller.forget()
        val press = controller.startDrag()
        controller.hint(8)
        controller.toggleMute(press)
        assertEquals(listOf(8), media.writes)
    }

    @Test
    fun theLimitStopsDragsStepsAndUnmuteButNeverBlocksGoingDown() {
        val media = FakeVolume(speaker.copy(limits = mapOf(phone to VolumeLimit.MEDIUM)))
        val controller = VolumeController(media)
        val drag = controller.startDrag()
        assertTrue(controller.dragTo(drag, 12))
        assertTrue("Staying past the limit keeps the drag alive", controller.dragTo(drag, 15))
        assertTrue(controller.dragTo(drag, 7))
        assertTrue(controller.dragTo(drag, 11))
        controller.step(controller.level, 1)
        controller.set(controller.level, 15)
        assertEquals(listOf(9, 7, 9), media.writes)

        // The side keys went past the limit: Volume can lower it, and unmuting returns to the limit.
        media.level = media.level.copy(current = 14)
        controller.forget()
        controller.step(controller.level, 1)
        controller.step(controller.level, -1)
        controller.toggleMute()
        controller.toggleMute()
        assertEquals(listOf(9, 7, 9, 13, 0, 9), media.writes)
    }

    @Test
    fun limitsRoundDownOnUnevenRanges() {
        assertEquals(listOf(15, 12, 9, 6), VolumeLimit.entries.map { it.level(0, 15) })
        assertEquals(3, VolumeLimit.LOW.level(1, 8))
        assertEquals(1, VolumeLimit.LOW.level(1, 2))
        assertEquals(2, VolumeLimit.OFF.level(2, 2))
    }

    @Test
    fun simultaneousOutputsHonorTheLowestLimitInEitherOrder() {
        val buds = OutputDevice("Buds") to VolumeLimit.LOW
        val uncapped = phone to VolumeLimit.OFF
        for (pair in listOf(mapOf(uncapped, buds), mapOf(buds, uncapped))) {
            val level = speaker.copy(limits = pair)
            assertEquals(6, level.writableTarget(15))
            assertEquals(null, level.copy(current = 0).writableTarget(-1))
        }
    }

    @Test
    fun aChangedLimitStopsAnOldDragAndDoesNotFollowTheNextOutput() {
        val media = FakeVolume(speaker)
        val controller = VolumeController(media)
        val drag = controller.startDrag()
        media.level = speaker.copy(limits = mapOf(phone to VolumeLimit.LOW))
        assertFalse(controller.dragTo(drag, 14))
        assertTrue(controller.set(controller.level, 14))
        media.level = headphones
        controller.forget()
        assertTrue(controller.set(controller.level, 14))
        assertEquals(listOf(6, 14), media.writes)
    }
}
