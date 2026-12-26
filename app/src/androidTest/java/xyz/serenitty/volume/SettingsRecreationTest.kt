package xyz.serenitty.volume

import android.app.Application
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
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

    @Test
    fun anExportReplacesTheWholeDocumentAndOpeningItOnlyPreviews() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext.applicationContext as Application
        val original = ConfigStore.read(app)
        val document = File(app.cacheDir, "backup.json").apply { writeText("x".repeat(4096)) }
        val model = BackupModel(app)
        fun run(action: BackupAction) {
            val pending = BackupDocument(action, Uri.fromFile(document))
            instrumentation.runOnMainSync { model.receive(pending) }
            if (action == BackupAction.EXPORT) {
                val saved = Bundle().also(model::save)
                assertEquals(pending, BackupModel(app).apply { restore(saved) }.pending)
                assertEquals(4096L, document.length())
                instrumentation.runOnMainSync { model.resume() }
            }
            val end = SystemClock.uptimeMillis() + 5_000
            while (model.busy && SystemClock.uptimeMillis() < end) SystemClock.sleep(20)
        }
        try {
            run(BackupAction.EXPORT)
            assertEquals(R.string.settings_backup_exported, model.status)
            assertEquals(ConfigBackup.encode(original).decodeToString(), document.readText())
            val other = original.copy(showPercentage = !original.showPercentage)
            document.writeBytes(ConfigBackup.encode(other))
            run(BackupAction.IMPORT)
            assertEquals(other, model.preview)
            assertEquals(original, ConfigStore.read(app))
            document.writeText("{}")
            run(BackupAction.IMPORT)
            assertEquals(R.string.settings_backup_invalid, model.status)
        } finally {
            ConfigStore.write(app, original)
            document.delete()
        }
    }
}
