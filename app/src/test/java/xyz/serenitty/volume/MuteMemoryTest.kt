package xyz.serenitty.volume

import android.media.AudioDeviceInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MuteMemoryTest {
    private val speaker = MediaOutput(listOf(2))
    private val headphones = MediaOutput(listOf(9))
    private val loud = VolumeLevel(0, 15, 12, true, speaker)
    private val muted = loud.copy(current = 0)

    @Test
    fun confirmedMuteRestoresThePreviousLevel() {
        val memory = MuteMemory()
        memory.muted(loud, muted)
        memory.observe(muted)
        assertEquals(12, memory.unmuteTarget(muted))
    }

    @Test
    fun unconfirmedMuteUnmutesOneStepAboveMinimum() {
        val memory = MuteMemory()
        memory.muted(loud, loud.copy(current = 3))
        assertEquals(1, memory.unmuteTarget(muted))
        memory.muted(loud, muted.copy(output = headphones))
        assertEquals(1, memory.unmuteTarget(muted))
    }

    @Test
    fun outputOrExternalChangesForgetTheLevel() {
        val awayAndBack = MuteMemory().apply { muted(loud, muted) }
        awayAndBack.forget()
        assertEquals(1, awayAndBack.unmuteTarget(muted))

        val otherOutput = MuteMemory().apply { muted(loud, muted) }
        otherOutput.observe(muted.copy(output = headphones))
        assertEquals(1, otherOutput.unmuteTarget(muted))

        val raised = MuteMemory().apply { muted(loud, muted) }
        raised.observe(muted.copy(current = 4))
        raised.observe(muted)
        assertEquals(1, raised.unmuteTarget(muted))
    }

    @Test
    fun rememberedLevelOnlyAppliesToTheSameMutedOutput() {
        val memory = MuteMemory().apply { muted(loud, muted) }
        assertEquals(1, memory.unmuteTarget(muted.copy(output = headphones)))
        assertEquals(12, memory.unmuteTarget(muted))
        assertEquals(2, MuteMemory().unmuteTarget(VolumeLevel(1, 7, 1, true)))
        assertEquals(1, MuteMemory().unmuteTarget(VolumeLevel(0, 1, 0, true)))
    }

    @Test
    fun unmuteRestoresOnlyWhenTheOutputIsCertain() {
        val legacy = MediaOutput(listOf(2, 5), legacyRoute = "Phone|0|0")
        val legacyMemory = MuteMemory().apply { muted(loud.copy(output = legacy), muted.copy(output = legacy)) }
        assertEquals(1, legacyMemory.unmuteTarget(muted.copy(output = legacy)))

        val unknown = MuteMemory().apply { muted(loud.copy(output = MediaOutput()), muted.copy(output = MediaOutput())) }
        assertEquals(1, unknown.unmuteTarget(muted.copy(output = MediaOutput())))
    }

    @Test
    fun eachOwnBroadcastConsumesExactlyOnePendingWrite() {
        var now = 0L
        val pending = PendingOwnWrites { now }
        pending.record(loud.copy(current = 5), loud.copy(current = 8))
        pending.record(loud.copy(current = 8), muted)
        assertTrue(pending.consume(8))
        assertFalse(pending.consume(8))
        assertFalse(pending.consume(null))
        assertTrue(pending.consume(0))
        assertFalse(pending.consume(0))

        // Leaving the minimum also expects Android's valueless "unmuted" broadcast, once.
        pending.record(muted, muted.copy(current = 1))
        assertTrue(pending.consume(null))
        assertFalse(pending.consume(null))
        assertTrue(pending.consume(1))

        pending.record(muted, loud.copy(current = 5))
        now += 3_000_000_000L
        assertFalse(pending.consume(5))
        assertFalse(pending.consume(null))
    }

    @Test
    fun outputNamesUseFriendlyLabelsAndBluetoothProductNames() {
        val strings = { id: Int -> "res:$id" }
        assertEquals("res:${R.string.output_phone_speaker}", outputName(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, "merlin", strings))
        assertEquals("res:${R.string.output_wired_headphones}", outputName(AudioDeviceInfo.TYPE_WIRED_HEADPHONES, null, strings))
        assertEquals("res:${R.string.output_usb}", outputName(AudioDeviceInfo.TYPE_USB_HEADSET, "DAC", strings))
        assertEquals("Buds", outputName(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "Buds", strings))
        assertEquals("res:${R.string.output_bluetooth}", outputName(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, " ", strings))
        assertEquals("LE Buds", outputName(Int.MAX_VALUE, "LE Buds", strings))
        assertEquals("res:${R.string.output_other}", outputName(Int.MAX_VALUE, null, strings))
    }
}
