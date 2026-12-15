package xyz.serenitty.volume

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ConfigStoreTest {
    @Test
    fun readsLegacyPreferencesAndPersistsBarSizesAndPercentageWithoutWritingVolume() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("volume_panel", Context.MODE_PRIVATE)
        val original = ConfigStore.read(context)
        val volume = MediaVolume(context)
        val before = volume.read()
        try {
            prefs.edit().remove("palette").remove("dynamic_accents").remove("bar_length").remove("bar_thickness")
                .remove("show_percentage").remove("floating_style").remove("floating_edge")
                .putBoolean("horizontal_slider", true).apply()
            assertEquals(
                VolumeConfig(
                    horizontal = true,
                    barLength = BarLength.FULL,
                    barThickness = BarThickness.ULTRA_THIN,
                    showPercentage = false,
                ),
                ConfigStore.read(context),
            )

            val imported = VolumeConfig(
                horizontal = false,
                palette = Palette.NORD,
                dynamicAccents = false,
                barLength = BarLength.MEDIUM,
                barThickness = BarThickness.REGULAR,
                showPercentage = true,
                floatingStyle = FloatingStyle.BAR,
                floatingEdge = FloatingEdge.LEFT,
            )
            ConfigStore.write(context, imported)
            assertEquals(imported, ConfigStore.read(context))
            assertEquals(before, volume.read())

            prefs.edit().putString("bar_length", "UNKNOWN").putString("bar_thickness", "UNKNOWN")
                .putString("floating_style", "UNKNOWN").putString("floating_edge", "UNKNOWN").apply()
            assertEquals(
                imported.copy(
                    barLength = BarLength.FULL,
                    barThickness = BarThickness.ULTRA_THIN,
                    floatingStyle = FloatingStyle.HANDLE,
                    floatingEdge = FloatingEdge.RIGHT,
                ),
                ConfigStore.read(context),
            )

            val hidden = imported.copy(showPercentage = false)
            ConfigStore.write(context, hidden)
            assertEquals(hidden, ConfigStore.read(context))
            assertEquals(before, volume.read())
        } finally {
            ConfigStore.write(context, original)
        }
    }

    @Test
    fun setupProgressPersistsOutsideTheConfigAndBackup() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("volume_panel", Context.MODE_PRIVATE)
        val keys = listOf("tile_added")
        val saved = keys.associateWith { if (prefs.contains(it)) prefs.getBoolean(it, false) else null }
        try {
            prefs.edit().remove("tile_added").commit()
            assertFalse(ConfigStore.tileAdded(context))
            val config = ConfigStore.read(context)
            val backup = ConfigBackup.encode(config).decodeToString()
            ConfigStore.setTileAdded(context, true)
            assertTrue(ConfigStore.tileAdded(context))
            assertEquals(config, ConfigStore.read(context))
            assertEquals(backup, ConfigBackup.encode(ConfigStore.read(context)).decodeToString())
            ConfigStore.setTileAdded(context, false)
            assertFalse(ConfigStore.tileAdded(context))
        } finally {
            val editor = prefs.edit()
            saved.forEach { (key, value) -> if (value == null) editor.remove(key) else editor.putBoolean(key, value) }
            editor.commit()
        }
    }
}
