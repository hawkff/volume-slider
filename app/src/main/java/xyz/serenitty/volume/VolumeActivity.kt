package xyz.serenitty.volume

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager.LayoutParams.MATCH_PARENT
import android.view.WindowManager.LayoutParams.WRAP_CONTENT
import android.view.accessibility.AccessibilityEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlin.math.roundToInt

internal const val EXTRA_WIDGET_PANEL = "xyz.serenitty.volume.extra.WIDGET_PANEL"
internal const val EXTRA_WIDGET_OPENS = "xyz.serenitty.volume.extra.WIDGET_OPENS"
internal const val EXTRA_WIDGET_ORIENTATION = "xyz.serenitty.volume.extra.WIDGET_ORIENTATION"

class VolumeActivity : ComponentActivity() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var volume: VolumeController
    private var config by mutableStateOf(VolumeConfig())
    private var widgetPanel by mutableStateOf(false)
    private var widgetOpens by mutableStateOf(WidgetOpens.FULL_PANEL)
    private var widgetOrientation by mutableStateOf(WidgetOrientation.APP_SETTING)
    // The tile keeps the app setting; a widget sends its own orientation.
    private val horizontal get() = panelHorizontal(widgetOrientation, config.horizontal)
    private val horizontalWidgetPanel get() = widgetOpens == WidgetOpens.COMPACT_STRIP && horizontal
    private var showMediaControls by mutableStateOf(false)
    private var resumed = false
    private var touching = false
    private val dismiss = Runnable { finish() }

    private val observer by lazy {
        volume.observer(this) {
            val updated = ConfigStore.read(this)
            if (updated != config) {
                config = updated
                sizePanelWindow()
            }
        }
    }
    private val unlocked = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            showMediaControls = mayOpenSettings()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        volumeControlStream = AudioManager.STREAM_MUSIC
        window.setGravity(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        // Float the panel above the bottom edge so its rounded corners stay visible.
        window.attributes = window.attributes.apply { y = dp(16) }

        volume = VolumeController(
            MediaVolume(this),
            onLevelChanged = { window.decorView.feelVolumeChange(it) },
            onInteraction = ::restartDismiss,
        )
        config = ConfigStore.read(this)
        readLaunch(intent)
        lifecycle.addObserver(observer)
        window.decorView.accessibilityDelegate = object : View.AccessibilityDelegate() {
            // Moving accessibility focus inside the panel counts as interaction.
            override fun onRequestSendAccessibilityEvent(host: ViewGroup, child: View, event: AccessibilityEvent): Boolean {
                if (event.eventType == AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED) restartDismiss()
                return super.onRequestSendAccessibilityEvent(host, child, event)
            }
        }
        setContent {
            VolumeTheme(config) {
                val percentage = config.percentage(volume.level, LocalConfiguration.current)
                if (horizontalWidgetPanel) {
                    HorizontalWidgetVolumePanel(volume, percentage, config.barThickness, showMediaControls)
                } else {
                    VolumePanel(volume, percentage, horizontal, showMediaControls, !widgetPanel, ::openSettings)
                }
            }
        }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // Never dismiss under a finger.
                touching = true
                handler.removeCallbacks(dismiss)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                touching = false
                restartDismiss()
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    // Android calls this for every key, including the volume keys, and every touch-down.
    override fun onUserInteraction() {
        super.onUserInteraction()
        restartDismiss()
    }

    private fun restartDismiss() {
        handler.removeCallbacks(dismiss)
        if (!resumed || touching) return
        handler.postDelayed(dismiss, controlsTimeout(DISMISS_MS))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readLaunch(intent)
        volume.invalidate()
        sizePanelWindow()
    }

    private fun readLaunch(intent: Intent) {
        widgetPanel = intent.getBooleanExtra(EXTRA_WIDGET_PANEL, false)
        widgetOpens = enumOr(intent.getStringExtra(EXTRA_WIDGET_OPENS), WidgetOpens.FULL_PANEL)
        widgetOrientation = enumOr(intent.getStringExtra(EXTRA_WIDGET_ORIENTATION), WidgetOrientation.APP_SETTING)
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        sizePanelWindow()
        // The panel can stay on screen while the keyguard is dismissed underneath it.
        ContextCompat.registerReceiver(
            this, unlocked, IntentFilter(Intent.ACTION_USER_PRESENT), ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        showMediaControls = mayOpenSettings()
        restartDismiss()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        sizePanelWindow()
    }

    private fun sizePanelWindow() {
        val width = when {
            horizontalWidgetPanel && config.barLength == BarLength.FULL -> MATCH_PARENT
            horizontalWidgetPanel -> (availablePanelWidth() * config.barLength.fraction).roundToInt()
            horizontal -> WRAP_CONTENT
            else -> minOf(availablePanelWidth(), dp(272))
        }
        window.setLayout(width, WRAP_CONTENT)
    }

    private fun availablePanelWidth(): Int {
        val width = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val metrics = windowManager.currentWindowMetrics
            val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.navigationBars() or WindowInsets.Type.displayCutout(),
            )
            metrics.bounds.width() - insets.left - insets.right
        } else {
            (resources.configuration.screenWidthDp * resources.displayMetrics.density).roundToInt()
        }
        return width.coerceAtLeast(1)
    }

    override fun onPause() {
        handler.removeCallbacks(dismiss)
        unregisterReceiver(unlocked)
        resumed = false
        showMediaControls = false
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        showMediaControls = mayOpenSettings()
    }

    private fun mayOpenSettings(): Boolean = resumed && hasWindowFocus() && isUnlocked()

    private fun openSettings() {
        // Recheck at the tap: the phone can lock after the button was drawn.
        if (mayOpenSettings()) startActivity(Intent(this, SettingsActivity::class.java))
    }

    private companion object {
        const val DISMISS_MS = 3_000
    }
}

@Composable
private fun VolumePanel(
    volume: VolumeController,
    percentage: String?,
    horizontal: Boolean,
    showMediaControls: Boolean,
    showSettings: Boolean,
    onOpenSettings: () -> Unit,
) {
    val level = volume.level
    val readout = MaterialTheme.typography.headlineLarge
    Surface(
        modifier = Modifier.widthIn(max = 360.dp).fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LevelReadout(level, percentage, readout, Modifier.weight(1f))
                if (showMediaControls && showSettings) {
                    IconButton(onClick = onOpenSettings) {
                        Icon(painterResource(R.drawable.panel_settings), stringResource(R.string.panel_settings))
                    }
                }
            }
            VolumePill(
                volume, percentage, horizontal,
                if (horizontal) Modifier.fillMaxWidth().height(64.dp) else Modifier.size(96.dp, 240.dp),
            )
            PanelOutput(level.output.name, showMediaControls)
            // A fixed volume with no range already says so in place of the level.
            if (!level.adjustable && level.max > level.min) {
                Text(
                    stringResource(R.string.panel_volume_fixed),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun PanelOutput(name: String, showMediaControls: Boolean) {
    val context = LocalContext.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutputChip(name, Modifier.weight(1f, fill = false), canSwitch = showMediaControls)
        if (showMediaControls) {
            IconButton(onClick = { if (context.isUnlocked()) context.playPause() }) {
                Icon(painterResource(R.drawable.panel_play_pause), stringResource(R.string.panel_play_pause))
            }
        }
    }
}

@Composable
private fun HorizontalWidgetVolumePanel(
    volume: VolumeController,
    percentage: String?,
    barThickness: BarThickness,
    showMediaControls: Boolean,
) {
    val level = volume.level
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = Modifier.padding(horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (percentage != null) {
            CompactLabel(percentage, Modifier.clearAndSetSemantics {})
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(shape = CircleShape, color = colors.surface) {
                IconButton(onClick = { volume.toggleMute() }, Modifier.size(48.dp), enabled = level.adjustable) {
                    Icon(
                        painterResource(volumeGlyph(level)),
                        stringResource(if (level.current <= level.min) R.string.panel_unmute else R.string.panel_mute),
                        tint = colors.onSurface.copy(alpha = if (level.adjustable) 1f else 0.38f),
                    )
                }
            }
            VolumePill(
                volume, percentage, horizontal = true, Modifier.weight(1f).height(48.dp),
                trackThickness = barThickness.trackDp.dp,
            )
        }
        Surface(shape = CircleShape, color = colors.surface) {
            PanelOutput(level.output.name, showMediaControls)
        }
    }
}

@Composable
private fun CompactLabel(text: String, modifier: Modifier = Modifier) {
    Surface(modifier = modifier, shape = CircleShape, color = MaterialTheme.colorScheme.surface) {
        Text(
            text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
