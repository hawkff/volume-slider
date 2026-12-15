package xyz.serenitty.volume

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.text.TextPaint
import android.util.SizeF
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** A vertical pill: the top half raises media volume one step, the bottom half lowers it, the middle opens the panel. */
class VolumePillWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        WidgetLevelJob.ensureScheduled(context)
        VolumeWidget.refresh(context)
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle) {
        VolumeWidget.refresh(context)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) = WidgetSettingsStore.delete(context, appWidgetIds)

    override fun onDisabled(context: Context) = VolumeWidget.widgetRemoved(context)

    override fun onReceive(context: Context, intent: Intent) {
        val direction = when (intent.action) {
            ACTION_RAISE -> 1
            ACTION_LOWER -> -1
            else -> return super.onReceive(context, intent)
        }
        // Android steps from its own current level, never from the level the widget last drew.
        VolumeWidget.refresh(context, MediaVolume(context).adjust(direction))
    }

    companion object {
        internal const val ACTION_RAISE = "xyz.serenitty.volume.widget.RAISE"
        internal const val ACTION_LOWER = "xyz.serenitty.volume.widget.LOWER"

        /** Each widget gets views drawn for its own reported sizes; without them it only opens the panel. */
        internal fun update(context: Context, manager: AppWidgetManager, ids: IntArray, config: VolumeConfig, level: VolumeLevel) {
            for (id in ids) {
                val options = manager.getAppWidgetOptions(id)
                val settings = WidgetSettingsStore.read(context, id)
                fun sized(reported: SizeF?) = views(context, config, level, reported, id, settings)
                manager.updateAppWidget(id, if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    @Suppress("DEPRECATION") // The typed overload needs API 33.
                    val sizes = options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
                    val distinct = sizes.orEmpty().distinct()
                    // RemoteViews takes at most 16 sizes; a host reporting more gets the size-independent views.
                    if (distinct.isEmpty() || distinct.size > MAX_SIZED_VIEWS) {
                        sized(null)
                    } else {
                        RemoteViews(distinct.associateWith { sized(it) })
                    }
                } else {
                    val minWidth = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
                    val maxWidth = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH)
                    val minHeight = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)
                    val maxHeight = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)
                    // Portrait is narrow and tall, landscape wide and short.
                    RemoteViews(sized(reportedSize(maxWidth, minHeight)), sized(reportedSize(minWidth, maxHeight)))
                })
            }
        }

        private fun reportedSize(widthDp: Int, heightDp: Int): SizeF? =
            if (widthDp > 0 && heightDp > 0) SizeF(widthDp.toFloat(), heightDp.toFloat()) else null

        /** Views for a widget of [reported] dp; an unknown or empty size, or step zones turned off, only opens the panel. */
        internal fun views(
            context: Context,
            config: VolumeConfig,
            level: VolumeLevel,
            reported: SizeF?,
            appWidgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID,
            settings: WidgetSettings = WidgetSettings(),
        ): RemoteViews {
            val size = reported?.takeIf { it.width > 0f && it.height > 0f }
            val steps = settings.stepZones && size != null && pillFitsSteps(size.width, size.height)
            val visiblePercent = if (config.showPercentage) level.percent(context.resources.configuration.locales[0]) else null
            val layout = if (customWidgetColors(config)) R.layout.widget_pill_custom_colors else R.layout.widget_pill
            val fill = level.fraction ?: 0.0
            val glyphs = PillGlyphs(
                size?.height ?: STEPS_MIN_HEIGHT_DP.toFloat(),
                percentHeightDp = if (visiblePercent == null) null else percentHeightDp(context),
            )
            return RemoteViews(context.packageName, layout).apply {
                setInt(R.id.widget_pill_fill, "setImageLevel", glyphs.fillLevel(fill))
                setImageViewResource(R.id.widget_pill_speaker, volumeGlyph(level))
                setImageViewResource(R.id.widget_pill_speaker_on_fill, volumeGlyph(level))
                setViewVisibility(R.id.widget_pill_percentage_label, if (visiblePercent == null) View.GONE else View.VISIBLE)
                setTextViewText(R.id.widget_pill_percentage, visiblePercent.orEmpty())
                setTextViewText(R.id.widget_pill_percentage_on_fill, visiblePercent.orEmpty())
                setViewVisibility(R.id.widget_pill_steps, if (steps) View.VISIBLE else View.GONE)
                setViewVisibility(R.id.widget_pill_open, if (steps) View.GONE else View.VISIBLE)
                val hints = if (steps) View.VISIBLE else View.INVISIBLE
                setViewVisibility(R.id.widget_pill_raise_hint, hints)
                setViewVisibility(R.id.widget_pill_lower_hint, hints)
                showOnFill(R.id.widget_pill_plus, R.id.widget_pill_plus_on_fill, glyphs.covered(fill, glyphs.plus))
                showOnFill(R.id.widget_pill_minus, R.id.widget_pill_minus_on_fill, glyphs.covered(fill, glyphs.minus))
                showOnFill(R.id.widget_pill_speaker, R.id.widget_pill_speaker_on_fill, glyphs.covered(fill, glyphs.speaker))
                showOnFill(R.id.widget_pill_percentage, R.id.widget_pill_percentage_on_fill, glyphs.covered(fill, glyphs.percent))
                tintWidget(
                    config,
                    surfaces = listOf(R.id.widget_pill_track),
                    content = listOf(R.id.widget_pill_plus, R.id.widget_pill_minus, R.id.widget_pill_speaker),
                    texts = listOf(R.id.widget_pill_percentage),
                    accents = listOf(R.id.widget_pill_fill),
                    onAccent = listOf(R.id.widget_pill_plus_on_fill, R.id.widget_pill_minus_on_fill, R.id.widget_pill_speaker_on_fill),
                    onAccentTexts = listOf(R.id.widget_pill_percentage_on_fill),
                )
                val label = VolumeWidget.openLabel(context, level)
                val panel = VolumeWidget.panelPendingIntent(context, appWidgetId, settings, pill = true)
                for (open in listOf(R.id.widget_pill_open, R.id.widget_pill_open_band)) {
                    setContentDescription(open, label)
                    setOnClickPendingIntent(open, panel)
                }
                setOnClickPendingIntent(R.id.widget_pill_raise, stepIntent(context, ACTION_RAISE))
                setOnClickPendingIntent(R.id.widget_pill_lower, stepIntent(context, ACTION_LOWER))
            }
        }

        /** The percentage line's height in dp as widget_pill.xml draws it: 12 sp, medium weight, no font padding. */
        private fun percentHeightDp(context: Context): Float {
            val metrics = context.resources.displayMetrics
            val paint = TextPaint().apply {
                textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, PERCENT_TEXT_SP, metrics)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            }
            val font = paint.fontMetrics
            return (font.descent - font.ascent) / metrics.density
        }

        /** Shows the variant of a glyph colored for what lies behind it. */
        private fun RemoteViews.showOnFill(onTrack: Int, onFill: Int, covered: Boolean) {
            setViewVisibility(onTrack, if (covered) View.GONE else View.VISIBLE)
            setViewVisibility(onFill, if (covered) View.VISIBLE else View.GONE)
        }

        internal fun stepIntent(context: Context, action: String): PendingIntent = PendingIntent.getBroadcast(
            context, 0, Intent(context, VolumePillWidget::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE,
        )
    }
}

// Three stacked 48 dp targets plus the pill's 8 dp margins.
private const val STEPS_MIN_WIDTH_DP = 48
private const val STEPS_MIN_HEIGHT_DP = 3 * 48 + 2 * 8
private const val PILL_MARGIN_DP = 8f
private const val PILL_WIDTH_DP = 56f
private const val PEBBLE_INSET_DP = 4f
private const val PERCENT_TEXT_SP = 12f
private const val MAX_SIZED_VIEWS = 16

/** Whether a pill widget of [widthDp] x [heightDp] fits its three 48 dp targets. */
internal fun pillFitsSteps(widthDp: Float, heightDp: Float): Boolean =
    widthDp >= STEPS_MIN_WIDTH_DP && heightDp >= STEPS_MIN_HEIGHT_DP

/**
 * Where the pill's pebble and glyphs paint in a widget [widgetHeightDp] tall, as dp from the pill's base, following
 * widget_pill.xml: a 56 dp wide track with the pebble 4 dp inside it, and two equal step zones around a 48 dp middle
 * band holding the 20 dp speaker and, when shown, the percentage line [percentHeightDp] tall under it. Half-heights
 * are the painted strokes from the vector paths, not the image bounds.
 */
internal class PillGlyphs(widgetHeightDp: Float, percentHeightDp: Float?) {
    /** A glyph's middle above the pill's base and half of its painted width. */
    class Glyph(val center: Float, val halfWidth: Float)

    private val height = (widgetHeightDp - 2 * PILL_MARGIN_DP).coerceAtLeast(1f)
    private val zone = ((height - 48f) / 2).coerceAtLeast(0f)
    private val label = percentHeightDp ?: 0f

    /** widget_minus: a bar 10 dp wide across the middle of its 16 dp box. */
    val minus = Glyph(zone / 2, 5f)

    /** widget_plus: 10 dp wide within its 16 dp box. */
    val plus = Glyph(height - zone / 2, 5f)

    /** The speaker glyphs paint 3 to 21 of 24 units, 15 dp of their 20 dp box; the label below lifts them by half its height. */
    val speaker = Glyph(height / 2 + label / 2, 7.5f)

    /** "100%" at 12 sp is about 28 dp wide. */
    val percent = Glyph(height / 2 - 10f, 14f)

    /** How tall the pebble stands for a level of [fraction]; the groove it grows in is the track less its inset. */
    private fun pebble(fraction: Double): Float =
        pebbleLength(fraction.toFloat(), height - 2 * PEBBLE_INSET_DP, PILL_WIDTH_DP - 2 * PEBBLE_INSET_DP)

    /** The drawable level that scales the fill image to the pebble for [fraction]. */
    fun fillLevel(fraction: Double): Int =
        (pebble(fraction) / (height - 2 * PEBBLE_INSET_DP).coerceAtLeast(1f) * 10_000).roundToInt().coerceIn(0, 10_000)

    /**
     * True once the pebble for [fraction] covers the middle of [glyph], so the larger part of the glyph always
     * has the color that shows against what lies behind it.
     */
    fun covered(fraction: Double, glyph: Glyph): Boolean {
        if (fraction <= 0.0) return false
        val radius = (PILL_WIDTH_DP - 2 * PEBBLE_INSET_DP) / 2
        // The pebble's round top is narrower than the glyph until this far below its tip.
        val cap = radius - sqrt(radius * radius - glyph.halfWidth * glyph.halfWidth)
        return PEBBLE_INSET_DP + pebble(fraction) - cap >= glyph.center
    }
}
