package xyz.serenitty.volume

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import java.util.Locale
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
                .remove("handle_size").remove("handle_opacity")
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
                handleSize = HandleSize.LARGE,
                handleOpacity = HandleOpacity.STRONG,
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
    @SdkSuppress(maxSdkVersion = 32)
    fun theLegacyRouteKeepsItsLimitKeyWhenTheLanguageChanges() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        fun key(locale: Locale): String {
            val localized = context.createConfigurationContext(Configuration().apply { setLocale(locale) })
            val wrapper = object : ContextWrapper(localized) {
                override fun getApplicationContext() = localized
            }
            return MediaVolume(wrapper).read().output.devices.single().limitKey
        }
        assertEquals(key(Locale.US), key(Locale.FRENCH))
    }

    @Test
    fun limitsBelongToAnOutputAndStayOutOfBackups() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val first = OutputDevice("Headphones", 8, "device-a")
        val second = first.copy(address = "device-b")
        val original = ConfigBackup.encode(ConfigStore.read(context)).decodeToString()
        try {
            ConfigStore.setVolumeLimit(context, first, VolumeLimit.MEDIUM)
            assertEquals(VolumeLimit.MEDIUM, ConfigStore.volumeLimit(context, first.copy(name = "Renamed")))
            assertEquals(first.copy(address = "").limitKey, first.copy(address = "02:00:00:00:00:00").limitKey)
            assertEquals(VolumeLimit.OFF, ConfigStore.volumeLimit(context, second))
            assertEquals(original, ConfigBackup.encode(ConfigStore.read(context)).decodeToString())
        } finally {
            ConfigStore.setVolumeLimit(context, first, VolumeLimit.OFF)
        }
        assertFalse(ConfigStore.preferences(context).contains(first.limitKey))
    }

    @Test
    fun setupProgressPersistsOutsideTheConfigAndBackup() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("volume_panel", Context.MODE_PRIVATE)
        val keys = listOf("tile_added", "start_after_restart")
        val saved = keys.associateWith { if (prefs.contains(it)) prefs.getBoolean(it, false) else null }
        try {
            prefs.edit().remove("tile_added").remove("start_after_restart").commit()
            assertFalse(ConfigStore.startAfterRestart(context))
            assertFalse(ConfigStore.tileAdded(context))
            val config = ConfigStore.read(context)
            val backup = ConfigBackup.encode(config).decodeToString()
            ConfigStore.setStartAfterRestart(context, true)
            ConfigStore.setTileAdded(context, true)
            assertTrue(ConfigStore.startAfterRestart(context))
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
