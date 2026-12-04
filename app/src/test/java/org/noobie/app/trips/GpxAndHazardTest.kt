package org.noobie.app.trips

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GpxAndHazardTest {
    private val track = """<?xml version="1.0" encoding="UTF-8"?>
<gpx version="1.1" creator="gpx.studio" xmlns="http://www.topografix.com/GPX/1/1">
  <metadata><name>Lake loop</name></metadata>
  <trk><name><![CDATA[Lake loop]]></name><trkseg>
    <trkpt lat="42.4800" lon="-88.0800"><ele>240</ele></trkpt>
    <trkpt lat='42.4801' lon='-88.0800'/>
    <trkpt lon="-88.0800" lat="42.4810"></trkpt>
    <trkpt lat="42.4820" lon="-88.0800"/>
  </trkseg></trk>
</gpx>"""

    @Test fun readsTrackPointsAndName() {
        val r = Gpx.parse(track)!!
        assertEquals("Lake loop", r.name)
        // 11 m, 100 m and 111 m steps; the 11 m one is kept (5 m minimum spacing)
        assertEquals(4, r.points.size)
        assertEquals(42.4820, r.points.last().first, 1e-9)
        assertEquals(0.222, r.lengthKm, 0.002)
    }

    @Test fun routePointsAndWaypointsAsFallback() {
        val rte = """<gpx><rte><rtept lat="1.0" lon="2.0"/><rtept lat="1.001" lon="2.0"/></rte></gpx>"""
        assertEquals(2, Gpx.parse(rte, "From file")!!.points.size)
        assertEquals("From file", Gpx.parse(rte, "From file")!!.name)
        val wpts = """<gpx><wpt lat="1.0" lon="2.0"/><wpt lat="1.001" lon="2.0"/></gpx>"""
        assertEquals(2, Gpx.parse(wpts)!!.points.size)
    }

    @Test fun notAGpx() {
        assertNull(Gpx.parse("hello"))
        assertNull(Gpx.parse("""<gpx><trkpt lat="1" lon="2"/></gpx>"""))   // one point is not a route
    }

    @Test fun hazardFileRoundTrip() {
        val h = Hazard(1_796_406_120_000, 42.480881, -88.079469, 3.8, "KSN-S18Pro+--5909")
        val back = HazardFile.parse(listOf(HazardFile.HEADER, HazardFile.row(h)))
        assertEquals(listOf(h), back)
    }

    @Test fun warnsOnceWhenRidingUpAndAgainAfterLeaving() {
        val pothole = Hazard(1, 42.4800, -88.0800)
        val w = HazardWatch()
        fun at(northM: Double, speed: Double = 30.0) = w.check(42.4800 + northM / 111_195.0, -88.0800, speed, listOf(pothole))
        assertNull(at(-200.0))
        assertNull(at(-80.0))
        assertEquals(pothole, at(-55.0))    // within 60 m: warn
        assertNull(at(-30.0))               // already warned
        assertNull(at(100.0))               // past it
        assertNull(at(-55.0))               // came back without going 150 m away: still quiet
        assertNull(at(300.0))               // far away: re-armed
        assertEquals(pothole, at(50.0))     // riding up again: warn again
    }

    @Test fun noWarningWhenSlowOrStopped() {
        val w = HazardWatch()
        assertNull(w.check(42.48, -88.08, 3.0, listOf(Hazard(1, 42.48, -88.08))))
        assertTrue(w.check(42.48, -88.08, 20.0, listOf(Hazard(1, 42.48, -88.08))) != null)
    }
}
