package xyz.serenitty.volume

import org.junit.Assert.assertEquals
import org.junit.Test

class PebbleTest {
    @Test
    fun anAudibleLevelShowsAtLeastARoundPebbleAndAFullOneFillsTheGroove() {
        assertEquals(0f, pebbleLength(0f, 300f, 50f), 0f)
        assertEquals(50f, pebbleLength(0.0001f, 300f, 50f), 0.1f)
        assertEquals(175f, pebbleLength(0.5f, 300f, 50f), 0f)
        assertEquals(300f, pebbleLength(1f, 300f, 50f), 0f)
        assertEquals(300f, pebbleLength(2f, 300f, 50f), 0f)
        // A groove shorter than it is thick is all pebble.
        assertEquals(30f, pebbleLength(0.5f, 30f, 50f), 0f)
    }

    @Test
    fun thinBarsFillTheirGrooveAndFatPillsSitInsideIt() {
        // At 2x density: a 10 dp bar, a 40 dp pill and a 64 dp pill whose inset stops at 5 dp.
        assertEquals(0f, pebbleInset(20f, 2f), 0f)
        assertEquals(6.4f, pebbleInset(80f, 2f), 0.001f)
        assertEquals(10f, pebbleInset(128f, 2f), 0f)
    }
}
