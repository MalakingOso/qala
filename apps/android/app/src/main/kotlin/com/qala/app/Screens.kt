package com.qala.app

import com.qala.app.history.LiftDetailScreen
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.qala.app.allex.AllExercisesScreen
import com.qala.app.checkin.CheckInScreen
import com.qala.app.coach.CoachScreen
import com.qala.app.coach.coachDay
import com.qala.app.exercise.ExerciseRef
import com.qala.app.exercise.ExerciseScreen
import com.qala.app.history.HistoryScreen
import com.qala.app.plates.PlatesScreen
import com.qala.app.plan.PlanPickerScreen
import com.qala.app.plan.PlanScreen
import com.qala.app.settings.SettingsSection
import com.qala.app.settings.SettingsScreen
import com.qala.app.workout.RestScreen
import com.qala.app.workout.WarmupScreen
import com.qala.app.workout.WorkoutScreen
import com.qala.app.workout.WorkoutState
import com.qala.app.today.Destination
import com.qala.app.run.RunRoute
import com.qala.app.stats.BodyScreen
import com.qala.app.stats.ProgressScreen
import com.qala.app.stats.SessionCompleteScreen
import com.qala.app.today.TodayLoad
import com.qala.app.today.TodayScreen
import com.qala.app.today.TodayUiState
import com.qala.data.engine.EngineSnapshot
import com.qala.data.model.GymSettings
import com.qala.data.program.VacationProgram
import com.qala.design.LocalBarClearance
import com.qala.design.Qala
import com.qala.design.QalaText
import com.qala.design.QalaType
import com.qala.design.ScreenHead
import com.qala.design.WashCard
import com.qala.design.WashPage
import com.qala.design.WashScrim
import com.qala.design.WashScrimLayer
import kotlinx.coroutines.launch

/**
 * The screen for [route], filling the shell's content box. Today brings its own scroll column and fixed layers, and so
 * do the lifting screens (a pinned bar under their own scroll); every other screen is a page frame ([com.qala.design.WashPage],
 * [com.qala.design.SheetPage] or [com.qala.design.GlassPage]) with the head inside it. [onPush] opens a screen over this one (Workout opens
 * Rest, the warm-up opens Workout, and each of the three opens All exercises, whose Back returns to it). [settingsFocus] is the group
 * Settings opens scrolled to, if one sent the lifter there; Settings calls [onSettingsFocused] once it has scrolled.
 */
@Composable
fun Screen(
    route: Route,
    scroll: ScrollState,
    today: TodayLoad,
    snapshot: EngineSnapshot,
    ui: TodayUiState,
    onGo: (Destination) -> Unit,
    onBack: () -> Unit,
    onPlates: () -> Unit,
    onEditPlates: () -> Unit,
    onPush: (Route) -> Unit,
    onFinished: () -> Unit = onBack,
    onExercise: (ExerciseRef) -> Unit = {},
    onToday: () -> Unit = onBack,
) {
    when (route) {
        Route.Today -> TodayScreen(today, ui, scroll, onGo)
        Route.Plan -> PlanScreen(snapshot, today, scroll, onGo, onChangePlan = { onPush(Route.PlanPicker) }, onExercise = onExercise)
        Route.Body -> BodyScreen(snapshot, scroll, onCheckIn = { onGo(Destination.CheckIn) })
        Route.Progress -> ProgressScreen(snapshot, scroll, onExercise)
        Route.SessionComplete -> SessionCompleteScreen(scroll, onBack, onToday)
        Route.Coach -> CoachTab(snapshot, scroll)
        Route.History -> HistoryScreen(scroll, onBack, onRun = { onPush(Route.RunDetail(it)) }, onLift = { onPush(Route.LiftDetail(it)) })
        is Route.LiftDetail -> LiftDetailScreen(route.id, scroll, onBack, onExercise)
        is Route.RunDetail -> com.qala.app.run.RunDetailScreen(route.id, scroll, onBack)
        Route.Settings -> SettingsScreen(scroll, today, ui, onBack, onPlates, onRunPlan = { onPush(Route.RunPlanPicker) })
        is Route.SettingsPage -> SettingsScreen(scroll, today, ui, onBack, onPlates, onRunPlan = { onPush(Route.RunPlanPicker) }, page = SettingsSection.valueOf(route.section))
        Route.Plates -> PlatesScreen(scroll, onBack, onEditPlates)
        Route.PlanPicker -> PlanPickerScreen(scroll, onBack, initialRunning = false)
        Route.RunPlanPicker -> PlanPickerScreen(scroll, onBack, initialRunning = true)
        Route.CheckIn -> CheckInRoute(today, scroll, onBack)
        Route.WarmUp -> OnSoftWash {
            val open by LocalAppContainer.current.workout.state.collectAsState()
            val (day, vacation) = liftTarget(today, snapshot, open)
            WarmupScreen(
                day, onBack,
                onStart = { onPush(Route.Workout) }, onSkip = { onPush(Route.Workout) }, onAllExercises = { onPush(Route.AllExercises) },
                vacation = vacation,
            )
        }
        Route.Workout -> OnSoftWash {
            // A workout picked from Plan's + Workout or an active vacation workout carries its own day and program.
            val open by LocalAppContainer.current.workout.state.collectAsState()
            val (day, vacation) = liftTarget(today, snapshot, open)
            WorkoutScreen(day, onBack, onRest = { onPush(Route.Rest) }, onAllExercises = { onPush(Route.AllExercises) }, onWarmup = { onPush(Route.WarmUp) }, onFinished = onFinished, onExercise = onExercise, vacation = vacation)
        }
        Route.Rest -> OnSoftWash { RestScreen(onBack, onAllExercises = { onPush(Route.AllExercises) }, onWarmup = { onPush(Route.WarmUp) }) }
        Route.Run -> RunRoute(snapshot, onBack)
        is Route.Exercise -> ExerciseScreen(route.ref, scroll, onBack)
        Route.AllExercises -> {
            val open by LocalAppContainer.current.workout.state.collectAsState()
            val (day, vacation) = liftTarget(today, snapshot, open)
            AllExercisesScreen(day, onBack, onWorkout = { onPush(Route.Workout) }, vacation = vacation)
        }
    }
}

/** The program day Today has chosen for today, which the lifting screens open: null while Today is loading or on a day with no lift. */
private fun programDay(today: TodayLoad): Int? = (today as? TodayLoad.Ready)?.model?.plan?.programDay

/** Resolves `(day, vacation)` for the lifting screens from an open picked/vacation draft, today's main lift, or today's on-demand vacation day. */
private fun liftTarget(today: TodayLoad, snapshot: EngineSnapshot, open: WorkoutState?): Pair<Int?, Boolean> = when {
    open != null && (open.picked || open.programId == VacationProgram.ID) -> open.day to (open.programId == VacationProgram.ID)
    programDay(today) != null -> programDay(today) to false
    snapshot.vacationNextDay != null -> snapshot.vacationNextDay to true
    else -> null to false
}

/** The lifting screens (Warm-up, Workout, Rest) lay themselves out; this gives them the soft scrim a page frame would paint. */
@Composable
private fun OnSoftWash(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        WashScrimLayer(WashScrim.Soft)
        content()
    }
}

/** The Coach tab over the container's coach store, the day the engine snapshot describes, and the plates Settings holds. */
@Composable
private fun CoachTab(snapshot: EngineSnapshot, scroll: ScrollState) {
    val container = LocalAppContainer.current
    val gym by container.settings.gym.collectAsState(initial = GymSettings())
    val day = remember(snapshot) { coachDay(snapshot) }
    CoachScreen(container.coach, day, gym, scroll)
}

/** The check-in over the day Today is showing; Save writes the record on the container's scope and goes home. */
@Composable
private fun CheckInRoute(today: TodayLoad, scroll: ScrollState, onBack: () -> Unit) {
    val container = LocalAppContainer.current
    val model = (today as? TodayLoad.Ready)?.model
    if (model == null) {
        WashPage(scroll, WashScrim.Soft, head = { ScreenHead("Check-in", onBack = onBack) }) {
            WashCard { QalaText("Getting your day ready.", style = QalaType.hint, color = Qala.colors.fgMuted) }
        }
        return
    }
    CheckInScreen(model.checkIn, scroll, onBack) { save ->
        // The container's scope, not the screen's: going back leaves the screen, and a Room write must not be cancelled half way.
        container.scope.launch { container.checkIns.save(save.recovery, save.soreness, save.note) }
        onBack()
    }
}
