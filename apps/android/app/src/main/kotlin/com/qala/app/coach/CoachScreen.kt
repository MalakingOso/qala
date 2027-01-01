package com.qala.app.coach

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.qala.app.settings.KitField
import com.qala.app.settings.Meta
import com.qala.app.workout.PlateMath
import com.qala.app.workout.plateLine
import com.qala.data.model.BarKind
import com.qala.data.model.GymSettings
import com.qala.design.CapsText
import com.qala.design.KitBox
import com.qala.design.KitRow
import com.qala.design.KitTitle
import com.qala.design.KitType
import com.qala.design.LocalBarClearance
import com.qala.design.OnCard
import com.qala.design.PrimaryButton
import com.qala.design.Qala
import com.qala.design.QalaText
import com.qala.design.SecondaryButton
import com.qala.design.Wash
import com.qala.design.kitCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Coach (DESIGN 7.11, DECISIONS U8) in the look of Real Kit's tab screens, which the mock does not draw: the 56 sp title with
 * where the coach runs, the day it is looking at in a mono line, the thread as dark cards (the coach's suggested change next
 * to the engine's), and the composer under the scroll, over the tab island. It reads the [store] and writes only through it.
 * A coach that cannot answer shows [UnavailableCard] under the thread and nothing else changes: the tabs, the composer and
 * every other screen keep working.
 *
 * It scrolls on the shell's [scroll]. A new turn brings the end of the thread into view.
 */
@Composable
fun CoachScreen(
    store: CoachStore,
    day: CoachDay,
    gym: GymSettings,
    scroll: ScrollState,
) {
    val state by store.state.collectAsState()
    var draft by rememberSaveable { mutableStateOf("") }
    val focus = LocalFocusManager.current

    // Keep the newest turn in view: when a turn arrives, or the unavailable card appears, or the screen opens on a thread.
    LaunchedEffect(state.messages.size, state.sending, state.unavailable) {
        if (state.messages.isEmpty() && state.unavailable == null) return@LaunchedEffect
        withFrameNanos { }
        withFrameNanos { }          // the second frame is the one laid out with the new turn
        scroll.animateScrollTo(scroll.maxValue)
    }

    fun send(text: String) {
        if (text.isBlank() || state.sending) return
        store.send(text, day.context)
        draft = ""
        focus.clearFocus()
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll)) {
            KitTitle("Coach") { CoachStatus(state.unavailable) }
            ContextChips(day.chips)
            Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Thread(state, day, gym, store)
                state.unavailable?.let { UnavailableCard(it, state.detail, onRetry = store::retry, retrying = state.sending) }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 8.dp + LocalBarClearance.current),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            KitField(
                value = draft,
                onValueChange = { draft = it.take(CoachStore.MaxMessageChars) },
                placeholder = "Ask about training, recovery...",
                label = "Ask the coach",
                modifier = Modifier.weight(1f),
                onDone = { send(draft) },
            )
            PrimaryButton("Send", { send(draft) }, Modifier.width(104.dp).height(44.dp), enabled = !state.sending && draft.isNotBlank())
        }
    }
}

/** The status at the head's end, on the title's baseline: a teal dot while the coach answers, a dimmed one once it can't. */
@Composable
private fun CoachStatus(unavailable: Why?) {
    val c = Qala.colors
    Row(Modifier.padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).background(if (unavailable == null) Wash.Teal else c.fg.copy(alpha = 0.4f), CircleShape))
        QalaText(coachStatus(unavailable), style = KitType.mono(11f), color = c.fgMuted, maxLines = 1)
    }
}

/** The day's facts in a line under the head. They are not controls, so they do not look like any. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ContextChips(chips: List<String>) {
    if (chips.isEmpty()) return
    FlowRow(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 10.dp)) {
        chips.forEachIndexed { i, chip ->
            if (i > 0) QalaText(" · ", style = KitType.mono(11.5f), color = Qala.colors.fgMuted)
            QalaText(chip, style = KitType.mono(11.5f), color = Qala.colors.fgMuted)
        }
    }
}

/** The turns, or the way in while there are none. */
@Composable
private fun Thread(state: CoachState, day: CoachDay, gym: GymSettings, store: CoachStore) {
    if (state.messages.isEmpty()) {
        EmptyThread(day, enabled = !state.sending) { store.send(it, day.context) }
        return
    }
    state.messages.forEach { m ->
        Bubble(m)
        m.card?.let { card -> SuggestionCardView(card, day, gym) { store.decide(m.id, it) } }
    }
    if (state.sending) Thinking()
}

/** The coach's opening line and a few questions to start from: tapping one asks it. */
@Composable
private fun EmptyThread(day: CoachDay, enabled: Boolean, onAsk: (String) -> Unit) {
    KitBox {
        QalaText(
            "Ask about today's session, how you are recovering, or a number you don't understand. Anything it suggests as a change comes back as a card you can accept or keep the engine's.",
            Modifier.padding(bottom = 6.dp),
            KitType.ui(14f),
            Qala.colors.fg,
        )
        day.starters.forEachIndexed { i, question ->
            KitRow(question, onClick = if (enabled) ({ onAsk(question) }) else null, last = i == day.starters.lastIndex)
        }
    }
}

/**
 * One turn: a card, yours at the end side and the coach's at the start, each as wide as its words up to 300 dp. It is the
 * mock's card, but not [KitBox] itself, which always fills the width.
 */
@Composable
private fun Bubble(m: CoachMessage) {
    OnCard {
        val mine = m.who == Who.You
        Column(Modifier.fillMaxWidth(), horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
            Column(
                Modifier
                    .widthIn(max = 300.dp)
                    .kitCard()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                CapsText(if (mine) "You" else "Coach", style = KitType.title(12, 1.35f), color = Qala.colors.fg)
                QalaText(m.text, Modifier.padding(top = 4.dp), KitType.ui(14f), Qala.colors.fg)
            }
        }
    }
}

/** A line under the thread while a request is out. The composer stays usable for typing; only Send waits. */
@Composable
private fun Thinking() {
    Meta("Coach is thinking", Modifier.semantics { liveRegion = LiveRegionMode.Polite })
}

/** The coach's suggested change next to the engine's, with plates when the lift takes them, the limits and the two choices. */
@Composable
private fun SuggestionCardView(card: SuggestionCard, day: CoachDay, gym: GymSettings, onDecide: (Decision) -> Unit) {
    val s = card.suggestion
    val bar = day.bar?.takeIf { gym.rest.showPlates && s.engine.unit == "lb" }
    // The plate math is Rust and synchronous, so it runs off the main thread and the card fills the lines in when it has them.
    val engineLine = platesLine(s.engine, gym, bar)
    val coachLine = platesLine(s.coach, gym, bar)

    KitBox("Suggested change") {
        QalaText(s.title, Modifier.semantics { heading() }, KitType.ui(14f, FontWeight.SemiBold), Qala.colors.fg)
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            NumbersCell("Engine", s.engine, engineLine, coach = false, modifier = Modifier.weight(1f))
            NumbersCell("Coach", s.coach, coachLine, coach = true, modifier = Modifier.weight(1f))
        }
        QalaText(s.reason, Modifier.padding(top = 10.dp), KitType.ui(14f), Qala.colors.fg)
        Meta(limitsLine(card.limits), Modifier.padding(top = 4.dp))
        val done = decisionLine(card.decision)
        if (done == null) {
            Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SecondaryButton("Keep engine", { onDecide(Decision.KeepEngine) }, Modifier.weight(1f))
                PrimaryButton("Use coach", { onDecide(Decision.UseCoach) }, Modifier.weight(1f).height(44.dp))
            }
        } else {
            QalaText(done, style = KitType.ui(14f, FontWeight.SemiBold), color = Qala.colors.fg)
        }
    }
}

/** The plates for [n] on [bar] from the lifter's inventory; null while the math runs, and with no bar (a lift with no plates, or Settings hides them). */
@Composable
private fun platesLine(n: CoachNumbers, gym: GymSettings, bar: BarKind?): String? {
    val line by produceState<String?>(null, bar, n.weight, gym.plates) {
        value = if (bar == null) null else withContext(Dispatchers.Default) {
            PlateMath.hint(n.weight, gym.plates, bar)?.let { plateLine(n.weight, it) }
        }
    }
    return line
}

/** One side of the comparison, in a rounded outline; the coach's is the brighter one. */
@Composable
private fun NumbersCell(label: String, n: CoachNumbers, plates: String?, coach: Boolean, modifier: Modifier) {
    val c = Qala.colors
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier
            .border(2.dp, if (coach) c.fg else c.fg.copy(alpha = 0.32f), shape)
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        CapsText(label, style = KitType.title(12, 1.35f), color = c.fg)
        QalaText(weightFigure(n), style = KitType.title(26, 1.15f), color = c.fg, maxLines = 1)
        QalaText(setsLine(n), style = KitType.mono(11.5f), color = c.fgMuted)
        if (plates != null) QalaText(plates, style = KitType.mono(11.5f), color = c.fgMuted)
    }
}

/**
 * Shown under the thread when a question could not be answered: why, that the rest of the app is unaffected, and Try again.
 * A live region, so TalkBack says it when it appears.
 */
@Composable
fun UnavailableCard(why: Why, detail: String?, onRetry: () -> Unit, retrying: Boolean) {
    val copy = unavailableCopy(why)
    KitBox("Coach", Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
        QalaText(copy.title, Modifier.semantics { heading() }, KitType.ui(14f, FontWeight.SemiBold), Qala.colors.fg)
        QalaText(copy.body, Modifier.padding(top = 4.dp), KitType.ui(14f), Qala.colors.fg)
        if (!detail.isNullOrBlank()) Meta(detail, Modifier.padding(top = 4.dp))
        SecondaryButton(if (retrying) "Asking" else "Try again", onRetry, Modifier.padding(top = 8.dp), enabled = !retrying)
    }
}
