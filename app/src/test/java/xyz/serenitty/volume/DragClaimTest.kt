package xyz.serenitty.volume

import org.junit.Assert.assertEquals
import org.junit.Test

class DragClaimTest {
    private val slop = 8f

    @Test
    fun crossAxisMovementPastSlopYieldsToTheScrollingParent() {
        assertEquals(DragClaim.YIELD, dragClaim(dx = 2 * slop, dy = 6 * slop, slop = slop, horizontal = true))
        assertEquals(DragClaim.YIELD, dragClaim(dx = 6 * slop, dy = 2 * slop, slop = slop, horizontal = false))
        assertEquals(DragClaim.YIELD, dragClaim(dx = 2 * slop, dy = 2 * slop, slop = slop, horizontal = true))
    }

    @Test
    fun dominantMovementAlongThePillClaimsTheDrag() {
        assertEquals(DragClaim.CLAIM, dragClaim(dx = 3 * slop, dy = slop, slop = slop, horizontal = true))
        assertEquals(DragClaim.CLAIM, dragClaim(dx = -slop, dy = -3 * slop, slop = slop, horizontal = false))
    }

    @Test
    fun movementWithinSlopWaits() {
        assertEquals(DragClaim.WAIT, dragClaim(dx = slop, dy = slop / 2, slop = slop, horizontal = true))
        assertEquals(DragClaim.WAIT, dragClaim(dx = 0f, dy = 0f, slop = slop, horizontal = false))
    }
}
