package com.qala.app.allex

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.qala.app.LocalAppContainer
import com.qala.app.workout.AddExerciseSheet
import com.qala.data.program.VacationProgram
import com.qala.design.Kit
import com.qala.design.KitHeader
import com.qala.design.KitType
import com.qala.design.OnCard
import com.qala.design.Qala
import com.qala.design.QalaIcons
import com.qala.design.QalaText
import com.qala.design.SecondaryButton
import com.qala.design.kitCard
import kotlinx.coroutines.launch

/**
 * All exercises (DESIGN 7.7, S51 board AllExercises): the zoomed-out grid of the day on the wash, one white card per exercise with a box
 * per set, done sets filled and the current exercise ringed in ember. It is the one grid of the lifting flow: Warm-up, Workout and Rest
 * each open it from their header, and its Back returns to whichever did. The first card is the warm-up, and opens it ([onWarmup], S77).
 *
 * With a workout in progress for [day] it shows that workout live, and a card jumps to its exercise in the workout
 * ([onWorkout] opens it). With none (the warm-up comes first) it shows the program's day as it will be lifted, and a
 * card starts that workout on its exercise. [day] is today's program day, null on a day with no lift.
 */
@Composable
fun AllExercisesScreen(day: Int?, onBack: () -> Unit, onWorkout: () -> Unit, onWarmup: () -> Unit, vacation: Boolean = false) {
    val c = Qala.colors
    val store = LocalAppContainer.current.workout
    val scope = rememberCoroutineScope()
    val workout by store.state.collectAsState()
    val gym by store.gym.collectAsState()
    val live = workout?.takeIf { it.day == day && (it.programId == VacationProgram.ID) == vacation }
    val preview by produceState<AllExState>(AllExState.Loading, day, vacation, live == null) {
        value = when {
            day == null -> AllExState.NoDay
            live != null -> AllExState.Loading          // not read: the live state is shown
            else -> store.preview(day, vacation)?.let { AllExState.Ready(it, live = false) } ?: AllExState.NoDay
        }
    }
    val state = if (live != null) AllExState.Ready(live, live = true) else preview

    var addOpen by rememberSaveable { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            KitHeader("All exercises", (state as? AllExState.Ready)?.state?.let { "${it.programName} · ${it.dayName}" }, onBack = onBack)
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 30.dp).navigationBarsPadding()) {
                when (state) {
                    AllExState.Loading -> Sub("Getting your day ready.")
                    AllExState.NoDay -> Sub("Nothing to lift today, so there are no exercises to show.")
                    is AllExState.Ready -> {
                        Sub(allExSummary(state.state))
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            // None when Settings has the warm-up off (a vacation's is always built), or for a lift logged for a day that is over.
                            if ((vacation || gym.warmup.enabled) && live?.backdatedMs == null) {
                                WarmupBlock(softTissue = gym.warmup.softTissue && !vacation, onWarmup)
                            }
                            for (row in allExCards(state.state).chunked(2)) {
                                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    for (card in row) {
                                        ExerciseCard(
                                            card,
                                            Modifier.weight(1f).fillMaxHeight(),
                                            onClick = {
                                                // With no workout yet, a tap starts the day's, as Start workout does, on that exercise.
                                                scope.launch {
                                                    if (!state.live && day != null) store.open(day, vacation = vacation)
                                                    store.show(card.number - 1)
                                                    onWorkout()
                                                }
                                            },
                                        )
                                    }
                                    if (row.size == 1) Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                        Sub(if (state.live) "Tap any exercise to jump to it. The order is yours to choose." else "Tap an exercise to start the workout there.", Modifier.padding(top = 4.dp))
                        if (state.live) SecondaryButton("Add exercise", { addOpen = true }, Modifier.semantics { contentDescription = "Add an exercise to today's lift" }, icon = QalaIcons.Plus)
                    }
                }
            }
        }
        AddExerciseSheet(open = addOpen, onClose = { addOpen = false }, onAdded = { addOpen = false })
    }
}

/** `.q-sub`: a quiet line on the paper. */
@Composable
private fun Sub(text: String, modifier: Modifier = Modifier) {
    QalaText(text, modifier.padding(bottom = 10.dp), KitType.ui(13f), Qala.colors.fgMuted)
}

/** The warm-up as a card like the exercises', the width of both columns: what it holds, and a tap opens it. */
@Composable
private fun WarmupBlock(softTissue: Boolean, onClick: () -> Unit) {
    OnCard {
        Column(
            Modifier
                .fillMaxWidth()
                .kitCard()
                .clip(RoundedCornerShape(Kit.CardRadius))
                .clickable(role = Role.Button, onClickLabel = "Open the warm-up", onClick = onClick)
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            QalaText("Warm-up".uppercase(), style = KitType.title(22, 0.95f), color = Kit.Cream)
            QalaText(listOfNotNull("Cardio", "soft tissue".takeIf { softTissue }, "mobility").joinToString(" · "), style = KitType.mono(12f), color = Kit.Cream)
        }
    }
}

/** `.q-cards .q-box`: name, number, prescription and a square per set, filled once the set is done; the current one ringed in red. */
@Composable
private fun ExerciseCard(card: AllExCard, modifier: Modifier, onClick: () -> Unit) {
    OnCard {
        Column(
            modifier
                .kitCard()
                .clip(RoundedCornerShape(Kit.CardRadius))
                .then(if (card.current) Modifier.border(3.dp, Kit.Red, RoundedCornerShape(Kit.CardRadius)) else Modifier)
                .clickable(role = Role.Button, onClickLabel = "Go to ${card.name}", onClick = onClick)
                .semantics(mergeDescendants = true) { contentDescription = allExDescription(card) }
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                QalaText(card.name.uppercase(), Modifier.weight(1f), KitType.title(22, 0.95f), Kit.Cream)
                QalaText("${card.number}", style = KitType.mono(12f, FontWeight.Medium), color = Kit.Sand)
            }
            QalaText(card.line, style = KitType.mono(12f), color = Kit.Cream)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                card.done.forEach { done -> Box(Modifier.size(14.dp).background(if (done) Kit.Cream else Color.Transparent).border(2.dp, Kit.Cream)) }
            }
        }
    }
}
