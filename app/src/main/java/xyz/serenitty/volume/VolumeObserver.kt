package xyz.serenitty.volume

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaRouter
import android.os.Handler
import android.os.Looper
import androidx.annotation.VisibleForTesting
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner

/**
 * Calls [onChange] on the main thread when media volume, its output, or the saved config may have changed.
 * Events are only hints: callers reread AudioManager and ConfigStore and compare with what they show.
 * [onOutputChange] runs immediately on every audio device or media route change so callers can cancel a drag; the
 * coalesced reread alone would miss an output that changed and changed back.
 */
class VolumeObserver(
    private val context: Context,
    private val onOutputChange: () -> Unit,
    /** Each music volume broadcast's value, or null for a change without one. Never write volume from it. */
    private val onVolumeHint: (Int?) -> Unit = {},
    private val onChange: () -> Unit,
) : DefaultLifecycleObserver {
    private val handler = Handler(Looper.getMainLooper())
    private val audio = requireNotNull(context.getSystemService(AudioManager::class.java))
    private val router = context.getSystemService(MediaRouter::class.java)
    private val preferences = ConfigStore.preferences(context)
    private var active = false
    private var awaitingInventory = false
    private var startedBefore = false

    private val reread = object : Runnable {
        override fun run() {
            // Some volume changes broadcast nothing, so recheck after a quiet period.
            handler.postDelayed(this, FALLBACK_POLL_MS)
            onChange()
        }
    }
    private val volumeChanged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!active) return
            if (intent.getIntExtra(EXTRA_VOLUME_STREAM_TYPE, AudioManager.STREAM_MUSIC) != AudioManager.STREAM_MUSIC) return
            if (intent.action == VOLUME_CHANGED_ACTION) {
                onVolumeHint(intent.getIntExtra(EXTRA_VOLUME_STREAM_VALUE, -1).takeIf { it >= 0 })
            } else if (!intent.getBooleanExtra(EXTRA_STREAM_VOLUME_MUTED, true)) {
                onVolumeHint(null)
            }
            schedule()
        }
    }
    @VisibleForTesting
    internal val devices = object : AudioDeviceCallback() {
        // Microphones and other inputs come and go without moving media playback.
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) {
            // Registration reports the current devices once; that is a baseline, not a change. The reread
            // it schedules still compares with the last snapshot, so an output that changed while stopped shows.
            if (awaitingInventory) {
                awaitingInventory = false
                schedule()
                return
            }
            if (added.any { it.isSink }) outputChanged()
        }
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) {
            if (removed.any { it.isSink }) outputChanged()
        }
    }
    @VisibleForTesting
    internal val routes = object : MediaRouter.SimpleCallback() {
        override fun onRouteSelected(router: MediaRouter, type: Int, info: MediaRouter.RouteInfo) = outputChanged()
        override fun onRouteUnselected(router: MediaRouter, type: Int, info: MediaRouter.RouteInfo) = outputChanged()
        override fun onRouteChanged(router: MediaRouter, info: MediaRouter.RouteInfo) = outputChanged()
    }
    private val configChanged = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> schedule() }

    /** Starts listening and calls [onChange] once right away. */
    fun start() {
        if (active) return
        // Output changes while stopped went unseen; a matching reading later cannot prove the output stayed put.
        if (startedBefore) onOutputChange()
        startedBefore = true
        active = true
        val filter = IntentFilter(VOLUME_CHANGED_ACTION).apply { addAction(STREAM_MUTE_CHANGED_ACTION) }
        // Exported so the audio service's broadcast arrives; any sender can only trigger a reread, never a write.
        ContextCompat.registerReceiver(context, volumeChanged, filter, ContextCompat.RECEIVER_EXPORTED)
        awaitingInventory = true
        audio.registerAudioDeviceCallback(devices, handler)
        router?.addCallback(MediaRouter.ROUTE_TYPE_LIVE_AUDIO, routes)
        preferences.registerOnSharedPreferenceChangeListener(configChanged)
        handler.removeCallbacks(reread)
        reread.run()
    }

    fun stop() {
        if (!active) return
        active = false
        handler.removeCallbacks(reread)
        context.unregisterReceiver(volumeChanged)
        audio.unregisterAudioDeviceCallback(devices)
        router?.removeCallback(routes)
        preferences.unregisterOnSharedPreferenceChangeListener(configChanged)
    }

    override fun onStart(owner: LifecycleOwner) = start()

    override fun onStop(owner: LifecycleOwner) = stop()

    private fun outputChanged() {
        if (!active) return
        onOutputChange()
        schedule()
    }

    private fun schedule() {
        if (!active) return
        handler.removeCallbacks(reread)
        handler.post(reread)
    }

    private companion object {
        const val VOLUME_CHANGED_ACTION = "android.media.VOLUME_CHANGED_ACTION"
        const val STREAM_MUTE_CHANGED_ACTION = "android.media.STREAM_MUTE_CHANGED_ACTION"
        const val EXTRA_VOLUME_STREAM_TYPE = "android.media.EXTRA_VOLUME_STREAM_TYPE"
        const val EXTRA_VOLUME_STREAM_VALUE = "android.media.EXTRA_VOLUME_STREAM_VALUE"
        const val EXTRA_STREAM_VOLUME_MUTED = "android.media.EXTRA_STREAM_VOLUME_MUTED"
        const val FALLBACK_POLL_MS = 4_000L
    }
}
