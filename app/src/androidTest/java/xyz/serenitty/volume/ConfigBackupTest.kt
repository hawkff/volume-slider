package xyz.serenitty.volume

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ConfigBackupTest {
    private val v1 = """{"schemaVersion":1,"horizontal":true,"palette":"NORD","dynamicAccents":false}"""
    private val v2 = """{"schemaVersion":2,"horizontal":false,"palette":"MATERIAL_YOU","dynamicAccents":true,"barLength":"SHORT","barThickness":"SLIM"}"""
    private val v3 = """{"schemaVersion":3,"horizontal":false,"palette":"MATERIAL_YOU","dynamicAccents":true,"barLength":"SHORT","barThickness":"SLIM","showPercentage":false}"""
    private val v4 = """{"schemaVersion":4,"horizontal":false,"palette":"MATERIAL_YOU","dynamicAccents":true,"barLength":"SHORT","barThickness":"SLIM","showPercentage":false,"floatingStyle":"BAR","floatingEdge":"LEFT"}"""
    private val v5 = v4.replace("\"schemaVersion\":4", "\"schemaVersion\":5").replace("}", ",\"handleSize\":\"LARGE\",\"handleOpacity\":\"FAINT\"}")
    private val sizedConfig = VolumeConfig(barLength = BarLength.SHORT, barThickness = BarThickness.SLIM)
    private val floatingConfig = sizedConfig.copy(floatingStyle = FloatingStyle.BAR, floatingEdge = FloatingEdge.LEFT)

    @Test
    fun readsVersion1WithDefaultBarSizesAndPercentageOff() {
        assertEquals(
            VolumeConfig(
                horizontal = true,
                palette = Palette.NORD,
                dynamicAccents = false,
                barLength = BarLength.FULL,
                barThickness = BarThickness.ULTRA_THIN,
                showPercentage = false,
            ),
            ConfigBackup.read(v1.byteInputStream()),
        )
    }

    @Test
    fun encodesVersion5WithTheHandleLookButNoPlacementAndStillReadsVersion4() {
        val config = floatingConfig.copy(handleSize = HandleSize.LARGE, handleOpacity = HandleOpacity.FAINT)
        assertEquals(v5, ConfigBackup.encode(config).decodeToString())
        assertEquals(config, ConfigBackup.read(v5.byteInputStream()))
        assertEquals(floatingConfig, ConfigBackup.read(v4.byteInputStream()))
        rejects(v5.replace(",\"handleSize\":\"LARGE\"", ""))
        rejects(v4.replace("}", ",\"handleOpacity\":\"FAINT\"}"))
        rejects(v5.replace("FAINT", "UNKNOWN"))
        rejects(v5.replace("\"LARGE\"", "2"))
        rejects(v5.replace("}", ",\"startAfterRestart\":true}"))
        rejects(v5.replace("}", ",\"limit\":80}"))
    }

    @Test
    fun readsVersion3WithTheDefaultFloatingStyleAndEdge() {
        assertEquals(
            sizedConfig.copy(floatingStyle = FloatingStyle.HANDLE, floatingEdge = FloatingEdge.RIGHT),
            ConfigBackup.read(v3.byteInputStream()),
        )
    }

    @Test
    fun readsVersion2WithPercentageOffAndSchemaVersionAfterTheSizeFields() {
        val reordered = v2.replace("\"schemaVersion\":2,", "").replace("}", ",\"schemaVersion\":2}")
        assertEquals(sizedConfig.copy(showPercentage = false), ConfigBackup.read(reordered.byteInputStream()))
    }

    @Test
    fun roundTripsEveryPaletteBarSizeAndBothBooleanValues() {
        for (palette in Palette.entries) {
            for (horizontal in listOf(false, true)) {
                for (dynamicAccents in listOf(false, true)) {
                    for (length in BarLength.entries) {
                        for (thickness in BarThickness.entries) {
                            for (showPercentage in listOf(false, true)) {
                                for (style in FloatingStyle.entries) {
                                    for (edge in FloatingEdge.entries) {
                                        val config = VolumeConfig(
                                            horizontal, palette, dynamicAccents, length, thickness, showPercentage, style, edge,
                                        )
                                        assertEquals(config, ConfigBackup.read(ConfigBackup.encode(config).inputStream()))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    fun rejectsFutureSchemaAndMissingVersion() {
        rejects(v5.replace("\"schemaVersion\":5", "\"schemaVersion\":6"))
        rejects(v4.replace("\"schemaVersion\":4,", ""))
    }

    @Test
    fun rejectsFieldsAddedAfterTheDeclaredSchemaVersion() {
        rejects(v1.replace("}", ",\"barLength\":\"FULL\"}"))
        rejects(v1.replace("}", ",\"barThickness\":\"ULTRA_THIN\"}"))
        rejects(v1.replace("}", ",\"showPercentage\":false}"))
        rejects(v2.replace("}", ",\"showPercentage\":false}"))
        for (backup in listOf(v1, v2, v3)) {
            rejects(backup.replace("}", ",\"floatingStyle\":\"HANDLE\"}"))
            rejects(backup.replace("}", ",\"floatingEdge\":\"RIGHT\"}"))
        }
    }

    @Test
    fun rejectsMissingUnknownOrMistypedFloatingFieldsInVersion4() {
        rejects(v4.replace(",\"floatingStyle\":\"BAR\"", ""))
        rejects(v4.replace(",\"floatingEdge\":\"LEFT\"", ""))
        rejects(v4.replace("\"BAR\"", "\"PILL\""))
        rejects(v4.replace("\"LEFT\"", "\"TOP\""))
        rejects(v4.replace("\"LEFT\"", "1"))
        rejects(v4.replace("}", ",\"floatingPosition\":1}"))
    }

    @Test
    fun rejectsMissingDuplicateOrNonBooleanPercentageInVersion3() {
        rejects(v3.replace(",\"showPercentage\":false", ""))
        rejects(v3.replace("}", ",\"showPercentage\":true}"))
        for (value in listOf("\"false\"", "0", "null", "FALSE")) {
            rejects(v3.replace("\"showPercentage\":false", "\"showPercentage\":$value"))
        }
    }

    @Test
    fun rejectsWrongTypesWithoutCoercion() {
        rejects(v3.replace("\"schemaVersion\":3", "\"schemaVersion\":\"3\""))
        rejects(v3.replace("\"horizontal\":false", "\"horizontal\":0"))
        rejects(v3.replace("true", "\"true\""))
        rejects(v3.replace("\"MATERIAL_YOU\"", "42"))
        rejects(v3.replace("\"SHORT\"", "1"))
        rejects(v3.replace("\"SLIM\"", "false"))
    }

    @Test
    fun rejectsUnknownValuesAndMissingDuplicateOrUnexpectedFields() {
        rejects(v3.replace("MATERIAL_YOU", "UNKNOWN"))
        rejects(v3.replace(",\"dynamicAccents\":true", ""))
        rejects(v3.replace("\"horizontal\":false", "\"horizontal\":false,\"horizontal\":true"))
        rejects(v3.replace("}", ",\"volume\":4}"))
        rejects(v3.replace("}", ",\"floatingEnabled\":true}"))
        rejects(v3.replace("}", ",\"overlayPermission\":true}"))
    }

    @Test
    fun rejectsUnknownMissingOrDuplicateBarSizes() {
        for (backup in listOf(v2, v3)) {
            rejects(backup.replace("SHORT", "LONG"))
            rejects(backup.replace("SLIM", "THICK"))
            rejects(backup.replace(",\"barLength\":\"SHORT\"", ""))
            rejects(backup.replace(",\"barThickness\":\"SLIM\"", ""))
            rejects(backup.replace("}", ",\"barLength\":\"FULL\"}"))
            rejects(backup.replace("}", ",\"barThickness\":\"REGULAR\"}"))
        }
    }

    @Test
    fun rejectsMalformedJsonAndTrailingContent() {
        rejects(v3.replace("\"horizontal\":false", "\"horizontal\":FALSE"))
        rejects(v3.replace("MATERIAL_YOU", "\\MATERIAL_YOU"))
        rejects(v3.replace("}", ",}"))
        rejects("$v3{}")
        assertThrows(ConfigBackup.InvalidBackup::class.java) {
            ConfigBackup.read((v3.toByteArray() + 0xc3.toByte()).inputStream())
        }
    }

    @Test
    fun rejectsTruncationAndBytesBeyondTheLimit() {
        rejects(v3.dropLast(1))
        val limit = v3.padEnd(ConfigBackup.MAX_BYTES)
        assertEquals(sizedConfig, ConfigBackup.read(limit.byteInputStream()))
        rejects("$limit ")
    }

    private fun rejects(text: String) {
        assertThrows(ConfigBackup.InvalidBackup::class.java) {
            ConfigBackup.read(text.byteInputStream())
        }
    }
}
