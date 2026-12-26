package xyz.serenitty.volume

import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import java.io.IOException
import java.io.InputStream
import java.io.StringWriter
import java.nio.ByteBuffer

object ConfigBackup {
    const val MAX_BYTES = 8 * 1024
    private const val VERSION = 5
    private const val VERSION_KEY = "schemaVersion"
    private const val HORIZONTAL_KEY = "horizontal"
    private const val PALETTE_KEY = "palette"
    private const val DYNAMIC_ACCENTS_KEY = "dynamicAccents"
    private const val BAR_LENGTH_KEY = "barLength"
    private const val BAR_THICKNESS_KEY = "barThickness"
    private const val SHOW_PERCENTAGE_KEY = "showPercentage"
    private const val FLOATING_STYLE_KEY = "floatingStyle"
    private const val FLOATING_EDGE_KEY = "floatingEdge"
    private const val HANDLE_SIZE_KEY = "handleSize"
    private const val HANDLE_OPACITY_KEY = "handleOpacity"

    /** Exactly the fields each version lists; older versions leave later settings at their defaults. */
    private val fields: Map<String?, Set<String>>
    init {
        val v1 = setOf(VERSION_KEY, HORIZONTAL_KEY, PALETTE_KEY, DYNAMIC_ACCENTS_KEY)
        val v2 = v1 + BAR_LENGTH_KEY + BAR_THICKNESS_KEY
        val v3 = v2 + SHOW_PERCENTAGE_KEY
        val v4 = v3 + FLOATING_STYLE_KEY + FLOATING_EDGE_KEY
        fields = mapOf("1" to v1, "2" to v2, "3" to v3, "4" to v4, "5" to v4 + HANDLE_SIZE_KEY + HANDLE_OPACITY_KEY)
    }

    // Even in strict mode Android's JsonReader accepts uppercase booleans and invalid escapes.
    private val tokens = Regex(
        """(?:[{},: \t\r\n]++|[0-9]++|true|false|"(?:[^"\\\x00-\x1f]|\\(?:["\\/bfnrt]|u[0-9a-fA-F]{4}))*+")++""",
    )

    class InvalidBackup(cause: Throwable? = null) : IOException("Invalid settings backup", cause)

    fun encode(config: VolumeConfig): ByteArray {
        val text = StringWriter()
        JsonWriter(text).use { json ->
            json.beginObject()
            json.name(VERSION_KEY).value(VERSION.toLong())
            json.name(HORIZONTAL_KEY).value(config.horizontal)
            json.name(PALETTE_KEY).value(config.palette.name)
            json.name(DYNAMIC_ACCENTS_KEY).value(config.dynamicAccents)
            json.name(BAR_LENGTH_KEY).value(config.barLength.name)
            json.name(BAR_THICKNESS_KEY).value(config.barThickness.name)
            json.name(SHOW_PERCENTAGE_KEY).value(config.showPercentage)
            json.name(FLOATING_STYLE_KEY).value(config.floatingStyle.name)
            json.name(FLOATING_EDGE_KEY).value(config.floatingEdge.name)
            json.name(HANDLE_SIZE_KEY).value(config.handleSize.name)
            json.name(HANDLE_OPACITY_KEY).value(config.handleOpacity.name)
            json.endObject()
        }
        return text.toString().toByteArray(Charsets.UTF_8)
    }

    fun read(input: InputStream): VolumeConfig {
        val bytes = ByteArray(MAX_BYTES + 1)
        var size = 0
        while (size < bytes.size) {
            val count = input.read(bytes, size, bytes.size - size)
            if (count == -1) break
            size += count
        }
        if (size > MAX_BYTES) throw InvalidBackup()
        return parse(bytes, size)
    }

    private fun parse(bytes: ByteArray, size: Int): VolumeConfig = try {
        val text = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes, 0, size)).toString()
        require(tokens.matches(text))
        JsonReader(text.reader()).use { json ->
            json.isLenient = false
            var config = VolumeConfig()
            var version: String? = null
            val seen = mutableSetOf<String>()
            json.beginObject()
            while (json.hasNext()) {
                val name = json.nextName()
                require(seen.add(name))
                when (name) {
                    VERSION_KEY -> {
                        require(json.peek() == JsonToken.NUMBER)
                        version = json.nextString()
                    }
                    HORIZONTAL_KEY -> config = config.copy(horizontal = json.nextBoolean())
                    PALETTE_KEY -> config = config.copy(palette = json.nextEnum())
                    DYNAMIC_ACCENTS_KEY -> config = config.copy(dynamicAccents = json.nextBoolean())
                    BAR_LENGTH_KEY -> config = config.copy(barLength = json.nextEnum())
                    BAR_THICKNESS_KEY -> config = config.copy(barThickness = json.nextEnum())
                    SHOW_PERCENTAGE_KEY -> config = config.copy(showPercentage = json.nextBoolean())
                    FLOATING_STYLE_KEY -> config = config.copy(floatingStyle = json.nextEnum())
                    FLOATING_EDGE_KEY -> config = config.copy(floatingEdge = json.nextEnum())
                    HANDLE_SIZE_KEY -> config = config.copy(handleSize = json.nextEnum())
                    HANDLE_OPACITY_KEY -> config = config.copy(handleOpacity = json.nextEnum())
                    else -> throw InvalidBackup()
                }
            }
            json.endObject()
            require(json.peek() == JsonToken.END_DOCUMENT && seen == fields[version])
            config
        }
    } catch (error: IOException) {
        throw InvalidBackup(error)
    } catch (error: RuntimeException) {
        throw InvalidBackup(error)
    }

    private inline fun <reified E : Enum<E>> JsonReader.nextEnum(): E {
        require(peek() == JsonToken.STRING)
        return enumValueOf(nextString())
    }
}
