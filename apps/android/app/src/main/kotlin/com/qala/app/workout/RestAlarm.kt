package com.qala.app.workout

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.qala.data.model.Chime
import com.qala.data.model.RestAlert
import java.util.concurrent.atomic.AtomicInteger

/*
 * The alarms around a workout (D34, S45). They belong to the OS, so they fire when the process is gone; the rest itself is in the
 * workout draft, so Rest comes back where it was. The store sets two alarms per running rest, the warning a few seconds before the
 * end and the end, and drops both when the rest ends. What they post, and the ongoing notification, are in Notifications.kt.
 * The alerts show only while the app is not on screen: inside the app the shell buzzes instead. [RestSoundService] holds a
 * countdown only so that its sounds can pause other music; nothing depends on it.
 */

/** What the OS needs to know about a running rest to say, with the process gone, that it is nearly over and then over. */
data class RestAlarmPlan(
    val endAtMs: Long,
    /** When the warning fires and how many seconds before the end that is; null when the warning is off or the rest is shorter than it. */
    val warnAtMs: Long?,
    val warnSec: Int,
    val alert: RestAlert,
    /** What the end alert says: "Next: Back squat, set 3". */
    val endText: String,
    /** The ongoing notification as it should read once the rest is over: the clock counting up with the set the logger is on. */
    val afterEnd: WorkoutNotice,
    val startChime: Chime = Chime.Default,
    val warnChime: Chime = Chime.Default,
)

/** The OS side of a rest: one end alarm and one warning alarm at a time. */
interface RestAlarm {
    /** Sets both alarms for [plan], replacing any already set. */
    fun schedule(plan: RestAlarmPlan)

    fun cancel()

    /** Wakes at [atMs] to say the warm-up's cardio countdown is over, as [alert] says; replaces the one already set. */
    fun scheduleCardio(atMs: Long, alert: RestAlert, chime: Chime)

    fun cancelCardio()

    /** Nothing: the default for a container that has no Android context (tests, previews). */
    object None : RestAlarm {
        override fun schedule(plan: RestAlarmPlan) {}
        override fun cancel() {}
        override fun scheduleCardio(atMs: Long, alert: RestAlert, chime: Chime) {}
        override fun cancelCardio() {}
    }
}

/** How many of the app's activities are started, so the receiver knows whether the lifter is looking at the app. */
object AppVisibility {
    private val started = AtomicInteger(0)
    val visible: Boolean get() = started.get() > 0
    fun onStart() { started.incrementAndGet() }
    fun onStop() { started.updateAndGet { (it - 1).coerceAtLeast(0) } }
}

class AndroidRestAlarm(context: Context) : RestAlarm {
    private val context = context.applicationContext
    private val alarms = this.context.getSystemService(AlarmManager::class.java)

    private fun intent(kind: String) = Intent(context, RestAlarmReceiver::class.java).apply { putExtra(RestAlarmReceiver.EXTRA_KIND, kind) }

    // Two alarms need two request codes: a PendingIntent is told apart by its code and its intent's action and data, never by its extras.
    private fun pending(kind: String, request: Int, flags: Int, fill: Intent.() -> Unit = {}) =
        PendingIntent.getBroadcast(context, request, intent(kind).apply(fill), PendingIntent.FLAG_IMMUTABLE or flags)

    override fun schedule(plan: RestAlarmPlan) {
        val end = pending(RestAlarmReceiver.END, REQUEST_END, PendingIntent.FLAG_UPDATE_CURRENT) {
            putExtra(RestAlarmReceiver.EXTRA_ALERT, plan.alert.wire)
            putExtra(RestAlarmReceiver.EXTRA_CHIME, plan.startChime.wire)
            putExtra(RestAlarmReceiver.EXTRA_TEXT, plan.endText)
            putExtra(RestAlarmReceiver.EXTRA_TITLE, plan.afterEnd.title)
            putExtra(RestAlarmReceiver.EXTRA_SET, plan.afterEnd.text)
            putExtra(RestAlarmReceiver.EXTRA_FROM, plan.afterEnd.countUpFromMs)
        }
        set(plan.endAtMs, end)
        RestSoundService.hold(context, RestSoundService.REST)
        if (plan.warnAtMs != null) {
            val warn = pending(RestAlarmReceiver.WARN, REQUEST_WARN, PendingIntent.FLAG_UPDATE_CURRENT) {
                putExtra(RestAlarmReceiver.EXTRA_SECONDS, plan.warnSec)
                putExtra(RestAlarmReceiver.EXTRA_CHIME, plan.warnChime.wire)
            }
            set(plan.warnAtMs, warn)
        } else {
            drop(RestAlarmReceiver.WARN, REQUEST_WARN)
        }
    }

    private fun set(atMs: Long, pending: PendingIntent) {
        try {
            // USE_EXACT_ALARM is granted at install, so this is the usual path; the inexact alarm is for a build that lacks it.
            if (alarms.canScheduleExactAlarms()) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pending)
            else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pending)
        } catch (e: SecurityException) {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pending)
        }
    }

    private fun drop(kind: String, request: Int) {
        pending(kind, request, PendingIntent.FLAG_NO_CREATE)?.let {
            alarms.cancel(it)
            it.cancel()
        }
    }

    override fun cancel() {
        drop(RestAlarmReceiver.END, REQUEST_END)
        drop(RestAlarmReceiver.WARN, REQUEST_WARN)
        RestSoundService.release(context, RestSoundService.REST)
    }

    // The cardio countdown runs on a bike with the screen off: only an alarm can say it is over then.
    override fun scheduleCardio(atMs: Long, alert: RestAlert, chime: Chime) {
        set(atMs, pending(RestAlarmReceiver.CARDIO, REQUEST_CARDIO, PendingIntent.FLAG_UPDATE_CURRENT) {
            putExtra(RestAlarmReceiver.EXTRA_ALERT, alert.wire)
            putExtra(RestAlarmReceiver.EXTRA_CHIME, chime.wire)
        })
        if (alert != RestAlert.Vibrate) RestSoundService.hold(context, RestSoundService.CARDIO)
    }

    override fun cancelCardio() {
        drop(RestAlarmReceiver.CARDIO, REQUEST_CARDIO)
        RestSoundService.release(context, RestSoundService.CARDIO)
    }

    private companion object {
        const val REQUEST_END = 1
        const val REQUEST_WARN = 3
        const val REQUEST_CARDIO = 5
    }
}

/**
 * Fires for the alarms. Unless the app is on screen, the warning posts a short-lived alerting notification, and the end and the
 * cardio post theirs. The sound is played here, pausing other music, when [RestSoundService] is there to allow it, and is the
 * notification channel's otherwise. The end also always flips the ongoing notification from counting down to counting up.
 */
class RestAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val chime = Chime.of(intent.getStringExtra(EXTRA_CHIME))
        val alert = RestAlert.of(intent.getStringExtra(EXTRA_ALERT))
        val away = !AppVisibility.visible
        when (intent.getStringExtra(EXTRA_KIND)) {
            WARN -> if (away) {
                val play = RestSoundService.running
                RestNotification.postWarning(context, intent.getIntExtra(EXTRA_SECONDS, 10), chime, play)
                if (play) playChime(context, chime, duck = true)
            }
            CARDIO -> {
                val play = away && RestSoundService.running && alert != RestAlert.Vibrate
                if (away) RestNotification.postCardio(context, alert, chime, play)
                sound(context, play, chime, RestSoundService.CARDIO)
            }
            else -> {
                // What the receiver needs to flip the notification is in the intent, since the process may be a fresh one with no workout in it.
                val title = intent.getStringExtra(EXTRA_TITLE)
                val from = intent.getLongExtra(EXTRA_FROM, 0L)
                if (title != null && from > 0L) WorkoutNotification.post(context, WorkoutNotice(title, intent.getStringExtra(EXTRA_SET).orEmpty(), null, from))
                val play = away && RestSoundService.running && alert != RestAlert.Vibrate
                if (away) RestNotification.post(context, alert, intent.getStringExtra(EXTRA_TEXT).orEmpty(), chime, play)
                sound(context, play, chime, RestSoundService.REST)
            }
        }
    }

    /** Plays the end of a countdown if that falls to us, then lets the service go. */
    private fun sound(context: Context, play: Boolean, chime: Chime, hold: String) {
        val app = context.applicationContext
        if (play) playChime(app, chime) { RestSoundService.release(app, hold) } else RestSoundService.release(app, hold)
    }

    companion object {
        const val EXTRA_KIND = "qala.kind"
        const val EXTRA_ALERT = "qala.alert"
        const val EXTRA_CHIME = "qala.chime"
        const val EXTRA_TEXT = "qala.text"
        const val EXTRA_TITLE = "qala.title"
        const val EXTRA_SET = "qala.set"
        const val EXTRA_FROM = "qala.from"
        const val EXTRA_SECONDS = "qala.seconds"
        const val WARN = "warn"
        const val END = "end"
        const val CARDIO = "cardio"
    }
}
