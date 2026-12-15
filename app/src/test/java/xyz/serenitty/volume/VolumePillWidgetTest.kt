package xyz.serenitty.volume

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VolumePillWidgetTest {
    @Test
    fun stepZonesNeedRoomForThreeTouchTargets() {
        assertTrue(pillFitsSteps(48f, 160f))
        assertTrue(pillFitsSteps(110f, 250f))
        // A two-row widget on a launcher with short rows only opens the panel.
        assertFalse(pillFitsSteps(70f, 110f))
        assertFalse(pillFitsSteps(40f, 250f))
    }

    @Test
    fun anUnreportedSizeOnlyOpensThePanel() {
        assertFalse(pillFitsSteps(0f, 0f))
        assertFalse(pillFitsSteps(70f, 0f))
    }

    @Test
    fun glyphPositionsFollowTheRenderedHeight() {
        // A 176 dp widget: a 160 dp pill with two 56 dp step zones around the 48 dp middle band.
        val glyphs = PillGlyphs(176f, percentHeightDp = null)
        assertEquals(28f, glyphs.minus.center, 0f)
        assertEquals(132f, glyphs.plus.center, 0f)
        assertEquals(80f, glyphs.speaker.center, 0f)
        // A percentage line lifts the speaker by half its own height; the line sits 10 dp below the center.
        val labelled = PillGlyphs(176f, percentHeightDp = 18f)
        assertEquals(89f, labelled.speaker.center, 0f)
        assertEquals(70f, labelled.percent.center, 0f)
        // The same level covers the minus glyph in a short pill but not in a tall one.
        val tall = PillGlyphs(400f, percentHeightDp = null)
        assertTrue(glyphs.covered(0.05, glyphs.minus))
        assertFalse(tall.covered(0.05, tall.minus))
    }

    @Test
    fun aGlyphSwitchesOnceThePebbleCoversItsMiddle() {
        // A 200 dp widget: a 184 dp pill whose pebble grows from 48 dp round to 176 dp, 4 dp above the base.
        val glyphs = PillGlyphs(200f, percentHeightDp = null)
        assertFalse(glyphs.covered(0.0, glyphs.minus))
        // The round pebble of the lowest level already sits under the minus bar at 34 dp.
        assertTrue(glyphs.covered(1.0 / 6, glyphs.minus))
        // The plus sits at 150 dp; the pebble's round top is as wide as the glyph about half a dp below its tip,
        // so it covers the middle of the plus after 98.6 of its 128 dp of travel.
        assertFalse(glyphs.covered(98.0 / 128, glyphs.plus))
        assertTrue(glyphs.covered(99.0 / 128, glyphs.plus))
        assertTrue(glyphs.covered(1.0, glyphs.plus))
        // A wider glyph needs the pebble's top further past its middle: the percentage at 82 dp waits until the
        // pebble stands 4.5 dp above it.
        val labelled = PillGlyphs(200f, percentHeightDp = 16f)
        assertFalse(labelled.covered(34.0 / 128, labelled.percent))
        assertTrue(labelled.covered(35.0 / 128, labelled.percent))
    }

    @Test
    fun theFillImageScalesToThePebble() {
        val glyphs = PillGlyphs(200f, percentHeightDp = null)
        assertEquals(0, glyphs.fillLevel(0.0))
        // Half volume: 48 dp round plus half of the remaining 128 dp, out of 176 dp.
        assertEquals(6_364, glyphs.fillLevel(0.5))
        assertEquals(10_000, glyphs.fillLevel(1.0))
    }
}
