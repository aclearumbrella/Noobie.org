package org.noobie.app.trips

/**
 * Reads a planned route from a GPX file (from Komoot, Strava, RideWithGPS, Google My Maps
 * exports, gpx.studio...). Takes the track points; if there are none, the route points;
 * if there are none of those either, the waypoints in order.
 * Simple text reading, no network, nothing uploaded.
 */
data class GpxRoute(val name: String, val points: List<Pair<Double, Double>>) {
    val lengthKm: Double
        get() = points.zipWithNext().sumOf { (a, b) -> TripFile.haversineKm(a.first, a.second, b.first, b.second) }
}

object Gpx {

    private val trkpt = Regex("""<(?:\w+:)?trkpt\b([^>]*)>""")
    private val rtept = Regex("""<(?:\w+:)?rtept\b([^>]*)>""")
    private val wpt = Regex("""<(?:\w+:)?wpt\b([^>]*)>""")
    private val latAttr = Regex("""\blat\s*=\s*["']([-+0-9.eE]+)["']""")
    private val lonAttr = Regex("""\blon\s*=\s*["']([-+0-9.eE]+)["']""")
    private val nameTag = Regex("""<(?:\w+:)?name>\s*(?:<!\[CDATA\[)?(.*?)(?:]]>)?\s*</(?:\w+:)?name>""", RegexOption.DOT_MATCHES_ALL)

    /** Returns null if the text has no usable points. */
    fun parse(text: String, fallbackName: String = "Route"): GpxRoute? {
        fun pointsOf(r: Regex): List<Pair<Double, Double>> = r.findAll(text).mapNotNull { m ->
            val attrs = m.groupValues[1]
            val lat = latAttr.find(attrs)?.groupValues?.get(1)?.toDoubleOrNull() ?: return@mapNotNull null
            val lon = lonAttr.find(attrs)?.groupValues?.get(1)?.toDoubleOrNull() ?: return@mapNotNull null
            if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return@mapNotNull null
            lat to lon
        }.toList()

        val pts = pointsOf(trkpt).ifEmpty { pointsOf(rtept) }.ifEmpty { pointsOf(wpt) }
        if (pts.size < 2) return null
        val name = nameTag.find(text)?.groupValues?.get(1)?.trim()?.take(60)?.takeIf { it.isNotEmpty() } ?: fallbackName
        return GpxRoute(name, thin(pts))
    }

    /** Keeps the map light: drops points closer than 5 m to the last kept one (always keeps the end). */
    private fun thin(pts: List<Pair<Double, Double>>): List<Pair<Double, Double>> {
        if (pts.size <= 2) return pts
        val out = ArrayList<Pair<Double, Double>>()
        out.add(pts.first())
        for (p in pts.drop(1)) {
            val last = out.last()
            if (TripFile.haversineKm(last.first, last.second, p.first, p.second) * 1000 >= 5.0) out.add(p)
        }
        if (out.last() != pts.last()) out.add(pts.last())
        return out
    }
}
