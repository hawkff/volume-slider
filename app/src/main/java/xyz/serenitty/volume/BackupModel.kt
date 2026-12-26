package xyz.serenitty.volume

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class BackupAction(val intentAction: String, @StringRes val working: Int, @StringRes val error: Int) {
    EXPORT(Intent.ACTION_CREATE_DOCUMENT, R.string.settings_backup_exporting, R.string.settings_backup_export_error),
    IMPORT(Intent.ACTION_OPEN_DOCUMENT, R.string.settings_backup_reading, R.string.settings_backup_open_error),
}

/** Owns the backup flow across configuration changes, so a rotation never starts a second run of the same document. */
internal class BackupModel(application: Application) : AndroidViewModel(application) {
    var preview by mutableStateOf<VolumeConfig?>(null)
    var status by mutableStateOf<Int?>(null)
    var pickerAction by mutableStateOf<BackupAction?>(null)
    private var running by mutableStateOf(false)
    val busy: Boolean get() = pickerAction != null || running
    private var restored = false

    /** Restores state saved before process death; a model that survived a rotation keeps its own. */
    fun restore(state: Bundle?) {
        if (restored) return
        restored = true
        if (state == null) return
        pickerAction = state.getString(STATE_PICKER_ACTION)?.let { BackupAction.valueOf(it) }
        preview = state.getByteArray(STATE_PREVIEW)?.let { ConfigBackup.read(it.inputStream()) }
    }

    fun save(out: Bundle) {
        out.putString(STATE_PICKER_ACTION, pickerAction?.name)
        out.putByteArray(STATE_PREVIEW, preview?.let(ConfigBackup::encode))
    }

    /** Writes the current settings to [uri], or reads it into [preview]. */
    fun run(action: BackupAction, uri: Uri) {
        val app = getApplication<Application>()
        val config = ConfigStore.read(app)
        running = true
        status = action.working
        viewModelScope.launch {
            status = try {
                when (action) {
                    BackupAction.EXPORT -> {
                        withContext(Dispatchers.IO) {
                            // Closing can report a failed write, so success means both went through.
                            val stream = app.contentResolver.openOutputStream(uri, "wt") ?: throw IOException()
                            stream.use { it.write(ConfigBackup.encode(config)) }
                        }
                        R.string.settings_backup_exported
                    }
                    BackupAction.IMPORT -> {
                        preview = withContext(Dispatchers.IO) {
                            val stream = app.contentResolver.openInputStream(uri) ?: throw IOException()
                            stream.use(ConfigBackup::read)
                        }
                        null
                    }
                }
            } catch (_: ConfigBackup.InvalidBackup) {
                R.string.settings_backup_invalid
            } catch (_: Exception) {
                action.error // Document providers can throw anything.
            }
            running = false
        }
    }

    private companion object {
        const val STATE_PICKER_ACTION = "picker_action"
        const val STATE_PREVIEW = "preview"
    }
}
