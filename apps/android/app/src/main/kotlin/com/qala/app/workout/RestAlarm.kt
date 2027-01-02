package com.qala.app.workout

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.qala.app.MainActivity
import com.qala.app.R
import com.qala.data.model.Chime
import com.qala.data.model.RestAlert
import java.util.concurrent.atomic.AtomicInteger

/*
 * The notifications and alarms around a workout (D34, S45). The alarms belong to the OS, so they fire when the process is gone; the
 * rest itself is in the workout draft, so Rest comes back where it was. The store sets two alarms per running rest, the warning a few
 * seconds before the end and the end, and drops both when the rest ends. A third thing is not an alarm: one ongoing notification
 * for the whole workout, which shows the rest as a system chronometer counting down (and the elapsed time counting up the rest of
 * the time), so it keeps running with nothing of ours alive. The alerts show only while the app is not on screen: inside the app the
 * shell buzzes instead. [RestSoundService] holds a countdown only so that its sounds can pause other music; nothing depends on it.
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

/** The one ongoing notification of a workout, from its first warm-up action or its opening to its finish or discard. */
interface WorkoutNotifier {
    /** Shows [notice], replacing the one showing; null takes the notification down. */
    fun update(notice: WorkoutNotice?)

    /** Nothing: the default for a container that has no Android context. */
    object None : WorkoutNotifier {
        override fun update(notice: WorkoutNotice?) {}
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

/** The ongoing notification, posted by the store while the process is alive. */
class AndroidWorkoutNotifier(context: Context) : WorkoutNotifier {
    private val context = context.applicationContext

    override fun update(notice: WorkoutNotice?) {
        if (notice == null) WorkoutNotification.cancel(context) else WorkoutNotification.post(context, notice)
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

/** The alerts: "Rest is over" and the warning before it. They are separate from the ongoing notification, which never makes a sound. */
object RestNotification {
    private const val ID = 7001
    private const val WARN_ID = 7003
    private const val CARDIO_ID = 7004

    /** A channel's sound cannot be changed once it exists, so each chime has its own channel. The default chime keeps the first ids. */
    private fun suffix(chime: Chime) = if (chime == Chime.Default) "" else "-${chime.wire}"

    private fun named(name: String, chime: Chime) = if (chime == Chime.Default) name else "$name \u00B7 ${chime.label}"

    /** The channel for the end of a rest, made if need be. One per alert too, as vibration is fixed with the sound. */
    private fun endChannel(context: Context, manager: NotificationManager, alert: RestAlert, chime: Chime): String {
        val sound = if (alert == RestAlert.Vibrate) Chime.Default else chime
        val id = "rest-${alert.wire}${suffix(sound)}"
        val name = when (alert) {
            RestAlert.Vibrate -> "Rest timer, vibrate"
            RestAlert.Sound -> "Rest timer, sound"
            RestAlert.Both -> "Rest timer, sound and vibrate"
        }
        manager.createNotificationChannel(
            NotificationChannel(id, named(name, sound), NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Tells you the rest is over while Qala is in the background."
                enableVibration(alert != RestAlert.Sound)
                if (alert == RestAlert.Vibrate) setSound(null, null) else setSound(sound.soundUri(context), ChimeAudio)
            },
        )
        return id
    }

    /** The warning is one short buzz and its chime, whatever the alert for the end is. */
    private fun warnChannel(context: Context, manager: NotificationManager, chime: Chime): String {
        val id = "rest-warning${suffix(chime)}"
        manager.createNotificationChannel(
            NotificationChannel(id, named("Rest warning", chime), NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "A short buzz and a sound a few seconds before a rest ends, while Qala is in the background."
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 120)
                setSound(chime.soundUri(context), ChimeAudio)
            },
        )
        return id
    }

    /** For an alert Qala plays itself: the notification shows, and buzzes when [buzz], with no sound of its own. */
    private fun quietChannel(context: Context, manager: NotificationManager, buzz: Boolean, importance: Int): String {
        val id = "rest-quiet-$importance-$buzz"
        manager.createNotificationChannel(
            NotificationChannel(id, if (buzz) "Rest alerts, sound and vibrate" else "Rest alerts, sound", importance).apply {
                description = "Rest alerts whose sound Qala plays itself, pausing other music."
                enableVibration(buzz)
                if (buzz && importance == NotificationManager.IMPORTANCE_DEFAULT) vibrationPattern = longArrayOf(0, 120)
                setSound(null, null)
            },
        )
        return id
    }

    private fun channel(context: Context, manager: NotificationManager, alert: RestAlert, chime: Chime, played: Boolean) =
        if (played) quietChannel(context, manager, alert != RestAlert.Sound, NotificationManager.IMPORTANCE_HIGH)
        else endChannel(context, manager, alert, chime)

    private fun open(context: Context) = PendingIntent.getActivity(
        context, 2,
        Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_WORKOUT, true),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun post(context: Context, alert: RestAlert, text: String, chime: Chime, played: Boolean) {
        val manager = context.getSystemService(NotificationManager::class.java)
        val notification = Notification.Builder(context, channel(context, manager, alert, chime, played))
            .setSmallIcon(R.drawable.ic_stat_rest)
            .setContentTitle("Rest is over")
            .setContentText(text)
            .setCategory(Notification.CATEGORY_ALARM)
            .setContentIntent(open(context))
            .setAutoCancel(true)
            .build()
        manager.notify(ID, notification)
    }

    /** "Cardio is done": the warm-up's countdown ran out while the app was in the background, as the Alert setting says. */
    fun postCardio(context: Context, alert: RestAlert, chime: Chime, played: Boolean) {
        val manager = context.getSystemService(NotificationManager::class.java)
        val notification = Notification.Builder(context, channel(context, manager, alert, chime, played))
            .setSmallIcon(R.drawable.ic_stat_rest)
            .setContentTitle("Cardio is done")
            .setContentText("On to soft tissue and mobility.")
            .setCategory(Notification.CATEGORY_ALARM)
            .setContentIntent(open(context))
            .setAutoCancel(true)
            .build()
        manager.notify(CARDIO_ID, notification)
    }

    /** "Rest ends in 10 s": gone by itself after those seconds, so a warning that was missed does not sit in the shade. */
    fun postWarning(context: Context, seconds: Int, chime: Chime, played: Boolean) {
        val manager = context.getSystemService(NotificationManager::class.java)
        val id = if (played) quietChannel(context, manager, true, NotificationManager.IMPORTANCE_DEFAULT) else warnChannel(context, manager, chime)
        val notification = Notification.Builder(context, id)
            .setSmallIcon(R.drawable.ic_stat_rest)
            .setContentTitle("Rest ends in $seconds s")
            .setCategory(Notification.CATEGORY_ALARM)
            .setContentIntent(open(context))
            .setAutoCancel(true)
            .setTimeoutAfter(seconds * 1000L)
            .build()
        manager.notify(WARN_ID, notification)
    }

    fun clear(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.cancel(ID)
        manager.cancel(WARN_ID)
        manager.cancel(CARDIO_ID)
    }
}

/**
 * The ongoing notification of a workout: low importance, so it never sounds or pops up, with a system chronometer that counts
 * down during a rest and up the rest of the time. On Android 16 and later it asks to be a Live Update, which puts the clock on the
 * status bar and the lock screen. Tapping it opens the workout, or Rest while one is running.
 */
object WorkoutNotification {
    const val ID = 7002
    private const val CHANNEL = "workout"

    private var last: Notification? = null

    /** Whether a workout's notification is up. */
    val posted: Boolean get() = last != null

    /** The notification as it reads now, for the service that shows it while a countdown runs. */
    fun current(context: Context): Notification = last ?: build(context, WorkoutNotice("Workout", "Rest timer", null, System.currentTimeMillis()))

    fun post(context: Context, notice: WorkoutNotice) {
        val notification = build(context, notice)
        last = notification
        context.getSystemService(NotificationManager::class.java).notify(ID, notification)
    }

    private fun build(context: Context, notice: WorkoutNotice): Notification {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Workout in progress", NotificationManager.IMPORTANCE_LOW).apply {
                description = "The time of the workout, and the rest counting down between sets."
                setShowBadge(false)
            },
        )
        val open = PendingIntent.getActivity(
            context, 4,
            Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_WORKOUT, true),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val countDown = notice.countDownToMs != null
        val builder = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_rest)
            .setContentTitle(notice.title)
            .setContentText(notice.text)
            .setCategory(Notification.CATEGORY_STOPWATCH)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setLocalOnly(true)
            .setShowWhen(true)
            .setUsesChronometer(true)
            .setChronometerCountDown(countDown)
            .setWhen(notice.countDownToMs ?: notice.countUpFromMs)
        // The request is Android 16 QPR2 (API 36.1) and later; before it the notification is an ordinary ongoing one.
        if (Build.VERSION.SDK_INT >= 36 && Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.BAKLAVA_1) builder.setRequestPromotedOngoing(true)
        return builder.build()
    }

    fun cancel(context: Context) {
        last = null
        context.getSystemService(NotificationManager::class.java).cancel(ID)
    }
}
