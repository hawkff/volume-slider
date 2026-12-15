package xyz.serenitty.volume

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** Turns the floating slider on and off; opens Settings when it can't start from here. */
class FloatingTile : TileService() {
    private val stateChanged = ::refresh

    override fun onStartListening() {
        super.onStartListening()
        FloatingVolumeService.onStateChange = stateChanged
        refresh()
    }

    override fun onStopListening() {
        stopObserving()
        super.onStopListening()
    }

    override fun onDestroy() {
        stopObserving()
        super.onDestroy()
    }

    private fun stopObserving() {
        if (FloatingVolumeService.onStateChange === stateChanged) FloatingVolumeService.onStateChange = null
    }

    private fun refresh() {
        val tile = qsTile ?: return
        val state = FloatingVolumeService.state
        tile.state = when (state) {
            FloatingVolumeService.State.RUNNING -> Tile.STATE_ACTIVE
            // The service must reach its foreground handshake before it may stop, so the tile waits.
            FloatingVolumeService.State.STARTING -> Tile.STATE_UNAVAILABLE
            else -> Tile.STATE_INACTIVE
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (state == FloatingVolumeService.State.FAILED) getString(R.string.control_floating_failed) else null
        }
        tile.updateTile()
    }

    override fun onClick() {
        super.onClick()
        // The slider never shows over the keyguard, so starting it waits for the unlock.
        if (isLocked) unlockAndRun(::toggle) else toggle()
    }

    private fun toggle() {
        when (FloatingVolumeService.state) {
            FloatingVolumeService.State.RUNNING -> stopService(Intent(this, FloatingVolumeService::class.java))
            FloatingVolumeService.State.STARTING -> Unit
            // A start can fail after the click returned, when the tile may no longer open anything; the next click
            // shows Settings, which explains the failure, instead of retrying blindly.
            FloatingVolumeService.State.FAILED -> openSettings()
            FloatingVolumeService.State.STOPPED -> if (!FloatingVolumeService.launch(this)) openSettings()
        }
        refresh()
    }

    private fun openSettings() {
        val settings = Intent(this, SettingsActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, settings, PendingIntent.FLAG_IMMUTABLE))
        } else {
            // The PendingIntent overload does not exist before Android 14.
            @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
            startActivityAndCollapse(settings)
        }
    }
}
