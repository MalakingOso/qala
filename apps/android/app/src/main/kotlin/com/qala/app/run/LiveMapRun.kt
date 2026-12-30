package com.qala.app.run

import com.qala.app.settings.SettingsSection
import com.qala.app.Route
import com.qala.app.LocalPush
import android.app.Activity
import android.content.ContextWrapper
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.qala.app.LocalAppContainer
import com.qala.app.today.distanceUnit
import com.qala.data.core.RunStepKind
import com.qala.data.core.RunWorkoutStep
import com.qala.data.model.WeightUnit
import com.qala.design.LocalTitleFamily
import com.qala.design.QalaIcon
import com.qala.design.QalaIcons
import com.qala.design.QalaText
import com.qala.design.QalaType
import com.qala.design.Wash
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.time.Duration.Companion.milliseconds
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

private val Cream = Color(0xFFFFFBF4)
private val Ink = Color(0xFF1B0E05)
private val Muted = Color(0xFF6B5544)
private val Tan = Color(0xFFEADCC4)
private val Deep = Color(0xFFC2410C)
private val Walking = Color(0xFF0F766E)
private val Ground = Color(0xFFF4ECDF)

private const val MileM = 1609.344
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
    val track by container.runRecording.track.collectAsState()
    val muted by container.runRecording.muted.collectAsState()
    val paused = state.run.paused
    val gym by container.settings.gym.collectAsState(initial = null)
    val runner = gym?.running?.let { rememberRunner(it.outfit, it.skin).value }
    val wasGait = remember { arrayOf(Gait.Stand) }
    val gait = gaitOf(paused, state.live?.step?.step?.kind, state.live?.current?.speedMps, wasGait[0]).also { wasGait[0] = it }
    DarkBarIcons()

    val last = track.lastOrNull()
    // Where each fix is drawn: on the street or path beside it when the GPS can't tell them apart. Distance and pace keep the raw fixes.
    val drawn = remember { mutableStateMapOf<LatLon, Position>() }
    var at by remember { mutableStateOf<Position?>(last?.let(::positionOf)) }
    var street by remember { mutableStateOf<String?>(null) }
    val heading = remember(track) { headingOf(track) }
    val archive = remember { MapSetup.regionFile(context) }
    val inRegion = last == null || regionCovers(MapSetup.REGION_BBOX, doubleArrayOf(last.lon, last.lat, last.lon, last.lat))
    val styled = archive.exists() && inRegion
    val style = remember(styled) { if (styled) MapSetup.baseStyle(context, archive) else BaseStyle.Empty }

    val map = rememberMapState(baseStyle = style, initialCameraPosition = CameraPosition(center = at ?: Downtown, zoom = zoomFor(last?.acc), pitch = Pitch)) {
        if (!styled) BackgroundLayer(id = "plain", color = const(Ground))
        // The newest fix joins the line once it has been placed.
        val points = (if (last in drawn) track else track.dropLast(1)).map { drawn[it] ?: positionOf(it) }
        if (points.size >= 2) {
            val line = rememberGeoJsonSource(
                GeoJsonData.Features(
                    FeatureCollection<Geometry, JsonObject?>(
                        listOf(Feature(LineString(points), buildJsonObject { })),
                    ),
                ),
            )
            LineLayer(id = "run-casing", source = line, color = const(Color(0xFF9A3412)), width = const(11.dp), cap = const(LineCap.Round), join = const(LineJoin.Round))
            LineLayer(id = "run", source = line, color = const(Wash.Ember), width = const(6.dp), cap = const(LineCap.Round), join = const(LineJoin.Round))
            val start = rememberGeoJsonSource(
                GeoJsonData.Features(
                    FeatureCollection<Geometry, JsonObject?>(
                        listOf(Feature(Point(points[0]), buildJsonObject { })),
                    ),
                ),
            )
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

        // The puck and the street under it, drawn where the newest fix lands on the screen.
        val viewport = map.viewport
        val p = at?.let { viewport?.screenLocationFromPosition(it) }
        if (viewport != null && p != null) {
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
            val note = when {
                !archive.exists() -> "Map not downloaded. Get it in Settings, Running."
                !inRegion -> "Outside the downloaded map. See Settings, Running."
                at == null -> "Waiting for GPS"
                else -> null
            }
            val push = LocalPush.current
            val toSettings = if (!archive.exists() || !inRegion) Modifier.clickable(role = Role.Button, onClickLabel = "Open Running settings") { push(Route.SettingsPage(SettingsSection.Running.name)) } else Modifier
            note?.let { QalaText(it, Modifier.align(Alignment.CenterHorizontally).padding(bottom = 6.dp).then(toSettings).card(RoundedCornerShape(14.dp)).padding(horizontal = 12.dp, vertical = 4.dp), body(12, FontWeight.Bold), Ink) }
            QalaText("© OpenStreetMap · Protomaps", Modifier.padding(start = 8.dp, bottom = 3.dp), body(9, FontWeight.Normal), Muted)
            BottomCard(state, unit)
        }
    }
}

@Composable
private fun ColumnScope.Banner(state: RunState.Active, unit: WeightUnit) {
    val container = LocalAppContainer.current
    val lastSplit by container.runRecording.lastSplitSec.collectAsState()
    val live = state.live
    val steps = state.run.opts?.workout?.steps.orEmpty()
    // A single step is a plain run with a target: the mile is the better countdown there.
    val step = live?.step?.takeIf { steps.size > 1 }

    if (step != null) {
        val index = step.step.index
        val kind = step.step.kind
        val same = steps.count { it.kind == kind }
        val name = stepLabel(kind, step.step.intensity)
        BannerCard(
            icon = if (kind == RunStepKind.Work) QalaIcons.SportShoe else QalaIcons.Footprints,
            figure = step.remaining.sec?.let(::elapsedText) ?: step.remaining.distM?.let { "${distanceText(it, unit)} ${distanceUnit(unit)}" } ?: "Open",
            label = if (same > 1) "$name · ${steps.take(index + 1).count { it.kind == kind }} of $same" else name,
        ) {
            Row(
                Modifier.fillMaxWidth().semantics { contentDescription = "Step ${index + 1} of ${steps.size}" },
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                steps.forEachIndexed { i, s ->
                    val color = if (i < index) Deep else if (i == index) Wash.Ember else Tan
                    Box(Modifier.weight(weightOf(s)).height(7.dp).background(color, CircleShape))
                }
            }
        }
        val next = steps.getOrNull(index + 1)
        Strip {
            next?.let { Box(Modifier.size(10.dp).background(if (it.kind == RunStepKind.Walk) Walking else Deep, CircleShape)) }
            QalaText(next?.let { "Then ${stepLabel(it.kind, it.intensity).lowercase()} ${amountText(it, unit)}".trim() } ?: "Last step", style = body(15, FontWeight.Bold), color = Ink, maxLines = 1)
            Row(
                Modifier.heightIn(min = 44.dp).clickable(role = Role.Button) { container.runRecording.advance() }.padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                QalaText("Next step", style = body(15, FontWeight.Bold), color = Deep, maxLines = 1)
                QalaIcon(QalaIcons.SkipForward, null, size = 16.dp, tint = Deep)
            }
        }
    } else {
        val unitM = if (unit == WeightUnit.Kg) 1000.0 else MileM
        // From the distance as the card shows it, so the two always add up.
        val done = ((live?.distM ?: 0.0) / unitM * 100).roundToInt() / 100.0
        val whole = done.toInt()
        val word = if (unit == WeightUnit.Kg) "km" else "mile"
        val part = (done - whole).toFloat()
        BannerCard(
            icon = QalaIcons.Flag,
            figure = "%.2f %s".format(java.util.Locale.US, 1 - part, distanceUnit(unit)),
            label = "to $word ${whole + 1}",
        ) {
            Box(Modifier.fillMaxWidth().height(7.dp).background(Tan, CircleShape)) {
                if (part > 0.02f) Box(Modifier.fillMaxWidth(part).height(7.dp).background(Deep, CircleShape))
            }
        }
        val note = if (live?.workoutComplete == true) "Intervals done. Pause to finish." else lastSplit?.takeIf { whole >= 1 }?.let { "${word.replaceFirstChar(Char::uppercase)} $whole took ${elapsedText(it)}" }
        note?.let { Strip { QalaText(it, Modifier.padding(vertical = 10.dp, horizontal = 2.dp), body(15, FontWeight.Bold), Ink) } }
    }
}

@Composable
private fun BannerCard(icon: ImageVector, figure: String, label: String, bar: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().card(RoundedCornerShape(22.dp, 22.dp, 22.dp, 0.dp)).padding(horizontal = 16.dp, vertical = 14.dp).semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(64.dp).background(Wash.Ember, RoundedCornerShape(18.dp)), contentAlignment = Alignment.Center) {
                QalaIcon(icon, null, size = 38.dp, tint = Ink)
            }
            Column {
                QalaText(figure, style = figure(52), color = Ink, maxLines = 1)
                QalaText(label, style = body(16, FontWeight.Bold), color = Muted, maxLines = 1)
            }
        }
        bar()
    }
}

/** The tab hanging under the banner's lower left corner. */
@Composable
private fun Strip(content: @Composable () -> Unit) {
    Row(
        Modifier.shadow(6.dp, RoundedCornerShape(0.dp, 0.dp, 14.dp, 14.dp)).background(Tan).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

@Composable
private fun BottomCard(state: RunState.Active, unit: WeightUnit) {
    val recording = LocalAppContainer.current.runRecording
    val live = state.live
    val paused = state.run.paused
    Column(
        Modifier.fillMaxWidth().card(RoundedCornerShape(26.dp)).padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                QalaText(distanceText(live?.distM ?: 0.0, unit), Modifier.alignByBaseline(), figure(76), Ink, maxLines = 1)
                QalaText(distanceUnit(unit), Modifier.alignByBaseline(), body(17, FontWeight.Normal), Muted)
            }
            if (!paused) {
                Box(
                    Modifier.size(76.dp).clip(CircleShape).background(Wash.Ember).clickable(role = Role.Button) { recording.pause() }.semantics { contentDescription = "Pause" },
                    contentAlignment = Alignment.Center,
                ) { QalaIcon(QalaIcons.Pause, null, size = 34.dp, tint = Ink) }
            }
        }
        // A walk-run goes by the talk test, so it is given no pace to chase.
        val figures = listOfNotNull(
            "time" to elapsedText(live?.elapsedSec ?: 0.0),
            ("pace now" to paceText(live?.current?.paceSecPerM, unit)).takeUnless { state.run.isWalkRun },
            ("average" to paceText(live?.avg?.paceSecPerM, unit)).takeUnless { state.run.isWalkRun },
            state.hr?.let { "heart rate" to it.toString() },
        )
        Row(Modifier.fillMaxWidth()) {
            figures.forEach { (label, value) ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    QalaText(value, style = figure(28), color = Ink, maxLines = 1)
                    QalaText(label, style = body(12, FontWeight.Normal), color = Muted, maxLines = 1)
                }
            }
        }
        if (paused) {
            Wide("Resume", Wash.Ember, null, QalaIcons.Play) { recording.resume() }
            Wide("Finish run", Color.Transparent, BorderStroke(2.dp, Ink), null) { recording.finish() }
            QalaText(
                "Stop, something hurts",
                Modifier.fillMaxWidth().clickable(role = Role.Button) { recording.finishWithPain() }.padding(vertical = 12.dp),
                body(14, FontWeight.Normal).copy(textDecoration = TextDecoration.Underline),
                Muted,
                TextAlign.Center,
            )
        }
    }
}

@Composable
private fun Wide(text: String, fill: Color, border: BorderStroke?, icon: ImageVector?, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(shape).background(fill).then(if (border != null) Modifier.border(border, shape) else Modifier).clickable(role = Role.Button, onClick = onClick),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon?.let { QalaIcon(it, null, size = 20.dp, tint = Ink) }
        QalaText(text, style = body(17, FontWeight.Bold), color = Ink)
    }
}

@Composable
private fun SideButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).card(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { QalaIcon(icon, null, size = 22.dp, tint = Ink) }
}

private fun Modifier.card(shape: Shape) = shadow(8.dp, shape).background(Cream, shape).clip(shape)

@Composable
private fun figure(size: Int): TextStyle =
    QalaType.ticking.copy(fontFamily = LocalTitleFamily.current, fontSize = size.sp, lineHeight = (size * 1.1f).sp)

@Composable
private fun body(size: Int, weight: FontWeight): TextStyle = QalaType.body.copy(fontSize = size.sp, lineHeight = (size * 1.3f).sp, fontWeight = weight)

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

/** A step's share of the bar, in seconds; a distance step counts at an easy 2.7 m/s. */
private fun weightOf(step: RunWorkoutStep): Float = (step.seconds ?: step.distanceM?.div(2.7) ?: 60.0).toFloat().coerceAtLeast(1f)

private fun amountText(step: RunWorkoutStep, unit: WeightUnit): String =
    step.seconds?.let(::elapsedText) ?: step.distanceM?.let { "${distanceText(it, unit)} ${distanceUnit(unit)}" }.orEmpty()
