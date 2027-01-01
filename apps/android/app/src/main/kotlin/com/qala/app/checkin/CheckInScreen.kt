package com.qala.app.checkin

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import com.qala.app.settings.KitField
import com.qala.app.settings.KitScale
import com.qala.app.settings.Meta
import com.qala.design.KitBox
import com.qala.design.KitHeader
import com.qala.design.KitRow
import com.qala.design.KitType
import com.qala.design.LocalBarClearance
import com.qala.design.PrimaryButton
import com.qala.design.Qala
import com.qala.design.QalaText

/**
 * The check-in (DESIGN 7.3) in the look of Real Kit's pushed screens, which the mock does not draw: the head, then a card each
 * for recovery (the mock's `.q-scale`, 0 to 10), soreness (1 to 4 for each muscle in [plan]) and one line of text, and Save
 * under them all where `.q-foot` sits. Every answer is one tap. Save hands the record to [onSave] and the shell goes back to
 * Today, where the rail has already moved on because it observes the snapshot.
 *
 * It scrolls on the shell's [scroll]; Save stays under the scroll, in reach however many muscles the day trains.
 */
@Composable
fun CheckInScreen(
    plan: CheckInPlan,
    scroll: ScrollState,
    onBack: () -> Unit,
    onSave: (CheckInSave) -> Unit,
) {
    var draft by rememberSaveable(plan.initialSoreness, stateSaver = CheckInDraft.Saver) {
        mutableStateOf(CheckInDraft(soreness = plan.initialSoreness))
    }
    var saving by rememberSaveable { mutableStateOf(false) }          // one tap, one record
    val focus = LocalFocusManager.current

    Column(Modifier.fillMaxSize()) {
        KitHeader("Check-in", small = plan.eyebrow, onBack = onBack)
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            KitBox("Recovery", trailing = { Hint("0 to 10") }) {
                KitScale(
                    labels = (0..10).map { it.toString() },
                    selected = draft.recovery,
                    onPick = { draft = draft.withRecovery(it) },
                    groupLabel = "Recovery",
                    describe = { "$it of 10" },
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    RecoveryAnchors.forEach { Meta(it, Modifier.padding(top = 4.dp)) }
                }
            }

            KitBox("Soreness", trailing = { Hint(if (plan.liftDay) "muscles today trains" else "muscles to check") }) {
                plan.muscles.forEachIndexed { i, muscle ->
                    SorenessRow(
                        muscle = muscle,
                        value = draft.soreness[muscle.id],
                        last = i == plan.muscles.lastIndex,
                        onPick = { draft = draft.withSoreness(muscle.id, it) },
                    )
                }
            }

            KitBox("Anything else?", trailing = { Hint("one line") }) {
                KitField(
                    value = draft.note,
                    onValueChange = { draft = draft.withNote(it) },
                    placeholder = "e.g. knee achy, short on time",
                    label = "Anything else, one line",
                    onDone = { focus.clearFocus() },
                )
            }

            // The mobility line on a day with no lift (DECISIONS U10): a tip, not a stage.
            if (plan.showTip) {
                KitBox("Rest-day tip") { QalaText(restDayTip(draft.soreness, plan.injured), style = KitType.ui(14f), color = Qala.colors.fg) }
            }
        }
        PrimaryButton(
            "Save check-in",
            onClick = {
                saving = true
                onSave(draft.toSave())
            },
            modifier = Modifier.navigationBarsPadding().padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 10.dp + LocalBarClearance.current),
            large = true,
            enabled = !saving,
        )
    }
}

/** The quiet words at the end of a card's header. */
@Composable
private fun Hint(text: String) = QalaText(text, style = KitType.mono(11f), color = Qala.colors.fgMuted, maxLines = 1)

@Composable
private fun SorenessRow(muscle: CheckInMuscle, value: Int?, last: Boolean, onPick: (Int) -> Unit) {
    KitRow(muscle.label, muscleHint(muscle, value), last = last, trailing = {
        KitScale(
            labels = listOf("1", "2", "3", "4"),
            selected = value?.minus(1),
            onPick = { onPick(it + 1) },
            groupLabel = "${muscle.label} soreness",
            describe = { "${it + 1}, ${SorenessMeaning[it]}" },
            modifier = Modifier.width(176.dp),
        )
    })
}
