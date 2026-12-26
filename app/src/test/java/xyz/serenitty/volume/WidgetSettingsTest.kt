package xyz.serenitty.volume

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetSettingsTest {
    @Test
    fun storedNamesDecodeAndAnythingElseFallsBackToTheDefault() {
        for (orientation in WidgetOrientation.entries) {
            assertEquals(orientation, enumOr(orientation.name, WidgetOrientation.WIDGET_DEFAULT))
        }
        assertEquals(WidgetOrientation.APP_SETTING, enumOr(null, WidgetOrientation.APP_SETTING))
        assertEquals(WidgetOpens.FULL_PANEL, enumOr("SIDEWAYS", WidgetOpens.FULL_PANEL))
    }

    @Test
    fun theWidgetsOwnOrientationIsVerticalForThePillAndHorizontalForTheStrip() {
        val own = WidgetSettings()
        assertEquals(WidgetOrientation.VERTICAL, own.panelOrientation(pill = true))
        assertEquals(WidgetOrientation.HORIZONTAL, own.panelOrientation(pill = false))
        for (chosen in listOf(WidgetOrientation.VERTICAL, WidgetOrientation.HORIZONTAL, WidgetOrientation.APP_SETTING)) {
            for (pill in listOf(false, true)) {
                assertEquals(chosen, WidgetSettings(orientation = chosen).panelOrientation(pill))
            }
        }
    }

    @Test
    fun onlyTheAppSettingFollowsSettings() {
        for (appHorizontal in listOf(false, true)) {
            assertFalse(panelHorizontal(WidgetOrientation.VERTICAL, appHorizontal))
            assertTrue(panelHorizontal(WidgetOrientation.HORIZONTAL, appHorizontal))
            assertEquals(appHorizontal, panelHorizontal(WidgetOrientation.APP_SETTING, appHorizontal))
        }
    }
}
