package io.openbox.vpn.core

import org.junit.Assert.assertEquals
import org.junit.Test

class ByteFormatTest {
    @Test
    fun formatsBytesAndSpeedsCleanly() {
        assertEquals("0 B", ByteFormat.bytes(0L))
        assertEquals("512 B", ByteFormat.bytes(512L))
        assertEquals("1.0 KB", ByteFormat.bytes(1024L))
        assertEquals("28.6 KB", ByteFormat.bytes((28.6 * 1024).toLong()))
        assertEquals("1.5 MB", ByteFormat.bytes((1.5 * 1024 * 1024).toLong()))
        assertEquals("2.00 GB", ByteFormat.bytes(2L * 1024 * 1024 * 1024))
        assertEquals("12.5 KB/s", ByteFormat.speed((12.5 * 1024).toLong()))
    }
}
