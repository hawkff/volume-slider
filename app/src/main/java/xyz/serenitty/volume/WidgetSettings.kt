package xyz.serenitty.volume

import android.content.Context
import androidx.annotation.StringRes
import androidx.core.content.edit

enum class WidgetOpens(@StringRes val label: Int) {
    FULL_PANEL(R.string.widget_settings_full_panel),
    COMPACT_STRIP(R.string.widget_settings_compact_strip),
}

enum class WidgetOrientation(@StringRes val label: Int) {
    WIDGET_DEFAULT(R.string.widget_settings_widget_default),
    VERTICAL(R.string.settings_vertical),
    HORIZONTAL(R.string.settings_horizontal),
    APP_SETTING(R.string.widget_settings_app_setting),
}

/** One placed widget's own choices; device state keyed by its id, never backed up. */
data class WidgetSettings(
    val opens: WidgetOpens = WidgetOpens.FULL_PANEL,
    val orientation: WidgetOrientation = WidgetOrientation.WIDGET_DEFAULT,
    /** Pill only: the top and bottom step volume; off makes the whole pill open the panel. */
    val stepZones: Boolean = true,
) {
    /** The orientation a [pill] or strip widget asks the panel for: its own default is vertical for the pill, horizontal for the strip. */
    fun panelOrientation(pill: Boolean): WidgetOrientation = when (orientation) {
        WidgetOrientation.WIDGET_DEFAULT -> if (pill) WidgetOrientation.VERTICAL else WidgetOrientation.HORIZONTAL
        else -> orientation
    }
}

/** Whether a widget's panel is horizontal for a resolved [orientation]; anything else follows the app setting. */
internal fun panelHorizontal(orientation: WidgetOrientation, appHorizontal: Boolean): Boolean = when (orientation) {
    WidgetOrientation.VERTICAL -> false
    WidgetOrientation.HORIZONTAL -> true
    else -> appHorizontal
}

object WidgetSettingsStore {
    // A separate file from ConfigStore: backups export only VolumeConfig, and data_extraction_rules exclude all preferences.
    private fun preferences(context: Context) = context.getSharedPreferences("widget_settings", Context.MODE_PRIVATE)

    fun read(context: Context, appWidgetId: Int): WidgetSettings {
        val prefs = preferences(context)
        val defaults = WidgetSettings()
        return WidgetSettings(
            opens = enumOr(prefs.getString(opensKey(appWidgetId), null), defaults.opens),
            orientation = enumOr(prefs.getString(orientationKey(appWidgetId), null), defaults.orientation),
            stepZones = prefs.getBoolean(stepZonesKey(appWidgetId), defaults.stepZones),
        )
    }

    fun write(context: Context, appWidgetId: Int, settings: WidgetSettings) {
        preferences(context).edit {
            putString(opensKey(appWidgetId), settings.opens.name)
            putString(orientationKey(appWidgetId), settings.orientation.name)
            putBoolean(stepZonesKey(appWidgetId), settings.stepZones)
        }
        VolumeWidget.refresh(context)
    }

    fun delete(context: Context, appWidgetIds: IntArray) {
        preferences(context).edit {
            for (id in appWidgetIds) {
                remove(opensKey(id))
                remove(orientationKey(id))
                remove(stepZonesKey(id))
            }
        }
    }

    private fun opensKey(id: Int) = "$id.opens"
    private fun orientationKey(id: Int) = "$id.orientation"
    private fun stepZonesKey(id: Int) = "$id.step_zones"
}
