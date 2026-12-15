package xyz.serenitty.volume

import android.content.Context
import androidx.core.content.edit

enum class Palette { MATERIAL_YOU, AMOLED, DRACULA, NORD, AYU }
enum class BarLength(val fraction: Float) { SHORT(0.5f), MEDIUM(0.75f), FULL(1f) }
enum class BarThickness(val trackDp: Int) { ULTRA_THIN(4), SLIM(10), REGULAR(20) }
enum class FloatingStyle { HANDLE, BAR }
enum class FloatingEdge { LEFT, RIGHT, BOTTOM }

data class VolumeConfig(
    val horizontal: Boolean = false,
    val palette: Palette = Palette.MATERIAL_YOU,
    val dynamicAccents: Boolean = true,
    val barLength: BarLength = BarLength.FULL,
    val barThickness: BarThickness = BarThickness.ULTRA_THIN,
    val showPercentage: Boolean = false,
    val floatingStyle: FloatingStyle = FloatingStyle.HANDLE,
    val floatingEdge: FloatingEdge = FloatingEdge.RIGHT,
)

object ConfigStore {
    internal fun preferences(context: Context) = context.getSharedPreferences("volume_panel", Context.MODE_PRIVATE)

    fun read(context: Context): VolumeConfig {
        val prefs = preferences(context)
        val palette = prefs.getString("palette", null)
        val barLength = prefs.getString("bar_length", null)
        val barThickness = prefs.getString("bar_thickness", null)
        val floatingStyle = prefs.getString("floating_style", null)
        val floatingEdge = prefs.getString("floating_edge", null)
        return VolumeConfig(
            horizontal = prefs.getBoolean("horizontal_slider", false),
            palette = Palette.entries.firstOrNull { it.name == palette } ?: Palette.MATERIAL_YOU,
            dynamicAccents = prefs.getBoolean("dynamic_accents", true),
            barLength = BarLength.entries.firstOrNull { it.name == barLength } ?: BarLength.FULL,
            barThickness = BarThickness.entries.firstOrNull { it.name == barThickness } ?: BarThickness.ULTRA_THIN,
            showPercentage = prefs.getBoolean("show_percentage", false),
            floatingStyle = FloatingStyle.entries.firstOrNull { it.name == floatingStyle } ?: FloatingStyle.HANDLE,
            floatingEdge = FloatingEdge.entries.firstOrNull { it.name == floatingEdge } ?: FloatingEdge.RIGHT,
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

    fun isSetupKey(key: String?): Boolean = key == TILE_ADDED

    private const val TILE_ADDED = "tile_added"
    private const val FLOATING_POSITION_PORTRAIT = "floating_position_portrait"
    private const val FLOATING_POSITION_LANDSCAPE = "floating_position_landscape"
}
