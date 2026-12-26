package xyz.serenitty.volume

import android.Manifest
import android.app.StatusBarManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** Whether the tile, widget and floating slider are set up, plus the actions that set them up. */
@Stable
internal class SetupState(
    private val activity: ComponentActivity,
    /** The host's resumed-and-unlocked check, applied when each action runs. */
    private val allowed: () -> Boolean,
    private val notificationPermission: ActivityResultLauncher<String>,
) {
    var tileAdded by mutableStateOf(false)
        private set
    var stripPlaced by mutableStateOf(false)
        private set
    var pillPlaced by mutableStateOf(false)
        private set
    val widgetPlaced: Boolean get() = stripPlaced || pillPlaced
    var canDrawOverlays by mutableStateOf(false)
        private set
    var notificationsVisible by mutableStateOf(true)
        private set
    var widgetHint by mutableStateOf<Int?>(null)
        private set
    // Android can decline a tile request without a prompt after repeated refusals.
    var tileHint by mutableStateOf<Int?>(null)
        private set
    var overlaySettingsFailed by mutableStateOf(false)
        private set

    var startsAfterRestart by mutableStateOf(false)
        private set

    /** Android 12 and earlier cannot add a tile from the app; only the tile itself reports that it was added. */
    val canRequestTile = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    private val widgets = AppWidgetManager.getInstance(activity)
    // The default launcher can change while Settings is in the background.
    var canRequestWidget by mutableStateOf(widgets.isRequestPinAppWidgetSupported)
        private set

    fun refresh() {
        startsAfterRestart = ConfigStore.startAfterRestart(activity)
        tileAdded = ConfigStore.tileAdded(activity)
        canRequestWidget = widgets.isRequestPinAppWidgetSupported
        stripPlaced = VolumeWidget.ids(activity, VolumeWidget::class.java).isNotEmpty()
        pillPlaced = VolumeWidget.ids(activity, VolumePillWidget::class.java).isNotEmpty()
        canDrawOverlays = Settings.canDrawOverlays(activity)
        notificationsVisible = FloatingVolumeService.notificationsVisible(activity)
        if (widgetPlaced) widgetHint = null
        if (tileAdded) tileHint = null
    }

    fun addTile() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || !allowed()) return
        activity.getSystemService(StatusBarManager::class.java)?.requestAddTileService(
            ComponentName(activity, VolumeTile::class.java),
            activity.getString(R.string.volume_tile),
            Icon.createWithResource(activity, R.drawable.ic_volume),
            activity.mainExecutor,
        ) { result ->
            if (result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED ||
                result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED
            ) {
                ConfigStore.setTileAdded(activity, true)
                tileAdded = true
                tileHint = null
            } else {
                tileHint = R.string.control_tile_manual
            }
        }
    }

    fun addWidget(provider: Class<*>) {
        if (!allowed()) return
        val requested = canRequestWidget && try {
            widgets.requestPinAppWidget(ComponentName(activity, provider), null, null)
        } catch (_: IllegalStateException) {
            false // Settings left the foreground before the launcher took the request.
        }
        widgetHint = if (requested) R.string.control_widget_requested else R.string.control_widget_manual
    }

    fun allowOverlay() {
        if (!allowed()) return
        overlaySettingsFailed = try {
            activity.startActivity(Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.fromParts("package", activity.packageName, null),
            ))
            false
        } catch (_: RuntimeException) {
            true
        }
    }

    fun startFloating() {
        if (!allowed()) return
        // Ask first: Android drops a notification posted before the permission, and it would not appear later.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !notificationsVisible) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            launchFloating()
        }
    }

    /** Also the answer to the notification prompt; the slider starts either way. */
    fun launchFloating() {
        if (!allowed() || !activity.hasWindowFocus()) return
        FloatingVolumeService.launch(activity)
        refresh()
    }

    fun setStartAfterRestart(on: Boolean) {
        if (!allowed()) return
        ConfigStore.setStartAfterRestart(activity, on)
        startsAfterRestart = on
    }

    fun setVolumeLimit(output: OutputDevice, limit: VolumeLimit) {
        if (allowed()) ConfigStore.setVolumeLimit(activity, output, limit)
    }

    fun stopFloating() {
        if (!allowed()) return
        activity.stopService(Intent(activity, FloatingVolumeService::class.java))
    }
}

/** The three ways to reach the volume, each with its state and the one action that sets it up. */
@Composable
internal fun ControlCards(setup: SetupState) {
    TileCard(setup)
    WidgetsCard(setup)
    FloatingCard(setup)
}

@Composable
private fun TileCard(setup: SetupState) {
    SettingsCard {
        CardHeader(R.string.control_tile) {
            when {
                setup.tileAdded -> StatusChip(R.string.control_tile_added)
                // Android 12 and earlier can't add the tile from here, so there is nothing to tap.
                setup.canRequestTile -> Button(onClick = setup::addTile) {
                    Text(stringResource(R.string.control_add))
                }
            }
        }
        CardCaption(
            if (setup.tileAdded) R.string.control_tile_hint
            else setup.tileHint ?: if (setup.canRequestTile) R.string.control_tile_hint else R.string.control_tile_manual,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WidgetsCard(setup: SetupState) {
    SettingsCard {
        CardHeader(R.string.control_widget) {
            when {
                setup.stripPlaced && setup.pillPlaced -> StatusChip(R.string.control_widget_both)
                setup.stripPlaced -> StatusChip(R.string.control_widget_strip)
                setup.pillPlaced -> StatusChip(R.string.control_widget_pill)
            }
        }
        CardCaption(
            setup.widgetHint ?: if (setup.canRequestWidget || setup.widgetPlaced) {
                R.string.control_widget_hint
            } else R.string.control_widget_manual,
        )
        if (setup.canRequestWidget && !(setup.stripPlaced && setup.pillPlaced)) {
            FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!setup.stripPlaced) {
                    Button(onClick = { setup.addWidget(VolumeWidget::class.java) }) { Text(stringResource(R.string.control_add_strip)) }
                }
                if (!setup.pillPlaced) {
                    Button(onClick = { setup.addWidget(VolumePillWidget::class.java) }) { Text(stringResource(R.string.control_add_pill)) }
                }
            }
        }
    }
}

/** The floating slider's switch. Turning it on without overlay access opens Android's permission screen instead. */
@Composable
internal fun FloatingCard(setup: SetupState) {
    val state = FloatingVolumeService.state
    val running = state == FloatingVolumeService.State.RUNNING
    SwitchCard(
        label = R.string.control_floating,
        caption = when {
            running && !setup.notificationsVisible -> R.string.control_floating_notifications
            running -> R.string.control_floating_hint
            setup.overlaySettingsFailed -> R.string.control_floating_permission_failed
            state == FloatingVolumeService.State.FAILED -> R.string.control_floating_failed_hint
            !setup.canDrawOverlays -> R.string.control_floating_permission
            else -> R.string.control_floating_hint
        },
        checked = running,
        // The service must reach its foreground handshake before it may stop.
        enabled = state != FloatingVolumeService.State.STARTING,
        onCheckedChange = { on ->
            when {
                !on -> setup.stopFloating()
                setup.canDrawOverlays -> setup.startFloating()
                else -> setup.allowOverlay()
            }
        },
    )
}

@Composable
internal fun StartCard(setup: SetupState) = SwitchCard(
    label = R.string.control_start_after_restart,
    caption = if (setup.canDrawOverlays) R.string.control_start_after_restart_hint else R.string.control_floating_permission,
    checked = setup.startsAfterRestart,
    enabled = setup.canDrawOverlays || setup.startsAfterRestart,
    onCheckedChange = setup::setStartAfterRestart,
)

/** A card's title with its state or action at the end of the line. */
@Composable
private fun CardHeader(@StringRes title: Int, trailing: @Composable () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 40.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CardTitle(title, Modifier.weight(1f))
        trailing()
    }
}

/** A finished state, such as "Added". */
@Composable
private fun StatusChip(@StringRes status: Int) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        shape = CircleShape,
        color = colors.surfaceContainerHighest,
        contentColor = colors.primary,
    ) {
        Row(
            modifier = Modifier.heightIn(min = 32.dp).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(painterResource(R.drawable.settings_check), contentDescription = null, modifier = Modifier.size(16.dp))
            Text(stringResource(status), style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}
