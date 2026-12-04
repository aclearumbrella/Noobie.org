package org.noobie.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

/**
 * Street map (MapLibre + free OpenFreeMap tiles, no account or key) with your route drawn on top.
 *
 * follow = true: keeps your current position centred (Map tab while recording).
 * follow = false: fits the whole route on screen once (a saved trip).
 *
 * [background]: other routes drawn faintly underneath (the Map tab's "all my routes" heatmap:
 * roads ridden often look brighter where the lines overlap).
 *
 * Tiles need internet; without it the route still draws on a blank background.
 */
@Composable
fun StreetMap(
    route: List<Pair<Double, Double>>,
    current: Pair<Double, Double>?,
    follow: Boolean,
    modifier: Modifier = Modifier,
    background: List<List<Pair<Double, Double>>> = emptyList(),
    /** A planned route (GPX), drawn as a dashed white line. */
    planned: List<Pair<Double, Double>> = emptyList(),
    /** Marked hazards, drawn as orange dots. */
    hazards: List<Pair<Double, Double>> = emptyList(),
) {
    val context = LocalContext.current
    val holder = remember { MapHolder() }
    val mapView = remember {
        MapLibre.getInstance(context.applicationContext)
        MapView(context).apply { onCreate(null) }
    }

    // The map only exists while this screen is showing, so start it here and shut it down on leave.
    DisposableEffect(mapView) {
        mapView.onStart()
        mapView.onResume()
        onDispose {
            mapView.onPause()
            mapView.onStop()
            mapView.onDestroy()
        }
    }

    AndroidView(
        modifier = modifier,
        factory = {
            mapView.addOnDidFailLoadingMapListener {
                // Dark style unavailable: fall back to the standard style once.
                if (!holder.triedFallback) {
                    holder.triedFallback = true
                    holder.map?.let { loadStyle(it, STYLE_FALLBACK, holder) }
                }
            }
            mapView.getMapAsync { map ->
                holder.map = map
                map.uiSettings.isRotateGesturesEnabled = false
                map.uiSettings.isTiltGesturesEnabled = false
                loadStyle(map, STYLE_DARK, holder)
            }
            mapView
        },
        update = {
            holder.route = route
            holder.background = background
            holder.planned = planned
            holder.hazards = hazards
            holder.current = current
            holder.follow = follow
            holder.push()
        },
    )
}

private fun loadStyle(map: MapLibreMap, url: String, holder: MapHolder) {
    map.setStyle(Style.Builder().fromUri(url)) { style ->
        style.addSource(GeoJsonSource(SRC_ALL))
        style.addSource(GeoJsonSource(SRC_ROUTE))
        style.addLayer(
            LineLayer(LAYER_ALL, SRC_ALL).withProperties(
                PropertyFactory.lineColor(COLOR_ACCENT),
                PropertyFactory.lineOpacity(0.35f),
                PropertyFactory.lineWidth(4f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
            )
        )
        style.addSource(GeoJsonSource(SRC_PLAN))
        style.addLayer(
            LineLayer(LAYER_PLAN, SRC_PLAN).withProperties(
                PropertyFactory.lineColor("#FFFFFF"),
                PropertyFactory.lineOpacity(0.75f),
                PropertyFactory.lineWidth(3f),
                PropertyFactory.lineDasharray(arrayOf(2f, 1.5f)),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
            )
        )
        style.addSource(GeoJsonSource(SRC_START))
        style.addSource(GeoJsonSource(SRC_POS))
        style.addLayer(
            LineLayer(LAYER_ROUTE, SRC_ROUTE).withProperties(
                PropertyFactory.lineColor(COLOR_ACCENT),
                PropertyFactory.lineWidth(5f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
            )
        )
        style.addLayer(
            CircleLayer(LAYER_START, SRC_START).withProperties(
                PropertyFactory.circleColor(COLOR_WHITE),
                PropertyFactory.circleRadius(6f),
                PropertyFactory.circleStrokeColor(COLOR_GROUND),
                PropertyFactory.circleStrokeWidth(3f),
            )
        )
        style.addSource(GeoJsonSource(SRC_HAZ))
        style.addLayer(
            CircleLayer(LAYER_HAZ, SRC_HAZ).withProperties(
                PropertyFactory.circleColor(COLOR_HAZARD),
                PropertyFactory.circleRadius(6f),
                PropertyFactory.circleStrokeColor(COLOR_WHITE),
                PropertyFactory.circleStrokeWidth(1.5f),
            )
        )
        style.addLayer(
            CircleLayer(LAYER_POS, SRC_POS).withProperties(
                PropertyFactory.circleColor(COLOR_WARNING),
                PropertyFactory.circleRadius(8f),
                PropertyFactory.circleStrokeColor(COLOR_WHITE),
                PropertyFactory.circleStrokeWidth(2.5f),
            )
        )
        holder.style = style
        holder.resetBackground()
        holder.fitted = false
        holder.centred = false
        holder.push()
    }
}

/** Keeps the map, its style and the latest data together so updates can be pushed any time. */
private class MapHolder {
    var map: MapLibreMap? = null
    var style: Style? = null
    var route: List<Pair<Double, Double>> = emptyList()
    var background: List<List<Pair<Double, Double>>> = emptyList()
    private var shownBackground: List<List<Pair<Double, Double>>>? = null
    var planned: List<Pair<Double, Double>> = emptyList()
    private var shownPlanned: List<Pair<Double, Double>>? = null
    var hazards: List<Pair<Double, Double>> = emptyList()
    private var shownHazards: List<Pair<Double, Double>>? = null
    var current: Pair<Double, Double>? = null
    var follow = true
    var fitted = false
    var centred = false
    var triedFallback = false

    fun resetBackground() {
        shownBackground = null
        shownPlanned = null
        shownHazards = null
    }

    fun push() {
        val m = map ?: return
        val s = style ?: return
        if (!s.isFullyLoaded) return

        if (shownPlanned !== planned) {
            shownPlanned = planned
            s.getSourceAs<GeoJsonSource>(SRC_PLAN)?.setGeoJson(
                FeatureCollection.fromFeatures(
                    if (planned.size >= 2) {
                        listOf(Feature.fromGeometry(LineString.fromLngLats(planned.map { Point.fromLngLat(it.second, it.first) })))
                    } else {
                        emptyList()
                    }
                )
            )
        }
        if (shownHazards !== hazards) {
            shownHazards = hazards
            s.getSourceAs<GeoJsonSource>(SRC_HAZ)?.setGeoJson(
                FeatureCollection.fromFeatures(hazards.map { Feature.fromGeometry(Point.fromLngLat(it.second, it.first)) })
            )
        }
        if (shownBackground !== background) {
            // Only rebuilt when the list changes: it can hold every trip ever recorded.
            shownBackground = background
            s.getSourceAs<GeoJsonSource>(SRC_ALL)?.setGeoJson(
                FeatureCollection.fromFeatures(
                    background.filter { it.size >= 2 }.map { piece ->
                        Feature.fromGeometry(LineString.fromLngLats(piece.map { Point.fromLngLat(it.second, it.first) }))
                    }
                )
            )
        }

        val points = route.map { Point.fromLngLat(it.second, it.first) }
        s.getSourceAs<GeoJsonSource>(SRC_ROUTE)?.setGeoJson(
            if (points.size >= 2) FeatureCollection.fromFeature(Feature.fromGeometry(LineString.fromLngLats(points)))
            else FeatureCollection.fromFeatures(emptyList<Feature>())
        )
        s.getSourceAs<GeoJsonSource>(SRC_START)?.setGeoJson(
            points.firstOrNull()?.let { FeatureCollection.fromFeature(Feature.fromGeometry(it)) }
                ?: FeatureCollection.fromFeatures(emptyList<Feature>())
        )
        val pos = current ?: route.lastOrNull()
        s.getSourceAs<GeoJsonSource>(SRC_POS)?.setGeoJson(
            pos?.let { FeatureCollection.fromFeature(Feature.fromGeometry(Point.fromLngLat(it.second, it.first))) }
                ?: FeatureCollection.fromFeatures(emptyList<Feature>())
        )

        if (follow) {
            // Keep your position centred. First time: zoom in to street level; after that keep the rider's zoom.
            val p = pos ?: return
            val target = LatLng(p.first, p.second)
            if (!centred) {
                m.moveCamera(CameraUpdateFactory.newLatLngZoom(target, 16.0))
                centred = true
            } else {
                m.easeCamera(CameraUpdateFactory.newLatLng(target), 800)
            }
        } else if (!fitted && (route.size >= 2 || background.any { it.size >= 2 } || planned.size >= 2)) {
            // Saved trip (or all routes): show everything once.
            val all = route + background.flatten() + planned
            val bounds = LatLngBounds.Builder()
                .includes(all.map { LatLng(it.first, it.second) })
                .build()
            m.moveCamera(CameraUpdateFactory.newLatLngBounds(bounds, 80))
            fitted = true
        }
    }
}

// Free OpenFreeMap styles (no key). Dark matches the app; Liberty is the fallback.
private const val STYLE_DARK = "https://tiles.openfreemap.org/styles/dark"
private const val STYLE_FALLBACK = "https://tiles.openfreemap.org/styles/liberty"

private const val SRC_PLAN = "noobie-plan"
private const val LAYER_PLAN = "noobie-plan-line"
private const val SRC_HAZ = "noobie-hazards"
private const val LAYER_HAZ = "noobie-hazard-dots"
private const val COLOR_HAZARD = "#F5A524"
private const val SRC_ALL = "noobie-all"
private const val LAYER_ALL = "noobie-all-lines"
private const val SRC_ROUTE = "noobie-route"
private const val SRC_START = "noobie-start"
private const val SRC_POS = "noobie-pos"
private const val LAYER_ROUTE = "noobie-route-line"
private const val LAYER_START = "noobie-start-dot"
private const val LAYER_POS = "noobie-pos-dot"

// Same colours as the app theme (MapLibre wants hex strings).
private const val COLOR_ACCENT = "#3FD0C0"
private const val COLOR_WARNING = "#F5A524"
private const val COLOR_WHITE = "#E8EDF5"
private const val COLOR_GROUND = "#0B0E13"
