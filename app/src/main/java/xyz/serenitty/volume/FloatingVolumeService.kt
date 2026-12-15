package xyz.serenitty.volume

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import android.view.Display
import android.view.Gravity
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityManager
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle

class FloatingVolumeService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val volume by lazy {
        VolumeController(
            MediaVolume(this),
            onLevelChanged = { _, after -> slider?.feelVolumeChange(after) },
            mayWrite = { slider != null && checkOverlayAllowed() },
            onInteraction = ::restartCollapse,
        )
    }
    private val observer by lazy {
        volume.observer(this) {
            if (slider != null && checkOverlayAllowed()) updateSlider {
                refreshAppearance()
                slider?.refresh()
            }
        }
    }
    private val windowContext by lazy {
        val displays = requireNotNull(getSystemService(DisplayManager::class.java))
        val display = requireNotNull(displays.getDisplay(Display.DEFAULT_DISPLAY))
        val context = createDisplayContext(display)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            context.createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
        } else {
            context
        }
    }
    private val windows by lazy { requireNotNull(windowContext.getSystemService(WindowManager::class.java)) }
    private var slider: FloatingVolumeView? = null
    private var config = VolumeConfig()
    private var expanded = false
    private var touching = false
    /** Where the slider rests along its edge, see [ConfigStore.floatingPosition]. */
    private var position = 0.5f
    // The last placement, so a long-press move works in the same pixels the window was laid out with.
    private var available = 0
    private var restingLength = 0
    private var moveOrigin = 0
    private var positionBeforeMove = 0.5f
    private var started = false
    private var failed = false
    private val collapse = Runnable { setExpanded(false) }

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) {
                detachSlider()
            } else {
                // Screen-on alone shows the slider only when no keyguard is up; otherwise unlocking does.
                attachSlider()
            }
        }
    }

    private val host = object : FloatingVolumeView.Host {
        override fun expand() = setExpanded(true)

        override fun collapse() = setExpanded(false)

        override fun touchStarted() {
            touching = true
            handler.removeCallbacks(collapse)
        }

        override fun touchEnded() {
            touching = false
            restartCollapse()
        }

        override fun startMove() {
            setExpanded(false)
            positionBeforeMove = position
            moveOrigin = edgeOffset(position, available, restingLength)
        }

        override fun moveBy(pixels: Int) {
            position = edgePosition(moveOrigin + pixels, available, restingLength)
            relayout()
        }

        override fun endMove(commit: Boolean) {
            if (commit) {
                ConfigStore.setFloatingPosition(this@FloatingVolumeService, landscape(), position)
            } else {
                position = positionBeforeMove
                relayout()
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> if (!started) updateSlider {
                // Complete Android's foreground-start handshake even if access changed after the tap.
                val notice = notification()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    startForeground(NOTIFICATION_ID, notice, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
                } else {
                    startForeground(NOTIFICATION_ID, notice)
                }
                if (state != State.STARTING || !isScreenAvailable(this) || !Settings.canDrawOverlays(this)) {
                    stopSlider()
                } else {
                    val events = IntentFilter(Intent.ACTION_SCREEN_OFF).apply {
                        addAction(Intent.ACTION_SCREEN_ON)
                        addAction(Intent.ACTION_USER_PRESENT)
                    }
                    ContextCompat.registerReceiver(this, screen, events, ContextCompat.RECEIVER_NOT_EXPORTED)
                    started = true
                    state = State.RUNNING
                    attachSlider()
                }
            }
            else -> stopSlider()
        }
        return START_NOT_STICKY
    }

    /** Shows the window inside the running service once the phone is unlocked and access is still granted. */
    private fun attachSlider() {
        if (!started || slider != null) return
        if (!Settings.canDrawOverlays(this)) return stopSlider()
        if (!isScreenAvailable(this)) return
        updateSlider {
            val view = FloatingVolumeView(windowContext, volume, host)
            config = ConfigStore.read(this)
            position = ConfigStore.floatingPosition(this, landscape())
            expanded = false
            view.showAppearance(config)
            windows.addView(view, layoutParams(view))
            slider = view
            observer.start()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // At once, not in the posted relayout: a release in between would save the old orientation's place
        // under the new one. A touch or reposition from before neither saves nor restores a place.
        slider?.cancelGesture()
        handler.post {
            if (slider != null && checkOverlayAllowed()) updateSlider {
                position = ConfigStore.floatingPosition(this, landscape())
                refreshAppearance(force = true)
            }
        }
    }

    private fun landscape() = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    private fun refreshAppearance(force: Boolean = false) {
        val view = slider ?: return
        val updated = ConfigStore.read(this)
        if (updated == config && !force) return
        volume.invalidate()
        config = updated
        expanded = false
        view.showAppearance(updated)
        windows.updateViewLayout(view, layoutParams(view))
    }

    private fun setExpanded(value: Boolean) {
        if (config.floatingStyle != FloatingStyle.HANDLE) return
        if (expanded != value) {
            expanded = value
            relayout()
        }
        restartCollapse()
    }

    private fun restartCollapse() {
        handler.removeCallbacks(collapse)
        if (!expanded || touching) return
        val delay = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            getSystemService(AccessibilityManager::class.java)
                ?.getRecommendedTimeoutMillis(COLLAPSE_MS, AccessibilityManager.FLAG_CONTENT_CONTROLS)
                ?: COLLAPSE_MS
        } else COLLAPSE_MS
        handler.postDelayed(collapse, delay.toLong())
    }

    private fun relayout() {
        val view = slider ?: return
        if (checkOverlayAllowed()) updateSlider { windows.updateViewLayout(view, layoutParams(view)) }
    }

    @SuppressLint("RtlHardcoded") // Edges are physical sides of the screen.
    private fun layoutParams(view: FloatingVolumeView): WindowManager.LayoutParams {
        val edge = config.floatingEdge
        val horizontal = edge == FloatingEdge.BOTTOM
        val insetsTypes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
        } else 0
        val area = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val metrics = windows.currentWindowMetrics
            val insets = metrics.windowInsets.getInsetsIgnoringVisibility(insetsTypes)
            Point(metrics.bounds.width() - insets.left - insets.right, metrics.bounds.height() - insets.top - insets.bottom)
        } else {
            @Suppress("DEPRECATION")
            Point().also { windows.defaultDisplay.getSize(it) }
        }
        available = if (horizontal) area.x else area.y
        restingLength = view.windowSize(available, expanded = false).first
        val resting = edgeOffset(position, available, restingLength)
        val (along, across) = view.windowSize(available, expanded)
        // An expanded pill centers on the handle as far as the edge allows; the handle itself never moves.
        val start = if (expanded) centeredOffset(resting + restingLength / 2, along, available) else resting
        view.showState(expanded, resting + restingLength / 2 - start)
        val outside = if (expanded) WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH else 0
        return WindowManager.LayoutParams(
            if (horizontal) along else across, if (horizontal) across else along,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or outside,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = when (edge) {
                FloatingEdge.LEFT -> Gravity.TOP or Gravity.LEFT
                FloatingEdge.RIGHT -> Gravity.TOP or Gravity.RIGHT
                FloatingEdge.BOTTOM -> Gravity.BOTTOM or Gravity.LEFT
            }
            if (horizontal) x = start else y = start
            title = getString(R.string.floating_title)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                setFitInsetsTypes(insetsTypes)
                setFitInsetsIgnoringVisibility(true)
            }
        }
    }

    /** False after stopping the service without access, or hiding the window while the phone is locked. */
    private fun checkOverlayAllowed(): Boolean {
        if (!Settings.canDrawOverlays(this)) stopSlider()
        else if (!isScreenAvailable(this)) detachSlider()
        else return true
        return false
    }

    private inline fun updateSlider(block: () -> Unit) {
        try {
            block()
        } catch (error: RuntimeException) {
            Log.w(TAG, "Unable to run the floating volume slider", error)
            failed = true
            stopSlider()
        }
    }

    private fun stopSlider() {
        detachSlider()
        stopSelf()
    }

    /** Removes the window and stops observing; the service keeps running until stopped. */
    private fun detachSlider() {
        handler.removeCallbacksAndMessages(null)
        observer.stop()
        expanded = false
        touching = false
        slider?.let { view ->
            slider = null
            // Nothing watched the volume or the output while hidden, so no remembered level or touch survives.
            volume.forget()
            try {
                windows.removeViewImmediate(view)
            } catch (_: IllegalArgumentException) {
                // The window manager can already have removed the view.
            }
        }
    }

    override fun onDestroy() {
        detachSlider()
        if (started) unregisterReceiver(screen)
        stopForeground(STOP_FOREGROUND_REMOVE)
        state = if (failed) State.FAILED else State.STOPPED
        super.onDestroy()
    }

    private fun notification(): Notification {
        val manager = requireNotNull(getSystemService(NotificationManager::class.java))
        manager.createNotificationChannel(NotificationChannel(
            CHANNEL_ID, getString(R.string.floating_title), NotificationManager.IMPORTANCE_LOW,
        ))
        val settings = PendingIntent.getActivity(
            this, 0, Intent(this, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 0, Intent(this, FloatingVolumeService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_volume)
            .setContentTitle(getString(R.string.floating_notification_title))
            .setContentIntent(settings)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, getString(R.string.floating_stop), stop).build())
            .addAction(Notification.Action.Builder(null, getString(R.string.panel_settings), settings).build())
            .apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
                }
            }
            .build()
    }

    internal enum class State { STOPPED, STARTING, RUNNING, FAILED }

    companion object {
        private const val TAG = "FloatingVolumeService"
        private const val ACTION_START = "xyz.serenitty.volume.floating.START"
        private const val ACTION_STOP = "xyz.serenitty.volume.floating.STOP"
        private const val CHANNEL_ID = "floating_volume"
        private const val NOTIFICATION_ID = 1
        private const val COLLAPSE_MS = 2_000

        private val currentState = mutableStateOf(State.STOPPED)
        internal var state: State
            get() = currentState.value
            private set(value) {
                currentState.value = value
                onStateChange?.invoke()
            }

        /** Called on each [state] change; the Floating tile sets it while Quick Settings shows it. */
        internal var onStateChange: (() -> Unit)? = null

        internal fun isScreenAvailable(context: Context): Boolean {
            val keyguard = context.getSystemService(KeyguardManager::class.java) ?: return false
            val power = context.getSystemService(PowerManager::class.java) ?: return false
            return power.isInteractive && !keyguard.isKeyguardLocked && !keyguard.isDeviceLocked
        }

        internal fun start(activity: ComponentActivity) {
            if (activity.isFinishing || !activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) ||
                !activity.hasWindowFocus()
            ) return
            launch(activity)
        }

        /** Starts the service from a foreground context; false if the slider can't show or Android refused. */
        internal fun launch(context: Context): Boolean {
            if (state == State.STARTING || state == State.RUNNING) return true
            if (!isScreenAvailable(context) || !Settings.canDrawOverlays(context)) return false
            state = State.STARTING
            try {
                val result = context.startForegroundService(
                    Intent(context, FloatingVolumeService::class.java).setAction(ACTION_START),
                )
                if (result != null) return true
            } catch (error: RuntimeException) {
                Log.w(TAG, "Unable to start the floating volume slider", error)
            }
            state = State.FAILED
            return false
        }

        internal fun notificationsVisible(context: Context): Boolean {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return false
            return manager.areNotificationsEnabled() &&
                manager.getNotificationChannel(CHANNEL_ID)?.importance != NotificationManager.IMPORTANCE_NONE
        }
    }
}
