package com.qala.app.run

import com.qala.data.core.RunPoint
import com.qala.data.core.RunSplit
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import org.maplibre.spatialk.geojson.Feature as GeoFeature
import org.maplibre.spatialk.geojson.FeatureCollection
import org.maplibre.spatialk.geojson.Geometry
import org.maplibre.spatialk.geojson.LineString
import org.maplibre.spatialk.geojson.Point
import org.maplibre.spatialk.geojson.Position

/** Everything the map draws, or null when there is no line (under 2 points). */
internal data class RouteGeometry(
    val lines: FeatureCollection<Geometry, JsonObject?>,
    /** Where each whole mile (or kilometre) ended. */
    val miles: List<Position>,
    val start: FeatureCollection<Geometry, JsonObject?>,
    /** minLon, minLat, maxLon, maxLat. */
    val bounds: DoubleArray,
    val center: Position,
)

private fun posOf(p: RunPoint): Position = Position(latitude = p.lat, longitude = p.lon)

/** The line broken at `gap` points, the start dot and a mark at the end of each whole split of [wholeM] metres. */
internal fun routeGeometry(points: List<RunPoint>, splits: List<RunSplit>, wholeM: Double): RouteGeometry? {
    if (points.size < 2) return null
    val segments = mutableListOf<MutableList<Position>>()
    var current = mutableListOf(posOf(points[0]))
    segments.add(current)
    for (p in points.drop(1)) {
        if (p.gap) {
            current = mutableListOf()
            segments.add(current)
        }
        current.add(posOf(p))
    }
    val lines = segments.filter { it.size >= 2 }
    if (lines.isEmpty()) return null
    val miles = splits.filter { it.distM >= wholeM * 0.99 }.mapNotNull { s -> points.firstOrNull { it.distM >= s.cumDistM }?.let(::posOf) }
    var minLon = Double.MAX_VALUE
    var minLat = Double.MAX_VALUE
    var maxLon = -Double.MAX_VALUE
    var maxLat = -Double.MAX_VALUE
    for (p in points) {
        if (p.lon < minLon) minLon = p.lon
        if (p.lat < minLat) minLat = p.lat
        if (p.lon > maxLon) maxLon = p.lon
        if (p.lat > maxLat) maxLat = p.lat
    }
    // A route shorter than a tile still needs a frame the camera can fit.
    val pad = 0.002
    if (maxLon - minLon < pad) {
        val mid = (minLon + maxLon) / 2
        minLon = mid - pad / 2
        maxLon = mid + pad / 2
    }
    if (maxLat - minLat < pad) {
        val mid = (minLat + maxLat) / 2
        minLat = mid - pad / 2
        maxLat = mid + pad / 2
    }
    return RouteGeometry(
        lines = FeatureCollection<Geometry, JsonObject?>(lines.map { GeoFeature(LineString(it), buildJsonObject { }) }),
        miles = miles,
        start = FeatureCollection<Geometry, JsonObject?>(listOf(GeoFeature(Point(posOf(points.first())), buildJsonObject { }))),
        bounds = doubleArrayOf(minLon, minLat, maxLon, maxLat),
        center = Position(latitude = (minLat + maxLat) / 2, longitude = (minLon + maxLon) / 2),
    )
}

/** Whether the route's bounds touch the region, so tiles exist under at least part of it. */
internal fun regionCovers(region: DoubleArray, route: DoubleArray): Boolean =
    route[0] <= region[2] && route[2] >= region[0] && route[1] <= region[3] && route[3] >= region[1]
