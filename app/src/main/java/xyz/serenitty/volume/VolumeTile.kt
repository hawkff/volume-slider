package xyz.serenitty.volume

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

class VolumeTile : TileService() {
    private val media by lazy { MediaVolume(this) }
    private val observer by lazy { VolumeObserver(this, onOutputChange = {}, onChange = ::refresh) }
    private var lastLevel: VolumeLevel? = null
    private var lastShowPercentage = false

    private fun refresh() {
        val tile = qsTile ?: return
        val level = media.read()
        val showPercentage = ConfigStore.read(this).showPercentage
        if (level == lastLevel && showPercentage == lastShowPercentage) return
        val percent = level.percent(resources.configuration.locales[0])?.takeIf { showPercentage }
        tile.icon = Icon.createWithResource(this, volumeGlyph(level))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.label = getString(R.string.volume_tile)
            val output = level.output.name
            tile.subtitle = percent?.let { getString(R.string.volume_tile_subtitle, output, it) } ?: output
        } else {
            // Without a subtitle line the label carries the percentage.
            tile.label = percent?.let { getString(R.string.volume_tile_percent, it) } ?: getString(R.string.volume_tile)
        }
        tile.contentDescription = VolumeWidget.openLabel(this, level)
        tile.state = Tile.STATE_INACTIVE // Tapping opens a panel; it doesn't toggle sound.
        tile.updateTile()
        lastLevel = level
        lastShowPercentage = showPercentage
    }

    override fun onTileAdded() {
        super.onTileAdded()
        ConfigStore.setTileAdded(this, true)
    }

    override fun onTileRemoved() {
        ConfigStore.setTileAdded(this, false)
        super.onTileRemoved()
    }

    override fun onStartListening() {
        super.onStartListening()
        // Listening means the tile is in Quick Settings, even if it was added before this flag existed.
        ConfigStore.setTileAdded(this, true)
        lastLevel = null
        observer.start()
    }

    override fun onStopListening() {
        observer.stop()
        super.onStopListening()
    }

    override fun onDestroy() {
        observer.stop()
        super.onDestroy()
    }

    override fun onClick() {
        super.onClick()
        val panel = Intent(this, VolumeActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, panel, PendingIntent.FLAG_IMMUTABLE))
        } else {
            // The PendingIntent overload does not exist before Android 14.
            @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
            startActivityAndCollapse(panel)
        }
    }
}
