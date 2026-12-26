package xyz.serenitty.volume

import android.app.KeyguardManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import android.os.PowerManager
import android.service.quicksettings.TileService
import android.view.KeyEvent
import android.view.accessibility.AccessibilityManager
import kotlin.math.roundToInt

internal fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

/** Whether the screen is on with no keyguard in the way. */
internal fun Context.isUnlocked(): Boolean {
    val keyguard = getSystemService(KeyguardManager::class.java) ?: return false
    val power = getSystemService(PowerManager::class.java) ?: return false
    return power.isInteractive && !keyguard.isKeyguardLocked && !keyguard.isDeviceLocked
}

/** [millis], or longer if the user asked Android for more time to use on-screen controls. */
internal fun Context.controlsTimeout(millis: Int): Long {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return millis.toLong()
    val accessibility = getSystemService(AccessibilityManager::class.java) ?: return millis.toLong()
    return accessibility.getRecommendedTimeoutMillis(millis, AccessibilityManager.FLAG_CONTENT_CONTROLS).toLong()
}

/** Closes Quick Settings and opens [activity]. */
internal fun TileService.openAndCollapse(activity: Class<*>) {
    val intent = Intent(this, activity).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
    } else {
        // The PendingIntent overload does not exist before Android 14.
        @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
        startActivityAndCollapse(intent)
    }
}

/** Plays or pauses the app that last had media, like the button on a headset. */
internal fun Context.playPause() {
    val audio = getSystemService(AudioManager::class.java) ?: return
    for (action in intArrayOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
        audio.dispatchMediaKeyEvent(KeyEvent(action, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
    }
}
