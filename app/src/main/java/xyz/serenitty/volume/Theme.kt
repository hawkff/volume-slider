package xyz.serenitty.volume

import android.content.Context
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import android.view.Window
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

/** Cards take the large shape; the hero card, the panel and dialogs take the extra large one. */
private val sliderShapes = Shapes(large = RoundedCornerShape(28.dp), extraLarge = RoundedCornerShape(32.dp))

fun resolveVolumeColors(context: Context, config: VolumeConfig, dark: Boolean): ColorScheme {
    val wallpaper = if (config.dynamicAccents && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        // Named palettes remain dark even when Android is set to light.
        if (dark || config.palette != Palette.MATERIAL_YOU) dynamicDarkColorScheme(context)
        else dynamicLightColorScheme(context)
    } else {
        null
    }
    return volumeColorScheme(config.palette, dark, wallpaper)
}

@Composable
fun VolumeTheme(config: VolumeConfig, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = resolveVolumeColors(LocalContext.current, config, isSystemInDarkTheme()),
        shapes = sliderShapes,
        content = content,
    )
}

/** Edge-to-edge bar icons follow the theme's surface: named palettes stay dark even when Android is light. */
@Composable
internal fun SystemBarIcons(window: Window) {
    val surface = MaterialTheme.colorScheme.surface
    SideEffect {
        val light = surface.luminance() > 0.179f
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
    }
}

internal fun volumeColorScheme(palette: Palette, dark: Boolean, wallpaper: ColorScheme?): ColorScheme =
    when (palette) {
        Palette.MATERIAL_YOU -> wallpaper ?: if (dark) darkColorScheme() else lightColorScheme()
        Palette.AMOLED -> namedColors(
            // The page stays pure black; cards and controls lift to a near-black that leans toward the accent.
            surface = Color.Black,
            raisedSurface = lerp(Color(0xFF26262B), wallpaper?.primary ?: Color(0xFFE2E7F1), 0.06f),
            onSurface = Color(0xFFF1F2F4), outline = Color(0xFF8F97A6),
            primary = Color(0xFFE2E7F1),
            wallpaper = wallpaper,
        )
        Palette.DRACULA -> namedColors(
            surface = Color(0xFF282A36), raisedSurface = Color(0xFF44475A),
            onSurface = Color(0xFFF8F8F2), outline = Color(0xFF9499B7),
            primary = Color(0xFFBD93F9),
            wallpaper = wallpaper,
        )
        Palette.NORD -> namedColors(
            surface = Color(0xFF2E3440), raisedSurface = Color(0xFF434C5E),
            onSurface = Color(0xFFECEFF4), outline = Color(0xFF909DB0),
            primary = Color(0xFF88C0D0),
            wallpaper = wallpaper,
        )
        Palette.AYU -> namedColors(
            surface = Color(0xFF0B0E14), raisedSurface = Color(0xFF262E38),
            onSurface = Color(0xFFDFDDD4), outline = Color(0xFF81909B),
            primary = Color(0xFFFFB454),
            wallpaper = wallpaper,
        )
    }

private fun namedColors(
    surface: Color,
    raisedSurface: Color,
    onSurface: Color,
    outline: Color,
    primary: Color,
    wallpaper: ColorScheme?,
): ColorScheme {
    // Volume draws with the primary accent only; the other accent roles never reach the screen.
    val accents = wallpaper ?: darkColorScheme(primary = primary, onPrimary = Color.Black)
    return accents.copy(
        onPrimary = accents.onPrimary.readableOn(accents.primary),
        background = surface,
        onBackground = onSurface,
        surface = surface,
        onSurface = onSurface,
        surfaceVariant = raisedSurface,
        onSurfaceVariant = lerp(outline, onSurface, 0.55f),
        surfaceTint = surface, // Tonal elevation must not color the base surface.
        surfaceDim = surface,
        surfaceBright = raisedSurface,
        surfaceContainerLowest = surface,
        surfaceContainerLow = lerp(surface, raisedSurface, 0.25f),
        surfaceContainer = lerp(surface, raisedSurface, 0.5f),
        surfaceContainerHigh = lerp(surface, raisedSurface, 0.75f),
        surfaceContainerHighest = raisedSurface,
        outline = outline,
        outlineVariant = lerp(raisedSurface, outline, 0.55f),
        inverseSurface = onSurface,
        inverseOnSurface = surface,
    )
}

private fun Color.readableOn(background: Color): Color = when {
    contrastAgainst(background) >= 4.5f -> this
    Color.Black.contrastAgainst(background) >= 4.5f -> Color.Black
    else -> Color.White
}

private fun Color.contrastAgainst(background: Color): Float {
    val foregroundLuminance = luminance()
    val backgroundLuminance = background.luminance()
    return (maxOf(foregroundLuminance, backgroundLuminance) + 0.05f) /
        (minOf(foregroundLuminance, backgroundLuminance) + 0.05f)
}
