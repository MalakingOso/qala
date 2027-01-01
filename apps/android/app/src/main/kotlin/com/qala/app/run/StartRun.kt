package com.qala.app.run

import com.qala.design.CircleButton
import org.maplibre.spatialk.geojson.Position
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.qala.app.LocalAppContainer
import com.qala.app.LocalPush
import com.qala.app.Route
import com.qala.app.today.distanceIn
import com.qala.app.today.distanceUnit
import com.qala.app.today.effortText
import com.qala.app.today.timedMinutes
import com.qala.data.core.RunStepKind
import com.qala.data.engine.EngineSnapshot
import com.qala.data.model.CueEvery
import com.qala.data.model.GymSettings
import com.qala.data.model.RunPlanDay
import com.qala.data.model.RunZone
import com.qala.data.model.SkipReason
import com.qala.data.model.WeightUnit
import com.qala.design.Kit
import com.qala.design.KitBox
import com.qala.design.KitChips
import com.qala.design.KitLink
import com.qala.design.KitType
import com.qala.design.PrimaryButton
import com.qala.design.SecondaryButton
import com.qala.design.Qala
import com.qala.design.QalaIcon
import com.qala.design.QalaIcons
import com.qala.design.QalaSwitch
import com.qala.design.QalaText
import com.qala.design.rule
import kotlinx.coroutines.launch

@Composable
internal fun StartRun(snapshot: EngineSnapshot, gym: GymSettings, onBack: () -> Unit) {
    val context = LocalContext.current
    val container = LocalAppContainer.current
    val unit = snapshot.unit
    val push = LocalPush.current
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
    var here by remember { mutableStateOf<Position?>(null) }
    // A first fix somewhere without a map fetches one, ready for the run.
    val gps = rememberGpsStatus(indoor) { fix ->
        if (fix.acc <= 500) here = Position(longitude = fix.lon, latitude = fix.lat)
        container.scope.launch { MapSetup.ensure(context.applicationContext, fix.lat, fix.lon) }
    }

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
    // Asking from the status line starts nothing; the line is read again when the dialog closes.
    val allow = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}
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

    val allowLocation = !indoor && !granted(context, Manifest.permission.ACCESS_FINE_LOCATION)
    RunPage(
        title = title,
        small = if (activePlan != null) "Next run" else "Run",
        onBack = onBack,
        foot = { PrimaryButton(if (indoor) "Start indoor run" else "Start run", ::start, icon = QalaIcons.Play) },
        actions = { CircleButton(QalaIcons.History, "Saved runs", { push(Route.Runs) }) },
    ) {
        if (activePlan != null) {
            Bill(activePlan, gym, unit, indoor)
        } else {
            // A free run has no figures to write large: you, running, beside where you are. On a treadmill there is nowhere to map.
            BillRow(gym, indoor) {
                if (!indoor) HereMap(
                    here = here,
                    waiting = if (allowLocation) "Allow location to see the map" else "Looking for GPS",
                    onWaiting = if (allowLocation) ({ allow.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) }) else null,
                    Modifier.weight(1f).height(BillHeight),
                )
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (next != null) KitChips(listOf(false to "Today's run", true to "Free run"), freeRun, { freeRun = it })
            KitBox("Where are you running?") {
                KitChips(
                    listOf(false to "Outdoor (GPS)", true to "Indoor (treadmill)"),
                    indoor,
                    { indoor = it; if (it) blocked = false },
                    Modifier.padding(top = 2.dp, bottom = 2.dp),
                )
            }
            KitBox {
                Line(
                    RunIcons.Signal,
                    if (indoor) "Treadmill timer, no GPS needed" else gps.text,
                    // The status line that asks for location asks for it when tapped.
                    if (allowLocation) Modifier.clickable(role = Role.Button, onClickLabel = "Allow location") { allow.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) } else Modifier,
                    description = if (indoor) "Treadmill timer, no GPS needed" else "GPS status, ${gps.text}",
                )
                Line(QalaIcons.Volume2, if (!gym.running.cues) "Cues off" else if (indoor) "Guided and 5 min cues" else cueLabel(gym, unit)) {
                    QalaSwitch(gym.running.cues, { on -> container.scope.launch { container.settings.setRunCues(on) } }, "Audio cues", Modifier.size(46.dp, 36.dp))
                }
                // A treadmill run has no GPS to see you stop with.
                if (!indoor) {
                    Line(RunIcons.Pause, if (gym.running.autopause) "Auto-pause when you stop" else "Auto-pause off") {
                        QalaSwitch(gym.running.autopause, { on -> container.scope.launch { container.settings.setAutopause(on) } }, "Auto-pause", Modifier.size(46.dp, 36.dp))
                    }
                }
                if (activePlan != null) PlanLine(activePlan.inUnits(unit))
                if (blocked) {
                    QalaText(
                        "Qala needs precise location to record an outdoor run. Allow precise location in settings, or switch to Indoor (treadmill).",
                        Modifier.padding(top = 8.dp, bottom = 4.dp),
                        KitType.ui(12.5f),
                        Kit.Red,
                    )
                    KitLink(
                        "Open app settings",
                        onClick = { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))) },
                        Modifier.padding(vertical = 6.dp),
                        go = true,
                    )
                }
            }
        }
        if (next != null) {
            Spacer(Modifier.height(12.dp))
            SecondaryButton(
                "Couldn't make it today",
                onClick = {
                    container.scope.launch {
                        container.availability.skip(snapshot.date, SkipReason.Scheduling, note = "Couldn't make it")
                        onBack()
                    }
                },
                Modifier.align(Alignment.CenterHorizontally).padding(bottom = 6.dp),
                small = true,
            )
        }
    }
}

private val BillHeight = 160.dp
private val TreadmillWidth = 138.dp

/** `.q-bill`: you (on the treadmill when [indoor]) and what is beside you, over a rule. */
@Composable
private fun BillRow(gym: GymSettings, indoor: Boolean, beside: @Composable RowScope.() -> Unit) {
    val rule = Qala.colors.rule
    Row(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp)
            .drawBehind { drawRect(rule, Offset(0f, size.height - 3.dp.toPx()), Size(size.width, 3.dp.toPx())) }
            .padding(bottom = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (indoor) TreadmillRunner(gym) else OutdoorRunner(gym)
        beside()
    }
}

@Composable
private fun OutdoorRunner(gym: GymSettings) {
    val runner = rememberRunner(gym.running.outfit, gym.running.skin).value
    Box(Modifier.size(BillHeight * (113f / 150f), BillHeight)) { runner?.let { RunnerFigure(it, Gait.Run, Modifier.fillMaxSize()) } }
}

/** You on the treadmill, running toward its screen. */
@Composable
private fun TreadmillRunner(gym: GymSettings) {
    val scene = rememberTreadmill(gym.running.outfit, gym.running.skin).value
    Box(Modifier.size(TreadmillWidth, BillHeight).semantics { contentDescription = "Running on a treadmill" }) {
        scene?.let { TreadmillFigure(it, Modifier.fillMaxSize()) }
    }
}

/** Today's run written large. */
@Composable
private fun Bill(plan: RunPlanDay, gym: GymSettings, unit: WeightUnit, indoor: Boolean) {
    val (big, under) = billText(plan, unit)
    val c = Qala.colors
    BillRow(gym, indoor) {
        Column(Modifier.weight(1f)) {
            FitText(big, KitType.title(100, 0.9f), c.fg)
            // The big digits carry blank space on their left that the small line doesn't: without this it hangs out past them.
            QalaText(under, Modifier.padding(start = 5.dp), KitType.title(14, 1.35f), c.fg)
        }
    }
}

/** "3.0" over "miles, easy"; a walk-run's rounds over how long the walks between them are. */
private fun billText(plan: RunPlanDay, unit: WeightUnit): Pair<String, String> {
    val steps = plan.workout?.steps.orEmpty()
    val rounds = steps.filter { it.kind == RunStepKind.Work }
    val round = rounds.firstOrNull()?.seconds
    val walk = steps.firstOrNull { it.kind == RunStepKind.Walk }?.seconds
    if (round != null && walk != null && rounds.size > 1 && rounds.all { it.seconds == round }) {
        return "${rounds.size} × ${elapsedText(round)}" to "run, walk ${elapsedText(walk)} between"
    }
    val zone = plan.zone.name.lowercase()
    timedMinutes(plan)?.let { return "$it" to "minutes, $zone" }
    return distanceIn(unit, plan.distanceM) to "${if (unit == WeightUnit.Kg) "km" else "miles"}, $zone"
}

/** `.q-line`: an icon, a line of text and what can be flipped beside it. */
@Composable
private fun Line(icon: ImageVector, text: String, modifier: Modifier = Modifier, description: String? = null, trailing: @Composable () -> Unit = {}) {
    Row(modifier.fillMaxWidth().heightIn(min = 36.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        QalaIcon(icon, null, size = 18.dp, tint = Qala.colors.fg)
        val said = if (description != null) Modifier.semantics { contentDescription = description } else Modifier
        QalaText(text, Modifier.weight(1f).then(said), KitType.ui(13.5f), Qala.colors.fg)
        trailing()
    }
}

/** `.q-line.top`: how hard today's run is, what it is, and what the plan has to say about this week. */
@Composable
private fun PlanLine(plan: RunPlanDay) {
    val c = Qala.colors
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
            .drawBehind { drawRect(c.fg.copy(alpha = 0.16f), Offset.Zero, Size(size.width, 2.dp.toPx())) }
            .padding(top = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        QalaIcon(RunIcons.Run, null, size = 18.dp, tint = c.fg)
        Column(Modifier.weight(1f)) {
            val effort = when {
                plan.isWalkRun -> "Conversational pace, talk-test effort."
                plan.zone == RunZone.Easy -> "Easy effort, zone 2."
                else -> effortText(plan.zone) + "."
            }
            QalaText(effort, style = KitType.ui(12f), color = c.fgMuted)
            plan.summary?.let { QalaText(it, style = KitType.ui(13.5f), color = c.fg) }
            listOfNotNull(plan.weekNote, plan.fueling, plan.hybridNote).forEach {
                QalaText(it, Modifier.padding(top = 4.dp), KitType.ui(12f), c.fgMuted)
            }
        }
    }
}

private const val AskedNotifications = "askedNotifications"
private const val AskedBattery = "askedBatteryOptimisation"

internal fun granted(context: Context, permission: String) = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

private fun cueLabel(gym: GymSettings, unit: WeightUnit): String {
    val metric = unit == WeightUnit.Kg
    return when (gym.running.cueEvery) {
        CueEvery.Half -> if (metric) "Cue every 0.5 km" else "Cue every 0.5 mi"
        CueEvery.One -> if (metric) "Cue every 1 km" else "Cue every 1 mi"
        CueEvery.Time -> "Cue every 5 min"
    }
}

/** What the Start screen says about the GPS: a line, and whether it is good enough to start on. */
private class GpsStatus(val text: String, val good: Boolean)

/**
 * Listens for a position while the Start screen is on show, so "GPS good" is a fact and not a hope. Not for a treadmill run, and not while
 * the app is in the background or another screen is over this one: a listener left running keeps the phone's location indicator lit.
 */
@Composable
private fun rememberGpsStatus(indoor: Boolean, onFix: (RawFix) -> Unit): GpsStatus {
    val context = LocalContext.current
    var status by remember { mutableStateOf(GpsStatus(if (granted(context, Manifest.permission.ACCESS_FINE_LOCATION)) "Looking for GPS" else "Allow location to record", false)) }
    LifecycleResumeEffect(indoor) {
        val source = LocationFixSource(context)
        if (!indoor && granted(context, Manifest.permission.ACCESS_FINE_LOCATION)) {
            try {
                source.start { fix ->
                    if (fix.acc <= 500) onFix(fix)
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
