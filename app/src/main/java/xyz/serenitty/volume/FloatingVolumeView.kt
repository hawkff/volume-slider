package xyz.serenitty.volume

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Bundle
import android.text.TextPaint
import android.text.TextUtils
import android.util.TypedValue
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import android.widget.Button
import android.widget.SeekBar
import androidx.compose.ui.graphics.toArgb
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.roundToInt

private const val TOUCH_TARGET_DP = 48
private const val HANDLE_TOUCH_DP = 24
private const val HANDLE_LENGTH_DP = 96
private const val CARD_GAP_DP = 4
private const val CARD_PADDING_DP = 12
private const val CARD_WIDTH_DP = 112
private const val CARD_CORNER_DP = 24
private const val BAR_PADDING_DP = 12
private const val PILL_THICKNESS_DP = 64
private const val PILL_LENGTH_DP = 176
private const val LABEL_GAP_DP = 6
private const val LONG_PRESS_MS = 400L

/**
 * The floating slider: an edge handle that expands into a volume pill, or an always-visible bar. Sizes are
 * "along" the chosen edge and "across" it, away from the screen edge. Every write goes through [volume]'s
 * guards; [host] owns the window, the collapse timer and the saved position.
 */
// Built only in code; taps are exposed to accessibility as the click action in performAccessibilityAction.
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
internal class FloatingVolumeView(
    context: Context,
    private val volume: VolumeController,
    private val host: Host,
) : View(context) {
    interface Host {
        fun expand()
        fun collapse()
        /** A touch went down; nothing may collapse under it. */
        fun touchStarted()
        fun touchEnded()
        fun startMove()
        /** Moves the window [pixels] along its edge from where [startMove] found it. */
        fun moveBy(pixels: Int)
        /** Saves the new place when [commit], otherwise puts the window back where [startMove] found it. */
        fun endMove(commit: Boolean)
    }

    private enum class Part { HANDLE, PILL, BAR }

    private var config = VolumeConfig()
    private var expanded = false
    /** The handle's center along the edge, in this view's coordinates. */
    private var handleCenter = 0
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val pebble = PebblePainter()
    private val glyphs: Map<Int, Drawable> =
        listOf(R.drawable.panel_volume_off, R.drawable.panel_volume_low, R.drawable.panel_volume_high)
            .associateWith { requireNotNull(context.getDrawable(it)).mutate() }
    private var colors = volumeColorScheme(Palette.MATERIAL_YOU, dark = true, wallpaper = null)
    private val slop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()

    private var part: Part? = null
    private var session: DragSession? = null
    private var pointerId = 0
    private var downX = 0f
    private var downY = 0f
    private var lastTarget = 0
    private var dragging = false
    private var moving = false
    private var tapping = false
    private var onMute = false
    private var done = false
    /** The finger moved across the edge first; along-edge travel past slop alone now claims the drag. */
    private var crossedFirst = false
    private var displayed: VolumeLevel? = null
    private val longPress = Runnable {
        moving = true
        tapping = false
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        host.startMove()
    }

    init {
        contentDescription = context.getString(R.string.panel_media_volume)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    private val horizontal get() = config.floatingEdge == FloatingEdge.BOTTOM
    private val collapsedHandle get() = config.floatingStyle == FloatingStyle.HANDLE && !expanded
    // A full-length bar already spans its edge, so it has nowhere to move.
    private val movable get() = config.floatingStyle == FloatingStyle.HANDLE || config.barLength != BarLength.FULL
    private val rtl get() = resources.configuration.layoutDirection == LAYOUT_DIRECTION_RTL
    private val alongSize get() = if (horizontal) width else height
    private val lineHeight get() = ceil(text.fontSpacing).toInt()
    private fun dp(value: Int) = context.dp(value)

    /** The length a drag must travel to cover the whole range. */
    internal val dragLength: Float
        get() = if (config.floatingStyle == FloatingStyle.BAR) barTrack().let { if (horizontal) it.width() else it.height() }
            else dp(PILL_LENGTH_DP).toFloat()

    fun showAppearance(config: VolumeConfig) {
        this.config = config
        val dark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        colors = resolveVolumeColors(context, config, dark)
        text.textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 14f, resources.displayMetrics)
        text.textLocale = resources.configuration.locales[0]
        refresh(force = true)
    }

    fun showState(expanded: Boolean, handleCenter: Int) {
        if (expanded != this.expanded) sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
        this.expanded = expanded
        this.handleCenter = handleCenter
        updateExclusion()
        invalidate()
    }

    /** Redraws the current level; call after anything that may have changed it. */
    fun refresh(force: Boolean = false) {
        val level = volume.level
        if (!force && level == displayed) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            stateDescription = describe(level)
        } else if (displayed != null && displayed?.current != level.current) {
            // Like ProgressBar before Android 11: announce a new value, not every reread.
            sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_SELECTED)
        }
        displayed = level
        invalidate()
    }

    /** The window size as (along, across) for an edge of [available] pixels. */
    fun windowSize(available: Int, expanded: Boolean): Pair<Int, Int> {
        if (config.floatingStyle == FloatingStyle.BAR) {
            return floatingSliderWidth(available, dp(TOUCH_TARGET_DP), config.barLength) to dp(TOUCH_TARGET_DP)
        }
        if (!expanded) return dp(HANDLE_LENGTH_DP) to dp(HANDLE_TOUCH_DP)
        val (along, across) = cardSize()
        return maxOf(along, dp(HANDLE_LENGTH_DP)) to dp(HANDLE_TOUCH_DP + CARD_GAP_DP) + across
    }

    private fun cardSize(): Pair<Int, Int> {
        val pad = dp(CARD_PADDING_DP)
        val gap = dp(LABEL_GAP_DP)
        return if (horizontal) {
            dp(PILL_LENGTH_DP) + 2 * pad to pad + dp(PILL_THICKNESS_DP) + gap + lineHeight + pad
        } else {
            val percentage = if (config.showPercentage) lineHeight + gap else 0
            2 * pad + percentage + dp(PILL_LENGTH_DP) + gap + lineHeight to dp(CARD_WIDTH_DP)
        }
    }

    private fun edgeRect(alongStart: Float, alongEnd: Float, acrossStart: Float, acrossEnd: Float) = when (config.floatingEdge) {
        FloatingEdge.LEFT -> RectF(acrossStart, alongStart, acrossEnd, alongEnd)
        FloatingEdge.RIGHT -> RectF(width - acrossEnd, alongStart, width - acrossStart, alongEnd)
        FloatingEdge.BOTTOM -> RectF(alongStart, height - acrossEnd, alongEnd, height - acrossStart)
    }

    private fun handleZone(): RectF {
        val half = dp(HANDLE_LENGTH_DP) / 2f
        return edgeRect(handleCenter - half, handleCenter + half, 0f, dp(HANDLE_TOUCH_DP).toFloat())
    }

    /**
     * The expanded window is all card, with the handle inside it, so no transparent part takes touches meant
     * for the app below. It runs past the screen edge so only its inner corners are rounded.
     */
    private fun card(): RectF =
        edgeRect(0f, alongSize.toFloat(), -dp(CARD_CORNER_DP).toFloat(), (if (horizontal) height else width).toFloat())

    private fun pill(): RectF {
        val pad = dp(CARD_PADDING_DP)
        val (along, _) = cardSize()
        val cardStart = (alongSize - along) / 2f
        val acrossStart = dp(HANDLE_TOUCH_DP + CARD_GAP_DP).toFloat()
        val length = dp(PILL_LENGTH_DP)
        val thickness = dp(PILL_THICKNESS_DP)
        return if (horizontal) {
            edgeRect(cardStart + pad, cardStart + pad + length, acrossStart + pad, acrossStart + pad + thickness)
        } else {
            val start = cardStart + pad + if (config.showPercentage) lineHeight + dp(LABEL_GAP_DP) else 0
            val side = acrossStart + (dp(CARD_WIDTH_DP) - thickness) / 2f
            edgeRect(start, start + length, side, side + thickness)
        }
    }

    /** The speaker glyph's 48 dp target, centered in the round end at the pill's base. */
    private fun muteTarget(pill: RectF): RectF {
        val target = dp(TOUCH_TARGET_DP)
        val edge = (dp(PILL_THICKNESS_DP) - target) / 2f
        return when {
            !horizontal -> RectF(pill.centerX() - target / 2f, pill.bottom - edge - target, pill.centerX() + target / 2f, pill.bottom - edge)
            rtl -> RectF(pill.right - edge - target, pill.centerY() - target / 2f, pill.right - edge, pill.centerY() + target / 2f)
            else -> RectF(pill.left + edge, pill.centerY() - target / 2f, pill.left + edge + target, pill.centerY() + target / 2f)
        }
    }

    private fun labelSlot(): Int = if (!config.showPercentage) 0 else {
        barLabelSlot(alongSize, dp(BAR_PADDING_DP), ceil(text.measureText("100%")).toInt() + 2 * dp(6), dp(TOUCH_TARGET_DP))
    }

    private fun barTrack(): RectF {
        val pad = dp(BAR_PADDING_DP).toFloat()
        val slot = labelSlot()
        val across = dp(TOUCH_TARGET_DP) / 2f
        val half = dp(config.barThickness.trackDp) / 2f
        // The percentage sits past the top of a vertical bar, or past the end of a horizontal one.
        val start = if (horizontal && !rtl) pad else pad + slot
        val end = maxOf(start + 1, if (horizontal && !rtl) alongSize - pad - slot else alongSize - pad)
        return edgeRect(start, end, across - half, across + half)
    }

    override fun onDraw(canvas: Canvas) {
        val level = volume.level
        val enabled = level.adjustable && level.max > level.min
        val fraction = (level.fraction ?: 0.0).toFloat()
        val fillColor = if (enabled) colors.primary.toArgb() else colors.onSurface.copy(alpha = 0.38f).toArgb()
        val density = resources.displayMetrics.density
        if (config.floatingStyle == FloatingStyle.BAR) {
            // The bar sits on whatever app is open, so its groove is a see-through shade of the page color.
            val groove = colors.surface.copy(alpha = 0.72f).toArgb()
            pebble.draw(canvas, barTrack(), fraction, horizontal, rtl, density, groove, fillColor, lit = enabled)
            val slot = labelSlot()
            percentage(level)?.takeIf { slot > 0 }?.let { label ->
                val pad = dp(BAR_PADDING_DP)
                val center = if (horizontal && !rtl) alongSize - pad - slot / 2f else pad + slot / 2f
                val point = edgeRect(center, center, dp(TOUCH_TARGET_DP) / 2f, dp(TOUCH_TARGET_DP) / 2f)
                fill.color = colors.surface.toArgb()
                val round = lineHeight / 2f + dp(2)
                canvas.drawRoundRect(point.centerX() - slot / 2f, point.centerY() - round,
                    point.centerX() + slot / 2f, point.centerY() + round, round, round, fill)
                drawLabel(canvas, label, point.centerX(), point.centerY(), slot.toFloat(), colors.onSurface.toArgb())
            }
            return
        }
        if (expanded) {
            val card = card()
            val corner = dp(CARD_CORNER_DP).toFloat()
            fill.color = colors.surfaceContainer.toArgb()
            canvas.drawRoundRect(card, corner, corner, fill)
        }
        val half = dp(HANDLE_LENGTH_DP) / 2f
        // A 6 dp strip near the screen edge; the rest of the 24 dp zone only catches touches.
        val visible = edgeRect(handleCenter - half, handleCenter + half, dp(4).toFloat(), dp(10).toFloat())
        fill.color = colors.outline.copy(alpha = 0.4f).toArgb()
        canvas.drawRoundRect(visible, dp(3).toFloat(), dp(3).toFloat(), fill)
        if (!expanded) return

        val pill = pill()
        pebble.draw(canvas, pill, fraction, horizontal, rtl, density, colors.surface.toArgb(), fillColor, lit = enabled)
        val mute = muteTarget(pill)
        val glyph = glyphs.getValue(volumeGlyph(level))
        val size = dp(28) / 2
        glyph.layoutDirection = layoutDirection
        // Any audible level puts the pebble under the glyph.
        val tint = when {
            level.current <= level.min -> colors.onSurfaceVariant
            enabled -> colors.onPrimary
            else -> colors.surface
        }
        glyph.setTint(tint.toArgb())
        glyph.setBounds(mute.centerX().toInt() - size, mute.centerY().toInt() - size, mute.centerX().toInt() + size, mute.centerY().toInt() + size)
        glyph.draw(canvas)

        val width = (if (horizontal) pill.width() else dp(CARD_WIDTH_DP).toFloat()) - 2 * dp(8)
        val name = level.output.name
        val gap = dp(LABEL_GAP_DP)
        if (horizontal) {
            val caption = percentage(level)?.let { context.getString(R.string.settings_preview_caption, name, it) } ?: name
            drawLabel(canvas, caption, pill.centerX(), pill.top - gap - lineHeight / 2f, width, colors.onSurface.toArgb())
        } else {
            percentage(level)?.let {
                drawLabel(canvas, it, pill.centerX(), pill.top - gap - lineHeight / 2f, width, colors.onSurface.toArgb())
            }
            drawLabel(canvas, name, pill.centerX(), pill.bottom + gap + lineHeight / 2f, width, colors.onSurfaceVariant.toArgb())
        }
    }

    private fun drawLabel(canvas: Canvas, label: String, x: Float, y: Float, width: Float, color: Int) {
        text.color = color
        val shown = TextUtils.ellipsize(label, text, width, TextUtils.TruncateAt.END)
        canvas.drawText(shown, 0, shown.length, x, y - (text.ascent() + text.descent()) / 2f, text)
    }

    private fun percentage(level: VolumeLevel): String? =
        if (config.showPercentage) level.percent(resources.configuration.locales[0]) else null

    private fun describe(level: VolumeLevel): String = percentage(level) ?: if (level.max > level.min) {
        context.getString(R.string.panel_level_description, level.current, level.max)
    } else context.getString(R.string.panel_volume_fixed)

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        updateExclusion()
    }

    /** Keeps the system back gesture off the handle or bar; Android still keeps its mandatory gesture areas. */
    private fun updateExclusion() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val zone = if (config.floatingStyle == FloatingStyle.BAR) Rect(0, 0, width, height) else Rect().also { handleZone().roundOut(it) }
        systemGestureExclusionRects = listOf(zone)
    }

    private fun hit(x: Float, y: Float): Part = when {
        config.floatingStyle == FloatingStyle.BAR -> Part.BAR
        !expanded || handleZone().contains(x, y) -> Part.HANDLE
        else -> Part.PILL
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_OUTSIDE -> host.collapse()
            MotionEvent.ACTION_DOWN -> {
                val hit = hit(event.x, event.y)
                val session = volume.actions.onDragStart()
                part = hit
                this.session = session
                pointerId = event.getPointerId(0)
                downX = event.rawX
                downY = event.rawY
                lastTarget = session.start.current
                dragging = false
                moving = false
                tapping = true
                done = false
                crossedFirst = false
                onMute = hit == Part.PILL && muteTarget(pill()).contains(event.x, event.y)
                if (hit != Part.PILL && movable) postDelayed(longPress, LONG_PRESS_MS)
                host.touchStarted()
                refresh()
            }
            // Another finger ends the whole touch: no tap, long press or drag until every finger has lifted.
            MotionEvent.ACTION_POINTER_DOWN -> {
                stopPress()
                done = true
            }
            MotionEvent.ACTION_POINTER_UP -> if (event.getPointerId(event.actionIndex) == pointerId) {
                stopPress()
                done = true
            }
            MotionEvent.ACTION_MOVE -> move(event)
            MotionEvent.ACTION_UP -> finish(event)
            MotionEvent.ACTION_CANCEL -> finish(null)
        }
        return true
    }

    /** Ends tap and long-press eligibility; a reposition in progress goes back unsaved. */
    private fun stopPress() {
        removeCallbacks(longPress)
        tapping = false
        if (moving) {
            moving = false
            done = true
            host.endMove(commit = false)
        }
    }

    private fun move(event: MotionEvent) {
        val session = session ?: return
        if (done) return
        val index = event.findPointerIndex(pointerId)
        if (index < 0) {
            done = true
            return
        }
        // Raw coordinates stay put while the window resizes or moves under the finger.
        val dx = event.getX(index) + event.rawX - event.x - downX
        val dy = event.getY(index) + event.rawY - event.y - downY
        if (moving) {
            host.moveBy((if (horizontal) dx else dy).roundToInt())
            return
        }
        // Past slop in any direction, the touch is no longer a tap or a long press, the same test as at release.
        if (tapping && hypot(dx, dy) > slop) {
            removeCallbacks(longPress)
            tapping = false
        }
        if (!dragging) {
            val claim = when {
                !crossedFirst -> dragClaim(dx, dy, slop, horizontal)
                abs(if (horizontal) dx else dy) > slop -> DragClaim.CLAIM
                else -> DragClaim.WAIT
            }
            if (claim == DragClaim.WAIT) return
            removeCallbacks(longPress)
            tapping = false
            if (part == Part.HANDLE) host.expand()
            // Movement across the edge only opens the pill; nothing scrolls here, so the finger can still drag
            // along it, measured from touch-down, however far it went across first.
            if (claim == DragClaim.YIELD) {
                crossedFirst = true
                return
            }
            val start = session.start
            if (!start.adjustable || start.max <= start.min) {
                done = true
                return
            }
            dragging = true
        }
        val target = session.start.relativeDragTarget(dx, dy, dragLength, horizontal, rtl)
        if (target == lastTarget) return
        lastTarget = target
        if (!volume.actions.onDragTo(session, target)) done = true
        refresh()
    }

    /** [up] is the last finger's release, or null when Android cancelled the touch. */
    private fun finish(up: MotionEvent?) {
        removeCallbacks(longPress)
        val session = session
        if (dragging && up != null) {
            // The final step may arrive only on release.
            move(up)
        } else if (moving) {
            host.endMove(commit = up != null)
        } else if (up != null && tapping && session != null && up.getPointerId(0) == pointerId &&
            hypot(up.rawX - downX, up.rawY - downY) <= slop
        ) {
            if (onMute) volume.actions.onToggleMute(session) else if (part == Part.HANDLE) host.expand()
        }
        this.session = null
        part = null
        moving = false
        host.touchEnded()
        refresh()
    }

    /** Drops the touch in progress without saving or restoring a reposition; later events of it do nothing. */
    fun cancelGesture() {
        removeCallbacks(longPress)
        session = null
        part = null
        moving = false
        tapping = false
        done = true
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(longPress)
        super.onDetachedFromWindow()
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        if (collapsedHandle) {
            info.className = Button::class.java.name
            info.isClickable = true
            info.addAction(AccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, context.getString(R.string.floating_open)))
            return
        }
        val level = volume.level
        info.className = SeekBar::class.java.name
        if (level.max <= level.min) return
        @Suppress("DEPRECATION") // The RangeInfo constructor needs API 33.
        info.rangeInfo = AccessibilityNodeInfo.RangeInfo.obtain(
            AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_INT, level.min.toFloat(), level.max.toFloat(), level.current.toFloat(),
        )
        if (!level.adjustable) return
        if (level.current < level.max) info.addAction(AccessibilityAction.ACTION_SCROLL_FORWARD)
        if (level.current > level.min) info.addAction(AccessibilityAction.ACTION_SCROLL_BACKWARD)
        info.addAction(AccessibilityAction.ACTION_SET_PROGRESS)
        if (config.floatingStyle == FloatingStyle.HANDLE) {
            val mute = if (level.current <= level.min) R.string.panel_unmute else R.string.panel_mute
            info.isClickable = true
            info.addAction(AccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, context.getString(mute)))
        }
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        if (collapsedHandle) {
            // The collapsed handle only opens the pill; volume changes wait for its controls.
            if (action != AccessibilityNodeInfo.ACTION_CLICK) return super.performAccessibilityAction(action, arguments)
            host.expand()
            return true
        }
        val level = volume.level
        val actions = volume.actions
        when (action) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> actions.onStep(level, 1)
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> actions.onStep(level, -1)
            AccessibilityAction.ACTION_SET_PROGRESS.id -> {
                val requested = arguments?.getFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, Float.NaN)
                    ?.takeIf { it.isFinite() } ?: return false
                // Accessibility services may ask for fractions of a step; move at least one step their way.
                val target = if (requested > level.current) ceil(requested).toInt() else floor(requested).toInt()
                actions.onSet(level, target)
            }
            AccessibilityNodeInfo.ACTION_CLICK -> {
                if (config.floatingStyle != FloatingStyle.HANDLE) return false
                actions.onToggleMute(null)
            }
            else -> return super.performAccessibilityAction(action, arguments)
        }
        host.expand()
        refresh()
        return true
    }
}

internal fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

internal fun floatingSliderWidth(available: Int, touchTarget: Int, length: BarLength): Int {
    return (available * length.fraction).roundToInt().coerceAtLeast(touchTarget)
}

/** Room for the percentage badge on a bar [along] pixels long, or 0 when it would leave less than [minTrack] to drag. */
internal fun barLabelSlot(along: Int, padding: Int, slot: Int, minTrack: Int): Int =
    if (along - 2 * padding - slot >= minTrack) slot else 0

/** Start of a [size] window at [position] along an edge of [available] pixels; 0 is the start, 1 the end. */
internal fun edgeOffset(position: Float, available: Int, size: Int): Int =
    ((available - size).coerceAtLeast(0) * position.coerceIn(0f, 1f)).roundToInt()

/** The inverse of [edgeOffset], clamped to the edge; centered when the window fills the whole edge. */
internal fun edgePosition(offset: Int, available: Int, size: Int): Float {
    val free = available - size
    return if (free > 0) (offset.toFloat() / free).coerceIn(0f, 1f) else 0.5f
}

/** Start of a [size] window centered on [center] as far as an edge of [available] pixels allows. */
internal fun centeredOffset(center: Int, size: Int, available: Int): Int =
    (center - size / 2).coerceIn(0, (available - size).coerceAtLeast(0))
