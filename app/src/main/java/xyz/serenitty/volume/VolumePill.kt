package xyz.serenitty.volume

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.PressInteraction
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
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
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
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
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
 * One touch on a [VolumePill]. [token] is the host's invalidation count at touch-down; [acknowledged] is the
 * last level this touch wrote and read back, kept apart from what the panel shows.
 */
internal class DragSession(val token: Int, val start: VolumeLevel) {
    var acknowledged: VolumeLevel = start
}

/** What a [VolumePill] asks its host to do. Every write goes through the host's route-aware guard. */
internal class VolumePillActions(
    /** Called at touch-down with a fresh level. Writes nothing. */
    val onDragStart: () -> DragSession,
    /** Writes a drag target. False cancels the drag until the next touch-down. */
    val onDragTo: (DragSession, Int) -> Boolean,
    /** One step from the level shown when the key was pressed; a stale shown level writes nothing. */
    val onStep: (shown: VolumeLevel, direction: Int) -> Unit,
    /** An absolute level from accessibility, guarded by the level shown at the time. True if Android applied it. */
    val onSet: (shown: VolumeLevel, target: Int) -> Boolean,
    /** Mutes or unmutes; a touch passes its session so a stale tap does nothing. */
    val onToggleMute: (DragSession?) -> Unit,
)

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
    level: VolumeLevel,
    percentage: String?,
    horizontal: Boolean,
    actions: VolumePillActions,
    modifier: Modifier = Modifier,
    trackThickness: Dp? = null,
) {
    val colors = MaterialTheme.colorScheme
    val title = stringResource(R.string.panel_media_volume)
    val span = level.max - level.min
    val enabled = level.adjustable && span > 0
    val description = percentage ?: if (span > 0) {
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
    var muteBounds by remember { mutableStateOf<Rect?>(null) }
    val muteInteractions = remember { MutableInteractionSource() }
    val muteFocused by muteInteractions.collectIsFocusedAsState()
    val current by rememberUpdatedState(level)
    val currentActions by rememberUpdatedState(actions)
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
                    level.min.toFloat()..maxOf(level.min + 1, level.max).toFloat(),
                    steps = (span - 1).coerceAtLeast(0),
                )
                if (enabled) {
                    setProgress { requested ->
                        // Accessibility services may ask for fractions of a step; move at least one step their way.
                        val next = when {
                            requested > level.current -> ceil(requested).toInt()
                            requested < level.current -> floor(requested).toInt()
                            else -> level.current
                        }.coerceIn(level.min, level.max)
                        next != level.current && currentActions.onSet(level, next)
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
                val shown = current
                // At a bound the key moves focus instead, so the pill never traps D-pad navigation.
                if (direction == 0 || (shown.current + direction).coerceIn(shown.min, shown.max) == shown.current) {
                    return@onKeyEvent false
                }
                if (event.type == KeyEventType.KeyDown) currentActions.onStep(shown, direction)
                true
            }
            .focusable(enabled, interactions)
            .pointerInput(horizontal, rtl) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var tap = muteBounds?.contains(down.position) == true
                    val session = currentActions.onDragStart()
                    val start = session.start
                    val canDrag = start.adjustable && start.max > start.min
                    val length = (if (horizontal) size.width else size.height).toFloat()
                    val slop = viewConfiguration.touchSlop
                    var dragging = false
                    var lastTarget = start.current
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        val delta = change.position - down.position
                        if (delta.getDistance() > slop) tap = false
                        // A fast drag can cross the last step on release. A consumed up is a cancellation.
                        if (!change.pressed && (!dragging || change.isConsumed)) {
                            if (tap && !change.isConsumed) currentActions.onToggleMute(session)
                            break
                        }
                        if (!dragging) {
                            // A scrolling parent that already took this touch keeps it.
                            if (change.isConsumed) break
                            val claim = if (canDrag) dragClaim(delta.x, delta.y, slop, horizontal) else DragClaim.WAIT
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
                        if (target != lastTarget && !currentActions.onDragTo(session, target)) break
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
            // The round end of the pill is the mute target. Any audible level puts the pebble under the glyph.
            Box(
                Modifier
                    .align(if (horizontal) Alignment.CenterStart else Alignment.BottomCenter)
                    .then(if (horizontal) Modifier.fillMaxHeight() else Modifier.fillMaxWidth())
                    .aspectRatio(1f, matchHeightConstraintsFirst = horizontal)
                    .onPlaced { muteBounds = it.boundsInParent() },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .size(48.dp)
                        .muteControl(level, enabled, actions)
                        // Touch goes through the pill's gesture above, so this control only takes focus and keys.
                        .focusable(enabled, muteInteractions)
                        .then(if (muteFocused) Modifier.border(2.dp, colors.onSurface, CircleShape) else Modifier),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painterResource(volumeGlyph(level)),
                        contentDescription = null,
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

/**
 * Button semantics plus Enter, Space and D-pad center for a mute control. Like a touch, the first key-down
 * takes the press snapshot and the key-up toggles only if nothing changed in between.
 */
@Composable
internal fun Modifier.muteControl(level: VolumeLevel, enabled: Boolean, actions: VolumePillActions): Modifier {
    val label = stringResource(if (level.current <= level.min) R.string.panel_unmute else R.string.panel_mute)
    // The key that started the press and its snapshot; only that key's own release can complete it.
    var press by remember { mutableStateOf<Pair<Key, DragSession>?>(null) }
    LaunchedEffect(enabled) { if (!enabled) press = null }
    return semantics {
        role = Role.Button
        contentDescription = label
        if (enabled) onClick { actions.onToggleMute(null); true } else disabled()
    }.onFocusChanged { if (!it.isFocused) press = null }.onKeyEvent { event ->
        val activates = event.key == Key.Enter || event.key == Key.NumPadEnter ||
            event.key == Key.Spacebar || event.key == Key.DirectionCenter
        if (!enabled) press = null
        if (!enabled || !activates) return@onKeyEvent false
        when (event.type) {
            // An auto-repeat after focus loss must not start a new press without a new physical key-down.
            KeyEventType.KeyDown -> if (press == null && event.nativeKeyEvent.repeatCount == 0) {
                press = event.key to actions.onDragStart()
            }
            KeyEventType.KeyUp -> press?.takeIf { it.first == event.key }?.let { (_, session) ->
                press = null
                if (!event.nativeKeyEvent.isCanceled) actions.onToggleMute(session)
            }
        }
        true
    }
}

/**
 * A standalone 48 dp mute button. Touch-down takes a snapshot without writing; the release toggles mute
 * only if the level and output are still what the press saw.
 */
@Composable
internal fun MuteButton(level: VolumeLevel, actions: VolumePillActions, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val enabled = level.adjustable && level.max > level.min
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val currentActions by rememberUpdatedState(actions)
    Box(
        modifier
            .size(48.dp)
            .clip(CircleShape)
            .indication(interactions, ripple())
            .muteControl(level, enabled, actions)
            .focusable(enabled, interactions)
            .then(if (focused) Modifier.border(2.dp, colors.onSurface, CircleShape) else Modifier)
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val press = PressInteraction.Press(down.position)
                    interactions.tryEmit(press)
                    var ended = false
                    try {
                        val session = currentActions.onDragStart()
                        val up = waitForUpOrCancellation()
                        interactions.tryEmit(if (up == null) PressInteraction.Cancel(press) else PressInteraction.Release(press))
                        ended = true
                        if (up != null) {
                            up.consume()
                            currentActions.onToggleMute(session)
                        }
                    } finally {
                        // A restarted gesture handler must not leave the ripple pressed.
                        if (!ended) interactions.tryEmit(PressInteraction.Cancel(press))
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painterResource(volumeGlyph(level)),
            contentDescription = null,
            tint = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = 0.38f),
        )
    }
}
