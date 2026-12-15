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
    private const val VERSION = 4
    private const val VERSION_KEY = "schemaVersion"
    private const val HORIZONTAL_KEY = "horizontal"
    private const val PALETTE_KEY = "palette"
    private const val DYNAMIC_ACCENTS_KEY = "dynamicAccents"
    private const val BAR_LENGTH_KEY = "barLength"
    private const val BAR_THICKNESS_KEY = "barThickness"
    private const val SHOW_PERCENTAGE_KEY = "showPercentage"
    private const val FLOATING_STYLE_KEY = "floatingStyle"
    private const val FLOATING_EDGE_KEY = "floatingEdge"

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
            json.beginObject()
            val seen = mutableSetOf<String>()
            var version: String? = null
            var horizontal: Boolean? = null
            var palette: Palette? = null
            var dynamicAccents: Boolean? = null
            var barLength: BarLength? = null
            var barThickness: BarThickness? = null
            var showPercentage: Boolean? = null
            var floatingStyle: FloatingStyle? = null
            var floatingEdge: FloatingEdge? = null
            while (json.hasNext()) {
                val name = json.nextName()
                require(seen.add(name))
                when (name) {
                    VERSION_KEY -> {
                        require(json.peek() == JsonToken.NUMBER)
                        version = json.nextString()
                    }
                    HORIZONTAL_KEY -> horizontal = json.nextBoolean()
                    PALETTE_KEY -> {
                        require(json.peek() == JsonToken.STRING)
                        palette = Palette.valueOf(json.nextString())
                    }
                    DYNAMIC_ACCENTS_KEY -> dynamicAccents = json.nextBoolean()
                    BAR_LENGTH_KEY -> {
                        require(json.peek() == JsonToken.STRING)
                        barLength = BarLength.valueOf(json.nextString())
                    }
                    BAR_THICKNESS_KEY -> {
                        require(json.peek() == JsonToken.STRING)
                        barThickness = BarThickness.valueOf(json.nextString())
                    }
                    SHOW_PERCENTAGE_KEY -> showPercentage = json.nextBoolean()
                    FLOATING_STYLE_KEY -> {
                        require(json.peek() == JsonToken.STRING)
                        floatingStyle = FloatingStyle.valueOf(json.nextString())
                    }
                    FLOATING_EDGE_KEY -> {
                        require(json.peek() == JsonToken.STRING)
                        floatingEdge = FloatingEdge.valueOf(json.nextString())
                    }
                    else -> throw InvalidBackup()
                }
            }
            json.endObject()
            require(json.peek() == JsonToken.END_DOCUMENT)
            val base = VolumeConfig(requireNotNull(horizontal), requireNotNull(palette), requireNotNull(dynamicAccents))
            // Each version lists exactly its own fields; older versions leave later settings at their defaults.
            fun sized() = base.copy(barLength = requireNotNull(barLength), barThickness = requireNotNull(barThickness))
            when (version) {
                "1" -> {
                    require(barLength == null && barThickness == null && showPercentage == null)
                    require(floatingStyle == null && floatingEdge == null)
                    base
                }
                "2" -> {
                    require(showPercentage == null && floatingStyle == null && floatingEdge == null)
                    sized()
                }
                "3" -> {
                    require(floatingStyle == null && floatingEdge == null)
                    sized().copy(showPercentage = requireNotNull(showPercentage))
                }
                "4" -> sized().copy(
                    showPercentage = requireNotNull(showPercentage),
                    floatingStyle = requireNotNull(floatingStyle),
                    floatingEdge = requireNotNull(floatingEdge),
                )
                else -> throw InvalidBackup()
            }
        }
    } catch (error: InvalidBackup) {
        throw error
    } catch (error: IOException) {
        throw InvalidBackup(error)
    } catch (error: IllegalArgumentException) {
        throw InvalidBackup(error)
    } catch (error: IllegalStateException) {
        throw InvalidBackup(error)
    }
}
