package io.openbox.vpn.data

import android.content.Context
import com.google.gson.Gson
import java.io.File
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
        if (!f.exists()) return TrafficSnapshot()
        val parsed = runCatching { gson.fromJson(f.readText(), TrafficSnapshot::class.java) }.getOrNull()
            ?: return TrafficSnapshot()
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
        val tmp = File(context.filesDir, "$FILE_NAME.tmp")
        runCatching {
            tmp.writeText(gson.toJson(snap))
            if (!tmp.renameTo(dest)) {
                tmp.copyTo(dest, overwrite = true)
                tmp.delete()
            }
        }.onFailure {
            tmp.delete()
        }
    }
}
