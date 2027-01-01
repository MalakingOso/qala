package com.qala.app.stats

import com.qala.design.KitSwitch
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.qala.app.today.trimNumber
import com.qala.design.KitBox
import com.qala.design.KitType
import com.qala.design.Qala
import com.qala.design.QalaText
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/*
 * The stats screens: Progress (strength per main lift and its rack of plate marks, this week's sets by muscle, the weeks of running),
 * Body (the weigh-in, readiness and body weight) and Session complete. Progress and Body follow mockups/gym-punk. Left out on Android
 * (DECISIONS S42): reps against intensity, the Beamer 85% chart, the recovery body map and fatigue by muscle.
 */

/** "Nov 9" from a local date. */
internal fun dayLabel(date: String): String =
    LocalDate.parse(date.take(10)).let { "${it.month.getDisplayName(TextStyle.SHORT, Locale.US)} ${it.dayOfMonth}" }

internal fun tenth(v: Double) = Math.round(v * 10) / 10.0

/** [v] to a tenth, without a trailing ".0". */
internal fun fig(v: Double) = trimNumber(tenth(v))

/** The link in a card's header that swaps its chart, named [title], for the same numbers as rows and back. */
@Composable
internal fun TableLink(title: String, table: Boolean, onToggle: () -> Unit) {
    KitSwitch(
        "Chart", "Table", table,
        onToggle,
        Modifier.semantics { contentDescription = "Show $title as a ${if (table) "chart" else "table"}" },
    )
}

/** A card with one line for what is loading or missing. */
@Composable
internal fun Note(text: String) {
    KitBox { QalaText(text, style = KitType.ui(13f, italic = true), color = Qala.colors.fgMuted) }
}
