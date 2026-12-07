package com.qala.app.run

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.qala.app.today.distanceUnit
import com.qala.app.charts.ChartCard
import com.qala.app.charts.ChartSurface
import com.qala.data.core.RunPoint
import com.qala.data.core.RunSplit
import com.qala.data.model.WeightUnit
import com.qala.design.Qala
import com.qala.design.QalaText
import com.qala.design.QalaType
import com.qala.design.Wash
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.maplibre.compose.camera.CameraFit
import org.maplibre.compose.camera.CameraPosition
import org.maplibre.compose.layers.BackgroundLayer
import org.maplibre.compose.layers.CircleLayer
import org.maplibre.compose.layers.LineLayer
import org.maplibre.compose.map.MapUiOptions
import org.maplibre.compose.map.MaplibreMap
import org.maplibre.compose.map.rememberMapState
import org.maplibre.compose.sources.GeoJsonData
import org.maplibre.compose.sources.rememberGeoJsonSource
import org.maplibre.compose.style.BaseStyle
import org.maplibre.compose.expressions.dsl.Feature
import org.maplibre.compose.expressions.dsl.case
import org.maplibre.compose.expressions.dsl.const
import org.maplibre.compose.expressions.dsl.switch
import org.maplibre.compose.expressions.value.LineCap
import org.maplibre.compose.expressions.value.LineJoin
import org.maplibre.compose.util.DpPadding
import org.maplibre.spatialk.geojson.BoundingBox
import org.maplibre.spatialk.geojson.FeatureCollection
import org.maplibre.spatialk.geojson.Feature as GeoFeature
import org.maplibre.spatialk.geojson.Geometry
import org.maplibre.spatialk.geojson.LineString
import org.maplibre.spatialk.geojson.Point
import org.maplibre.spatialk.geojson.Position

/**
 * The route map: the run's line over the downloaded region, or over a plain background when the
 * region is missing or the route falls outside it. The line breaks at `gap` points, start and
 * finish get their own dots, and one circle per split is coloured by its pace against the run's
 * average. Gestures are off: the camera fits the route (or follows the latest fix live).
 *
 * Hidden by the callers for indoor runs and runs under 2 points.
 */
@Composable
fun RunMap(
    points: List<RunPoint>,
    splits: List<RunSplit>,
    unit: WeightUnit,
    modifier: Modifier = Modifier,
    followLast: Boolean = false,
    mapHeight: Dp = MapHeight,
) {
    val context = LocalContext.current
    val geometry = remember(points, splits) { routeGeometry(points, splits) }
    val archive = remember { MapSetup.regionFile(context) }
    val inRegion = remember(geometry) { geometry != null && regionCovers(MapSetup.REGION_BBOX, geometry.bounds) }
    val styled = archive.exists() && inRegion
    val style = remember(styled) {
        if (styled) MapSetup.baseStyle(context, archive)
        else BaseStyle.Empty
    }
    val initial = remember(geometry, followLast) {
        val center = (if (followLast) geometry?.last else geometry?.center)
            ?: Position(latitude = 42.2808, longitude = -83.7430)
        CameraPosition(center = center, zoom = if (followLast) 15.0 else 12.0)
    }
    val g = geometry
    val state = rememberMapState(baseStyle = style, initialCameraPosition = initial) {
        if (!styled) BackgroundLayer(id = "plain", color = const(PlainGround))
        if (g != null) {
            val route = rememberGeoJsonSource(GeoJsonData.Features(g.lines))
            LineLayer(
                id = "route",
                source = route,
                color = const(Wash.ChartEmber),
                width = const(4.dp),
                cap = const(LineCap.Round),
                join = const(LineJoin.Round),
            )
            val marks = rememberGeoJsonSource(GeoJsonData.Features(g.marks))
            CircleLayer(
                id = "splits",
                source = marks,
                color = switch(
                    input = Feature["bucket"],
                    case(0, const(PaceFast)),
                    case(2, const(PaceSlow)),
                    fallback = const(PaceEven),
                ),
                radius = const(7.dp),
                strokeColor = const(PaceRing),
                strokeWidth = const(2.dp),
            )
            val starts = rememberGeoJsonSource(GeoJsonData.Features(g.start))
            CircleLayer(
                id = "start",
                source = starts,
                color = const(Wash.Teal),
                radius = const(7.dp),
                strokeColor = const(PaceRing),
                strokeWidth = const(2.dp),
            )
            val ends = rememberGeoJsonSource(GeoJsonData.Features(g.finish))
            CircleLayer(
                id = "finish",
                source = ends,
                color = const(Wash.ChartEmber),
                radius = const(7.dp),
                strokeColor = const(PaceRing),
                strokeWidth = const(2.dp),
            )
        }
    }
    LaunchedEffect(state, geometry, followLast) {
        val g = geometry ?: return@LaunchedEffect
        if (followLast) {
            state.setCameraPosition(CameraPosition(center = g.last, zoom = 15.0))
        } else {
            state.cameraForBounds(
                BoundingBox(g.bounds[0], g.bounds[1], g.bounds[2], g.bounds[3]),
                CameraFit(fitPadding = MapPad),
            )?.let { state.setCameraPosition(it) }
        }
    }
    val hasRoute = geometry != null
    Column(modifier) {
        ChartCard(
            title = "Route map",
            summary = routeSummary(points, splits, unit),
            table = routeTable(points, splits, unit),
            surface = ChartSurface.Wash,
        ) {
            if (hasRoute) {
                Box(Modifier.fillMaxWidth().height(mapHeight)) {
                    MaplibreMap(
                        modifier = Modifier.matchParentSize(),
                        state = state,
                        uiOptions = MapUiOptions.None,
                        overlay = {},
                    )
                    // Gestures are off, so the native view has nothing to do with touches. This sibling takes
                    // the stream first and leaves it for the Live pager, which would otherwise lose a drag that
                    // starts on the map.
                    Box(Modifier.matchParentSize().pointerInput(Unit) {})
                }
            } else if (followLast) {
                Box(Modifier.fillMaxWidth().height(mapHeight), contentAlignment = Alignment.Center) {
                    QalaText("Waiting for a GPS fix", style = QalaType.hint, color = Color.White)
                }
            }
        }
        QalaText(
            "© OpenStreetMap contributors · Protomaps",
            Modifier.padding(top = 6.dp),
            QalaType.hint,
            Qala.colors.fgMuted,
        )
        if (!styled) {
            QalaText(
                if (!archive.exists()) "Offline map not downloaded. Get it under Settings, Running."
                else "This route is outside the downloaded map. Get more regions under Settings, Running.",
                Modifier.padding(top = 2.dp),
                QalaType.hint,
                Qala.colors.fgMuted,
            )
        }
    }
}

/** The map's fixed height in a summary: the route reads at a glance, the figures stay above it. */
val MapHeight: Dp = 240.dp

/** The plain ground behind a route with no region: what the light style paints while loading. */
private val PlainGround = Color(0xFFCCCCCC)

/** Split pace against the run's average: faster, even, slower. */
private val PaceFast = Wash.Teal
private val PaceEven = Color.White
private val PaceSlow = Wash.ChartEmber
private val PaceRing = Wash.Night

private val MapPad = DpPadding(left = 28.dp, top = 28.dp, right = 28.dp, bottom = 28.dp)

/** Everything the map draws, or null when there is no line (under 2 points). */
internal data class RouteGeometry(
    val lines: FeatureCollection<Geometry, JsonObject?>,
    val marks: FeatureCollection<Geometry, JsonObject?>,
    val start: FeatureCollection<Geometry, JsonObject?>,
    val finish: FeatureCollection<Geometry, JsonObject?>,
    /** minLon, minLat, maxLon, maxLat. */
    val bounds: DoubleArray,
    val center: Position,
    val last: Position,
)

private fun posOf(p: RunPoint): Position = Position(latitude = p.lat, longitude = p.lon)

/** The line broken at `gap` points, one pace-coloured circle per split, start and finish dots. */
internal fun routeGeometry(points: List<RunPoint>, splits: List<RunSplit>): RouteGeometry? {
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
    val avgSecPerM = splits.lastOrNull()?.let { if (it.cumDistM > 0) it.cumSec / it.cumDistM else null }
    val marks = splits.filter { it.distM > 0 }.mapNotNull { s ->
        val at = points.firstOrNull { it.distM >= s.cumDistM } ?: return@mapNotNull null
        val pace = if (s.distM > 0) s.sec / s.distM else null
        val bucket = if (avgSecPerM != null && pace != null && avgSecPerM > 0) {
            when {
                pace < avgSecPerM * 0.97 -> 0
                pace > avgSecPerM * 1.03 -> 2
                else -> 1
            }
        } else 1
        GeoFeature<Geometry, JsonObject?>(
            Point(posOf(at)),
            buildJsonObject { put("bucket", bucket) },
        )
    }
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
        marks = FeatureCollection<Geometry, JsonObject?>(marks),
        start = FeatureCollection<Geometry, JsonObject?>(listOf(GeoFeature(Point(posOf(points.first())), buildJsonObject { }))),
        finish = FeatureCollection<Geometry, JsonObject?>(listOf(GeoFeature(Point(posOf(points.last())), buildJsonObject { }))),
        bounds = doubleArrayOf(minLon, minLat, maxLon, maxLat),
        center = Position(latitude = (minLat + maxLat) / 2, longitude = (minLon + maxLon) / 2),
        last = posOf(points.last()),
    )
}

/** Whether the route's bounds touch the region, so tiles exist under at least part of it. */
internal fun regionCovers(region: DoubleArray, route: DoubleArray): Boolean =
    route[0] <= region[2] && route[2] >= region[0] && route[1] <= region[3] && route[3] >= region[1]

private fun routeSummary(points: List<RunPoint>, splits: List<RunSplit>, unit: WeightUnit): String {
    val last = points.lastOrNull() ?: return "No route"
    val dist = distanceText(last.distM, unit)
    return "Route map, $dist ${distanceUnit(unit)}, ${splits.size} splits."
}

private fun routeTable(points: List<RunPoint>, splits: List<RunSplit>, unit: WeightUnit): List<Pair<String, String>> {
    val rows = mutableListOf<Pair<String, String>>()
    points.firstOrNull()?.let { rows.add("Start" to "${it.lat}, ${it.lon}") }
    splits.forEach { s ->
        val pace = if (s.distM > 0) s.sec / s.distM else null
        rows.add("Split ${s.index}" to (pace?.let { paceText(it, unit) + " / " + distanceUnit(unit) } ?: "—"))
    }
    points.lastOrNull()?.let { rows.add("Finish" to "${it.lat}, ${it.lon}") }
    return rows
}
