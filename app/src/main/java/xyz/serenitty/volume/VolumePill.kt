package xyz.serenitty.volume

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/**
 * One touch on a volume control. [token] is the [VolumeController]'s invalidation count at touch-down; [acknowledged] is the
 * last level this touch wrote and read back, kept apart from what the panel shows.
 */
internal class DragSession(val token: Int, val start: VolumeLevel) {
    var acknowledged: VolumeLevel = start
}

internal enum class DragClaim { WAIT, CLAIM, YIELD }

/**
 * Whether a touch that moved [dx], [dy] from touch-down is a drag along the pill. Movement must pass [slop]
 * along the pill's axis and outweigh the cross axis; cross movement that wins first belongs to a scrolling parent.
 */
internal fun dragClaim(dx: Float, dy: Float, slop: Float, horizontal: Boolean): DragClaim {
    val along = abs(if (horizontal) dx else dy)
    val cross = abs(if (horizontal) dy else dx)
    return when {
        along > slop && along > cross -> DragClaim.CLAIM
        cross > slop -> DragClaim.YIELD
        else -> DragClaim.WAIT
    }
}

@DrawableRes
internal fun volumeGlyph(level: VolumeLevel): Int = when {
    level.current <= level.min -> R.drawable.panel_volume_off
    (level.fraction ?: 0.0) < 0.5 -> R.drawable.panel_volume_low
    else -> R.drawable.panel_volume_high
}

/**
 * A fat media volume pill: a lit pebble in a groove. The pebble grows from the base (or from the start edge
 * when [horizontal]); dragging moves the level relative to where the finger went down. With [trackThickness]
 * it draws a thin bar centered in its touch area and leaves out the speaker button.
 */
@Composable
internal fun VolumePill(
    volume: VolumeController,
    percentage: String?,
    horizontal: Boolean,
    modifier: Modifier = Modifier,
    trackThickness: Dp? = null,
) {
    val level = volume.level
    val colors = MaterialTheme.colorScheme
    val title = stringResource(R.string.panel_media_volume)
    val span = level.ceiling - level.min
    val enabled = level.adjustable && span > 0
    val description = percentage ?: if (level.max > level.min) {
        stringResource(R.string.panel_level_description, level.current, level.max)
    } else {
        stringResource(R.string.panel_volume_fixed)
    }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val audible = level.current > level.min
    // Both are read only while drawing, so an animating level redraws the pill without recomposing it.
    val fraction = animateFloatAsState((level.fraction ?: 0.0).toFloat(), label = "volume fill")
    val presence = animateFloatAsState(if (audible) 1f else 0f, label = "volume pebble")
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val muteInteractions = remember { MutableInteractionSource() }
    val muteFocused by muteInteractions.collectIsFocusedAsState()
    val painter = remember { PebblePainter() }
    val bounds = remember { android.graphics.RectF() }
    val density = LocalDensity.current.density
    // The groove is a cut-out that shows the page color through the card around it.
    val groove = colors.surface.toArgb()
    val fill = (if (enabled) colors.primary else colors.onSurface.copy(alpha = 0.38f)).toArgb()

    Box(
        modifier
            .semantics {
                contentDescription = title
                stateDescription = description
                progressBarRangeInfo = ProgressBarRangeInfo(
                    level.current.toFloat(),
                    level.min.toFloat()..maxOf(level.min + 1, level.ceiling).toFloat(),
                    steps = (span - 1).coerceAtLeast(0),
                )
                if (enabled) {
                    setProgress { requested ->
                        // Accessibility services may ask for fractions of a step; move at least one step their way.
                        val next = when {
                            requested > level.current -> ceil(requested).toInt()
                            requested < level.current -> floor(requested).toInt()
                            else -> level.current
                        }.coerceIn(level.min, level.ceiling)
                        next != level.current && volume.set(level, next)
                    }
                } else {
                    disabled()
                }
            }
            .onKeyEvent { event ->
                // Keys from the nested mute control are its own; only the pill's axis adjusts volume.
                if (!enabled || muteFocused) return@onKeyEvent false
                val direction = when (event.key) {
                    Key.DirectionUp -> if (horizontal) 0 else 1
                    Key.DirectionDown -> if (horizontal) 0 else -1
                    Key.DirectionRight -> if (!horizontal) 0 else if (rtl) -1 else 1
                    Key.DirectionLeft -> if (!horizontal) 0 else if (rtl) 1 else -1
                    else -> 0
                }
                // At a bound the key moves focus instead, so the pill never traps D-pad navigation.
                if (direction == 0 || (level.current + direction).coerceIn(level.min, level.ceiling) == level.current) {
                    return@onKeyEvent false
                }
                if (event.type == KeyEventType.KeyDown) volume.step(level, direction)
                true
            }
            .focusable(enabled, interactions)
            .pointerInput(volume, horizontal, rtl) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val session = volume.startDrag()
                    val start = session.start
                    val length = (if (horizontal) size.width else size.height).toFloat()
                    val slop = viewConfiguration.touchSlop
                    var dragging = false
                    var lastTarget = start.current
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        val delta = change.position - down.position
                        // A fast drag can cross the last step on release. A consumed up is a cancellation.
                        if (!change.pressed && (!dragging || change.isConsumed)) break
                        if (!dragging) {
                            // A scrolling parent that already took this touch keeps it.
                            if (change.isConsumed) break
                            val claim = if (start.adjustable) dragClaim(delta.x, delta.y, slop, horizontal) else DragClaim.WAIT
                            if (claim == DragClaim.YIELD) break
                            if (claim == DragClaim.WAIT) {
                                // Let the parent see this move first; if it consumed it, it owns the touch.
                                awaitPointerEvent(PointerEventPass.Final)
                                if (change.isConsumed) break
                                continue
                            }
                            dragging = true
                        }
                        change.consume()
                        val target = start.relativeDragTarget(delta.x, delta.y, length, horizontal, rtl)
                        if (target != lastTarget && !volume.dragTo(session, target)) break
                        if (!change.pressed) break
                        lastTarget = target
                    }
                }
            },
    ) {
        val track = if (trackThickness == null) {
            Modifier.matchParentSize()
        } else {
            Modifier.align(Alignment.Center).fillMaxWidth().height(trackThickness)
        }
        Canvas(track.then(if (focused) Modifier.border(2.dp, colors.onSurface, CircleShape) else Modifier)) {
            bounds.set(0f, 0f, size.width, size.height)
            drawIntoCanvas {
                painter.draw(
                    it.nativeCanvas, bounds, fraction.value, horizontal, layoutDirection == LayoutDirection.Rtl,
                    density, groove, fill, lit = enabled, alpha = presence.value,
                )
            }
        }
        if (trackThickness == null) {
            // The round end of the pill mutes. A drag that starts here still belongs to the pill, which cancels the click.
            Box(
                Modifier
                    .align(if (horizontal) Alignment.CenterStart else Alignment.BottomCenter)
                    .then(if (horizontal) Modifier.fillMaxHeight() else Modifier.fillMaxWidth())
                    .aspectRatio(1f, matchHeightConstraintsFirst = horizontal)
                    .clickable(muteInteractions, indication = null, enabled, role = Role.Button) { volume.toggleMute() },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.size(48.dp).then(if (muteFocused) Modifier.border(2.dp, colors.onSurface, CircleShape) else Modifier),
                    contentAlignment = Alignment.Center,
                ) {
                    // Any audible level puts the pebble under the glyph.
                    Icon(
                        painterResource(volumeGlyph(level)),
                        stringResource(if (audible) R.string.panel_mute else R.string.panel_unmute),
                        modifier = Modifier.size(28.dp),
                        tint = when {
                            !audible -> colors.onSurfaceVariant
                            enabled -> colors.onPrimary
                            else -> colors.surface
                        },
                    )
                }
            }
        }
    }
}
