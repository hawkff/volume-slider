package xyz.serenitty.volume

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VolumeControllerTest {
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
        controller.outputChanged()
        // The pill has not recomposed yet and still shows the speaker level.
        controller.actions.onStep(shown, 1)
        controller.actions.onSet(shown, 9)
        assertEquals(emptyList<Int>(), media.writes)

        controller.actions.onStep(controller.level, 1)
        assertEquals(listOf(6), media.writes)
    }

    @Test
    fun muteTapIsCancelledWhenTheOutputChangedDuringThePress() {
        val media = FakeVolume(speaker.copy(current = 12))
        val controller = VolumeController(media)
        val press = controller.actions.onDragStart()
        media.level = headphones.copy(current = 12)
        controller.actions.onToggleMute(press)
        assertEquals(emptyList<Int>(), media.writes)

        controller.actions.onToggleMute(controller.actions.onDragStart())
        assertEquals(listOf(0), media.writes)
    }

    @Test
    fun anOutputChangeCancelsTheDragUntilTheNextTouch() {
        val media = FakeVolume(speaker)
        val controller = VolumeController(media)
        val drag = controller.actions.onDragStart()
        assertTrue(controller.actions.onDragTo(drag, 6))
        controller.outputChanged()
        assertFalse(controller.actions.onDragTo(drag, 7))
        assertEquals(listOf(6), media.writes)

        val next = controller.actions.onDragStart()
        assertTrue(controller.actions.onDragTo(next, 7))
    }

    @Test
    fun echoesOfTheDragsOwnStepsKeepItAliveEvenWhenLate() {
        val media = FakeVolume(speaker)
        val controller = VolumeController(media)
        val drag = controller.actions.onDragStart()
        assertTrue(controller.actions.onDragTo(drag, 6))
        assertTrue(controller.actions.onDragTo(drag, 7))
        controller.hint(6) // The first step's broadcast arrives after the second step.
        assertTrue(controller.actions.onDragTo(drag, 8))
        controller.hint(7)
        controller.hint(8)
        assertTrue(controller.actions.onDragTo(drag, 9))
        // Each echo counts once: a second 6 is someone else's.
        controller.hint(6)
        assertFalse(controller.actions.onDragTo(drag, 10))
        assertEquals(listOf(6, 7, 8, 9), media.writes)
    }

    @Test
    fun theUnmutedBroadcastOfADragLeavingTheMinimumKeepsItAlive() {
        val media = FakeVolume(speaker.copy(current = 0))
        val controller = VolumeController(media)
        val drag = controller.actions.onDragStart()
        assertTrue(controller.actions.onDragTo(drag, 1))
        controller.hint(null)
        controller.hint(1)
        assertTrue(controller.actions.onDragTo(drag, 2))
        assertEquals(listOf(1, 2), media.writes)
    }

    @Test
    fun anUnmatchedBroadcastEqualToTheShownLevelCancelsTheDrag() {
        val media = FakeVolume(speaker)
        val controller = VolumeController(media)
        val drag = controller.actions.onDragStart()
        // Another app went 5 -> 6 -> 5 and Android delivered only the last broadcast.
        controller.hint(5)
        assertFalse(controller.actions.onDragTo(drag, 7))
        assertEquals(emptyList<Int>(), media.writes)
    }

    @Test
    fun aDelayedBroadcastOfAnEarlierOwnWriteKeepsTheMutedLevel() {
        val media = FakeVolume(speaker)
        val controller = VolumeController(media)
        assertTrue(controller.actions.onDragTo(controller.actions.onDragStart(), 8))
        controller.actions.onToggleMute(null)
        controller.hint(8) // The drag's broadcast arrives after the mute.
        controller.hint(0)
        controller.actions.onToggleMute(null)
        assertEquals(listOf(8, 0, 8), media.writes)
    }

    @Test
    fun anOutsideBroadcastWhileMutedForgetsTheMutedLevel() {
        val media = FakeVolume(speaker)
        val controller = VolumeController(media)
        assertTrue(controller.actions.onDragTo(controller.actions.onDragStart(), 8))
        controller.actions.onToggleMute(null)
        controller.hint(4)
        controller.actions.onToggleMute(null)
        assertEquals(listOf(8, 0, 1), media.writes)
    }

    @Test
    fun aFailedUnmuteKeepsTheMutedLevelForTheRetry() {
        val media = FakeVolume(speaker)
        val controller = VolumeController(media)
        assertTrue(controller.actions.onDragTo(controller.actions.onDragStart(), 8))
        controller.actions.onToggleMute(null)
        media.refuse = true
        controller.actions.onToggleMute(null)
        media.refuse = false
        controller.actions.onToggleMute(null)
        assertEquals(listOf(8, 0, 8), media.writes)
    }

    @Test
    fun aRejectedStepDoesNotHideAnOutsideChangeToTheSameValue() {
        val media = FakeVolume(speaker)
        val controller = VolumeController(media)
        val shown = controller.level
        media.level = headphones
        controller.outputChanged()
        controller.actions.onStep(shown, 1) // Rejected at 6: the shown level is stale.

        val drag = controller.actions.onDragStart()
        assertEquals(5, drag.start.current)
        // Another app moves 5 -> 6 -> 5 before any reread; only the broadcasts show it.
        controller.hint(6)
        controller.hint(5)
        assertFalse(controller.actions.onDragTo(drag, 7))
        assertEquals(emptyList<Int>(), media.writes)
    }

    @Test
    fun noWriteHappensWhileTheHostDisallowsIt() {
        val media = FakeVolume(speaker)
        var allowed = false
        val controller = VolumeController(media, mayWrite = { allowed })
        val drag = controller.actions.onDragStart()
        assertFalse(controller.actions.onDragTo(drag, 6))
        controller.actions.onStep(controller.level, 1)
        controller.actions.onToggleMute(null)
        assertEquals(emptyList<Int>(), media.writes)

        allowed = true
        controller.actions.onStep(controller.level, 1)
        assertEquals(listOf(6), media.writes)
    }

    @Test
    fun aDragAcceptsOnlyBroadcastsOfItsOwnAcknowledgedLevel() {
        val media = FakeVolume(speaker)
        val controller = VolumeController(media)
        assertTrue(controller.actions.onDragTo(controller.actions.onDragStart(), 8))
        media.level = media.level.copy(current = 5)
        controller.invalidate()
        val drag = controller.actions.onDragStart()
        assertEquals(5, drag.start.current)
        controller.hint(8) // Our old write's broadcast, or someone else's 8: either way the drag stops.
        controller.hint(5)
        assertFalse(controller.actions.onDragTo(drag, 6))

        assertTrue(controller.actions.onDragTo(controller.actions.onDragStart(), 6))
        media.level = media.level.copy(current = 7)
        controller.invalidate()
        val next = controller.actions.onDragStart()
        controller.hint(6)
        controller.hint(7)
        assertFalse(controller.actions.onDragTo(next, 8))
        assertEquals(listOf(8, 6), media.writes)
    }

    @Test
    fun aBroadcastWithoutAValueCancelsTheDrag() {
        val media = FakeVolume(speaker)
        val controller = VolumeController(media)
        val drag = controller.actions.onDragStart()
        controller.hint(null)
        assertFalse(controller.actions.onDragTo(drag, 6))
        assertEquals(emptyList<Int>(), media.writes)
    }

    @Test
    fun anOutsideReturnToAnOwnValueWhileMutedForgetsTheMutedLevel() {
        val media = FakeVolume(speaker)
        val controller = VolumeController(media)
        assertTrue(controller.actions.onDragTo(controller.actions.onDragStart(), 8))
        controller.hint(8) // Consumes the drag's own broadcast.
        controller.actions.onToggleMute(null)
        controller.hint(0) // Consumes the mute's own broadcast.
        // Another app goes 0 -> 8 -> 0 before any reread.
        controller.hint(8)
        controller.hint(0)
        controller.actions.onToggleMute(null)
        assertEquals(listOf(8, 0, 1), media.writes)
    }

    @Test
    fun anUnmatchedBroadcastEqualToTheShownLevelCancelsAMutePress() {
        val media = FakeVolume(speaker)
        val controller = VolumeController(media)
        val press = controller.actions.onDragStart()
        // Someone else's round trip can end on the level the press saw; only our own echo is harmless.
        controller.hint(press.start.current)
        controller.actions.onToggleMute(press)
        assertEquals(emptyList<Int>(), media.writes)
    }

    @Test
    fun unmuteAfterAnUnobservedIntervalGoesOneStepAboveTheMinimum() {
        val media = FakeVolume(speaker.copy(current = 9))
        val controller = VolumeController(media)
        controller.actions.onToggleMute(controller.actions.onDragStart())
        controller.hint(0)
        // The floating slider was hidden: nothing saw what happened to the volume in between.
        controller.forget()
        controller.actions.onToggleMute(controller.actions.onDragStart())
        assertEquals(listOf(0, 1), media.writes)
    }

    @Test
    fun anEchoOfAWriteBeforeAnUnobservedIntervalCancelsALaterMutePress() {
        val media = FakeVolume(speaker)
        val controller = VolumeController(media)
        assertTrue(controller.actions.onDragTo(controller.actions.onDragStart(), 8))
        // Hidden before the broadcast arrived; afterwards nobody can tell it from someone else's 8.
        controller.forget()
        val press = controller.actions.onDragStart()
        controller.hint(8)
        controller.actions.onToggleMute(press)
        assertEquals(listOf(8), media.writes)
    }
}
