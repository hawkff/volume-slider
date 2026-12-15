package xyz.serenitty.volume

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.SeekableByteChannel
import kotlin.coroutines.cancellation.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupModelTest {
    private class FakeChannel(
        private val failWrite: Boolean = false,
        private val failClose: Boolean = false,
    ) : SeekableByteChannel {
        var truncated = false
        var closed = false
        val written = mutableListOf<Byte>()

        override fun write(src: ByteBuffer): Int {
            if (failWrite) throw IOException("disk full")
            var count = 0
            while (src.hasRemaining()) {
                written += src.get()
                count++
            }
            return count
        }

        override fun truncate(size: Long): SeekableByteChannel = apply { truncated = true }
        override fun close() {
            closed = true
            if (failClose) throw IOException("close failed")
        }
        override fun isOpen() = !closed
        override fun read(dst: ByteBuffer) = throw UnsupportedOperationException()
        override fun position() = 0L
        override fun position(newPosition: Long): SeekableByteChannel = this
        override fun size() = written.size.toLong()
    }

    private val bytes = "{}".toByteArray()

    @Test
    fun writesOnlyAfterTheCommitAndClosesTheFile() {
        val channel = FakeChannel()
        writeExport(channel, bytes) {}
        assertTrue(channel.truncated)
        assertEquals(bytes.toList(), channel.written)
        assertTrue(channel.closed)
    }

    @Test
    fun aRefusedCommitLeavesTheDocumentUntouched() {
        val channel = FakeChannel()
        assertThrows(CancellationException::class.java) {
            writeExport(channel, bytes) { throw CancellationException() }
        }
        assertFalse(channel.truncated)
        assertTrue(channel.closed)
    }

    @Test
    fun aFailureAfterTruncatingOrWhileClosingIsReported() {
        val failingWrite = FakeChannel(failWrite = true)
        assertThrows(IOException::class.java) { writeExport(failingWrite, bytes) {} }
        assertTrue(failingWrite.truncated)
        assertTrue(failingWrite.closed)

        val failingClose = FakeChannel(failClose = true)
        assertThrows(IOException::class.java) { writeExport(failingClose, bytes) {} }
        assertEquals(bytes.toList(), failingClose.written)
    }
}
