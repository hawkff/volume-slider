package xyz.serenitty.volume

import android.media.AudioManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VolumeObserverTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test
    fun changingTheLimitRefreshesTheShownLevelWithoutAnAudioEvent() {
        val context = instrumentation.targetContext
        val controller = VolumeController(MediaVolume(context))
        val before = controller.level
        val output = before.limits.keys.first()
        val previous = before.limits.getValue(output)
        val chosen = if (previous == VolumeLimit.LOW) VolumeLimit.OFF else VolumeLimit.LOW
        val observer = controller.observer(context)
        instrumentation.runOnMainSync { observer.start() }
        try {
            instrumentation.waitForIdleSync()
            instrumentation.runOnMainSync { ConfigStore.setVolumeLimit(context, output, chosen) }
            instrumentation.waitForIdleSync()
            assertEquals(chosen, controller.level.limits[output])
            assertEquals(before.current, controller.level.current)
        } finally {
            instrumentation.runOnMainSync {
                observer.stop()
                ConfigStore.setVolumeLimit(context, output, previous)
            }
        }
    }

    @Test
    fun outputAwayAndBackCancelsTheDragBeforeTheCoalescedRereadAndStopDropsQueuedRereads() {
        var dragCanWrite = false
        var outputChanges = 0
        var rereads = 0
        lateinit var observer: VolumeObserver
        val audio = instrumentation.targetContext.getSystemService(AudioManager::class.java)
        val sinks = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val sources = audio.getDevices(AudioManager.GET_DEVICES_INPUTS).filterNot { it.isSink }.toTypedArray()
        assumeTrue(sinks.isNotEmpty())
        instrumentation.runOnMainSync {
            observer = VolumeObserver(
                instrumentation.targetContext,
                onOutputChange = {
                    outputChanges++
                    dragCanWrite = false
                },
                onChange = { rereads++ },
            )
            observer.start()
            try {
                assertEquals(1, rereads)
                dragCanWrite = true
                // Registration reports the current devices once; that baseline is not an output change.
                observer.devices.onAudioDevicesAdded(sinks)
                assertEquals(0, outputChanges)
                // A microphone coming or going does not move media playback.
                observer.devices.onAudioDevicesAdded(sources)
                observer.devices.onAudioDevicesRemoved(sources)
                assertEquals(0, outputChanges)
                assertTrue(dragCanWrite)
                // Output A -> B -> A: the final reread would match the first snapshot.
                observer.devices.onAudioDevicesAdded(sinks)
                observer.devices.onAudioDevicesRemoved(sinks)
                assertEquals(2, outputChanges)
                assertFalse("A move after an output change must wait for a new touch-down", dragCanWrite)
            } finally {
                observer.stop()
            }
            val beforeStop = rereads
            observer.devices.onAudioDevicesAdded(sinks)
            assertEquals(2, outputChanges)
            assertEquals(beforeStop, rereads)
        }
        val stoppedAt = rereads
        instrumentation.waitForIdleSync()
        instrumentation.runOnMainSync {
            assertEquals(stoppedAt, rereads)
            // Restarting after a gap counts as an output change: anything may have happened while stopped.
            dragCanWrite = true
            observer.start()
            try {
                assertEquals(3, outputChanges)
                assertFalse(dragCanWrite)
            } finally {
                observer.stop()
            }
        }
    }
}
