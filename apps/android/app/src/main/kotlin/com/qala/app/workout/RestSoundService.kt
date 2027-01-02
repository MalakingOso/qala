package com.qala.app.workout

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import java.util.concurrent.ConcurrentHashMap

/**
 * Runs while a rest or the cardio counts down, only so that their sounds can pause other music: Android refuses audio focus to an
 * app with nothing on screen and no foreground service that was started while it had. It shows the workout's own notification, so
 * there is nothing new in the shade. Without it (the process was killed) the alerts fall back to their notification's own sound.
 */
class RestSoundService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            startForeground(WorkoutNotification.ID, WorkoutNotification.current(this), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            running = true
        } catch (e: IllegalStateException) {
            // The app left the screen before the service was up.
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = false
        // The workout's notification outlives the countdown, unless the workout is over.
        stopForeground(if (WorkoutNotification.posted) STOP_FOREGROUND_DETACH else STOP_FOREGROUND_REMOVE)
    }

    companion object {
        const val REST = "rest"
        const val CARDIO = "cardio"

        @Volatile
        var running = false
            private set

        private val holds = ConcurrentHashMap.newKeySet<String>()

        /** [who] has a countdown running. Only a visible app may start the service, which is when countdowns start. */
        fun hold(context: Context, who: String) {
            holds.add(who)
            if (!AppVisibility.visible) return
            try {
                context.startService(Intent(context, RestSoundService::class.java))
            } catch (e: IllegalStateException) {
                // Left the screen in between: the notification will make the sound.
            }
        }

        fun release(context: Context, who: String) {
            if (holds.remove(who) && holds.isEmpty()) context.stopService(Intent(context, RestSoundService::class.java))
        }
    }
}
