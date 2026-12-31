package io.openbox.vpn.data

import android.content.Context
import com.google.gson.Gson
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.LocalDate

data class TrafficCounters(
    val upBytes: Long = 0L,
    val downBytes: Long = 0L
) {
    val totalBytes: Long get() = upBytes + downBytes
}

data class TrafficSnapshot(
    val todayDate: String = LocalDate.now().toString(),
    val today: TrafficCounters = TrafficCounters(),
    val allTime: TrafficCounters = TrafficCounters(),
    val byProfile: Map<String, TrafficCounters> = emptyMap()
)

data class LiveTrafficState(
    val upSpeedBps: Long = 0L,
    val downSpeedBps: Long = 0L,
    val sessionUpBytes: Long = 0L,
    val sessionDownBytes: Long = 0L,
    val exitIp: String = "",
    val endpointAddr: String = ""
)

/**
 * Atomic JSON-backed traffic usage store (safe across UI and :vpn processes,
 * unlike SharedPreferences which caches stale copies across processes).
 */
object TrafficStatsStore {
    private const val FILE_NAME = "traffic_stats.json"
    private val gson = Gson()
    private val lock = Any()

    private fun file(context: Context): File = File(context.filesDir, FILE_NAME)

    fun read(context: Context): TrafficSnapshot = synchronized(lock) {
        val f = file(context)
        val bak = File(context.filesDir, "$FILE_NAME.bak")
        val parsed = listOf(f, bak).firstNotNullOfOrNull { cand ->
            if (!cand.exists() || cand.length() == 0L) null else {
                runCatching { gson.fromJson(cand.readText(StandardCharsets.UTF_8), TrafficSnapshot::class.java) }.getOrNull()
            }
        } ?: return TrafficSnapshot()
        val todayStr = LocalDate.now().toString()
        if (parsed.todayDate != todayStr) {
            parsed.copy(todayDate = todayStr, today = TrafficCounters())
        } else {
            parsed
        }
    }

    fun addDelta(
        context: Context,
        profileKey: String,
        deltaUp: Long,
        deltaDown: Long
    ): TrafficSnapshot = synchronized(lock) {
        if (deltaUp <= 0L && deltaDown <= 0L) return read(context)
        val cur = read(context)
        val up = deltaUp.coerceAtLeast(0L)
        val down = deltaDown.coerceAtLeast(0L)
        val prevProfile = cur.byProfile[profileKey] ?: TrafficCounters()
        val nextMap = cur.byProfile.toMutableMap().apply {
            if (profileKey.isNotBlank()) {
                put(profileKey, TrafficCounters(prevProfile.upBytes + up, prevProfile.downBytes + down))
            }
        }
        val next = TrafficSnapshot(
            todayDate = LocalDate.now().toString(),
            today = TrafficCounters(cur.today.upBytes + up, cur.today.downBytes + down),
            allTime = TrafficCounters(cur.allTime.upBytes + up, cur.allTime.downBytes + down),
            byProfile = nextMap
        )
        writeAtomic(context, next)
        next
    }

    fun reset(context: Context): TrafficSnapshot = synchronized(lock) {
        val empty = TrafficSnapshot(todayDate = LocalDate.now().toString())
        writeAtomic(context, empty)
        empty
    }

    private fun writeAtomic(context: Context, snap: TrafficSnapshot) {
        val dest = file(context)
        val bak = File(context.filesDir, "$FILE_NAME.bak")
        val tmp = File.createTempFile(FILE_NAME, ".tmp", context.filesDir)
        runCatching {
            val bytes = gson.toJson(snap).toByteArray(StandardCharsets.UTF_8)
            FileOutputStream(tmp).use { fos ->
                fos.write(bytes)
                fos.flush()
                fos.fd.sync()
            }
            if (dest.exists() && dest.length() > 0L) {
                runCatching { Files.copy(dest.toPath(), bak.toPath(), StandardCopyOption.REPLACE_EXISTING) }
            }
            try {
                Files.move(tmp.toPath(), dest.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(tmp.toPath(), dest.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        }.onFailure {
            tmp.delete()
        }
    }
}
