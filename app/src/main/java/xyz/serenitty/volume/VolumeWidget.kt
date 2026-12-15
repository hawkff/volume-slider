package xyz.serenitty.volume

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import kotlin.math.roundToInt

class VolumeWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        WidgetLevelJob.ensureScheduled(context)
        refresh(context)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) = WidgetSettingsStore.delete(context, appWidgetIds)

    override fun onDisabled(context: Context) = widgetRemoved(context)

    companion object {
        private var lastPublished: VolumeLevel? = null
        private const val ACTION_OPEN = "xyz.serenitty.volume.widget.OPEN"

        /** Returns whether any widget still needs the shared level job. */
        fun refresh(context: Context, level: VolumeLevel? = null, onlyIfChanged: Boolean = false): Boolean {
            val manager = AppWidgetManager.getInstance(context)
            val strips = manager.getAppWidgetIds(ComponentName(context, VolumeWidget::class.java))
            val pills = manager.getAppWidgetIds(ComponentName(context, VolumePillWidget::class.java))
            if (strips.isEmpty() && pills.isEmpty()) return false
            val current = level ?: MediaVolume(context).read()
            if (onlyIfChanged && current == lastPublished) return true
            val config = ConfigStore.read(context)
            for (id in strips) manager.updateAppWidget(id, views(context, config, current, id, WidgetSettingsStore.read(context, id)))
            if (pills.isNotEmpty()) VolumePillWidget.update(context, manager, pills, config, current)
            lastPublished = current
            return true
        }

        internal fun anyPlaced(context: Context): Boolean {
            val manager = AppWidgetManager.getInstance(context)
            return listOf(VolumeWidget::class.java, VolumePillWidget::class.java)
                .any { manager.getAppWidgetIds(ComponentName(context, it)).isNotEmpty() }
        }

        /** The last widget of one kind is gone; the shared job stops only when the other kind is gone too. */
        internal fun widgetRemoved(context: Context) {
            if (anyPlaced(context)) return
            WidgetLevelJob.cancel(context)
            lastPublished = null
        }

        internal fun openLabel(context: Context, level: VolumeLevel): String {
            val percent = level.percent(context.resources.configuration.locales[0])
            return if (percent == null) context.getString(R.string.widget_open_panel_no_level)
                else context.getString(R.string.widget_open_panel_with_level, percent)
        }

        internal fun panelIntent(context: Context, settings: WidgetSettings, pill: Boolean): Intent =
            Intent(context, VolumeActivity::class.java)
                .setAction(ACTION_OPEN)
                .putExtra(EXTRA_WIDGET_PANEL, true)
                .putExtra(EXTRA_WIDGET_OPENS, settings.opens.name)
                .putExtra(EXTRA_WIDGET_ORIENTATION, settings.panelOrientation(pill).name)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

        /** One token per widget, keyed by its id, so each widget opens the panel with its own settings. */
        internal fun panelPendingIntent(context: Context, appWidgetId: Int, settings: WidgetSettings, pill: Boolean): PendingIntent =
            // A settings change keeps the widget's token, so its extras must be replaced.
            PendingIntent.getActivity(
                context, appWidgetId, panelIntent(context, settings, pill),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )

        internal fun views(
            context: Context,
            config: VolumeConfig = ConfigStore.read(context),
            level: VolumeLevel = MediaVolume(context).read(),
            appWidgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID,
            settings: WidgetSettings = WidgetSettings(),
        ): RemoteViews {
            val visiblePercent = if (config.showPercentage) level.percent(context.resources.configuration.locales[0]) else null
            val layout = if (customWidgetColors(config)) R.layout.widget_custom_colors else R.layout.widget_volume
            return RemoteViews(context.packageName, layout).apply {
                val shortSpacers = if (config.barLength == BarLength.SHORT) View.VISIBLE else View.GONE
                val mediumSpacers = if (config.barLength == BarLength.MEDIUM) View.VISIBLE else View.GONE
                setViewVisibility(R.id.widget_short_start, shortSpacers)
                setViewVisibility(R.id.widget_short_end, shortSpacers)
                setViewVisibility(R.id.widget_medium_start, mediumSpacers)
                setViewVisibility(R.id.widget_medium_end, mediumSpacers)
                val (track, fill) = when (config.barThickness) {
                    BarThickness.ULTRA_THIN -> R.drawable.widget_rail_ultra_thin to R.drawable.widget_fill_ultra_thin
                    BarThickness.SLIM -> R.drawable.widget_rail_slim to R.drawable.widget_fill_slim
                    BarThickness.REGULAR -> R.drawable.widget_rail_regular to R.drawable.widget_fill_regular
                }
                setImageViewResource(R.id.widget_rail_back, track)
                setImageViewResource(R.id.widget_rail, fill)
                setInt(R.id.widget_rail, "setImageLevel", ((level.fraction ?: 0.0) * 10_000).roundToInt())
                setViewVisibility(R.id.widget_percentage_label, if (visiblePercent == null) View.GONE else View.VISIBLE)
                setTextViewText(R.id.widget_percentage, visiblePercent.orEmpty())

                tintWidget(
                    config,
                    surfaces = listOf(R.id.widget_background, R.id.widget_rail_back, R.id.widget_percentage_background),
                    content = listOf(R.id.widget_speaker),
                    texts = listOf(R.id.widget_percentage),
                    accents = listOf(R.id.widget_rail),
                )
                setContentDescription(R.id.widget_open, openLabel(context, level))
                setOnClickPendingIntent(R.id.widget_open, panelPendingIntent(context, appWidgetId, settings, pill = false))
            }
        }
    }
}

/**
 * Whether [config] colors a widget in code. Such widgets use an alias layout id (widget_layouts.xml): a fresh
 * layout discards old filters when switching back to the XML day/night colors.
 */
internal fun customWidgetColors(config: VolumeConfig): Boolean =
    config.palette != Palette.MATERIAL_YOU || (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && config.dynamicAccents)

/** Colors widget views by role, the same way for every widget; the XML default covers plain Material You. */
internal fun RemoteViews.tintWidget(
    config: VolumeConfig,
    surfaces: List<Int>,
    content: List<Int>,
    texts: List<Int>,
    accents: List<Int>,
    onAccent: List<Int> = emptyList(),
    onAccentTexts: List<Int> = emptyList(),
) {
    if (config.palette != Palette.MATERIAL_YOU) {
        val colors = volumeColorScheme(config.palette, dark = true, wallpaper = null)
        surfaces.forEach { setInt(it, "setColorFilter", colors.surface.toArgb()) }
        content.forEach { setInt(it, "setColorFilter", colors.onSurface.toArgb()) }
        texts.forEach { setTextColor(it, colors.onSurface.toArgb()) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && config.dynamicAccents) {
            accents.forEach { setColor(it, "setColorFilter", android.R.color.system_accent1_200) }
            onAccent.forEach { setColor(it, "setColorFilter", android.R.color.system_accent1_800) }
            onAccentTexts.forEach { setColor(it, "setTextColor", android.R.color.system_accent1_800) }
        } else {
            accents.forEach { setInt(it, "setColorFilter", colors.primary.toArgb()) }
            onAccent.forEach { setInt(it, "setColorFilter", colors.onPrimary.toArgb()) }
            onAccentTexts.forEach { setTextColor(it, colors.onPrimary.toArgb()) }
        }
    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && config.dynamicAccents) {
        // The host resolves these resources again when wallpaper or night mode changes.
        surfaces.forEach { setColor(it, "setColorFilter", R.color.widget_wallpaper_surface) }
        content.forEach { setColor(it, "setColorFilter", R.color.widget_wallpaper_on_surface) }
        texts.forEach { setColor(it, "setTextColor", R.color.widget_wallpaper_on_surface) }
        accents.forEach { setColor(it, "setColorFilter", R.color.widget_wallpaper_accent) }
        onAccent.forEach { setColor(it, "setColorFilter", R.color.widget_wallpaper_on_accent) }
        onAccentTexts.forEach { setColor(it, "setTextColor", R.color.widget_wallpaper_on_accent) }
    }
}
