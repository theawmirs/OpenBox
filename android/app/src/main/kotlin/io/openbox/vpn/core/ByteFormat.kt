package io.openbox.vpn.core

import java.util.Locale

/**
 * Formats byte counts and transfer speeds cleanly (e.g. "28.6 KB", "1.4 MB/s").
 */
object ByteFormat {
    private const val KB = 1024.0
    private const val MB = KB * 1024.0
    private const val GB = MB * 1024.0

    fun bytes(raw: Long): String {
        val v = raw.coerceAtLeast(0L).toDouble()
        return when {
            v >= GB -> String.format(Locale.US, "%.2f GB", v / GB)
            v >= MB -> String.format(Locale.US, "%.1f MB", v / MB)
            v >= KB -> String.format(Locale.US, "%.1f KB", v / KB)
            else -> "${raw.coerceAtLeast(0L)} B"
        }
    }

    fun speed(bytesPerSec: Long): String = "${bytes(bytesPerSec)}/s"
}
