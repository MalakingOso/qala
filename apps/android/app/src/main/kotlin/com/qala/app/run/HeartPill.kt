package com.qala.app.run

import androidx.compose.animation.core.withInfiniteAnimationFrameMillis
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.qala.app.LocalPush
import com.qala.app.Route
import com.qala.app.settings.SettingsSection
import com.qala.design.Kit
import com.qala.design.KitType
import com.qala.design.QalaIcon
import com.qala.design.QalaIcons
import com.qala.design.QalaText
import com.qala.design.animationsEnabled
import com.qala.design.kitSurface
import kotlin.math.PI
import kotlin.math.sin

/** The strap's reading on a run: a red pill whose heart beats at the rate it shows. A tap opens the settings the strap is picked in. */
@Composable
internal fun HeartPill(bpm: Int, modifier: Modifier = Modifier) {
    val push = LocalPush.current
    val context = LocalContext.current
    val rate by rememberUpdatedState(bpm)
    var beat by remember { mutableFloatStateOf(1f) }
    // The phase is carried from frame to frame, so a new reading changes the speed without restarting the beat.
    LaunchedEffect(Unit) {
        if (!animationsEnabled(context)) return@LaunchedEffect
        var last = 0L
        var phase = 0f
        while (true) {
            withInfiniteAnimationFrameMillis { now ->
                if (last != 0L) phase = (phase + (now - last) * rate.coerceIn(30, 220) / 60_000f) % 1f
                last = now
                // A quick swell at the top of each beat, then rest until the next.
                beat = if (phase < Swell) 1f + 0.3f * sin(phase / Swell * PI).toFloat() else 1f
            }
        }
    }
    Row(
        modifier
            .clip(RoundedCornerShape(Kit.PillRadius))
            .clickable(role = Role.Button, onClickLabel = "Open heart rate strap settings") { push(Route.SettingsPage(SettingsSection.Running.name)) }
            .kitSurface(Kit.Red, Kit.PillRadius)
            .padding(start = 18.dp, end = 20.dp, top = 8.dp, bottom = 8.dp)
            .semantics(mergeDescendants = true) { contentDescription = "Heart rate $bpm beats per minute" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        QalaIcon(
            QalaIcons.HeartPulse, null,
            Modifier.graphicsLayer { scaleX = beat; scaleY = beat },
            size = 30.dp, tint = Kit.Cream,
        )
        QalaText(bpm.toString(), style = KitType.title(32, 1.05f).ticking(), color = Kit.Cream, maxLines = 1)
        QalaText("bpm", style = KitType.mono(12f), color = Kit.Cream, maxLines = 1)
    }
}

private const val Swell = 0.35f
