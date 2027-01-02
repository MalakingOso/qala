package com.qala.app.workout

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.qala.app.MainActivity
import com.qala.app.R
import com.qala.data.model.Chime
import com.qala.data.model.RestAlert

/** The one ongoing notification of a workout, from its first warm-up action or its opening to its finish or discard. */
interface WorkoutNotifier {
    /** Shows [notice], replacing the one showing; null takes the notification down. */
    fun update(notice: WorkoutNotice?)

    /** Nothing: the default for a container that has no Android context. */
    object None : WorkoutNotifier {
        override fun update(notice: WorkoutNotice?) {}
    }
}

/** The ongoing notification, posted by the store while the process is alive. */
class AndroidWorkoutNotifier(context: Context) : WorkoutNotifier {
    private val context = context.applicationContext

    override fun update(notice: WorkoutNotice?) {
        if (notice == null) WorkoutNotification.cancel(context) else WorkoutNotification.post(context, notice)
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
    private fun quietChannel(manager: NotificationManager, buzz: Boolean, importance: Int): String {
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
        if (played) quietChannel(manager, alert != RestAlert.Sound, NotificationManager.IMPORTANCE_HIGH)
        else endChannel(context, manager, alert, chime)

    private fun open(context: Context) = PendingIntent.getActivity(
        context, 2,
        Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_WORKOUT, true),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** An alarm's notification on [channel]: tapping it opens the workout and takes it down. */
    private fun alarm(context: Context, channel: String, title: String) = Notification.Builder(context, channel)
        .setSmallIcon(R.drawable.ic_stat_rest)
        .setContentTitle(title)
        .setCategory(Notification.CATEGORY_ALARM)
        .setContentIntent(open(context))
        .setAutoCancel(true)

    private fun manager(context: Context) = context.getSystemService(NotificationManager::class.java)

    fun post(context: Context, alert: RestAlert, text: String, chime: Chime, played: Boolean) {
        val manager = manager(context)
        manager.notify(ID, alarm(context, channel(context, manager, alert, chime, played), "Rest is over").setContentText(text).build())
    }

    /** "Cardio is done": the warm-up's countdown ran out while the app was in the background, as the Alert setting says. */
    fun postCardio(context: Context, alert: RestAlert, chime: Chime, played: Boolean) {
        val manager = manager(context)
        val notification = alarm(context, channel(context, manager, alert, chime, played), "Cardio is done").setContentText("On to soft tissue and mobility.")
        manager.notify(CARDIO_ID, notification.build())
    }

    /** "Rest ends in 10 s": gone by itself after those seconds, so a warning that was missed does not sit in the shade. */
    fun postWarning(context: Context, seconds: Int, chime: Chime, played: Boolean) {
        val manager = manager(context)
        val id = if (played) quietChannel(manager, true, NotificationManager.IMPORTANCE_DEFAULT) else warnChannel(context, manager, chime)
        manager.notify(WARN_ID, alarm(context, id, "Rest ends in $seconds s").setTimeoutAfter(seconds * 1000L).build())
    }

    fun clear(context: Context) {
        val manager = manager(context)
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
