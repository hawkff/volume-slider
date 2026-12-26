package xyz.serenitty.volume

import android.content.Context
import android.content.res.Configuration
import androidx.annotation.StringRes
import androidx.core.content.edit

enum class Palette(@StringRes val label: Int) {
    MATERIAL_YOU(R.string.settings_material_you),
    AMOLED(R.string.settings_amoled),
    DRACULA(R.string.settings_dracula),
    NORD(R.string.settings_nord),
    AYU(R.string.settings_ayu),
}

enum class BarLength(val fraction: Float, @StringRes val label: Int) {
    SHORT(0.5f, R.string.settings_bar_length_short),
    MEDIUM(0.75f, R.string.settings_bar_length_medium),
    FULL(1f, R.string.settings_bar_length_full),
}

enum class BarThickness(val trackDp: Int, @StringRes val label: Int) {
    ULTRA_THIN(4, R.string.settings_bar_thickness_ultra_thin),
    SLIM(10, R.string.settings_bar_thickness_slim),
    REGULAR(20, R.string.settings_bar_thickness_regular),
}

enum class FloatingStyle(@StringRes val label: Int) {
    HANDLE(R.string.settings_floating_handle),
    BAR(R.string.settings_floating_bar),
}

enum class FloatingEdge(@StringRes val label: Int) {
    LEFT(R.string.settings_edge_left),
    RIGHT(R.string.settings_edge_right),
    BOTTOM(R.string.settings_edge_bottom),
}

/** The edge handle's length and thickness; its touch area is always at least 24 dp across. */
enum class HandleSize(val lengthDp: Int, val thicknessDp: Int, @StringRes val label: Int) {
    SMALL(64, 4, R.string.settings_handle_small),
    MEDIUM(96, 6, R.string.settings_handle_medium),
    LARGE(144, 8, R.string.settings_handle_large),
}

enum class HandleOpacity(val alpha: Float, @StringRes val label: Int) {
    FAINT(0.2f, R.string.settings_handle_faint),
    NORMAL(0.4f, R.string.settings_handle_normal),
    STRONG(0.8f, R.string.settings_handle_strong),
}

/** The highest level Volume's own controls set on one output, as a share of its range. */
enum class VolumeLimit(internal val percent: Int, @StringRes val label: Int) {
    OFF(100, R.string.settings_limit_off),
    HIGH(80, R.string.settings_limit_high),
    MEDIUM(60, R.string.settings_limit_medium),
    LOW(40, R.string.settings_limit_low);

    /** Round down to a real step so an increase never exceeds the chosen percentage. */
    internal fun level(min: Int, max: Int): Int = min + (max - min) * percent / 100
}

/** The constant called [name], or [default] for a missing or unknown name. */
internal inline fun <reified E : Enum<E>> enumOr(name: String?, default: E): E =
    enumValues<E>().firstOrNull { it.name == name } ?: default

data class VolumeConfig(
    val horizontal: Boolean = false,
    val palette: Palette = Palette.MATERIAL_YOU,
    val dynamicAccents: Boolean = true,
    val barLength: BarLength = BarLength.FULL,
    val barThickness: BarThickness = BarThickness.ULTRA_THIN,
    val showPercentage: Boolean = false,
    val floatingStyle: FloatingStyle = FloatingStyle.HANDLE,
    val floatingEdge: FloatingEdge = FloatingEdge.RIGHT,
    val handleSize: HandleSize = HandleSize.MEDIUM,
    val handleOpacity: HandleOpacity = HandleOpacity.NORMAL,
) {
    /** The percentage to show for [level], or null when it is turned off or there is no range. */
    internal fun percentage(level: VolumeLevel, configuration: Configuration): String? =
        if (showPercentage) level.percent(configuration.locales[0]) else null
}

object ConfigStore {
    internal fun preferences(context: Context) = context.getSharedPreferences("volume_panel", Context.MODE_PRIVATE)

    fun read(context: Context): VolumeConfig {
        val prefs = preferences(context)
        val defaults = VolumeConfig()
        return VolumeConfig(
            horizontal = prefs.getBoolean("horizontal_slider", defaults.horizontal),
            palette = enumOr(prefs.getString("palette", null), defaults.palette),
            dynamicAccents = prefs.getBoolean("dynamic_accents", defaults.dynamicAccents),
            barLength = enumOr(prefs.getString("bar_length", null), defaults.barLength),
            barThickness = enumOr(prefs.getString("bar_thickness", null), defaults.barThickness),
            showPercentage = prefs.getBoolean("show_percentage", defaults.showPercentage),
            floatingStyle = enumOr(prefs.getString("floating_style", null), defaults.floatingStyle),
            floatingEdge = enumOr(prefs.getString("floating_edge", null), defaults.floatingEdge),
            handleSize = enumOr(prefs.getString("handle_size", null), defaults.handleSize),
            handleOpacity = enumOr(prefs.getString("handle_opacity", null), defaults.handleOpacity),
        )
    }

    fun write(context: Context, config: VolumeConfig) {
        preferences(context).edit {
            putBoolean("horizontal_slider", config.horizontal)
            putString("palette", config.palette.name)
            putBoolean("dynamic_accents", config.dynamicAccents)
            putString("bar_length", config.barLength.name)
            putString("bar_thickness", config.barThickness.name)
            putBoolean("show_percentage", config.showPercentage)
            putString("floating_style", config.floatingStyle.name)
            putString("floating_edge", config.floatingEdge.name)
            putString("handle_size", config.handleSize.name)
            putString("handle_opacity", config.handleOpacity.name)
        }
        VolumeWidget.refresh(context)
    }

    // Setup progress lives beside the config but is device state, so backups leave it out.
    fun tileAdded(context: Context): Boolean = preferences(context).getBoolean(TILE_ADDED, false)

    fun setTileAdded(context: Context, added: Boolean) {
        val prefs = preferences(context)
        if (prefs.getBoolean(TILE_ADDED, !added) != added) prefs.edit { putBoolean(TILE_ADDED, added) }
    }

    /** Where the floating slider sits along its edge, from 0 at the start to 1 at the end; device state, never backed up. */
    fun floatingPosition(context: Context, landscape: Boolean): Float =
        preferences(context).getFloat(if (landscape) FLOATING_POSITION_LANDSCAPE else FLOATING_POSITION_PORTRAIT, 0.5f)

    fun setFloatingPosition(context: Context, landscape: Boolean, position: Float) {
        preferences(context).edit {
            putFloat(if (landscape) FLOATING_POSITION_LANDSCAPE else FLOATING_POSITION_PORTRAIT, position)
        }
    }

    fun startAfterRestart(context: Context) = preferences(context).getBoolean(START_AFTER_RESTART, false)

    fun setStartAfterRestart(context: Context, on: Boolean) {
        preferences(context).edit { putBoolean(START_AFTER_RESTART, on) }
    }

    fun volumeLimit(context: Context, output: OutputDevice): VolumeLimit =
        enumOr(preferences(context).getString(output.limitKey, null), VolumeLimit.OFF)

    fun setVolumeLimit(context: Context, output: OutputDevice, limit: VolumeLimit) {
        preferences(context).edit {
            if (limit == VolumeLimit.OFF) remove(output.limitKey) else putString(output.limitKey, limit.name)
        }
    }

    fun isSetupKey(key: String?): Boolean = key == TILE_ADDED || key == START_AFTER_RESTART

    private const val START_AFTER_RESTART = "start_after_restart"

    private const val TILE_ADDED = "tile_added"
    private const val FLOATING_POSITION_PORTRAIT = "floating_position_portrait"
    private const val FLOATING_POSITION_LANDSCAPE = "floating_position_landscape"
}
