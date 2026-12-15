package xyz.serenitty.volume

import android.content.Context
import androidx.core.content.edit

enum class WidgetOpens { FULL_PANEL, COMPACT_STRIP }
enum class WidgetOrientation { WIDGET_DEFAULT, VERTICAL, HORIZONTAL, APP_SETTING }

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

    companion object {
        /** Missing or unknown stored values fall back to the defaults. */
        fun decode(opens: String?, orientation: String?, stepZones: Boolean): WidgetSettings = WidgetSettings(
            opens = WidgetOpens.entries.firstOrNull { it.name == opens } ?: WidgetOpens.FULL_PANEL,
            orientation = WidgetOrientation.entries.firstOrNull { it.name == orientation } ?: WidgetOrientation.WIDGET_DEFAULT,
            stepZones = stepZones,
        )
    }
}

/** Whether a widget's panel is horizontal for a resolved [orientation]; anything else follows the app setting. */
internal fun panelHorizontal(orientation: WidgetOrientation?, appHorizontal: Boolean): Boolean = when (orientation) {
    WidgetOrientation.VERTICAL -> false
    WidgetOrientation.HORIZONTAL -> true
    else -> appHorizontal
}

object WidgetSettingsStore {
    // A separate file from ConfigStore: backups export only VolumeConfig, and data_extraction_rules exclude all preferences.
    private fun preferences(context: Context) = context.getSharedPreferences("widget_settings", Context.MODE_PRIVATE)

    fun read(context: Context, appWidgetId: Int): WidgetSettings {
        val prefs = preferences(context)
        return WidgetSettings.decode(
            prefs.getString(opensKey(appWidgetId), null),
            prefs.getString(orientationKey(appWidgetId), null),
            prefs.getBoolean(stepZonesKey(appWidgetId), true),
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
