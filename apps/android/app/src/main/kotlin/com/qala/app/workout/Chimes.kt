package com.qala.app.workout

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import com.qala.app.R
import com.qala.data.model.Chime

/** The rest timer's sounds: where each chime's file is, and playing one. The files come from `scripts/make_chimes.py`. */
val ChimeAudio: AudioAttributes =
    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()

/** The app's own file for a chime; null for [Chime.Default], which is the phone's. */
private val Chime.file: Int?
    get() = when (this) {
        Chime.Default -> null
        Chime.Imperial -> R.raw.chime_imperial
        Chime.Nuclear -> R.raw.chime_nuclear
        Chime.Horn -> R.raw.chime_horn
        Chime.RingBell -> R.raw.chime_ringbell
    }

/** By name, not by id: a notification channel keeps this address across updates, and ids move between builds. */
fun Chime.soundUri(context: Context): Uri =
    file?.let { Uri.parse("android.resource://${context.packageName}/raw/${context.resources.getResourceEntryName(it)}") }
        ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)

private var playing: MediaPlayer? = null
private var focus: AudioFocusRequest? = null

/**
 * Plays [chime], cutting off the one still sounding. Other music pauses for it, or with [duck] only turns down, and comes back when
 * it is over. [onDone] runs then, or at once when there was nothing to play. With nothing of Qala's on screen the focus is only
 * granted while [RestSoundService] runs.
 */
fun playChime(context: Context, chime: Chime, duck: Boolean = false, onDone: () -> Unit = {}) {
    val app = context.applicationContext
    val audio = app.getSystemService(AudioManager::class.java)
    stopChime(audio)
    val player = MediaPlayer()
    try {
        player.setAudioAttributes(ChimeAudio)
        player.setDataSource(app, chime.soundUri(app))
        player.setWakeMode(app, PowerManager.PARTIAL_WAKE_LOCK)
        player.prepare()
    } catch (e: Exception) {
        // A phone sound that has been deleted, or no output to play on: the buzz was the alert.
        player.release()
        onDone()
        return
    }
    val done = {
        if (playing === player) {
            stopChime(audio)
            onDone()
        }
    }
    player.setOnCompletionListener { done() }
    player.setOnErrorListener { _, _, _ -> done(); true }
    // On silent and vibrate the chime is not heard, so the music is left alone.
    if (audio.ringerMode == AudioManager.RINGER_MODE_NORMAL) {
        val gain = if (duck) AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK else AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
        focus = AudioFocusRequest.Builder(gain).setAudioAttributes(ChimeAudio).build().also { audio.requestAudioFocus(it) }
    }
    playing = player
    player.start()
}

private fun stopChime(audio: AudioManager) {
    playing?.release()
    playing = null
    focus?.let(audio::abandonAudioFocusRequest)
    focus = null
}

/** The warning's sound: its default is a soft tick, not the phone's notification sound. */
fun playWarning(context: Context, chime: Chime) {
    if (chime != Chime.Default) return playChime(context, chime, duck = true)
    try {
        val tone = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 30)
        tone.startTone(ToneGenerator.TONE_PROP_BEEP, 60)
        Handler(Looper.getMainLooper()).postDelayed({ tone.release() }, 160L)
    } catch (e: RuntimeException) {
        // No tone to play on this device: the buzz was the warning.
    }
}
