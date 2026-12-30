package com.qala.app.workout

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Handler
import android.os.Looper
import com.qala.app.R
import com.qala.data.model.Chime

/** The rest timer's sounds: where each chime's file is, and playing one. The files come from `scripts/make_chimes.py`. */
val ChimeAudio: AudioAttributes =
    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()

/** The app's own file for a chime; null for [Chime.Default], which is the phone's. */
private val Chime.file: Int?
    get() = when (this) {
        Chime.Default -> null
        Chime.Pips -> R.raw.chime_pips
        Chime.Bell -> R.raw.chime_bell
        Chime.Marimba -> R.raw.chime_marimba
        Chime.Rise -> R.raw.chime_rise
        Chime.Bowl -> R.raw.chime_bowl
        Chime.Buzzer -> R.raw.chime_buzzer
    }

/** By name, not by id: a notification channel keeps this address across updates, and ids move between builds. */
fun Chime.soundUri(context: Context): Uri =
    file?.let { Uri.parse("android.resource://${context.packageName}/raw/${context.resources.getResourceEntryName(it)}") }
        ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)

private var playing: Ringtone? = null

/** Plays [chime] on the notification stream, cutting off the one still sounding. */
fun playChime(context: Context, chime: Chime) {
    playing?.stop()
    playing = RingtoneManager.getRingtone(context.applicationContext, chime.soundUri(context))?.also {
        it.audioAttributes = ChimeAudio
        it.play()
    }
}

/** The warning's sound: its default is a soft tick, not the phone's notification sound. */
fun playWarning(context: Context, chime: Chime) {
    if (chime != Chime.Default) return playChime(context, chime)
    try {
        val tone = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 30)
        tone.startTone(ToneGenerator.TONE_PROP_BEEP, 60)
        Handler(Looper.getMainLooper()).postDelayed({ tone.release() }, 160L)
    } catch (e: RuntimeException) {
        // No tone to play on this device: the buzz was the warning.
    }
}
