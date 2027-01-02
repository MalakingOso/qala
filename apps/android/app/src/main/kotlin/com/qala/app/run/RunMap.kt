package com.qala.app.run

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.qala.app.LocalAppContainer
import com.qala.app.LocalPush
import com.qala.app.Route
import com.qala.app.distanceUnit
import com.qala.app.settings.SettingsSection
import com.qala.app.unitMeters
import com.qala.data.core.RunPoint
import com.qala.data.core.RunSplit
import com.qala.data.model.WeightUnit
import com.qala.design.Kit
import com.qala.design.KitLink
import com.qala.design.KitType
import com.qala.design.Qala
import com.qala.design.QalaText
import kotlinx.coroutines.launch
import org.maplibre.compose.camera.CameraFit
import org.maplibre.compose.camera.CameraPosition
import org.maplibre.compose.expressions.dsl.const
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
 * The route map (`.q-still`): the run's line over the downloaded region, or over plain land when the region is missing or the route
 * falls outside it, with the start and a numbered mark at each mile (or kilometre). The line breaks at `gap` points. Gestures are
 * off: the camera fits the route. The run in progress has its own map ([LiveMapRun]).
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
    val geometry = remember(points, splits, unit) { routeGeometry(points, splits, unitMeters(unit)) }
    val container = LocalAppContainer.current
    // The region holding the middle of the route, else any that touches it.
    val archive = remember(geometry, MapSetup.version) {
        geometry?.let { g ->
            MapSetup.covering(context, g.center.latitude, g.center.longitude)
                ?: MapSetup.regions(context).firstOrNull { regionCovers(it.bbox, g.bounds) }
        }?.file
    }
    LaunchedEffect(geometry) {
        geometry?.center?.let { container.scope.launch { MapSetup.ensure(context.applicationContext, it.latitude, it.longitude) } }
    }
    val styled = archive != null
    val style = remember(archive) { if (archive != null) MapSetup.baseStyle(context, archive) else BaseStyle.Empty }
    val initial = remember(geometry) {
        CameraPosition(center = geometry?.center ?: Position(latitude = 42.2808, longitude = -83.7430), zoom = 12.0)
    }
    val state = rememberMapState(baseStyle = style, initialCameraPosition = initial) {
        if (!styled) BackgroundLayer(id = "plain", color = const(Ground))
        if (geometry != null) {
            val route = rememberGeoJsonSource(GeoJsonData.Features(geometry.lines))
            LineLayer(id = "route-casing", source = route, color = const(Kit.Card), width = const(8.dp), cap = const(LineCap.Round), join = const(LineJoin.Round))
            LineLayer(id = "route", source = route, color = const(Kit.Red), width = const(4.5.dp), cap = const(LineCap.Round), join = const(LineJoin.Round))
            val starts = rememberGeoJsonSource(GeoJsonData.Features(geometry.start))
            CircleLayer(id = "start", source = starts, color = const(Walking), radius = const(7.dp), strokeColor = const(MarkFill), strokeWidth = const(2.dp))
        }
    }
    LaunchedEffect(state, geometry) {
        val g = geometry ?: return@LaunchedEffect
        state.cameraForBounds(
            BoundingBox(g.bounds[0], g.bounds[1], g.bounds[2], g.bounds[3]),
            CameraFit(fitPadding = MapPad),
        )?.let { state.setCameraPosition(it) }
    }
    Column(modifier) {
        if (geometry != null) {
            val said = routeSummary(points, splits, unit)
            Box(Modifier.fillMaxWidth().height(MapHeight).shadow(8.dp, RectangleShape).clipToBounds().semantics { contentDescription = said }) {
                MaplibreMap(
                    modifier = Modifier.matchParentSize(),
                    state = state,
                    uiOptions = MapUiOptions.None,
                    overlay = {},
                )
                // Gestures are off, so the native view has nothing to do with touches. This sibling takes
                // the stream first, so a drag that starts on the map scrolls the page.
                Box(Modifier.matchParentSize().pointerInput(Unit) {})
                state.viewport?.let { view ->
                    geometry.miles.forEachIndexed { i, at ->
                        view.screenLocationFromPosition(at)?.let { p ->
                            Box(
                                Modifier.offset(p.x - 13.dp, p.y - 13.dp).size(26.dp).background(MarkFill, CircleShape).border(3.dp, Kit.Card, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) { QalaText("${i + 1}", style = KitType.mono(15f, FontWeight.Bold, 1.2f), color = Kit.Card, maxLines = 1) }
                        }
                    }
                }
            }
        }
        if (!styled) {
            val push = LocalPush.current
            KitLink(
                MapSetup.downloading?.let { "Downloading the map… $it%" } ?: "No map for this location. Download it in settings",
                onClick = { push(Route.SettingsPage(SettingsSection.Running.name)) },
                Modifier.padding(top = 8.dp),
                go = true,
            )
        }
    }
}

/**
 * Where you are before a run: the downloaded map round the newest fix with a dot on you, and [waiting] on plain land until there is a
 * fix. Gestures are off. A place with no map yet says so, and a tap asks for the download again.
 */
@Composable
internal fun HereMap(here: Position?, waiting: String, onWaiting: (() -> Unit)?, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val container = LocalAppContainer.current
    val archive = remember(here, MapSetup.version) { here?.let { MapSetup.covering(context, it.latitude, it.longitude) }?.file }
    val shape = RoundedCornerShape(16.dp)
    val box = modifier.clip(shape).background(Ground).border(2.dp, Qala.colors.fg, shape)
    if (here == null || archive == null) {
        val percent = MapSetup.downloading
        val said = when {
            here == null -> waiting
            percent != null -> "Downloading the map… $percent%"
            else -> "No map here yet. Tap to download"
        }
        val tap = when {
            here == null -> onWaiting
            percent != null -> null
            else -> ({ container.scope.launch { MapSetup.ensure(context.applicationContext, here.latitude, here.longitude, retry = true) }; Unit })
        }
        Box(box.then(if (tap != null) Modifier.clickable(role = Role.Button, onClick = tap) else Modifier).padding(12.dp), contentAlignment = Alignment.Center) {
            QalaText(said, style = KitType.ui(13f, FontWeight.Bold), color = Kit.Card, textAlign = TextAlign.Center)
        }
        return
    }
    val style = remember(archive) { MapSetup.baseStyle(context, archive) }
    val state = rememberMapState(baseStyle = style, initialCameraPosition = CameraPosition(center = here, zoom = HereZoom)) {}
    LaunchedEffect(state, here) { state.setCameraPosition(CameraPosition(center = here, zoom = HereZoom)) }
    Box(box.semantics { contentDescription = "Map of where you are" }, contentAlignment = Alignment.Center) {
        MaplibreMap(modifier = Modifier.matchParentSize(), state = state, uiOptions = MapUiOptions.None, overlay = {})
        // As on the route map: this takes the touches first, so a drag that starts on the map scrolls the page.
        Box(Modifier.matchParentSize().pointerInput(Unit) {})
        // The camera is on you, so the middle of the box is where you are.
        Box(Modifier.size(34.dp).background(Kit.Red.copy(alpha = 0.3f), CircleShape), contentAlignment = Alignment.Center) {
            Box(Modifier.size(16.dp).background(Kit.Red, CircleShape).border(3.dp, MarkFill, CircleShape))
        }
    }
}

private const val HereZoom = 15.0

/** The map's fixed height in a summary: the route reads at a glance, the figures stay above it. */
private val MapHeight: Dp = 190.dp

/** The cream of the start's ring and the mile marks. */
private val MarkFill = Color(0xFFEFE7D6)

private val MapPad = DpPadding(left = 28.dp, top = 28.dp, right = 28.dp, bottom = 28.dp)

private fun routeSummary(points: List<RunPoint>, splits: List<RunSplit>, unit: WeightUnit): String {
    val last = points.lastOrNull() ?: return "No route"
    val dist = distanceText(last.distM, unit)
    return "Route map, $dist ${distanceUnit(unit)}, ${splits.size} splits."
}
