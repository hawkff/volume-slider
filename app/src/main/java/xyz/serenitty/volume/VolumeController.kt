package xyz.serenitty.volume

import android.content.Context
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Drives a [VolumePill] or the floating slider: the shown level, guarded writes, mute memory and the touch invalidation token.
 * Hosts feed it [observer] events. [mayWrite] gates every write at the moment it would happen;
 * [onInteraction] is a hook such as an auto-dismiss timer; [onLevelChanged] gets each confirmed change.
 */
internal class VolumeController(
    private val media: VolumeAccess,
    private val onLevelChanged: (VolumeLevel) -> Unit = {},
    private val mayWrite: () -> Boolean = { true },
    private val onInteraction: () -> Unit = {},
) {
    var level by mutableStateOf(media.read())
        private set
    private val muteMemory = MuteMemory()
    private val ownWrites = PendingOwnWrites()

    /** Counts everything that invalidates a touch in progress; a touch checks it before each write. */
    private var gestureToken = 0

    /** A lifecycle-bound observer that keeps this controller current. [onChange] runs after each reread. */
    fun observer(context: Context, onChange: () -> Unit = {}) = VolumeObserver(
        context,
        onOutputChange = ::forget,
        onVolumeHint = ::hint,
    ) {
        val actual = media.read()
        // A new level or output invalidates the touch in progress.
        if (actual != level) invalidate(actual)
        onChange()
    }

    /**
     * Forgets the pre-mute level, the pending echoes of our writes and any touch, as after an output change or an
     * unobserved interval.
     */
    fun forget() {
        muteMemory.forget()
        ownWrites.clear()
        invalidate()
    }

    /** A music volume broadcast: never a write target, only evidence that something else moved the level. */
    fun hint(value: Int?) {
        // A broadcast that consumes one pending confirmed write is our own echo, even if it arrives late.
        if (ownWrites.consume(value)) return
        // Anything else, even one equal to the shown level or without a value, is an outside change:
        // Android may drop intermediate broadcasts, so a matching final value can hide a round trip.
        muteMemory.forget()
        gestureToken++
    }

    fun invalidate(actual: VolumeLevel = media.read()) {
        gestureToken++
        show(actual)
    }

    /** Every fresh reading goes through here so the mute memory sees it. */
    private fun show(actual: VolumeLevel) {
        muteMemory.observe(actual)
        level = actual
    }

    /** Called at touch-down. Writes nothing. */
    fun startDrag(): DragSession {
        // No touch is running yet, so a newer reading only becomes this touch's start.
        val actual = media.read()
        show(actual)
        return DragSession(gestureToken, actual)
    }

    /** Writes a drag target. False cancels the drag until the next touch-down. */
    fun dragTo(session: DragSession, target: Int): Boolean {
        if (session.token != gestureToken || !mayWrite()) return false
        if (session.acknowledged.writableTarget(target) == null) return true
        val result = write(session.acknowledged, target)
        if (result == null) {
            invalidate()
            return false
        }
        session.acknowledged = result
        return true
    }

    /** One step from the level the user saw; a stale [shown] level writes nothing. */
    fun step(shown: VolumeLevel, direction: Int) = set(shown, shown.current + direction.compareTo(0))

    /** An absolute level, guarded by the level [shown] at the time. True only when Android confirmed it. */
    fun set(shown: VolumeLevel, target: Int): Boolean {
        onInteraction()
        gestureToken++
        if (!mayWrite() || !shown.adjustable) return false
        if (write(shown, target) != null) return true
        invalidate()
        return false
    }

    /** Guarded write from [expected]; returns the read-back only when Android confirms it on the same output, capped at the limit. */
    private fun write(expected: VolumeLevel, requested: Int): VolumeLevel? {
        val target = expected.writableTarget(requested) ?: return null
        val result = media.setFromDrag(expected, target) ?: return null
        // Only a confirmed write explains a later broadcast; a rejected one must not hide an outside change.
        ownWrites.record(expected, result)
        val before = level
        show(result)
        if (before.current != result.current) onLevelChanged(result)
        return result
    }

    /** Mutes or unmutes. [press] is the touch that ends in this tap; a change since its touch-down cancels the tap. */
    fun toggleMute(press: DragSession? = null) {
        onInteraction()
        if (press != null && press.token != gestureToken) return
        if (!mayWrite()) return
        val before = media.read()
        invalidate(before)
        if (press != null && before != press.start) return
        if (!before.adjustable) return
        if (before.current > before.min) {
            val result = write(before, before.min)
            if (result == null) invalidate() else muteMemory.muted(before, result)
        } else {
            // The restore level stays until the unmute is confirmed, so a failed attempt can be retried.
            val target = muteMemory.unmuteTarget(before)
            if (write(before, target) == null) invalidate() else muteMemory.forget()
        }
    }
}

/** Ticks on each confirmed step and a stronger effect at the minimum and at the limit or maximum. */
internal fun View.feelVolumeChange(after: VolumeLevel) {
    val atBound = after.current == after.min || after.current == after.limit.level(after.min, after.max)
    val effect = when {
        atBound && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> HapticFeedbackConstants.CONFIRM
        atBound -> HapticFeedbackConstants.LONG_PRESS
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> HapticFeedbackConstants.SEGMENT_TICK
        else -> HapticFeedbackConstants.CLOCK_TICK
    }
    performHapticFeedback(effect)
}
