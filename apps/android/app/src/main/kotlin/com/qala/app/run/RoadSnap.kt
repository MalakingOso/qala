package com.qala.app.run

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import org.maplibre.spatialk.geojson.Position

internal class Snap(val at: Position, val name: String?)

/**
 * The closest point to [from] on [roads] (name to line) within [reachM]. A line crossing the [heading] is passed over, so a corner doesn't
 * grab the runner, and a named street wins over an unnamed path up to 8 m nearer, since sidewalks are mapped beside their streets.
 */
internal fun nearestRoad(from: Position, heading: Double?, reachM: Double, roads: List<Pair<String?, List<Position>>>): Snap? {
    val eastM = 111_320 * cos(Math.toRadians(from.latitude))
    var best: Snap? = null
    var bestScore = Double.MAX_VALUE
    for ((name, line) in roads) {
        for ((a, b) in line.zipWithNext()) {
            val ax = (a.longitude - from.longitude) * eastM
            val ay = (a.latitude - from.latitude) * 111_320
            val dx = (b.longitude - a.longitude) * eastM
            val dy = (b.latitude - a.latitude) * 111_320
            val length = dx * dx + dy * dy
            if (length == 0.0) continue
            if (heading != null && abs(cos(Math.toRadians(Math.toDegrees(atan2(dx, dy)) - heading))) < 0.7) continue
            val t = (-(ax * dx + ay * dy) / length).coerceIn(0.0, 1.0)
            val distance = hypot(ax + t * dx, ay + t * dy)
            val score = distance + if (name == null) 8 else 0
            if (distance <= reachM && score < bestScore) {
                bestScore = score
                best = Snap(Position(latitude = a.latitude + t * (b.latitude - a.latitude), longitude = a.longitude + t * (b.longitude - a.longitude)), name)
            }
        }
    }
    return best
}

/** Degrees from north to the way the runner is going, from the newest fix at least 15 m back; null until there is one. */
internal fun headingOf(track: List<LatLon>): Double? {
    val last = track.lastOrNull() ?: return null
    val eastScale = cos(Math.toRadians(last.lat))
    for (i in track.lastIndex - 1 downTo 0) {
        val east = (last.lon - track[i].lon) * eastScale
        val north = last.lat - track[i].lat
        if (hypot(east, north) * 111_320 >= 15) return (Math.toDegrees(atan2(east, north)) + 360) % 360
    }
    return null
}
