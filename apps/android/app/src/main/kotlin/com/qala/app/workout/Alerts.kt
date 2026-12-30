package com.qala.app.workout

import android.content.Context
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import com.qala.data.model.Chime
import com.qala.data.model.RestAlert

/**
 * What the app does in the hand when a timer says something (S45): the warning a few seconds before a rest ends is one short buzz
 * and a short sound, the end follows the Alert setting (a buzz, the start chime, or both). The haptic goes through the view,
 * so no VIBRATE permission is asked for. These only run while the app is on screen; out of it the notifications do the same.
 */
class Alerts(private val context: Context, private val haptic: HapticFeedback) {
    /** One short buzz and a soft tick. */
    fun warn(chime: Chime) {
        haptic.performHapticFeedback(HapticFeedbackType.Confirm)
        playWarning(context, chime)
    }

    /** The end of a rest, or of the cardio countdown, as the Alert setting says. */
    fun over(alert: RestAlert, chime: Chime) {
        if (alert != RestAlert.Sound) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        if (alert != RestAlert.Vibrate) playChime(context, chime)
    }
}
