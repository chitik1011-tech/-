package com.chitik.telegram.nativebridge

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.concurrent.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PickedOutgoingMediaTest {
    @Test
    fun cancellationBetweenChunksStopsCopyBeforeRemainingMediaIsWritten() {
        val source = ByteArrayInputStream(
            ByteArray(PICKED_MEDIA_COPY_BUFFER_BYTES * 3) { 1 },
        )
        val destination = ByteArrayOutputStream()
        var cancellationChecks = 0
        var cancelled = false

        try {
            copyPickedMediaBounded(source, destination) {
                cancellationChecks += 1
                if (cancellationChecks == 3) throw CancellationException("import cancelled")
            }
        } catch (_: CancellationException) {
            cancelled = true
        }

        assertTrue(cancelled)
        assertEquals(PICKED_MEDIA_COPY_BUFFER_BYTES, destination.size())
    }

    @Test
    fun boundedCopyReturnsExactBytesForCompletedImport() {
        val contents = ByteArray(PICKED_MEDIA_COPY_BUFFER_BYTES + 37) { it.toByte() }
        val destination = ByteArrayOutputStream()

        val copied = copyPickedMediaBounded(ByteArrayInputStream(contents), destination)

        assertEquals(contents.size.toLong(), copied)
        assertEquals(contents.toList(), destination.toByteArray().toList())
    }
}
