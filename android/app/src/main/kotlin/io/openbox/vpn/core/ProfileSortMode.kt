package io.openbox.vpn.core

enum class ProfileSortMode(val id: String, val label: String) {
    DEFAULT("default", "Default"),
    NAME("name", "Name"),
    PING("ping", "Ping"),
    TYPE("type", "Type");

    companion object {
        fun fromId(id: String?): ProfileSortMode =
            entries.firstOrNull { it.id == id } ?: DEFAULT
    }
}

fun <T> sortProfiles(
    profiles: List<T>,
    mode: ProfileSortMode,
    nameSelector: (T) -> String,
    latencySelector: (T) -> Int?,
    typeSelector: (T) -> String = { "" }
): List<T> = when (mode) {
    ProfileSortMode.DEFAULT -> profiles
    ProfileSortMode.NAME -> profiles.sortedBy { nameSelector(it).lowercase() }
    ProfileSortMode.PING -> profiles.sortedWith(
        compareBy<T>(
            {
                val ms = latencySelector(it)
                when {
                    ms != null && ms >= 0 -> 0
                    ms != null && ms < 0 -> 1
                    else -> 2
                }
            },
            {
                val ms = latencySelector(it)
                if (ms != null && ms >= 0) ms else Int.MAX_VALUE
            },
            { nameSelector(it).lowercase() }
        )
    )
    ProfileSortMode.TYPE -> profiles.sortedWith(
        compareBy<T>(
            { typeSelector(it).lowercase() },
            { nameSelector(it).lowercase() }
        )
    )
}
