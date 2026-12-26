package xyz.serenitty.volume

import android.content.ContentResolver
import android.content.Intent
import android.content.SharedPreferences
import android.media.AudioManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle

class SettingsActivity : ComponentActivity() {
    private val backup: BackupModel by viewModels()
    private var config by mutableStateOf(VolumeConfig())
    @VisibleForTesting
    internal var preview: VolumeConfig?
        get() = backup.preview
        set(value) {
            backup.preview = value
        }
    private lateinit var volume: VolumeController
    private val setup: SetupState by lazy { SetupState(this, ::mayInteract, notificationPermission) }
    private val setupChanged = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (ConfigStore.isSetupKey(key)) setup.refresh()
    }

    private val createDocument = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        receiveDocument(BackupAction.EXPORT, it)
    }
    private val openDocument = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        receiveDocument(BackupAction.IMPORT, it)
    }

    private var startWhenFocused = false
    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            // The permission result can arrive before Settings regains focus.
            startWhenFocused = !isFinishing && isUnlocked()
            window.decorView.post { startIfFocused() }
        }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) startIfFocused()
    }

    private fun startIfFocused() {
        if (!startWhenFocused || !hasWindowFocus() || !mayInteract()) return
        startWhenFocused = false
        setup.launchFloating()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        volumeControlStream = AudioManager.STREAM_MUSIC
        config = ConfigStore.read(this)
        backup.restore(savedInstanceState)
        volume = VolumeController(
            MediaVolume(this),
            onLevelChanged = { window.decorView.feelVolumeChange(it) },
            mayWrite = ::mayInteract,
        )
        lifecycle.addObserver(volume.observer(this))
        enableEdgeToEdge()
        setContent {
            VolumeTheme(config) {
                SystemBarIcons(window)
                // Starting or stopping the floating slider can change permission and notification state.
                LaunchedEffect(FloatingVolumeService.state) { setup.refresh() }
                SettingsScreen(
                    config = config,
                    volume = volume,
                    setup = setup,
                    preview = backup.preview,
                    status = backup.status,
                    busy = backup.busy,
                    onStatusShown = { if (backup.status == it) backup.status = null },
                    onConfigChange = { if (it != config) saveConfig(it) },
                    onExport = { pickDocument(BackupAction.EXPORT) },
                    onImport = { pickDocument(BackupAction.IMPORT) },
                    onRestore = ::restore,
                    onCancelRestore = { backup.preview = null },
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        ConfigStore.preferences(this).registerOnSharedPreferenceChangeListener(setupChanged)
    }

    override fun onResume() {
        super.onResume()
        setup.refresh()
        // A force stop cancels the widgets' level job and their tap targets; opening Volume restores both.
        if (setup.widgetPlaced) {
            WidgetLevelJob.ensureScheduled(this)
            VolumeWidget.refresh(this)
        }
        backup.resume()
    }

    override fun onPause() {
        startWhenFocused = false
        backup.pause()
        super.onPause()
    }

    override fun onStop() {
        ConfigStore.preferences(this).unregisterOnSharedPreferenceChangeListener(setupChanged)
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        backup.save(outState)
    }

    /**
     * Every write and dashboard action checks this when it runs. No window focus check: the overflow menu
     * and the backup dialog hold focus while their buttons run.
     */
    private fun mayInteract(): Boolean =
        lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && !isFinishing && isUnlocked()

    private fun saveConfig(updated: VolumeConfig): Boolean {
        if (!mayInteract()) return false
        ConfigStore.write(this, updated)
        config = updated
        return true
    }

    private fun restore() {
        val updated = backup.preview ?: return
        if (!mayInteract()) return
        try {
            // Keep the preview if the final interaction check declines, so the user can confirm again.
            if (saveConfig(updated)) {
                backup.preview = null
                backup.status = R.string.settings_backup_restored
            }
        } catch (_: RuntimeException) {
            backup.preview = null
            backup.status = R.string.settings_backup_restore_error
        }
    }

    private fun pickDocument(action: BackupAction) {
        if (!mayInteract() || backup.busy || backup.preview != null) return
        val intent = Intent(action.intentAction).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/json"
            putExtra(Intent.EXTRA_LOCAL_ONLY, true)
            if (action == BackupAction.EXPORT) putExtra(Intent.EXTRA_TITLE, "volume-settings.json")
        }
        backup.status = null
        backup.pickerAction = action
        try {
            val launcher = if (action == BackupAction.EXPORT) createDocument else openDocument
            launcher.launch(intent)
        } catch (_: RuntimeException) {
            backup.pickerAction = null
            backup.status = action.error
        }
    }

    private fun receiveDocument(action: BackupAction, result: ActivityResult) {
        // Only the picker this screen launched, including before a recreation, may start a backup.
        if (backup.pickerAction != action) return
        backup.pickerAction = null
        if (result.resultCode != RESULT_OK) return
        val uri = result.data?.data
        if (uri == null || uri.scheme != ContentResolver.SCHEME_CONTENT) {
            backup.status = action.error
        } else {
            backup.receive(BackupDocument(action, uri))
        }
    }
}
