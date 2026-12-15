package xyz.serenitty.volume

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetSettingsTest {
    @Test
    fun aWidgetWithNothingStoredGetsTheDefaults() {
        val defaults = WidgetSettings(WidgetOpens.FULL_PANEL, WidgetOrientation.WIDGET_DEFAULT, stepZones = true)
        assertEquals(defaults, WidgetSettings())
        assertEquals(defaults, WidgetSettings.decode(null, null, stepZones = true))
        assertEquals(defaults, WidgetSettings.decode("SIDEWAYS", "DIAGONAL", stepZones = true))
    }

    @Test
    fun storedNamesDecodeToTheirValues() {
        for (opens in WidgetOpens.entries) {
            for (orientation in WidgetOrientation.entries) {
                for (stepZones in listOf(false, true)) {
                    assertEquals(
                        WidgetSettings(opens, orientation, stepZones),
                        WidgetSettings.decode(opens.name, orientation.name, stepZones),
                    )
                }
            }
        }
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
    fun onlyTheAppSettingOrAMissingExtraFollowsSettings() {
        for (appHorizontal in listOf(false, true)) {
            assertFalse(panelHorizontal(WidgetOrientation.VERTICAL, appHorizontal))
            assertTrue(panelHorizontal(WidgetOrientation.HORIZONTAL, appHorizontal))
            assertEquals(appHorizontal, panelHorizontal(WidgetOrientation.APP_SETTING, appHorizontal))
            assertEquals(appHorizontal, panelHorizontal(null, appHorizontal))
        }
    }
}
