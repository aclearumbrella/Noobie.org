package org.noobie.app.trips

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TripGroupsTest {
    // (file name, wheel) pairs, newest first like the Trips screen gets them
    private val trips = listOf(
        "t5" to "V9-E00055CC",
        "t4" to "",
        "t3" to "KSN-S18Pro+--5909",
        "t2" to "V9-E00055CC",
        "t1" to "",
    )

    @Test fun groupsByWheelNewestWheelFirstUnknownLast() {
        val g = TripGroups.byWheel(trips) { it.second }
        assertEquals(listOf("V9-E00055CC", "KSN-S18Pro+--5909", ""), g.map { it.wheel })
        assertEquals(listOf("t5", "t2"), g[0].trips.map { it.first })
        assertEquals(listOf("t4", "t1"), g[2].trips.map { it.first })
        assertTrue(TripGroups.needsMenu(g))
    }

    @Test fun oneWheelShowsTripsDirectly() {
        val g = TripGroups.byWheel(listOf("a" to "V9", "b" to "V9")) { it.second }
        assertFalse(TripGroups.needsMenu(g))
    }

    @Test fun onlyUnknownTripsShowDirectly() {
        val g = TripGroups.byWheel(listOf("a" to "", "b" to " ")) { it.second }
        assertEquals(1, g.size)
        assertFalse(TripGroups.needsMenu(g))
    }

    @Test fun noTripsNoMenu() {
        assertFalse(TripGroups.needsMenu(TripGroups.byWheel(emptyList<String>()) { it }))
    }
}
