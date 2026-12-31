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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.qala.app.LocalAppContainer
import com.qala.app.LocalPush
import com.qala.app.Route
import com.qala.app.today.distanceIn
import com.qala.app.today.distanceUnit
import com.qala.app.today.effortText
import com.qala.data.engine.EngineSnapshot
import com.qala.data.model.CueEvery
import com.qala.data.model.GymSettings
import com.qala.data.model.SkipReason
import com.qala.data.model.WeightUnit
import com.qala.design.ChoiceChip
import com.qala.design.GroupLabel
import com.qala.design.GroupRow
import com.qala.design.LinkButton
import com.qala.design.PinnedBar
import com.qala.design.PrimaryButton
import com.qala.design.Qala
import com.qala.design.QalaIcon
import com.qala.design.QalaIcons
import com.qala.design.QalaSwitch
import com.qala.design.QalaText
import com.qala.design.QalaType
import com.qala.design.ScreenHead
import com.qala.design.Wash
import com.qala.design.WashCard
import com.qala.design.WashPage
import com.qala.design.WashScrim
import kotlinx.coroutines.launch

@Composable
internal fun StartRun(snapshot: EngineSnapshot, gym: GymSettings, onBack: () -> Unit) {
    val context = LocalContext.current
    val container = LocalAppContainer.current
    val c = Qala.colors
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
    // A first fix somewhere without a map fetches one, ready for the run.
    val gps = rememberGpsStatus(indoor) { fix -> container.scope.launch { MapSetup.ensure(context.applicationContext, fix.lat, fix.lon) } }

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
                val unallowed = !indoor && !granted(context, Manifest.permission.ACCESS_FINE_LOCATION)
                GroupRow(
                    // The status line that asks for location asks for it when tapped.
                    if (unallowed) Modifier.clickable(role = Role.Button, onClickLabel = "Allow location") { allow.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) } else Modifier,
                ) {
                    QalaIcon(QalaIcons.SignalHigh, null, size = 18.dp, tint = if (indoor || gps.good) c.progress else c.fgMuted)
                    QalaText(
                        if (indoor) "Treadmill timer — no GPS needed" else gps.text,
                        Modifier.weight(1f).semantics { contentDescription = if (indoor) "Treadmill timer, no GPS needed" else "GPS status, ${gps.text}" },
                        QalaType.log.copy(fontSize = 13.sp),
                        if (indoor || gps.good) c.fg else c.fgMuted,
                    )
                }
                GroupRow(last = indoor && activePlan == null && !blocked) {
                    QalaIcon(QalaIcons.Volume2, null, size = 18.dp, tint = c.fgMuted)
                    QalaText(
                        if (!gym.running.cues) "Cues off" else if (indoor) "Guided & 5 min cues" else cueLabel(gym, unit),
                        Modifier.weight(1f),
                        QalaType.body,
                        c.fg,
                    )
                    QalaSwitch(gym.running.cues, { on -> container.scope.launch { container.settings.setRunCues(on) } }, "Audio cues")
                }
                // A treadmill run has no GPS to see you stop with.
                if (!indoor) {
                    GroupRow(last = activePlan == null && !blocked) {
                        QalaIcon(QalaIcons.Pause, null, size = 18.dp, tint = c.fgMuted)
                        QalaText(if (gym.running.autopause) "Auto-pause when you stop" else "Auto-pause off", Modifier.weight(1f), QalaType.body, c.fg)
                        QalaSwitch(gym.running.autopause, { on -> container.scope.launch { container.settings.setAutopause(on) } }, "Auto-pause")
                    }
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
                    LinkButton(
                        "Open app settings",
                        onClick = { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))) },
                        Modifier.padding(start = 16.dp),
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
            LinkButton("Saved runs", onClick = { push(Route.Runs) }, color = Wash.Text)
        }
        Spacer(Modifier.height(StartButton))          // the pinned bar is this tall over the last row
    }
}

/** What the pinned bar adds over the page's own bottom padding: the height of its one button. */
private val StartButton = 64.dp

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
