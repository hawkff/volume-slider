package xyz.serenitty.volume

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * One widget's settings: from Customize on Android 12 and later; before that only when the widget is placed from the
 * launcher's widget picker.
 */
class WidgetSettingsActivity : ComponentActivity() {
    private var settings by mutableStateOf(WidgetSettings())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val appWidgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val provider = AppWidgetManager.getInstance(this).getAppWidgetInfo(appWidgetId)?.provider
        val pill = provider == ComponentName(this, VolumePillWidget::class.java)
        if (!pill && provider != ComponentName(this, VolumeWidget::class.java)) {
            setResult(RESULT_CANCELED)
            finish()
            return
        }
        // Before Android 12 a placement without RESULT_OK drops the widget, so Back keeps it just like Done.
        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId))
        // A launcher that starts this screen at placement sends no first update; draw the widget now, edits or not.
        WidgetLevelJob.ensureScheduled(this)
        VolumeWidget.refresh(this)
        settings = WidgetSettingsStore.read(this, appWidgetId)
        enableEdgeToEdge()
        setContent {
            VolumeTheme(ConfigStore.read(this)) {
                SystemBarIcons(window)
                WidgetSettingsScreen(
                    pill = pill,
                    settings = settings,
                    onChange = {
                        // The widget can be removed, and its id reused, while this screen is open.
                        if (AppWidgetManager.getInstance(this).getAppWidgetInfo(appWidgetId)?.provider != provider) {
                            finish()
                        } else {
                            WidgetSettingsStore.write(this, appWidgetId, it)
                            settings = it
                        }
                    },
                    onDone = ::finish,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WidgetSettingsScreen(
    pill: Boolean,
    settings: WidgetSettings,
    onChange: (WidgetSettings) -> Unit,
    onDone: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(if (pill) R.string.pill_widget_label else R.string.app_name),
                        Modifier.semantics { heading() },
                    )
                },
                actions = { TextButton(onClick = onDone) { Text(stringResource(R.string.widget_settings_done)) } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
        containerColor = MaterialTheme.colorScheme.surface,
    ) { padding ->
        Column(
            Modifier.padding(padding).consumeWindowInsets(padding).verticalScroll(rememberScrollState())
                .widthIn(max = 600.dp).fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ChoiceCard(
                label = R.string.widget_settings_opens,
                caption = R.string.widget_settings_opens_description,
                options = WidgetOpens.entries,
                value = settings.opens,
                optionLabel = ::opensLabel,
                onSelect = { onChange(settings.copy(opens = it)) },
            )
            ChoiceCard(
                label = R.string.settings_orientation,
                caption = R.string.widget_settings_orientation_description,
                options = WidgetOrientation.entries,
                value = settings.orientation,
                optionLabel = ::widgetOrientationLabel,
                onSelect = { onChange(settings.copy(orientation = it)) },
            )
            if (pill) {
                SwitchCard(
                    label = R.string.widget_settings_step_zones,
                    caption = R.string.widget_settings_step_zones_description,
                    checked = settings.stepZones,
                    enabled = true,
                    onCheckedChange = { onChange(settings.copy(stepZones = it)) },
                )
            }
        }
    }
}

@StringRes
private fun opensLabel(opens: WidgetOpens): Int = when (opens) {
    WidgetOpens.FULL_PANEL -> R.string.widget_settings_full_panel
    WidgetOpens.COMPACT_STRIP -> R.string.widget_settings_compact_strip
}

@StringRes
private fun widgetOrientationLabel(orientation: WidgetOrientation): Int = when (orientation) {
    WidgetOrientation.WIDGET_DEFAULT -> R.string.widget_settings_widget_default
    WidgetOrientation.VERTICAL -> R.string.settings_vertical
    WidgetOrientation.HORIZONTAL -> R.string.settings_horizontal
    WidgetOrientation.APP_SETTING -> R.string.widget_settings_app_setting
}
