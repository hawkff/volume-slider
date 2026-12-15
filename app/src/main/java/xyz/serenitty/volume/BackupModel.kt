package xyz.serenitty.volume

import android.app.Application
import android.app.KeyguardManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.SeekableByteChannel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class BackupAction(val intentAction: String, @StringRes val working: Int, @StringRes val error: Int) {
    EXPORT(Intent.ACTION_CREATE_DOCUMENT, R.string.settings_backup_exporting, R.string.settings_backup_export_error),
    IMPORT(Intent.ACTION_OPEN_DOCUMENT, R.string.settings_backup_reading, R.string.settings_backup_open_error),
}

internal data class BackupDocument(val action: BackupAction, val uri: Uri)

/**
 * Owns the backup flow across configuration changes, so a rotation never starts a second run of the same
 * document. Runs only while Settings is resumed and unlocked; a run that reached its write never runs again.
 */
internal class BackupModel(application: Application) : AndroidViewModel(application) {
    var preview by mutableStateOf<VolumeConfig?>(null)
    var status by mutableStateOf<Int?>(null)
    var pickerAction by mutableStateOf<BackupAction?>(null)
    var pending by mutableStateOf<BackupDocument?>(null)
        private set
    var running by mutableStateOf(false)
        private set
    val busy: Boolean get() = pickerAction != null || pending != null || running

    /**
     * Guards the moment a run commits to writing against pause and state saving on the main thread,
     * so a document is either still retryable or committed, never both. Never held during file I/O.
     */
    private val commitLock = Any()
    // The document whose export passed its last check; it never runs again, even after a failure.
    @Volatile private var committed: BackupDocument? = null
    // Set once the write and the close both succeeded.
    @Volatile private var exported = false
    @Volatile private var active = false
    private var restored = false
    private var job: Job? = null
    private val app: Application get() = getApplication()

    /** Restores state saved before process death; a model that survived a rotation keeps its own. */
    fun restore(state: Bundle?) {
        if (restored) return
        restored = true
        if (state == null) return
        pickerAction = state.getString(STATE_PICKER_ACTION)?.let { BackupAction.valueOf(it) }
        preview = state.getByteArray(STATE_PREVIEW)?.let { ConfigBackup.read(it.inputStream()) }
        val action = state.getString(STATE_PENDING_ACTION)?.let { BackupAction.valueOf(it) }
        @Suppress("DEPRECATION") // The typed overload needs API 33.
        val uri = state.getParcelable<Uri>(STATE_PENDING_URI)
        if (action != null && uri != null) pending = BackupDocument(action, uri)
    }

    fun save(out: Bundle) {
        out.putString(STATE_PICKER_ACTION, pickerAction?.name)
        preview?.let { out.putByteArray(STATE_PREVIEW, ConfigBackup.encode(it)) }
        val retryable = synchronized(commitLock) { pending?.takeUnless { it == committed } }
        retryable?.let {
            out.putString(STATE_PENDING_ACTION, it.action.name)
            out.putParcelable(STATE_PENDING_URI, it.uri)
        }
    }

    fun resume() {
        synchronized(commitLock) { active = true }
        start()
    }

    fun pause() {
        synchronized(commitLock) { active = false }
        job?.cancel()
    }

    fun receive(document: BackupDocument) {
        pending = document
        start()
    }

    private fun isUnlocked(): Boolean {
        val keyguard = app.getSystemService(KeyguardManager::class.java) ?: return false
        val power = app.getSystemService(PowerManager::class.java) ?: return false
        return power.isInteractive && !keyguard.isKeyguardLocked && !keyguard.isDeviceLocked
    }

    private fun start() {
        if (!active || running || !isUnlocked()) return
        val document = pending ?: return
        val (action, uri) = document
        val snapshot = ConfigStore.read(app)
        exported = false
        running = true
        status = action.working
        job = viewModelScope.launch {
            try {
                val imported = withContext(Dispatchers.IO) {
                    if (!isUnlocked()) throw CancellationException()
                    when (action) {
                        BackupAction.EXPORT -> {
                            ensureActive()
                            val descriptor = app.contentResolver.openFileDescriptor(uri, "rw") ?: throw IOException()
                            val channel = ParcelFileDescriptor.AutoCloseOutputStream(descriptor).channel
                            writeExport(channel, ConfigBackup.encode(snapshot)) {
                                synchronized(commitLock) {
                                    ensureActive()
                                    if (!active || !isUnlocked()) throw CancellationException()
                                    committed = document
                                }
                            }
                            exported = true
                            null
                        }
                        BackupAction.IMPORT -> {
                            val stream = app.contentResolver.openInputStream(uri) ?: throw IOException()
                            stream.use { ConfigBackup.read(it) }
                        }
                    }
                }
                val unlocked = isUnlocked()
                when {
                    // A finished export is done whatever the lock state; keep its result to show.
                    imported == null -> {
                        pending = null
                        status = R.string.settings_backup_exported
                    }
                    unlocked -> {
                        pending = null
                        preview = imported
                        status = null
                    }
                    // An import read while the phone locked stays pending and shows only after unlocking.
                    else -> status = null
                }
            } catch (error: Exception) {
                // A committed export is never retried: it either finished or failed after truncating.
                val wasCommitted = committed == document
                if (error !is CancellationException || wasCommitted) pending = null
                status = when {
                    wasCommitted && exported -> R.string.settings_backup_exported
                    wasCommitted -> action.error
                    error is CancellationException -> null
                    error is ConfigBackup.InvalidBackup -> R.string.settings_backup_invalid
                    else -> action.error
                }
                if (error is CancellationException) throw error
            } finally {
                committed = null
                running = false
                // A run cancelled by a pause may end after the resume that should restart it.
                if (pending != null) start()
            }
        }
    }

    private companion object {
        const val STATE_PICKER_ACTION = "picker_action"
        const val STATE_PREVIEW = "preview"
        const val STATE_PENDING_ACTION = "pending_action"
        const val STATE_PENDING_URI = "pending_uri"
    }
}

/**
 * Empties [channel] and writes [bytes] only after [commit] passes, then closes it. Returns only when the
 * write and the close both succeed. Opening with "rw" beforehand does not truncate, so a failed [commit]
 * leaves the document untouched.
 */
internal fun writeExport(channel: SeekableByteChannel, bytes: ByteArray, commit: () -> Unit) {
    channel.use {
        commit()
        it.truncate(0)
        val buffer = ByteBuffer.wrap(bytes)
        while (buffer.hasRemaining()) it.write(buffer)
    }
}
