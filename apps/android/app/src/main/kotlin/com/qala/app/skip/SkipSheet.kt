package com.qala.app.skip

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.qala.app.LocalAppContainer
import com.qala.app.settings.KitField
import com.qala.app.settings.Meta
import com.qala.app.settings.SwitchRow
import com.qala.app.today.muscleName
import com.qala.data.model.SkipReason
import com.qala.design.KitGrid
import com.qala.design.KitLink
import com.qala.design.KitType
import com.qala.design.PrimaryButton
import com.qala.design.Qala
import com.qala.design.QalaIcons
import com.qala.design.QalaSheet
import com.qala.design.QalaText
import com.qala.design.SecondaryButton
import kotlinx.coroutines.launch

/** Whether the skip sheet is open, and what it was opened for. It lives in the shell's Today state, over the window. */
@Stable
class SkipSheetState {
    var open by mutableStateOf(false)
        private set

    /** The request the sheet was last opened with; kept while it slides away so the body does not change under it. */
    var request by mutableStateOf<SkipRequest?>(null)
        private set

    /** Counts openings, so each one starts from the request's draft even when the request is the same object as last time. */
    var opening by mutableIntStateOf(0)
        private set

    fun show(request: SkipRequest) {
        this.request = request
        opening += 1
        open = true
    }

    fun close() {
        open = false
    }
}

fun skipIcon(reason: SkipReason): ImageVector = when (reason) {
    SkipReason.Break -> QalaIcons.Sunset
    SkipReason.Vacation -> QalaIcons.TreePalm
    SkipReason.Sick -> QalaIcons.Thermometer
    SkipReason.Injured -> QalaIcons.Bandage
    SkipReason.Scheduling -> QalaIcons.CalendarOff
}

/**
 * The skip sheet, as the mock's (mockups/gym-punk/more.js, `sheetFor`): the reasons as chips, the muscle chips only under
 * Injured, a live "what happens" box, how long, and an optional note. Confirm writes through the availability repository
 * on the container's scope (a one-day skip or the persistent status, see [confirmWrites]) and closes. System Back closes
 * the sheet before it leaves Today.
 */
@Composable
fun SkipSheet(state: SkipSheetState, modifier: Modifier = Modifier) {
    val request = state.request ?: return
    val container = LocalAppContainer.current
    // A fresh draft for each opening; the sheet keeps composing while it slides away, so a close does not reset it.
    var draft by remember(request, state.opening) { mutableStateOf(request.draft) }
    var noteOpen by remember(request, state.opening) { mutableStateOf(request.draft.note.isNotEmpty()) }
    val focus = LocalFocusManager.current

    fun confirm() {
        if (!draft.valid) return
        val writes = confirmWrites(draft, request.date, request.status)
        container.scope.launch { container.availability.apply(writes) }
        focus.clearFocus()
        state.close()
    }

    QalaSheet(
        open = state.open,
        title = request.title,
        onClose = { focus.clearFocus(); state.close() },
        modifier = modifier,
        footer = {
            PrimaryButton(confirmLabel(draft, request.mode), onClick = ::confirm, enabled = draft.valid)
            Spacer(Modifier.height(6.dp))
            SecondaryButton(dismissLabel(request.mode), onClick = { focus.clearFocus(); state.close() })
        },
    ) {
        val c = Qala.colors
        // `.q-grid*` has 4 dp above and 10 below.
        val grid = Modifier.padding(top = 4.dp, bottom = 10.dp).selectableGroup()
        KitGrid(
            SkipReasons.map { it to reasonTitle(it) },
            columns = 2,
            isOn = { it == draft.reason },
            onTap = { draft = draft.withReason(it) },
            modifier = grid.semantics { contentDescription = "Why skip?" },
        )

        if (draft.reason == SkipReason.Injured) {
            Meta("Which muscle?", Modifier.semantics { heading() })
            KitGrid(
                InjuryMuscles.map { it to muscleName(it) },
                columns = 3,
                isOn = { it == draft.muscle },
                onTap = { draft = draft.withMuscle(it) },
                modifier = grid.semantics { contentDescription = "Which muscle?" },
            )
        }

        if (draft.reason == SkipReason.Vacation) {
            SwitchRow(
                "Bodyweight workout while away",
                draft.vacationWorkout,
                { draft = draft.withVacationWorkout(it) },
                sub = "Zero-equipment Full Body A/B/C on demand",
            )
        }

        QalaText(
            buildAnnotatedString {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("What happens. ") }
                append(whatHappens(draft.reason, draft.muscle, draft.span, container.shiftRules.getValue(draft.reason), draft.vacationWorkout))
            },
            Modifier
                .fillMaxWidth()
                .padding(bottom = 10.dp)
                .background(c.fg.copy(alpha = 0.1f), RoundedCornerShape(12.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
            KitType.ui(12.5f),
            c.fg,
        )

        Meta("How long?", Modifier.semantics { heading() })
        KitGrid(
            SkipSpan.entries.map { it to it.label },
            columns = 4,
            isOn = { it == draft.span },
            onTap = { draft = draft.withSpan(it) },
            modifier = grid.semantics { contentDescription = "How long?" },
        )

        if (noteOpen) {
            KitField(
                value = draft.note,
                onValueChange = { draft = draft.withNote(it) },
                placeholder = "e.g. left knee, flights Tuesday",
                label = "Note, optional",
                modifier = Modifier.padding(top = 2.dp, bottom = 6.dp),
                onDone = { focus.clearFocus() },
            )
        } else {
            KitLink("Add a note", { noteOpen = true }, Modifier.align(Alignment.CenterHorizontally))
        }
    }
}
