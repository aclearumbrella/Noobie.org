package org.noobie.app.trips

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MaintenanceTest {
    private val day = 86_400_000L
    private val now = 1_796_850_000_000L // Dec 9, 2026
    private val s18 = "KSN-S18Pro+--5909"
    private val v9 = "V9-E00055CC"

    @Test fun fileRoundTripKeepsCommasAndQuotes() {
        val e = listOf(
            MaintEntry(now, v9, MaintKind.SUSPENSION, topPsi = 120.0, bottomPsi = 85.5, odoKm = 412.3),
            MaintEntry(now + 1, s18, MaintKind.OTHER, note = "New tire, \"CST\" 16x3, cleaned shell", odoKm = null),
            MaintEntry(now + 2, s18, MaintKind.TIRE, tirePsi = 32.0),
        )
        val back = MaintFile.parse(listOf(MaintFile.HEADER) + e.map { MaintFile.row(it) })
        assertEquals(e, back)
    }

    @Test fun dueByDaysAndMiles() {
        val entries = listOf(
            MaintEntry(now - 15 * day, s18, MaintKind.TIRE, tirePsi = 30.0, odoKm = 1000.0),
            MaintEntry(now - 3 * day, s18, MaintKind.SUSPENSION, topPsi = 150.0, bottomPsi = 100.0, odoKm = 1100.0),
            MaintEntry(now - 2 * day, s18, MaintKind.OTHER, odoKm = 300.0),
        )
        val due = Maintenance.due(entries, s18, Maintenance.DEFAULTS, now, odoKm = 1200.0)
        // Tire: 15 days > 14. Suspension: 3 days < 30. General: 900 km > 805 km (500 mi).
        assertEquals(listOf(MaintKind.TIRE, MaintKind.OTHER), due.map { it.kind })
        assertEquals(15, due[0].daysSince)
        assertEquals("Maintenance due: tire pressure and a general check.", Maintenance.spoken(due))
    }

    @Test fun neverLoggedIsListedButNotSpoken() {
        val due = Maintenance.due(emptyList(), v9, Maintenance.DEFAULTS, now, odoKm = null)
        assertEquals(3, due.size)
        assertTrue(due.all { it.never })
        assertNull(Maintenance.spoken(due))
    }

    @Test fun wheelsAreSeparateAndOffMeansOff() {
        val entries = listOf(MaintEntry(now - 40 * day, v9, MaintKind.SUSPENSION, topPsi = 110.0))
        val off = Maintenance.DEFAULTS + (MaintKind.SUSPENSION to MaintInterval())
        assertTrue(Maintenance.due(entries, v9, off, now, null).none { it.kind == MaintKind.SUSPENSION })
        // The S18 has no suspension entry, so for it suspension is "never", not overdue.
        assertTrue(Maintenance.due(entries, s18, Maintenance.DEFAULTS, now, null).first { it.kind == MaintKind.SUSPENSION }.never)
        // Mileage can't be judged without the odometer; days still work.
        assertEquals("Maintenance due: suspension air.",
            Maintenance.spoken(Maintenance.due(entries, v9, Maintenance.DEFAULTS, now, null)))
    }
}
