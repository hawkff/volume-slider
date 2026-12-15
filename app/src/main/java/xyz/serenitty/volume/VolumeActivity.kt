package xyz.serenitty.volume

import android.app.KeyguardManager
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
import android.os.PowerManager
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager.LayoutParams.MATCH_PARENT
import android.view.WindowManager.LayoutParams.WRAP_CONTENT
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
    private val keyguard by lazy { getSystemService(KEYGUARD_SERVICE) as KeyguardManager }
    private val power by lazy { getSystemService(POWER_SERVICE) as PowerManager }
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var volume: VolumeController
    private var config by mutableStateOf(VolumeConfig())
    private var widgetPanel by mutableStateOf(false)
    private var widgetOpens by mutableStateOf(WidgetOpens.FULL_PANEL)
    private var widgetOrientation by mutableStateOf<WidgetOrientation?>(null)
    // The tile keeps the app setting; a widget sends its own orientation.
    private val horizontal get() = if (widgetPanel) panelHorizontal(widgetOrientation, config.horizontal) else config.horizontal
    private val horizontalWidgetPanel get() = widgetPanel && widgetOpens == WidgetOpens.COMPACT_STRIP && horizontal
    private var canOpenSettings by mutableStateOf(false)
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
            canOpenSettings = mayOpenSettings()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        volumeControlStream = AudioManager.STREAM_MUSIC
        window.setGravity(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        // Float the panel above the bottom edge so its rounded corners stay visible.
        window.attributes = window.attributes.apply { y = (16 * resources.displayMetrics.density).roundToInt() }

        volume = VolumeController(
            MediaVolume(this),
            onLevelChanged = { _, after -> window.decorView.feelVolumeChange(after) },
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
                val level = volume.level
                val percentage = if (config.showPercentage) {
                    level.percent(LocalConfiguration.current.locales[0])
                } else null
                val outputName = level.output.name
                if (horizontalWidgetPanel) {
                    HorizontalWidgetVolumePanel(level, percentage, outputName, config.barThickness, volume.actions)
                } else {
                    VolumePanel(
                        level = level,
                        percentage = percentage,
                        horizontal = horizontal,
                        outputName = outputName,
                        canOpenSettings = !widgetPanel && canOpenSettings,
                        actions = volume.actions,
                        onOpenSettings = ::openSettings,
                    )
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
        val delay = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            getSystemService(AccessibilityManager::class.java)
                ?.getRecommendedTimeoutMillis(DISMISS_MS, AccessibilityManager.FLAG_CONTENT_CONTROLS)
                ?: DISMISS_MS
        } else DISMISS_MS
        handler.postDelayed(dismiss, delay.toLong())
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
        val opens = intent.getStringExtra(EXTRA_WIDGET_OPENS)
        val orientation = intent.getStringExtra(EXTRA_WIDGET_ORIENTATION)
        widgetOpens = WidgetOpens.entries.firstOrNull { it.name == opens } ?: WidgetOpens.FULL_PANEL
        widgetOrientation = WidgetOrientation.entries.firstOrNull { it.name == orientation }
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        sizePanelWindow()
        // The panel can stay on screen while the keyguard is dismissed underneath it.
        ContextCompat.registerReceiver(
            this, unlocked, IntentFilter(Intent.ACTION_USER_PRESENT), ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        canOpenSettings = mayOpenSettings()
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
            else -> minOf(availablePanelWidth(), (240 * resources.displayMetrics.density).roundToInt())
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
        canOpenSettings = false
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        canOpenSettings = mayOpenSettings()
    }

    private fun mayOpenSettings(): Boolean =
        resumed && hasWindowFocus() && power.isInteractive &&
            !keyguard.isKeyguardLocked && !keyguard.isDeviceLocked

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
    level: VolumeLevel,
    percentage: String?,
    horizontal: Boolean,
    outputName: String,
    canOpenSettings: Boolean,
    actions: VolumePillActions,
    onOpenSettings: () -> Unit,
) {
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
                // The narrow vertical panel has no room for the output beside the level; it goes under the pill.
                if (horizontal) {
                    LevelReadout(level, percentage, readout)
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) { OutputChip(outputName) }
                } else {
                    LevelReadout(level, percentage, readout, Modifier.weight(1f))
                }
                if (canOpenSettings) {
                    IconButton(onClick = onOpenSettings) {
                        Icon(painterResource(R.drawable.panel_settings), stringResource(R.string.panel_settings))
                    }
                }
            }
            VolumePill(
                level = level,
                percentage = percentage,
                horizontal = horizontal,
                actions = actions,
                modifier = if (horizontal) Modifier.fillMaxWidth().height(64.dp) else Modifier.size(96.dp, 240.dp),
            )
            if (!horizontal) OutputChip(outputName)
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
private fun HorizontalWidgetVolumePanel(
    level: VolumeLevel,
    percentage: String?,
    outputName: String,
    barThickness: BarThickness,
    actions: VolumePillActions,
) {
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
                MuteButton(level, actions)
            }
            VolumePill(
                level = level,
                percentage = percentage,
                horizontal = true,
                actions = actions,
                modifier = Modifier.weight(1f).height(48.dp),
                trackThickness = barThickness.trackDp.dp,
            )
        }
        CompactLabel(outputName)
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
