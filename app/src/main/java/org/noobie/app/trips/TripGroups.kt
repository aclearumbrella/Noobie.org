package org.noobie.app.trips

/**
 * Groups trips by the wheel they were ridden on, for the Trips screen's wheel menu.
 * Trips with no known wheel go in one "Unknown wheel" group, listed last.
 */
object TripGroups {

    const val UNKNOWN = ""

    data class Group<T>(val wheel: String, val trips: List<T>)

    /**
     * [trips] should already be newest first. Wheels are ordered by their newest trip,
     * so the wheel ridden most recently is at the top.
     */
    fun <T> byWheel(trips: List<T>, wheelOf: (T) -> String): List<Group<T>> {
        val map = LinkedHashMap<String, MutableList<T>>()
        trips.forEach { t -> map.getOrPut(wheelOf(t).trim()) { mutableListOf() }.add(t) }
        val known = map.filterKeys { it != UNKNOWN }.map { Group(it.key, it.value.toList()) }
        val unknown = map[UNKNOWN]?.let { listOf(Group(UNKNOWN, it.toList())) } ?: emptyList()
        return known + unknown
    }

    /** Show the wheel menu only when trips come from more than one wheel. */
    fun <T> needsMenu(groups: List<Group<T>>): Boolean = groups.size > 1
}
