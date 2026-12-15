package xyz.serenitty.volume

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LauncherEntryTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun launcherOpensSettingsAndTheVolumePanelStaysPrivate() {
        val packages = context.packageManager
        val launch = packages.getLaunchIntentForPackage(context.packageName)
        assertEquals(ComponentName(context, SettingsActivity::class.java), launch?.component)
        val panel = packages.getActivityInfo(ComponentName(context, VolumeActivity::class.java), 0)
        assertFalse(panel.exported)
    }

    @Test
    fun widgetSettingsCancelsForAnIdThatIsNotAVolumeWidget() {
        for (id in listOf(AppWidgetManager.INVALID_APPWIDGET_ID, 90_004)) {
            val intent = Intent(context, WidgetSettingsActivity::class.java).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            ActivityScenario.launchActivityForResult<WidgetSettingsActivity>(intent).use {
                assertEquals(Activity.RESULT_CANCELED, it.result.resultCode)
            }
        }
    }
}
