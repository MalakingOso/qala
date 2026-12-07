package com.qala.app.run

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.qala.app.LocalAppContainer
import com.qala.app.charts.ChartCard
import com.qala.app.charts.ChartSurface
import com.qala.app.charts.RunSeries
import com.qala.app.today.distanceUnit
import com.qala.app.today.effortText
import com.qala.data.core.ProcessedRun
import com.qala.data.core.RunEvent
import com.qala.data.core.RunLive
import com.qala.data.core.RunPoint
import com.qala.data.core.RunLiveStep
import com.qala.data.core.RunPlanOutcome
import com.qala.data.core.RunStepIntensity
import com.qala.data.core.RunStepKind
import com.qala.data.core.RunWorkoutStep
import com.qala.data.engine.EngineSnapshot
import com.qala.data.model.GymSettings
import com.qala.data.model.SkipReason
import com.qala.data.model.WeightUnit
import com.qala.design.ChoiceChip
import com.qala.design.GroupLabel
import com.qala.design.GroupRow
import com.qala.design.LinkButton
import com.qala.design.LocalBarClearance
import com.qala.design.LocalTitleFamily
import com.qala.design.PinnedBar
import com.qala.design.PrimaryButton
import com.qala.design.Qala
import com.qala.design.QalaIcon
import com.qala.design.QalaIcons
import com.qala.design.QalaSwitch
import com.qala.design.QalaText
import com.qala.design.QalaTextField
import com.qala.design.QalaTokens
import com.qala.design.QalaType
import com.qala.design.ScalePicker
import com.qala.design.ScreenHead
import com.qala.design.SecondaryButton
import com.qala.design.Wash
import com.qala.design.WashCard
import com.qala.design.WashPage
import com.qala.design.WashScrim
import com.qala.design.beamerSurface
import kotlinx.coroutines.launch

/*
 * Run (DESIGN 7.14): Start, Live and Summary over the run state in [RunRecording], all on the wash (DECISIONS S51). Start shows the
 * planned run, the GPS, the cues switch and asks for what the run needs, with Start run in a bar at the bottom; Live draws miles
 * largest with time and pace straight on the wash, a square ember pause and Finish run in the bar; Summary draws six figures and the
 * run's charts on the wash, then the splits and the effort pick on cards, then Save. Live outdoors swipes to a Map page. No
 * rTSS, climb or "for tomorrow", and the guided run is not built (DECISIONS S40).
 */

private const val MileM = 1609.344

/**
 * Which of the three screens, from the run state. [onBack] leaves the route (a saved or discarded run goes back to where it started).
 * Each screen has its own scroll state, so a Live that was scrolled does not hand the Summary an offset.
 */
@Composable
fun RunRoute(snapshot: EngineSnapshot, onBack: () -> Unit) {
    val container = LocalAppContainer.current
    val state by container.runRecording.state.collectAsState()
    val gym by container.settings.gym.collectAsState(initial = GymSettings())
    when (val s = state) {
        RunState.Idle -> StartRun(snapshot, gym, onBack)
        is RunState.Active -> LiveRun(s, snapshot.unit)
        is RunState.Finished -> RunSummary(s, snapshot.unit, onBack)
    }
}

// ---- Start ----

@Composable
private fun StartRun(snapshot: EngineSnapshot, gym: GymSettings, onBack: () -> Unit) {
    val context = LocalContext.current
    val container = LocalAppContainer.current
    val c = Qala.colors
    val unit = snapshot.unit
    // A planned run names the screen only when it is today's: a run started on another day is just a run.
    val next = snapshot.nextRun?.takeIf { it.date == snapshot.date }?.plan
    var freeRun by rememberSaveable { mutableStateOf(false) }
    var indoor by rememberSaveable { mutableStateOf(false) }
    val activePlan = if (freeRun) null else next
    val title = activePlan?.let {
        if (it.isWalkRun && it.targetSec != null) "${it.label} · ${(it.targetSec!! / 60).coerceAtLeast(1)} min"
        else "${it.label} · ${distanceIn(unit, it.distanceM)} ${distanceUnit(unit)}"
    } ?: "Run"
    var blocked by remember { mutableStateOf(false) }
    val gps = rememberGpsStatus(indoor)

    fun begin() {
        // The container's scope, not the screen's: starting the run swaps this screen for Live, and that must not cancel the service start.
        val workout = activePlan?.workout
        val opts = runOpts(gym.running, unit, workout = workout, indoor = indoor)
        container.scope.launch {
            container.runRecording.start(
                title = title,
                opts = opts,
                indoor = indoor,
                isPlanRun = activePlan != null && snapshot.activeRunPlanName != null,
                isWalkRun = activePlan?.isWalkRun == true,
            )
            // Indoor runs only start the location foreground service if location permission is already granted;
            // otherwise LiveRun runs the 1 Hz timer + CuePlayer directly with keepScreenOn.
            if (!indoor || granted(context, Manifest.permission.ACCESS_FINE_LOCATION)) {
                RunRecordingService.start(context)
            }
        }
    }

    // The asks go in order, one after the other: precise location (a refusal stops outdoor runs; indoor skips it),
    // notifications (a refusal is fine), then once, the exemption from battery optimisation.
    val battery = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { begin() }
    fun askBattery() {
        val prefs = context.getSharedPreferences("qala", Context.MODE_PRIVATE)
        val power = context.getSystemService(PowerManager::class.java)
        if (power.isIgnoringBatteryOptimizations(context.packageName) || prefs.getBoolean(AskedBattery, false)) {
            begin()
        } else {
            prefs.edit().putBoolean(AskedBattery, true).apply()
            battery.launch(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}")))
        }
    }
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { askBattery() }
    fun askNotifications() {
        val prefs = context.getSharedPreferences("qala", Context.MODE_PRIVATE)
        if (Build.VERSION.SDK_INT >= 33 && !granted(context, Manifest.permission.POST_NOTIFICATIONS) && !prefs.getBoolean(AskedNotifications, false)) {
            prefs.edit().putBoolean(AskedNotifications, true).apply()
            notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            askBattery()
        }
    }
    val location = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        if (granted[Manifest.permission.ACCESS_FINE_LOCATION] == true) {
            blocked = false
            askNotifications()
        } else {
            blocked = true        // approximate-only is not enough to record an outdoor run
        }
    }
    fun start() {
        if (indoor) {
            blocked = false
            begin()
        } else if (granted(context, Manifest.permission.ACCESS_FINE_LOCATION)) {
            askNotifications()
        } else {
            location.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        }
    }

    WashPage(
        scroll = rememberScrollState(),
        scrim = WashScrim.Soft,
        head = { ScreenHead(title, eyebrow = if (activePlan != null) "Next run" else "Run", onBack = onBack) },
        pinned = { PinnedBar { PrimaryButton(if (indoor) "Start indoor run" else "Start run", ::start, large = true, icon = QalaIcons.Play) } },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            WashCard {
                GroupLabel("Where are you running?")
                Row(
                    Modifier.fillMaxWidth().padding(top = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ChoiceChip("Outdoor (GPS)", !indoor, { indoor = false }, Modifier.weight(1f))
                    ChoiceChip("Indoor (treadmill)", indoor, { indoor = true; blocked = false }, Modifier.weight(1f))
                }
            }
            WashCard(contentPadding = 0.dp) {
                GroupRow {
                    QalaIcon(QalaIcons.SignalHigh, null, size = 18.dp, tint = if (indoor || gps.good) c.progress else c.fgMuted)
                    QalaText(
                        if (indoor) "Treadmill timer — no GPS needed" else gps.text,
                        Modifier.weight(1f).semantics { contentDescription = if (indoor) "Treadmill timer, no GPS needed" else "GPS status, ${gps.text}" },
                        QalaType.log.copy(fontSize = 13.sp),
                        if (indoor || gps.good) c.fg else c.fgMuted,
                    )
                }
                GroupRow(last = activePlan == null && !blocked) {
                    QalaIcon(QalaIcons.Volume2, null, size = 18.dp, tint = c.fgMuted)
                    QalaText(
                        if (!gym.running.cues) "Cues off" else if (indoor) "Guided & 5 min cues" else cueLabel(gym, unit),
                        Modifier.weight(1f),
                        QalaType.body,
                        c.fg,
                    )
                    QalaSwitch(gym.running.cues, { on -> container.scope.launch { container.settings.setRunCues(on) } }, "Audio cues")
                }
                if (activePlan != null) {
                    GroupRow(last = !blocked) {
                        QalaIcon(QalaIcons.SportShoe, null, size = 18.dp, tint = c.fgMuted)
                        Column(Modifier.weight(1f)) {
                            QalaText(
                                if (activePlan.isWalkRun) "Conversational pace — talk-test effort." else effortText(activePlan.zone) + ".",
                                style = QalaType.hint,
                                color = c.fgMuted,
                            )
                            activePlan.summary?.let {
                                QalaText(it, Modifier.padding(top = 4.dp), QalaType.body, c.fg)
                            }
                            activePlan.weekNote?.let {
                                QalaText(it, Modifier.padding(top = 4.dp), QalaType.hint, c.accent)
                            }
                            activePlan.fueling?.let {
                                QalaText(it, Modifier.padding(top = 4.dp), QalaType.hint, c.fgSecondary)
                            }
                            activePlan.hybridNote?.let {
                                QalaText(it, Modifier.padding(top = 4.dp), QalaType.hint, c.fgSecondary)
                            }
                        }
                    }
                }
                if (blocked) {
                    QalaText(
                        "Qala needs precise location to record an outdoor run. Allow precise location in settings, or switch to Indoor (treadmill).",
                        Modifier.padding(16.dp),
                        QalaType.hint,
                        c.accent,
                    )
                }
            }
            if (next != null) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LinkButton(
                        if (freeRun) "Use today's planned run" else "Free run instead",
                        onClick = { freeRun = !freeRun },
                        color = Wash.Text,
                    )
                    LinkButton(
                        "Couldn't make it today",
                        onClick = {
                            container.scope.launch {
                                container.availability.skip(snapshot.date, SkipReason.Scheduling, note = "Couldn't make it")
                                onBack()
                            }
                        },
                        color = Wash.Text2,
                    )
                }
            }
        }
        Spacer(Modifier.height(StartButton))          // the pinned bar is this tall over the last row
    }
}

private const val AskedNotifications = "askedNotifications"
private const val AskedBattery = "askedBatteryOptimisation"

private fun granted(context: Context, permission: String) = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

private fun cueLabel(gym: GymSettings, unit: WeightUnit): String {
    val metric = unit == WeightUnit.Kg
    return when (gym.running.cueEvery) {
        com.qala.data.model.CueEvery.Half -> if (metric) "Cue every 0.5 km" else "Cue every 0.5 mi"
        com.qala.data.model.CueEvery.One -> if (metric) "Cue every 1 km" else "Cue every 1 mi"
        com.qala.data.model.CueEvery.Time -> "Cue every 5 min"
    }
}

/** What the Start screen says about the GPS: a line, and whether it is good enough to start on. */
private class GpsStatus(val text: String, val good: Boolean)

/**
 * Listens for a position while the Start screen is on show, so "GPS good" is a fact and not a hope. Not for a treadmill run, and not while
 * the app is in the background or another screen is over this one: a listener left running keeps the phone's location indicator lit.
 */
@Composable
private fun rememberGpsStatus(indoor: Boolean): GpsStatus {
    val context = LocalContext.current
    var status by remember { mutableStateOf(GpsStatus(if (granted(context, Manifest.permission.ACCESS_FINE_LOCATION)) "Looking for GPS" else "Allow location to record", false)) }
    LifecycleResumeEffect(indoor) {
        val source = LocationFixSource(context)
        if (!indoor && granted(context, Manifest.permission.ACCESS_FINE_LOCATION)) {
            try {
                source.start { fix ->
                    val m = fix.acc.toInt()
                    status = when {
                        fix.acc <= 15 -> GpsStatus("GPS good, within $m m", true)
                        fix.acc <= 25 -> GpsStatus("GPS fair, within $m m", true)
                        else -> GpsStatus("GPS weak, within $m m", false)
                    }
                }
            } catch (e: SecurityException) {
                status = GpsStatus("Allow location to record", false)
            }
        }
        onPauseOrDispose { source.stop() }
    }
    return status
}

// ---- Live ----

/** What a pinned bar adds over the page's own bottom padding: the height of its one control. */
private val StartButton = 64.dp
private val LiveControl = 72.dp

/** The page dots under the Live pager: one row, each dot a 24 dp tap target. */
private val PagerDots = 24.dp

/** What the Map page spends beside the map: the figures row, the card's header and the attribution lines. Tuned on the emulator. */
private val MapPageChrome = 190.dp

/** The Live head's height, over-reserved (the status gap, two title lines under the kicker, the page's top padding) so centring the figures never makes the page scroll. */
private val LiveHeadReserve = 12.dp + 84.dp + 16.dp

@Composable
private fun LiveRun(state: RunState.Active, unit: WeightUnit) {
    val container = LocalAppContainer.current
    val context = LocalContext.current
    val view = LocalView.current
    val c = Qala.colors
    val live = state.live
    val paused = state.run.paused
    val indoor = state.run.indoor
    val step = live?.step
    val steps = state.run.opts?.workout?.steps.orEmpty()
    val nextStep = step?.let { steps.getOrNull(it.step.index + 1) }
    val pager = rememberPagerState { 2 }
    val scope = rememberCoroutineScope()
    // The Live map follows the accepted fixes. Points only carry position: the line and the
    // start/finish dots need nothing else, and there are no splits yet.
    val track by container.runRecording.track.collectAsState()
    val trackPoints = remember(track) {
        track.map { RunPoint(t = 0.0, lat = it.lat, lon = it.lon, speedMps = 0.0, distM = 0.0, acc = 0.0) }
    }

    // Keep screen awake & speak cues locally when indoor without the foreground service.
    DisposableEffect(indoor) {
        if (indoor) view.keepScreenOn = true
        onDispose { if (indoor) view.keepScreenOn = false }
    }
    val localCues = indoor && !granted(context, Manifest.permission.ACCESS_FINE_LOCATION)
    if (localCues) {
        val player = remember(context) { CuePlayer(context) }
        DisposableEffect(player) { onDispose { player.shutdown() } }
        LaunchedEffect(player, unit) {
            container.runRecording.events.collect { event ->
                cueText(event, unit)?.let(player::speak)
            }
        }
    }

    val figures = if (indoor) {
        listOfNotNull(
            "Elapsed" to elapsedText(live?.elapsedSec ?: 0.0),
            step?.let { "Step" to "${it.step.index + 1} / ${steps.size.coerceAtLeast(1)}" },
            state.hr?.let { "HR" to it.toString() },
        )
    } else if (state.run.isWalkRun) {
        listOfNotNull(
            "Elapsed" to elapsedText(live?.elapsedSec ?: 0.0),
            "Distance" to "${distanceText(live?.distM ?: 0.0, unit)} ${distanceUnit(unit)}",
            state.hr?.let { "HR" to it.toString() },
        )
    } else {
        listOfNotNull(
            "Time" to elapsedText(live?.elapsedSec ?: 0.0),
            "Pace" to paceText(live?.current?.paceSecPerM, unit),
            "Avg" to paceText(live?.avg?.paceSecPerM, unit),
            state.hr?.let { "HR" to it.toString() },
        )
    }

    val heroValue = when {
        step != null && (indoor || state.run.isWalkRun) ->
            step.remaining.sec?.let(::elapsedText)
                ?: step.remaining.distM?.let { distanceText(it, unit) }
                ?: elapsedText(live?.elapsedSec ?: 0.0)
        indoor -> elapsedText(live?.elapsedSec ?: 0.0)
        else -> distanceText(live?.distM ?: 0.0, unit)
    }
    val heroLabel = when {
        step != null && (indoor || state.run.isWalkRun) ->
            if (step.remaining.sec != null) "${stepLabel(step.step.kind, step.step.intensity)} remaining" else "${distanceUnit(unit)} left"
        indoor -> "treadmill time"
        else -> if (unit == WeightUnit.Kg) "kilometres" else "miles"
    }

    // The figures sit centred between the head and the bar. The page scrolls, so its content has no height to centre in: the screen's own
    // is taken here, and the head, the bar and the bottom padding come off it.
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val room = (maxHeight - WindowInsets.statusBars.asPaddingValues().calculateTopPadding() - LiveHeadReserve - LocalBarClearance.current - 16.dp - LiveControl).coerceAtLeast(0.dp)
        WashPage(
            scroll = rememberScrollState(),
            scrim = WashScrim.Soft,
            head = { LiveHead(state.run.title, paused, indoor) },
            pinned = {
                PinnedBar {
                    // A square ember button, the DESIGN 7.14 pause. 72 dp so a thumb finds it with a hand that is moving.
                    Box(
                        Modifier
                            .size(LiveControl)
                            .beamerSurface(c.accent, Color.Transparent, QalaTokens.radiusMd, c.shadowCta, 0.dp)
                            .clickable(role = Role.Button, onClickLabel = if (paused) "Resume the run" else "Pause the run") {
                                if (paused) container.runRecording.resume() else container.runRecording.pause()
                            }
                            .semantics { contentDescription = if (paused) "Resume" else "Pause" },
                        contentAlignment = Alignment.Center,
                    ) {
                        QalaIcon(if (paused) QalaIcons.Play else QalaIcons.Pause, null, size = 32.dp, tint = c.onAccent)
                    }
                    Spacer(Modifier.width(6.dp))          // 14 dp between the two, so a thumb on Pause does not land on Finish
                    SecondaryButton("Finish run", { container.runRecording.finish() }, Modifier.weight(1f).height(LiveControl))
                }
            },
        ) {
            // The numbers: the guided banner, the hero figure, the figures grid and the pain exit.
            val numbers: @Composable (Dp) -> Unit = { minHeight ->
                Column(Modifier.fillMaxWidth().heightIn(min = minHeight), verticalArrangement = Arrangement.spacedBy(28.dp, Alignment.CenterVertically)) {
                if (step != null) {
                    GuidedStepBanner(
                        step = step,
                        totalSteps = steps.size.coerceAtLeast(1),
                        next = nextStep,
                        unit = unit,
                        onAdvance = { container.runRecording.advance() },
                    )
                } else if (live?.workoutComplete == true) {
                    WashCard {
                        GroupLabel("Workout complete", color = Wash.Teal)
                        QalaText("All intervals finished. Tap Finish run whenever you're ready.", Modifier.padding(top = 4.dp), QalaType.body, c.fg)
                    }
                }
                Column(
                    Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = liveDescription(live, unit) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    FitFigure(heroValue, 128, textAlign = TextAlign.Center)
                    WashLabel(heroLabel, Modifier.padding(top = 10.dp), TextAlign.Center)
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(Wash.Line))
                Column(verticalArrangement = Arrangement.spacedBy(22.dp)) {
                    figures.chunked(2).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            row.forEach { (label, value) -> WashFigure(label, value, 42, Modifier.weight(1f), TextAlign.Center) }
                        }
                    }
                }
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    LinkButton(
                        "Stop — something hurts",
                        onClick = { container.runRecording.finishWithPain() },
                        color = Wash.Text2,
                    )
                }
            }
            }
            if (indoor) {
                numbers(room)
            } else {
                val pageRoom = room - PagerDots
                HorizontalPager(pager, Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top, beyondViewportPageCount = 1) { page ->
                    if (page == 0) {
                        numbers(pageRoom)
                    } else {
                        Column(Modifier.fillMaxWidth().height(pageRoom), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                WashFigure("Distance", "${distanceText(live?.distM ?: 0.0, unit)} ${distanceUnit(unit)}", 34, Modifier.weight(1f), TextAlign.Center)
                                WashFigure("Time", elapsedText(live?.elapsedSec ?: 0.0), 34, Modifier.weight(1f), TextAlign.Center)
                                WashFigure("Pace", paceText(live?.current?.paceSecPerM, unit), 34, Modifier.weight(1f), TextAlign.Center)
                            }
                            RunMap(trackPoints, emptyList(), unit, Modifier.fillMaxWidth(), followLast = true, mapHeight = (pageRoom - MapPageChrome).coerceAtLeast(120.dp))
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().height(PagerDots), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    listOf("Numbers", "Map").forEachIndexed { i, name ->
                        val here = pager.currentPage == i
                        Box(
                            Modifier
                                .size(PagerDots)
                                .clickable(role = Role.Tab, onClickLabel = "Show $name") { scope.launch { pager.animateScrollToPage(i) } }
                                .semantics { contentDescription = name; selected = here },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(Modifier.size(8.dp).background(if (here) Color.White else Color.White.copy(alpha = 0.4f), CircleShape))
                        }
                    }
                }
            }
            Spacer(Modifier.height(LiveControl))          // the pinned bar is this tall over the last row
        }
    }
}

@Composable
private fun GuidedStepBanner(
    step: RunLiveStep,
    totalSteps: Int,
    next: RunWorkoutStep?,
    unit: WeightUnit,
    onAdvance: () -> Unit,
) {
    val c = Qala.colors
    val badgeColor = when (step.step.kind) {
        RunStepKind.Walk -> Wash.Teal            // distinct calm teal for Walk — never recovery colour
        RunStepKind.Work -> c.accent
        RunStepKind.Recover -> Color(0xFF60A5FA)
        RunStepKind.Warmup, RunStepKind.Cooldown -> c.fgMuted
    }
    val remainingText = step.remaining.sec?.let(::elapsedText)
        ?: step.remaining.distM?.let { "${distanceText(it, unit)} ${distanceUnit(unit)}" }
        ?: "Open"
    WashCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.background(badgeColor.copy(alpha = 0.2f), RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 3.dp)) {
                    QalaText(stepLabel(step.step.kind, step.step.intensity).uppercase(), style = QalaType.groupLabel, color = badgeColor)
                }
                QalaText("Step ${step.step.index + 1} of $totalSteps", style = QalaType.hint, color = c.fgMuted)
            }
            QalaText(remainingText, style = QalaType.log, color = c.fg)
        }
        val nextText = next?.let {
            val dur = it.seconds?.let(::elapsedText) ?: it.distanceM?.let { d -> "${distanceText(d, unit)} ${distanceUnit(unit)}" } ?: ""
            "Next: ${stepLabel(it.kind, it.intensity)} $dur".trim()
        } ?: "Final step"
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            QalaText(nextText, style = QalaType.hint, color = c.fgSecondary)
            LinkButton("Next step", onClick = onAdvance)
        }
    }
}

private fun stepLabel(kind: RunStepKind, intensity: RunStepIntensity?): String = when (kind) {
    RunStepKind.Warmup -> "Warm-up"
    RunStepKind.Work -> if (intensity == RunStepIntensity.Conversational) "Run" else "Work"
    RunStepKind.Walk -> "Walk"
    RunStepKind.Recover -> "Recover"
    RunStepKind.Cooldown -> "Cool-down"
}

/**
 * The Live head. [ScreenHead] has no room for the ember dot that says the run is happening, so this draws the kicker with it, and the
 * 30 sp title the board has, in the same faces. A paused run's dot goes quiet.
 */
@Composable
private fun LiveHead(title: String, paused: Boolean, indoor: Boolean = false) {
    Column(Modifier.fillMaxWidth().padding(top = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.padding(end = 8.dp).size(8.dp).background(if (paused) Wash.Line else Wash.ChartEmber, CircleShape))
            val tag = when {
                paused -> "Paused"
                indoor -> "Indoor · treadmill"
                else -> "Recording"
            }
            QalaText(tag.uppercase(), style = Wash.Kicker, color = Wash.Text2, maxLines = 1)
        }
        QalaText(title, Modifier.semantics { heading() }, Wash.Title, Wash.Text, maxLines = 2)
    }
}

/** A small upper-case label on the wash. */
@Composable
internal fun WashLabel(text: String, modifier: Modifier = Modifier, textAlign: TextAlign = TextAlign.Unspecified) =
    QalaText(text.uppercase(), modifier, Wash.Kicker, Wash.Text2, textAlign, maxLines = 1)

/** A label over a figure, straight on the wash. */
@Composable
internal fun WashFigure(label: String, value: String, size: Int, modifier: Modifier = Modifier, textAlign: TextAlign = TextAlign.Start) {
    Column(modifier) {
        WashLabel(label, Modifier.fillMaxWidth(), textAlign)
        FitFigure(value, size, Modifier.padding(top = 4.dp), textAlign)
    }
}

/**
 * A figure in the title face, white with the wash's text shadow. It shrinks to the width it has, so a run of an hour or a large font
 * scale never turns it into an ellipsis.
 */
@Composable
private fun FitFigure(text: String, size: Int, modifier: Modifier = Modifier, textAlign: TextAlign = TextAlign.Start) {
    val measurer = rememberTextMeasurer()
    val style = QalaType.ticking.copy(
        fontFamily = LocalTitleFamily.current,
        fontSize = size.sp,
        lineHeight = (size * 1.1f).sp,
        letterSpacing = (-0.02).em,
        shadow = Wash.TextShadow,
    )
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val width = measurer.measure(text, style, maxLines = 1, softWrap = false).size.width
        val fit = if (width > constraints.maxWidth) constraints.maxWidth / width.toFloat() else 1f
        QalaText(text, Modifier.fillMaxWidth(), style.copy(fontSize = style.fontSize * fit, lineHeight = style.lineHeight * fit), Wash.Text, textAlign, maxLines = 1)
    }
}

private fun liveDescription(live: RunLive?, unit: WeightUnit): String =
    if (live == null) "Waiting for the first position" else "${distanceText(live.distM, unit)} ${if (unit == WeightUnit.Kg) "kilometres" else "miles"}, ${spokenDuration(live.elapsedSec)}"

// ---- Summary ----

@Composable
private fun RunSummary(state: RunState.Finished, unit: WeightUnit, onBack: () -> Unit) {
    val container = LocalAppContainer.current
    val c = Qala.colors
    val run = state.result
    var effort by remember { mutableStateOf<Int?>(null) }
    var busy by remember { mutableStateOf(false) }
    var treadmillText by rememberSaveable { mutableStateOf("") }
    val completedGuided = run.guidedEvents.any { it is RunEvent.WorkoutComplete } || state.run.opts?.workout == null
    var outcome by remember {
        mutableStateOf(
            when {
                state.run.painExit -> RunPlanOutcome.PainExit
                completedGuided -> RunPlanOutcome.Passed
                else -> RunPlanOutcome.Repeat
            },
        )
    }
    val hr = run.points.mapNotNull { it.hr }.takeIf { it.isNotEmpty() }?.average()
    val fastest = run.splits.filter { it.distM > 0 }.minOfOrNull { it.sec / it.distM * unitM(unit) }
    WashPage(
        scroll = rememberScrollState(),
        scrim = WashScrim.Board3,
        head = { ScreenHead(state.run.title, eyebrow = if (state.run.painExit) "Stopped early" else "Run done") },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(26.dp)) {
            val figures = listOf(
                elapsedText(state.elapsedSec) to "time",
                distanceText(run.distanceM, unit) to (if (unit == WeightUnit.Kg) "km" else "miles"),
                paceText(run.avgSpeedMps.takeIf { it > 0 }?.let { 1.0 / it }, unit) to "avg pace",
                elapsedText(run.movingSec) to "moving",
                (hr?.let { it.toInt().toString() } ?: "—") to "avg HR",
                paceText(fastest?.div(unitM(unit)), unit) to "fastest split",
            )
            Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
                figures.chunked(3).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        row.forEach { (value, label) -> WashFigure(label, value, 30, Modifier.weight(1f)) }
                    }
                }
            }
            if (!state.run.indoor && run.points.size >= 2) {
                RunMap(run.points, run.splits, unit, Modifier.fillMaxWidth())
            }
            if (run.points.size >= 2) {
                ChartCard(
                    title = "Pace, heart rate and elevation",
                    summary = "Pace, heart rate and elevation along the run. Average pace ${paceText(run.avgSpeedMps.takeIf { it > 0 }?.let { 1.0 / it }, unit)} per ${distanceUnit(unit)}" +
                        (hr?.let { ", average heart rate ${it.toInt()}" } ?: "") + ".",
                    table = seriesTable(run.points, unit),
                    surface = ChartSurface.Wash,
                ) { RunSeries(run.points, unit) }
            }
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                RunSplits(run, unit)
                if (state.run.indoor) {
                    WashCard {
                        QalaText("Treadmill distance (optional)", style = QalaType.cardTitle, color = c.fg)
                        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            QalaTextField(
                                value = treadmillText,
                                onValueChange = { v -> treadmillText = v.replace(',', '.').filter { ch -> ch.isDigit() || ch == '.' } },
                                placeholder = "0.0",
                                label = "Treadmill distance in ${distanceUnit(unit)}",
                                modifier = Modifier.width(120.dp),
                                keyboardType = KeyboardType.Decimal,
                            )
                            QalaText(distanceUnit(unit), style = QalaType.hint, color = c.fgMuted)
                        }
                    }
                }
                if (state.run.isPlanRun) {
                    WashCard {
                        QalaText("Plan progress", style = QalaType.cardTitle, color = c.fg)
                        val note = if (state.run.painExit) {
                            "Good call stopping early. Rest up — this week waits for you."
                        } else if (completedGuided) {
                            "All steps finished. Count this run toward advancing, or repeat the week if it felt rough."
                        } else {
                            "Ended before the last step. Repeat this week, or mark it passed if you finished on your own."
                        }
                        QalaText(note, Modifier.padding(top = 6.dp), QalaType.hint, c.fgMuted)
                        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ChoiceChip("I got through it", outcome == RunPlanOutcome.Passed, { outcome = RunPlanOutcome.Passed }, Modifier.weight(1f))
                            ChoiceChip("Repeat this week", outcome != RunPlanOutcome.Passed, { outcome = if (state.run.painExit) RunPlanOutcome.PainExit else RunPlanOutcome.Repeat }, Modifier.weight(1f))
                        }
                    }
                }
                WashCard {
                    QalaText("How hard was it?", style = QalaType.cardTitle, color = c.fg)
                    Box(Modifier.padding(top = 12.dp)) {
                        ScalePicker(
                            labels = (0..10).map { it.toString() },
                            selected = effort,
                            onPick = { effort = it },
                            groupLabel = "Run effort, 0 rest to 10 max",
                        )
                    }
                    Box(Modifier.padding(top = 16.dp)) {
                        PrimaryButton(
                            "Save run",
                            {
                                busy = true
                                val manualM = if (state.run.indoor) treadmillText.toDoubleOrNull()?.takeIf { it > 0 }?.times(unitM(unit)) else null
                                // The container's scope: saving swaps this screen out, which would cancel a coroutine of the screen's own before it went back.
                                container.scope.launch {
                                    container.runRecording.save(effort?.toDouble(), overrideDistanceM = manualM, outcome = if (state.run.isPlanRun) outcome else null)
                                    onBack()
                                }
                            },
                            Modifier.fillMaxWidth(),
                            large = true,
                            enabled = !busy,
                        )
                    }
                }
            }
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                LinkButton("Discard run", { container.scope.launch { container.runRecording.discard(); onBack() } }, color = Wash.Text)
            }
        }
    }
}

/** The run series as rows for the Table view: ten points along the run, each with its time, pace, heart rate and elevation. */
private fun seriesTable(points: List<com.qala.data.core.RunPoint>, unit: WeightUnit): List<Pair<String, String>> {
    val start = points.first().t
    return (0..9).map { k ->
        val p = points[(k * (points.size - 1)) / 9]
        elapsedText(p.t - start) to listOfNotNull(
            paceText(p.speedMps.takeIf { it > 0.3 }?.let { 1.0 / it }, unit),
            p.hr?.let { "${it.toInt()} bpm" },
            p.ele?.let { "${it.toInt()} m" },
        ).joinToString(" · ")
    }
}

/** The splits as a card on the wash: the split, its distance, its pace and its average heart rate, in columns. */
@Composable
internal fun RunSplits(run: ProcessedRun, unit: WeightUnit) {
    if (run.splits.isEmpty()) return
    val c = Qala.colors
    WashCard {
        GroupLabel("Splits")
        run.splits.forEach { s ->
            val pace = if (s.distM > 0) s.sec / s.distM * unitM(unit) else null
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.Bottom) {
                QalaText("${s.index}", Modifier.width(28.dp), QalaType.log, c.fgMuted)
                QalaText(distanceText(s.distM, unit), Modifier.width(64.dp), QalaType.log, c.fgMuted)
                QalaText(paceText(pace?.div(unitM(unit)), unit) + " / " + distanceUnit(unit), Modifier.weight(1f), QalaType.log, c.fg)
                QalaText(s.hrAvg?.let { it.toInt().toString() } ?: "", Modifier.width(40.dp), QalaType.log, c.fgMuted, TextAlign.End)
            }
        }
    }
}

// ---- numbers as text ----

private fun unitM(unit: WeightUnit) = if (unit == WeightUnit.Kg) 1000.0 else MileM

/** Two decimals in the lifter's distance unit: "3.07". */
fun distanceText(meters: Double, unit: WeightUnit): String = "%.2f".format(java.util.Locale.US, meters / unitM(unit))

private fun distanceIn(unit: WeightUnit, meters: Double) = com.qala.app.today.distanceIn(unit, meters)

/** "9:12": seconds per metre as minutes and seconds per mile (or kilometre); a dash when there is no pace yet. */
fun paceText(secPerM: Double?, unit: WeightUnit): String {
    if (secPerM == null || !secPerM.isFinite() || secPerM <= 0) return "—"
    val total = (secPerM * unitM(unit)).toInt()
    return "${total / 60}:${(total % 60).toString().padStart(2, '0')}"
}

/** "42:07", or "1:02:07" from an hour. */
fun elapsedText(seconds: Double): String {
    val total = seconds.toInt().coerceAtLeast(0)
    val h = total / 3600
    val m = total % 3600 / 60
    val s = total % 60
    return if (h > 0) "$h:${m.toString().padStart(2, '0')}:${s.toString().padStart(2, '0')}" else "$m:${s.toString().padStart(2, '0')}"
}
