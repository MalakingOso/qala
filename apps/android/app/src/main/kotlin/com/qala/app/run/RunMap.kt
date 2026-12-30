package com.qala.app.run

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.qala.app.LocalPush
import com.qala.app.Route
import com.qala.app.charts.ChartCard
import com.qala.app.charts.ChartSurface
import com.qala.app.settings.SettingsSection
import com.qala.app.today.distanceUnit
import com.qala.data.core.RunPoint
import com.qala.data.core.RunSplit
import com.qala.data.model.WeightUnit
import com.qala.design.LinkButton
import com.qala.design.QalaText
import com.qala.design.QalaType
import com.qala.design.Wash
import org.maplibre.compose.camera.CameraFit
import org.maplibre.compose.camera.CameraPosition
import org.maplibre.compose.expressions.dsl.Feature
import org.maplibre.compose.expressions.dsl.case
import org.maplibre.compose.expressions.dsl.const
import org.maplibre.compose.expressions.dsl.switch
import org.maplibre.compose.expressions.value.LineCap
import org.maplibre.compose.expressions.value.LineJoin
import org.maplibre.compose.layers.BackgroundLayer
import org.maplibre.compose.layers.CircleLayer
import org.maplibre.compose.layers.LineLayer
import org.maplibre.compose.map.MapUiOptions
import org.maplibre.compose.map.MaplibreMap
import org.maplibre.compose.map.rememberMapState
import org.maplibre.compose.sources.GeoJsonData
import org.maplibre.compose.sources.rememberGeoJsonSource
import org.maplibre.compose.style.BaseStyle
import org.maplibre.compose.util.DpPadding
import org.maplibre.spatialk.geojson.BoundingBox
import org.maplibre.spatialk.geojson.Position

/**
 * The route map: the run's line over the downloaded region, or over a plain background when the
 * region is missing or the route falls outside it. The line breaks at `gap` points, start and
 * finish get their own dots, and one circle per split is coloured by its pace against the run's
 * average. Gestures are off: the camera fits the route. The run in progress has its own map ([LiveMapRun]).
 *
 * Hidden by the callers for indoor runs and runs under 2 points.
 */
@Composable
fun RunMap(
    points: List<RunPoint>,
    splits: List<RunSplit>,
    unit: WeightUnit,
    modifier: Modifier = Modifier,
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
    val initial = remember(geometry) {
        CameraPosition(center = geometry?.center ?: Position(latitude = 42.2808, longitude = -83.7430), zoom = 12.0)
    }
    val state = rememberMapState(baseStyle = style, initialCameraPosition = initial) {
        if (!styled) BackgroundLayer(id = "plain", color = const(PlainGround))
        if (geometry != null) {
            val route = rememberGeoJsonSource(GeoJsonData.Features(geometry.lines))
            LineLayer(
                id = "route",
                source = route,
                color = const(Wash.ChartEmber),
                width = const(4.dp),
                cap = const(LineCap.Round),
                join = const(LineJoin.Round),
            )
            val marks = rememberGeoJsonSource(GeoJsonData.Features(geometry.marks))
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
            val starts = rememberGeoJsonSource(GeoJsonData.Features(geometry.start))
            CircleLayer(
                id = "start",
                source = starts,
                color = const(Wash.Teal),
                radius = const(7.dp),
                strokeColor = const(PaceRing),
                strokeWidth = const(2.dp),
            )
            val ends = rememberGeoJsonSource(GeoJsonData.Features(geometry.finish))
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
    LaunchedEffect(state, geometry) {
        val g = geometry ?: return@LaunchedEffect
        state.cameraForBounds(
            BoundingBox(g.bounds[0], g.bounds[1], g.bounds[2], g.bounds[3]),
            CameraFit(fitPadding = MapPad),
        )?.let { state.setCameraPosition(it) }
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
                Box(Modifier.fillMaxWidth().height(MapHeight)) {
                    MaplibreMap(
                        modifier = Modifier.matchParentSize(),
                        state = state,
                        uiOptions = MapUiOptions.None,
                        overlay = {},
                    )
                    // Gestures are off, so the native view has nothing to do with touches. This sibling takes
                    // the stream first, so a drag that starts on the map scrolls the page.
                    Box(Modifier.matchParentSize().pointerInput(Unit) {})
                }
            }
        }
        QalaText(
            "© OpenStreetMap contributors · Protomaps",
            Modifier.padding(top = 6.dp),
            QalaType.hint,
            Wash.Text2,          // on the wash, where the sheet's inks are dark on dark
        )
        if (!styled) {
            val push = LocalPush.current
            LinkButton(
                if (!archive.exists()) "Map not downloaded. Get it in Settings, Running."
                else "Outside the downloaded map. See Settings, Running.",
                onClick = { push(Route.SettingsPage(SettingsSection.Running.name)) },
                color = Wash.Text,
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
