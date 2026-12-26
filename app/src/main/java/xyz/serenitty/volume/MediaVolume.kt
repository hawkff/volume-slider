package xyz.serenitty.volume

import android.content.Context
import android.content.res.Configuration
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaRouter
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.text.NumberFormat
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

/** Media volume reads and guarded writes; [MediaVolume] is the Android implementation. */
internal interface VolumeAccess {
    fun read(): VolumeLevel
    fun setFromDrag(expected: VolumeLevel, level: Int): VolumeLevel?
}

class MediaVolume(context: Context) : VolumeAccess {
    private val app = context.applicationContext
    private val audio = requireNotNull(app.getSystemService(AudioManager::class.java))
    // Legacy routes expose localized labels, not IDs. Resolve the storage key in one locale.
    private val routeKeyContext by lazy {
        app.createConfigurationContext(Configuration().apply { setLocale(Locale.US) })
    }
    private val notifyWidget = Runnable { VolumeWidget.refresh(app, onlyIfChanged = true) }

    override fun read(): VolumeLevel = read(READ_ATTEMPTS)

    private fun read(attempts: Int): VolumeLevel {
        val min = audio.getStreamMinVolume(AudioManager.STREAM_MUSIC)
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val adjustable = !audio.isVolumeFixed && min < max
        // The index and the output are separate queries; read the output on both sides so a route change
        // between them can't pair one output's level with another output's identity.
        repeat(attempts) {
            val before = output()
            val current = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
            if (output() == before) {
                val limits = before.devices.associateWith { ConfigStore.volumeLimit(app, it) }
                return VolumeLevel(min, max, current, adjustable, before, limits)
            }
        }
        // The route keeps moving; report a level no guarded write accepts until a later reading settles.
        return VolumeLevel(min, max, audio.getStreamVolume(AudioManager.STREAM_MUSIC), false, output())
    }

    /** The output's identity and its label come from the same query, so they never describe different routes. */
    private fun output(): MediaOutput {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val devices = audio.getAudioDevicesForAttributes(mediaAttributes).sortedBy { it.id }
            if (devices.isNotEmpty()) {
                val outputs = devices.map {
                    val name = outputName(it.type, it.productName, app::getString)
                    OutputDevice(name, it.type, it.address, it.productName.toString())
                }
                return MediaOutput(devices.map { it.id }, devices = outputs)
            }
        }
        // Without a media device query, combine the selected route with the connected outputs; neither alone is enough.
        val route = app.getSystemService(MediaRouter::class.java)?.getSelectedRoute(MediaRouter.ROUTE_TYPE_LIVE_AUDIO)
        val routeName = route?.getName(app)?.toString()
        val signature = route?.let { "${it.getName(routeKeyContext)}|${it.deviceType}|${it.playbackType}" }.orEmpty()
        val name = routeName?.takeIf { it.isNotBlank() } ?: app.getString(R.string.output_other)
        val ids = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).map { it.id }.sorted()
        return MediaOutput(ids, signature, route, listOf(OutputDevice(name, product = signature)))
    }

    /** Writes only if [expected] is still current and returns the read-back only if the system applied [level]. */
    override fun setFromDrag(expected: VolumeLevel, level: Int): VolumeLevel? {
        // One attempt only: a route change seen during the guard's own read must reject the write, not be retried away.
        val target = read(1).dragTarget(expected, level) ?: return null
        return write(target).takeIf { it.confirms(expected, target) }
    }

    /** One step up or down from wherever Android has media volume now, but not up past the limit; returns the read-back. */
    fun adjust(direction: Int): VolumeLevel {
        val before = read()
        val target = before.writableTarget(before.current + direction.compareTo(0)) ?: return before
        // Relative adjustments can unmute a stream at its previous level, even on a downward step.
        if (before.limit != VolumeLimit.OFF) return setFromDrag(before, target) ?: read()
        val adjustment = if (direction > 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
        try {
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, adjustment, 0)
        } catch (_: SecurityException) {
            // Android can deny the request; report the actual volume below.
        }
        return read()
    }

    private fun write(target: Int): VolumeLevel {
        // setStreamVolume is not bound to an output; a route change after the guard's read lands here, and only the read-back below catches it.
        try {
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
        } catch (_: SecurityException) {
            // Android can deny the request; report the actual volume below.
        }
        // Coalesce consecutive drag steps and read back the system value, not the requested one.
        main.removeCallbacks(notifyWidget)
        main.postDelayed(notifyWidget, 100)
        return read()
    }

    private companion object {
        const val READ_ATTEMPTS = 3
        val main = Handler(Looper.getMainLooper())
        val mediaAttributes: AudioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()
    }
}

internal fun outputName(type: Int, productName: CharSequence?, string: (Int) -> String): String {
    val product = productName?.toString()?.takeIf { it.isNotBlank() }
    return when (type) {
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> string(R.string.output_phone_speaker)
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_LINE_ANALOG ->
            string(R.string.output_wired_headphones)
        AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_ACCESSORY ->
            string(R.string.output_usb)
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_HEARING_AID ->
            product ?: string(R.string.output_bluetooth)
        // Newer types, such as Bluetooth LE audio, carry a useful product name.
        else -> product ?: string(R.string.output_other)
    }
}

/**
 * Confirmed writes whose volume broadcast has not arrived yet. Each broadcast for one of them consumes exactly
 * one entry; a broadcast that consumes nothing came from somewhere else.
 */
internal class PendingOwnWrites(private val now: () -> Long = System::nanoTime) {
    // A null value stands for the valueless "unmuted" broadcast Android sends when a write leaves the minimum.
    private val pending = ArrayDeque<Pair<Int?, Long>>()

    /** Records a write the read-back confirmed, from [before] to [after]. */
    fun record(before: VolumeLevel, after: VolumeLevel) {
        val time = now()
        discardExpired(time)
        pending.addLast(after.current to time)
        if (before.current <= before.min && after.current > after.min) pending.addLast(null to time)
    }

    /** Drops every pending write; a broadcast after an unobserved interval can't be told apart from an outside change. */
    fun clear() = pending.clear()

    /** True if [value] is the broadcast for a pending write, which it then consumes. */
    fun consume(value: Int?): Boolean {
        discardExpired(now())
        val index = pending.indexOfFirst { it.first == value }
        if (index < 0) return false
        pending.removeAt(index)
        return true
    }

    // Android may drop every broadcast, so expire entries on writes too.
    private fun discardExpired(time: Long) {
        while (pending.firstOrNull()?.let { time - it.second > EXPIRY_NANOS } == true) pending.removeFirst()
    }

    private companion object {
        const val EXPIRY_NANOS = 2_000_000_000L
    }
}

/**
 * Remembers the level before a mute so unmute can restore it, but only while nothing else touched the volume.
 * Without a trusted memory, unmute goes one step above the minimum, never back to an unknown loud level.
 */
internal class MuteMemory {
    private var beforeMute: VolumeLevel? = null

    fun muted(before: VolumeLevel, after: VolumeLevel) {
        beforeMute = before.takeIf {
            after.current == after.min && it.current > it.min && after.output.certain && it.output == after.output
        }
    }

    /** Forgets the level once the volume leaves the minimum or the output differs. */
    fun observe(actual: VolumeLevel) {
        val remembered = beforeMute ?: return
        if (actual.current != actual.min || actual.output != remembered.output) beforeMute = null
    }

    fun forget() {
        beforeMute = null
    }

    fun unmuteTarget(actual: VolumeLevel): Int {
        val remembered = beforeMute?.takeIf {
            actual.current == actual.min && actual.output.certain && it.output == actual.output &&
                it.min == actual.min && it.max == actual.max
        }
        return remembered?.current ?: (actual.min + 1).coerceAtMost(actual.max)
    }
}

/** Port IDs change after a reconnect. Devices with the same hidden address and product share a limit. */
data class OutputDevice(
    val name: String,
    private val type: Int = 0,
    private val address: String? = null,
    private val product: String = name,
) {
    // Keep hardware addresses and user-supplied names out of preference keys.
    internal val limitKey: String
        get() {
            val id = address?.takeUnless { it.isBlank() || it == "02:00:00:00:00:00" || it == "00:00:00:00:00:00" }
            return "limit." + UUID.nameUUIDFromBytes("$type:${id ?: product}".toByteArray())
        }
}

/**
 * Where media plays. The same index on another output is a different loudness. Only Android 13+ media
 * devices identify the output for certain; [legacyRoute] marks the weaker route-plus-devices signature.
 */
data class MediaOutput(
    val deviceIds: List<Int> = emptyList(),
    val legacyRoute: String? = null,
    /** Compared by reference within this process, alongside the signature; never stored. */
    val legacyRouteInfo: MediaRouter.RouteInfo? = null,
    val devices: List<OutputDevice> = emptyList(),
) {
    val name: String = devices.singleOrNull()?.name ?: devices.joinToString { it.name }
    val certain: Boolean get() = legacyRoute == null && deviceIds.isNotEmpty()
}

data class VolumeLevel(
    val min: Int,
    val max: Int,
    val current: Int,
    val adjustable: Boolean,
    val output: MediaOutput = MediaOutput(),
    val limits: Map<OutputDevice, VolumeLimit> = emptyMap(),
) {
    // Android adjusts the stream once for all active outputs.
    val limit: VolumeLimit = limits.values.minByOrNull { it.percent } ?: VolumeLimit.OFF

    /** Side keys can pass [limit]; from up there Volume only goes down. */
    internal val ceiling: Int get() = maxOf(limit.level(min, max), current)

    internal val fraction: Double?
        get() = if (max > min) (current.coerceIn(min, max).toDouble() - min) / (max.toDouble() - min) else null

    internal fun percent(locale: Locale): String? = fraction?.let { NumberFormat.getPercentInstance(locale).format(it) }

    internal fun dragTarget(expected: VolumeLevel, level: Int): Int? =
        if (this == expected) writableTarget(level) else null

    // An unstable reading pairs a level and an output from separate queries, so it never confirms a write.
    internal fun confirms(expected: VolumeLevel, target: Int): Boolean =
        adjustable && current == target && min == expected.min && max == expected.max &&
            output == expected.output && limits == expected.limits

    internal fun writableTarget(level: Int): Int? {
        if (!adjustable) return null
        return level.coerceIn(min, ceiling).takeUnless { it == current }
    }

    /**
     * Level for a drag that started at this level after the pointer moved [dx], [dy] screen pixels.
     * Travel across the whole [length] covers the whole range; up, or toward the end in horizontal mode, increases.
     */
    internal fun relativeDragTarget(dx: Float, dy: Float, length: Float, horizontal: Boolean, rtl: Boolean): Int {
        val travel = when {
            !horizontal -> -dy
            rtl -> -dx
            else -> dx
        }
        val steps = if (length > 0f) (travel / length * (max - min)).roundToInt() else 0
        return (current + steps).coerceIn(min, max)
    }
}
