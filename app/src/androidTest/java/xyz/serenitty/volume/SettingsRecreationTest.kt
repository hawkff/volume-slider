package xyz.serenitty.volume

import android.app.Application
import android.os.Bundle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SettingsRecreationTest {
    @Test
    fun backupPreviewSurvivesRecreationWithoutBeingApplied() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val original = ConfigStore.read(context)
        val backup = original.copy(
            horizontal = !original.horizontal,
            palette = if (original.palette == Palette.NORD) Palette.AYU else Palette.NORD,
            showPercentage = !original.showPercentage,
        )
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                scenario.onActivity { it.preview = backup }
                scenario.recreate()
                scenario.onActivity { assertEquals(backup, it.preview) }
            }
            assertEquals(original, ConfigStore.read(context))
        } finally {
            ConfigStore.write(context, original)
        }
    }

    @Test
    fun aFreshModelRestoresTheSavedPreviewWithoutApplyingIt() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val app = context.applicationContext as Application
        val original = ConfigStore.read(context)
        val backup = original.copy(showPercentage = !original.showPercentage)
        // Process death keeps only the saved state, not the view model a recreation reuses.
        val saved = Bundle()
        BackupModel(app).apply { preview = backup }.save(saved)
        val restored = BackupModel(app)
        restored.restore(saved)
        assertEquals(backup, restored.preview)
        assertEquals(original, ConfigStore.read(context))
    }
}
