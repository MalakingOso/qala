package com.qala.app.run

import android.app.Activity
import android.content.ContextWrapper
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.qala.app.LocalAppContainer
import com.qala.app.LocalPush
import com.qala.app.Route
import com.qala.app.settings.SettingsSection
import com.qala.data.model.WeightUnit
import com.qala.design.QalaIcon
import com.qala.design.QalaIcons
import com.qala.design.QalaText
import com.qala.design.Wash
import kotlin.math.sin
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import org.maplibre.compose.camera.CameraAnimation
import org.maplibre.compose.camera.CameraMoveReason
import org.maplibre.compose.camera.CameraPosition
import org.maplibre.compose.camera.CameraUpdate
import org.maplibre.compose.expressions.dsl.const
import org.maplibre.compose.expressions.value.LineCap
import org.maplibre.compose.expressions.value.LineJoin
import org.maplibre.compose.layers.BackgroundLayer
import org.maplibre.compose.layers.CircleLayer
import org.maplibre.compose.layers.LineLayer
import org.maplibre.compose.map.MapState
import org.maplibre.compose.map.MapUiOptions
import org.maplibre.compose.map.MaplibreMap
import org.maplibre.compose.map.rememberMapState
import org.maplibre.compose.sources.GeoJsonData
import org.maplibre.compose.sources.rememberGeoJsonSource
import org.maplibre.compose.style.BaseStyle
import org.maplibre.compose.util.DpPadding
import org.maplibre.spatialk.geojson.Feature
import org.maplibre.spatialk.geojson.FeatureCollection
import org.maplibre.spatialk.geojson.Geometry
import org.maplibre.spatialk.geojson.LineString
import org.maplibre.spatialk.geojson.MultiLineString
import org.maplibre.spatialk.geojson.Point
import org.maplibre.spatialk.geojson.Position

/*
 * The outdoor run in progress: a tilted, heading-up map over the whole screen, as in turn-by-turn navigation. A cream card on top counts
 * down the interval, or the mile on a free run; a cream card at the bottom holds distance, pause and the figures. Finish and the pain exit
 * are only on the paused card. Dragging the map stops it following; Re-center picks it up again.
 */

/** Closer the surer the fix is, so a good one shows which side of the block the runner is on. */
private fun zoomFor(acc: Double?) = when {
    acc == null || acc > 15 -> 16.5
    acc > 8 -> 17.0
    else -> 17.5
}

private const val Pitch = 50.0
private val Downtown = Position(latitude = 42.2808, longitude = -83.7430)

/** The road lines of the bundled style: what the runner is drawn onto, and named after. */
private val Roads = listOf("minor_service", "minor", "major", "highway", "link", "other")
    .flatMap { listOf("roads_$it", "roads_bridges_$it") }.toSet()

@Composable
fun LiveMapRun(state: RunState.Active, unit: WeightUnit) {
    val container = LocalAppContainer.current
    val context = LocalContext.current
    val density = LocalDensity.current
    val track = container.runRecording.track.collectAsState().value
    val muted by container.runRecording.muted.collectAsState()
    val paused = state.run.paused
    val gym by container.settings.gym.collectAsState(initial = null)
    val runner = gym?.running?.let { rememberRunner(it.outfit, it.skin).value }
    val wasGait = remember { arrayOf(Gait.Stand) }
    val gait = gaitOf(paused, state.live?.step?.step?.kind, state.live?.current?.speedMps, wasGait[0]).also { wasGait[0] = it }
    DarkBarIcons()

    val last = track.lastOrNull()
    // Where each fix is drawn: on the street or path beside it when the GPS can't tell them apart. Distance and pace keep the raw fixes.
    val drawn = remember { HashMap<LatLon, Position>() }
    // The newest fix joins the line once it has been placed, so the map gets one new line per fix.
    var line by remember { mutableStateOf(track.dropLast(1).map(::positionOf)) }
    var at by remember { mutableStateOf<Position?>(last?.let(::positionOf)) }
    var street by remember { mutableStateOf<String?>(null) }
    val heading = remember(track) { headingOf(track) }
    // Looked for again with each fix, so a download that ends during the run is picked up. The one in use is kept while it still holds
    // the runner, so two that overlap don't swap back and forth.
    val kept = remember { arrayOfNulls<MapRegion>(1) }
    val region = remember(track, MapSetup.version) {
        last?.let { fix -> kept[0]?.takeIf { it.file.exists() && it.holds(fix.lat, fix.lon, 0.005) } ?: MapSetup.covering(context, fix.lat, fix.lon) }.also { kept[0] = it }
    }
    LaunchedEffect(last) { last?.let { container.scope.launch { MapSetup.ensure(context.applicationContext, it.lat, it.lon) } } }
    val archive = region?.file
    val styled = archive != null
    val style = remember(archive) { if (archive != null) MapSetup.baseStyle(context, archive) else BaseStyle.Empty }

    val map = rememberMapState(baseStyle = style, initialCameraPosition = CameraPosition(center = at ?: Downtown, zoom = zoomFor(last?.acc), pitch = Pitch)) {
        if (!styled) BackgroundLayer(id = "plain", color = const(Ground))
        if (line.size >= 2) {
            val route = rememberGeoJsonSource(featureOf(LineString(line)))
            LineLayer(id = "run-casing", source = route, color = const(Color(0xFF9A3412)), width = const(11.dp), cap = const(LineCap.Round), join = const(LineJoin.Round))
            LineLayer(id = "run", source = route, color = const(Wash.Ember), width = const(6.dp), cap = const(LineCap.Round), join = const(LineJoin.Round))
            val start = rememberGeoJsonSource(featureOf(Point(line[0])))
            CircleLayer(id = "run-start", source = start, color = const(Walking), radius = const(7.dp), strokeColor = const(Cream), strokeWidth = const(3.dp))
        }
    }

    LaunchedEffect(last, styled) {
        val fix = last ?: return@LaunchedEffect
        val raw = positionOf(fix)
        val view = map.viewport
        val p = view?.screenLocationFromPosition(raw)
        val reach = fix.acc.coerceIn(8.0, 20.0)
        var snap: Snap? = null
        if (styled && p != null && fix.acc <= 25) {
            val r = (reach / view.metersPerDpAtCenter).dp
            val roads = map.queryRenderedFeatures(DpRect(p.x - r, p.y - r, p.x + r, p.y + r), Roads)
                .flatMap { road ->
                    val name = road.properties?.get("name")?.jsonPrimitive?.contentOrNull
                    when (val g = road.geometry) {
                        is LineString -> listOf(name to g.coordinates)
                        is MultiLineString -> g.coordinates.map { name to it }
                        else -> emptyList()
                    }
                }
            snap = nearestRoad(raw, heading, reach, roads)
        }
        val placed = snap?.at ?: raw
        drawn[fix] = placed
        line = track.map { drawn[it] ?: positionOf(it) }
        at = placed
        street = snap?.name
    }

    var following by remember { mutableStateOf(true) }
    LaunchedEffect(map) { snapshotFlow { map.cameraMoveReason }.collect { if (it == CameraMoveReason.Gesture) following = false } }

    BoxWithConstraints(Modifier.fillMaxSize().background(Ground)) {
        // The runner sits below the middle while running, and above the taller card while paused.
        var cardHeight by remember { mutableStateOf(0.dp) }
        // Never so low that the street label under it reaches the bottom card.
        val puckY = (maxHeight * (if (paused) 0.38f else 0.6f)).coerceAtMost(maxHeight - cardHeight - 74.dp)
        val top = (puckY * 2 - maxHeight + cardHeight).coerceAtLeast(0.dp)
        val zoom = zoomFor(last?.acc)
        LaunchedEffect(map, at, zoom, following, top, cardHeight) {
            val center = at ?: return@LaunchedEffect
            if (following) {
                map.animateCamera(
                    CameraUpdate(center = center, zoom = zoom, bearing = heading, pitch = Pitch, padding = DpPadding(left = 0.dp, top = top, right = 0.dp, bottom = cardHeight)),
                    CameraAnimation.Ease { duration = 900.milliseconds },
                )
            }
        }

        MaplibreMap(Modifier.matchParentSize(), state = map, uiOptions = MapUiOptions.Standard, overlay = {})
        if (paused) Box(Modifier.matchParentSize().background(Color(0x38432814)))

        Puck(map, at, heading, street, runner, gait, following)

        Column(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 10.dp, end = 10.dp, top = 10.dp)) {
            if (paused) {
                Row(
                    Modifier.align(Alignment.CenterHorizontally).card(RoundedCornerShape(22.dp)).heightIn(min = 44.dp).padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    QalaIcon(QalaIcons.Pause, null, size = 18.dp, tint = Deep)
                    QalaText("Paused", style = body(16, FontWeight.Bold), color = Ink)
                }
            } else {
                Banner(state, unit)
                Column(Modifier.align(Alignment.End).padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SideButton(if (muted) QalaIcons.VolumeX else QalaIcons.Volume2, if (muted) "Unmute cues" else "Mute cues") {
                        container.runRecording.muted.value = !muted
                    }
                    SideButton(QalaIcons.LocateFixed, "Re-center") { following = true }
                }
            }
        }

        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().onSizeChanged { cardHeight = with(density) { it.height.toDp() } }.navigationBarsPadding().padding(start = 10.dp, end = 10.dp, bottom = 10.dp)) {
            val percent = MapSetup.downloading
            val missing = last != null && !styled && percent == null
            val note = when {
                at == null -> "Waiting for GPS"
                styled -> null
                percent != null -> "Downloading the map… $percent%"
                else -> "No map for here. Get it in Settings, Running."
            }
            val push = LocalPush.current
            val toSettings = if (missing) Modifier.clickable(role = Role.Button, onClickLabel = "Open Running settings") { push(Route.SettingsPage(SettingsSection.Running.name)) } else Modifier
            note?.let { QalaText(it, Modifier.align(Alignment.CenterHorizontally).padding(bottom = 6.dp).then(toSettings).card(RoundedCornerShape(14.dp)).padding(horizontal = 12.dp, vertical = 4.dp), body(12, FontWeight.Bold), Ink) }
            BottomCard(state, unit)
        }
    }
}

/**
 * The puck and the street under it, drawn where the newest fix lands on the screen. On its own so that only this follows the viewport,
 * which changes on every frame the camera moves.
 */
@Composable
private fun Puck(map: MapState, at: Position?, heading: Double?, street: String?, runner: RunnerSprites?, gait: Gait, following: Boolean) {
    val viewport = map.viewport ?: return
    val p = at?.let { viewport.screenLocationFromPosition(it) } ?: return
    val turn = ((heading ?: 0.0) - viewport.cameraPosition.bearing).toFloat()
    Box(
        Modifier.offset(p.x - 37.dp, p.y - 37.dp).size(74.dp).background(Deep.copy(alpha = 0.2f), CircleShape).semantics { contentDescription = "You" },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(56.dp).shadow(4.dp, CircleShape).background(Cream, CircleShape), contentAlignment = Alignment.Center) {
            // The map turns to face the way you go, so the runner only looks left on a dragged map that has you heading left.
            runner?.let { RunnerFigure(it, gait, Modifier.size(width = 40.dp, height = 46.dp), mirrored = !following && sin(Math.toRadians(turn.toDouble())) < -0.25) }
        }
        if (heading != null) {
            Canvas(Modifier.matchParentSize().rotate(turn)) {
                val tick = Path().apply {
                    moveTo(center.x, center.y - 36.dp.toPx())
                    lineTo(center.x + 6.dp.toPx(), center.y - 27.dp.toPx())
                    lineTo(center.x - 6.dp.toPx(), center.y - 27.dp.toPx())
                    close()
                }
                drawPath(tick, Deep)
            }
        }
    }
    street?.let {
        Box(Modifier.offset(p.x - 100.dp, p.y + 42.dp).size(width = 200.dp, height = 28.dp), contentAlignment = Alignment.TopCenter) {
            QalaText(it, Modifier.card(RoundedCornerShape(14.dp)).padding(horizontal = 12.dp, vertical = 4.dp), body(12, FontWeight.Bold), Ink, maxLines = 1)
        }
    }
}

@Composable
private fun SideButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).card(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { QalaIcon(icon, null, size = 22.dp, tint = Ink) }
}

/** The light map wants dark system bar icons; the rest of the app is dark and wants light ones back. */
@Composable
private fun DarkBarIcons() {
    val view = LocalView.current
    DisposableEffect(view) {
        var context = view.context
        while (context is ContextWrapper && context !is Activity) context = context.baseContext
        val bars = (context as? Activity)?.let { WindowCompat.getInsetsController(it.window, view) }
        fun dark(on: Boolean) = bars?.run {
            isAppearanceLightStatusBars = on
            isAppearanceLightNavigationBars = on
        }
        dark(true)
        onDispose { dark(false) }
    }
}

private fun positionOf(fix: LatLon) = Position(latitude = fix.lat, longitude = fix.lon)

private fun featureOf(geometry: Geometry) =
    GeoJsonData.Features(FeatureCollection<Geometry, JsonObject?>(listOf(Feature(geometry, buildJsonObject { }))))
