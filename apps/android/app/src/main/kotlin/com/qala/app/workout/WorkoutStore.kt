package com.qala.app.workout

import android.util.Log
import com.qala.app.exercise.exerciseSessions
import com.qala.data.IsoTime
import com.qala.data.QalaJson
import com.qala.data.core.CatalogExercise
import com.qala.data.core.ExerciseCatalog
import com.qala.data.core.QalaCore
import com.qala.data.core.exerciseCatalog
import com.qala.data.core.exerciseMuscles
import com.qala.data.core.roundWeight
import com.qala.data.db.CheckInEntity
import com.qala.data.model.BarKind
import com.qala.data.model.BarLoad
import com.qala.data.model.GymSettings
import com.qala.data.model.OwnedEquipment
import com.qala.data.model.PlateSettings
import com.qala.data.model.RestSettings
import com.qala.data.model.WeightUnit
import com.qala.data.program.Builtins
import com.qala.data.program.ExerciseClass
import com.qala.data.program.FinishOutcome
import com.qala.data.program.LiftService
import com.qala.data.program.PlanLift
import com.qala.data.program.PlanSwap
import com.qala.data.program.PlannedDay
import com.qala.data.program.PlannedSet
import com.qala.data.program.VacationProgram
import com.qala.data.program.exerciseClassOf
import com.qala.data.program.liftKey
import com.qala.data.program.oneRepMax
import com.qala.data.program.plannedSets
import com.qala.data.repo.CheckInRepository
import com.qala.data.repo.RepoEnv
import com.qala.data.repo.SettingsRepository
import com.qala.data.repo.WorkoutDraftStore
import com.qala.design.RailFill
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer

/** How a day opened. [NoDay] is a program that has no exercise on the day, or no program at all. */
enum class Opened { Ready, NoDay, Busy }

/**
 * What the app-wide timers say, whichever screen is showing (S45). Each is sent once per rest or countdown: a relaunch into a
 * rest that ended long ago says nothing.
 */
sealed interface WorkoutEvent {
    /** [seconds] are left of the rest: one short buzz and a soft tick. */
    data class RestWarning(val seconds: Int) : WorkoutEvent

    /** The rest reached zero. It stays open until the next set is logged. [next] is the set to open. */
    data class RestOver(val next: SetRef?) : WorkoutEvent

    /** The warm-up's cardio countdown reached zero. */
    data object CardioOver : WorkoutEvent
}

/**
 * The workout in progress, held for the life of the process (like the container's other long-lived state), so it
 * survives the screens: Workout to Rest and back, Back to Today and returning, a rotation. Each change is also written
 * to the draft store, so a killed process picks the workout up where it was. Nothing here touches Compose: the model is
 * [WorkoutState], this class is the I/O around it (the program, the update script, the finish).
 *
 * What Settings holds for the lifting flow ([GymSettings]: the bar and plates, the equipment, the warm-up, automatic rest
 * and showing plates) is followed here as it changes, so a set logged, a plate hint or a warm-up built a moment after a
 * change already uses it.
 *
 * All of it is meant to be called from the main thread; the Rust and database work runs off it, on [env]'s dispatcher
 * or the container's scope, which outlives any screen: a finish started from a screen that is then left is not cancelled.
 */
class WorkoutStore(
    private val service: LiftService,
    private val drafts: WorkoutDraftStore,
    private val checkIns: CheckInRepository,
    private val settings: SettingsRepository,
    private val env: RepoEnv,
    private val scope: CoroutineScope,
    /** The OS alarm that tells a lifter in another app the rest is over (D34). */
    private val restAlarm: RestAlarm = RestAlarm.None,
    /** The ongoing workout notification (S45). */
    private val notifier: WorkoutNotifier = WorkoutNotifier.None,
    /** The engine's G_m per muscle, as of the last build: where the rest planner's local fatigue comes from (D32). */
    private val fatigueByMuscle: () -> Map<String, Double> = { emptyMap() },
) {
    private val _state = MutableStateFlow<WorkoutState?>(null)

    /** The workout in progress, null before one is opened and after it is finished or discarded. */
    val state: StateFlow<WorkoutState?> = _state

    private val _plateHints = MutableStateFlow<Map<BarLoad, PlateHint>>(emptyMap())

    /**
     * The plates for every weight a set on a bar shows, by bar and weight (pounds only), filled in off the main
     * thread as weights appear: a stepper that lands on a new weight shows its plates a moment later.
     */
    val plateHints: StateFlow<Map<BarLoad, PlateHint>> = _plateHints

    /** What the rest planner reads for each exercise of the open workout (by exercise key); filled in the background when a workout opens. */
    @Volatile
    private var restContexts: Map<String, RestContext> = emptyMap()

    private val _summary = MutableStateFlow<SessionSummary?>(null)

    /** The workout just finished, for Session complete: set when the finish starts, so it shows while the save runs. */
    val summary: StateFlow<SessionSummary?> = _summary

    /**
     * Whether a half-logged workout is waiting: the one open in memory, which a stored draft becomes as the store is made (the
     * same program, started within [DraftHours], not saved yet). Today's hero reads it as "Resume workout".
     */
    val hasDraft: StateFlow<Boolean> = _state.map { it != null }.stateIn(scope, SharingStarted.Eagerly, false)

    /** The waiting draft is only a warm-up in progress, with no lifting begun: Resume then leads to the warm-up. */
    val resumeAtWarmup: StateFlow<Boolean> = _state.map { it != null && !it.liftStarted }.stateIn(scope, SharingStarted.Eagerly, false)

    /** True when the open workout draft belongs to the built-in vacation bodyweight routine. */
    val isVacationDraft: StateFlow<Boolean> = _state.map { it?.programId == VacationProgram.ID }.stateIn(scope, SharingStarted.Eagerly, false)

    private val _events = MutableSharedFlow<WorkoutEvent>(extraBufferCapacity = 8)

    /** The warning, the end of a rest and the end of the cardio countdown, for the shell to buzz and navigate on. */
    val events: SharedFlow<WorkoutEvent> = _events

    private val _saved = MutableStateFlow<SetRef?>(null)

    /** The set whose row says "Saved" for a moment after an edit of it was saved. */
    val saved: StateFlow<SetRef?> = _saved

    private val railFills = HashMap<Long, RailFill>()

    /** What the rail of the workout begun at [startedAtMs] has shown, shared by Workout and Rest (S68). */
    fun railFill(startedAtMs: Long): RailFill = railFills.getOrPut(startedAtMs) { RailFill() }

    private val _handoff = MutableStateFlow<String?>(null)

    /** "Now · Bicep Curl" for a moment after a set of a superset moved the logger on to its partner, with no Rest in between. */
    val handoff: StateFlow<String?> = _handoff

    /** Completes once a stored draft has been taken up (or found to be none), so nothing acts on the empty state of a cold start. */
    private val loaded = CompletableDeferred<Unit>()

    /** Waits for the draft left by a killed process to be loaded: what a tapped notification needs before it can say where to go. */
    suspend fun awaitLoaded() = loaded.await()

    private val _saveError = MutableStateFlow<String?>(null)

    /** Set when a finish could not save the workout (the draft is kept), cleared by the next finish that does. Today shows it. */
    val saveError: StateFlow<String?> = _saveError

    private val plateTried = HashSet<BarLoad>()
    private var hintsFor: PlateSettings? = null

    private val _gym = MutableStateFlow(GymSettings())

    /** The lifting settings as the store last saw them; the screens read what to show and hide from it. */
    val gym: StateFlow<GymSettings> = _gym

    /** Completes when the first read of the settings has landed, so a workout or a warm-up never starts from the defaults by mistake. */
    private val gymLoaded = CompletableDeferred<Unit>()

    private val openLock = Mutex()
    private val scriptLock = Mutex()
    private val diskLock = Mutex()

    init {
        scope.launch {
            settings.gym.collect {
                _gym.value = it
                gymLoaded.complete(Unit)
            }
        }
        // The plates of the running rest follow the weights it is for and the bar and inventory in Settings.
        scope.launch {
            gymLoaded.await()
            combine(_state.map { it?.platesKey() }, _gym.map { it.plates }.distinctUntilChanged()) { key, plates -> key to plates }
                .distinctUntilChanged()
                .collectLatest { (key, plates) -> if (key != null) restPlates(key, plates) }
        }
        // The hints are for one bar and one inventory: when either changes they are asked for again.
        scope.launch {
            combine(_state.filterNotNull(), _gym.map { it.plates }.distinctUntilChanged()) { s, plates -> s to plates }
                .collect { (s, plates) -> fillPlateHints(s, plates) }
        }
        // A draft left by a killed process is the workout again, so a rest that was running goes on running (its alarm is kept,
        // its notification stays) and Rest opens from the notification.
        scope.launch {
            try {
                val saved = withContext(env.work) { drafts.load()?.let(WorkoutState::fromJson) }
                if (saved != null) {
                    val programId = withContext(env.work) { service.activeProgramId() }
                    val matchesProgram = saved.programId == VacationProgram.ID || saved.programId == programId
                    val valid = matchesProgram && saved.isFor(saved.programId, saved.day, env.clock.nowMs()) && !withContext(env.work) { service.sessionExists(saved.sessionId) }
                    if (valid && _state.compareAndSet(null, saved)) loadRestContexts(saved)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("WorkoutStore", "the stored workout could not be read", e)
            } finally {
                loaded.complete(Unit)
            }
        }
        // Two alarms for the running rest: the warning and the end, set when it starts or is lengthened, dropped when it ends or is already over.
        scope.launch {
            loaded.await()
            combine(_state, _gym.map { it.rest }.distinctUntilChanged()) { s, rest -> alarmPlan(s, rest) }
                .distinctUntilChanged()
                .collect { plan ->
                    if (plan == null || plan.endAtMs <= env.clock.nowMs()) restAlarm.cancel() else restAlarm.schedule(plan)
                }
        }
        // The timers the whole app answers to: the warning and the end of a rest, and the end of the cardio.
        scope.launch {
            loaded.await()
            _state.map { s -> s?.rest?.let { RestKey(it.startedAtMs, it.seconds, it.ramp, it.next) } }.distinctUntilChanged().collectLatest { key -> if (key != null) watchRest(key) }
        }
        // The cardio countdown only matters until the lifting begins. In the app it buzzes; out of it (the screen sleeps on a bike) an alarm does.
        scope.launch {
            loaded.await()
            _state.map { s -> s?.takeIf { !it.liftStarted }?.cardio?.let { it.startedAtMs to it.budgetSec } }.distinctUntilChanged().collectLatest { cardio ->
                if (cardio != null && sleepUntil(cardio.first + cardio.second * 1000L)) _events.emit(WorkoutEvent.CardioOver)
            }
        }
        scope.launch {
            loaded.await()
            combine(_state.map { s -> s?.takeIf { !it.liftStarted }?.cardio?.endsAtMs }, _gym.map { it.rest.alert to it.rest.startChime }.distinctUntilChanged()) { at, sound -> at to sound }
                .distinctUntilChanged()
                .collect { (at, sound) -> if (at == null || at <= env.clock.nowMs()) restAlarm.cancelCardio() else restAlarm.scheduleCardio(at, sound.first, sound.second) }
        }
        // One ongoing notification from the workout's first action to its end.
        scope.launch {
            loaded.await()
            _state.map { s -> s?.takeIf { it.backdatedMs == null }?.notice(env.clock.nowMs()) }.distinctUntilChanged().collect { notifier.update(it) }
        }
        // One writer for the draft. A write that is no longer the current state is skipped, so a late write never
        // brings back a draft that a finish has just cleared.
        scope.launch {
            _state.collect { s ->
                if (s != null) diskLock.withLock { if (_state.value == s) drafts.save(s.toJson()) }
            }
        }
    }

    private data class RestKey(val startedAtMs: Long, val seconds: Int, val ramp: Int?, val next: SetRef?)

    /** What the OS needs to warn and tell the lifter, with the process gone, when [s]'s rest ends; null without a rest. */
    private fun alarmPlan(s: WorkoutState?, rest: RestSettings): RestAlarmPlan? {
        val r = s?.rest ?: return null
        val end = r.endsAtMs
        val warnAt = if (rest.warnSec > 0 && rest.warnSec < r.seconds) end - rest.warnSec * 1000L else null
        return RestAlarmPlan(end, warnAt, rest.warnSec, rest.alert, s.restAlarmText(), s.copy(rest = null).notice(end), rest.startChime, rest.warnChime)
    }

    /** Waits until [atMs]; false when it is already more than [LateMs] past, which a relaunch into an old rest is, so it says nothing. */
    private suspend fun sleepUntil(atMs: Long): Boolean {
        val wait = atMs - env.clock.nowMs()
        if (wait < -LateMs) return false
        if (wait > 0) delay(wait)
        return true
    }

    /** Says the warning and the end of the rest [k] once each, and flips the notification to counting up when it is over. */
    private suspend fun watchRest(k: RestKey) {
        val end = k.startedAtMs + k.seconds * 1000L
        val warn = _gym.value.rest.warnSec
        if (warn > 0 && warn < k.seconds && sleepUntil(end - warn * 1000L)) _events.emit(WorkoutEvent.RestWarning(warn))
        if (sleepUntil(end)) _events.emit(WorkoutEvent.RestOver(k.next))
        notifier.update(_state.value?.notice(env.clock.nowMs()))
    }

    /**
     * Asks the plate math (Rust, so off the main thread) on [plates] for each bar and weight in [s] it has not answered yet.
     * The answers already there stay until their replacements come, so a plate change never blanks a sleeve.
     */
    private suspend fun fillPlateHints(s: WorkoutState, plates: PlateSettings) {
        if (plates != hintsFor) {
            hintsFor = plates
            plateTried.clear()
        }
        val missing = s.plateLoads().filter { plateTried.add(it) }
        if (missing.isEmpty()) return
        val answers = withContext(env.work) { missing.mapNotNull { l -> PlateMath.hint(l.weight, plates, l.bar)?.let { l to it } }.toMap() }
        if (answers.isNotEmpty()) _plateHints.update { it + answers }
    }

    /** True when a stored workout still stands for this day: the same program and day, started in the last [DraftHours] hours. */
    private fun WorkoutState.isFor(programId: String?, day: Int, nowMs: Long) =
        this.programId == programId && this.day == day && nowMs - startedAtMs in 0 until DraftHours * 3_600_000L

    /**
     * Makes the workout for program [day] the one in progress: the one already open (a draft of a killed process was taken up as
     * the store was made), or a new one from the program's prescription. A draft of another day, an old one, or one whose
     * session was already saved was dropped. With [forWarmup] the draft is opened for the warm-up, which starts its clock and
     * leaves the lifting unstarted; opening it for the workout starts the lifting, so the workout's own clock runs from there.
     */
    suspend fun open(day: Int, forWarmup: Boolean = false, picked: Boolean = false, backdatedMs: Long? = null, vacation: Boolean = false): Opened {
        gymLoaded.await()
        loaded.await()
        return openLock.withLock {
            val now = env.clock.nowMs()
            val programId = if (vacation) VacationProgram.ID else service.activeProgramId()
            _state.value?.let {
                if (it.isFor(programId, day, now)) {
                    // A workout picked from Plan never takes over one that is open for the same day in another way.
                    if (picked && it.backdatedMs != backdatedMs) return@withLock Opened.Busy
                    _state.update { s -> if (forWarmup) s?.warmupStarted(now) else s?.beginLift(now, WarmupLongestSec) }
                    return@withLock Opened.Ready
                }
                if (picked) return@withLock Opened.Busy
            }
            val planned = (if (vacation) service.planVacation(day) else service.plan(day)) ?: return@withLock Opened.NoDay
            val rounded = roundedPrescriptions(planned)
            val ramps = rampsFor(planned)
            val opened = WorkoutState.open(
                planned, env.ids.next(), now,
                prescribed = { rounded[it.key] ?: it.sets },
                lastTime = { k -> planned.lastTime[k]?.let(::lastTimeLine) },
                past = { k -> planned.past[k].orEmpty() },
                best = { k -> planned.best[k] },
                ramps = { ramps[it.key].orEmpty() },
                forWarmup = forWarmup,
            ).let { st ->
                // A lift logged for a day that is over has no warm-up to run.
                val shaped = if (backdatedMs == null) st else st.copy(exercises = st.exercises.map { it.copy(ramps = emptyList(), rampMode = false) })
                shaped.copy(picked = picked, backdatedMs = backdatedMs)
            }
            _summary.value = null
            _state.value = opened
            loadRestContexts(opened)
            Opened.Ready
        }
    }

    /** The ramp steps of each exercise of [planned] by exercise key: the warm-up planner's, kept in the workout so the sets can show them. A superset or a `warmup: none` lift gets none. */
    private suspend fun rampsFor(planned: PlannedDay): Map<String, List<RampSetState>> =
        try {
            val plan = withContext(env.work) { buildWarmup(planned) }
            planned.plan.exercises.mapIndexedNotNull { i, ex ->
                val ramp = plan.ramps.getOrNull(i)?.takeIf { it.workWeight != null && ex.superset == null && !ex.noWarmup } ?: return@mapIndexedNotNull null
                ex.key to ramp.toSets()
            }.toMap()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("WorkoutStore", "the warm-up ramps could not be planned", e)
            emptyMap()
        }

    private fun Ramp.toSets(): List<RampSetState> = steps.map { RampSetState(it.load, it.reps, it.restSec, it.bar, it.extra) }

    /** Reads, in the background, what the rest planner needs for each exercise of [s]: today's check-in and the engine's fatigue (D32). */
    private fun loadRestContexts(s: WorkoutState) {
        scope.launch {
            // A read that fails leaves the rests planned without readiness, which is a fine rest.
            restContexts = try {
                withContext(env.work) { buildRestContexts(s) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("WorkoutStore", "the rest context could not be read", e)
                emptyMap()
            }
        }
    }

    /** The last check-in of today, by the device's own day. */
    private suspend fun todaysCheckIn(): CheckInEntity? {
        val nowMs = env.clock.nowMs()
        val today = IsoTime.localDateKey(nowMs, IsoTime.offsetMinAt(env.clock.zone, nowMs))
        return checkIns.checkIns.first().lastOrNull { IsoTime.localDateKey(it.atMs, it.offsetMin) == today }
    }

    /** Soreness by engine muscle id, empty without a check-in. */
    private fun CheckInEntity?.soreness(): Map<String, Int> =
        this?.let { QalaJson.decodeFromString(MapSerializer(String.serializer(), Int.serializer()), it.sorenessJson) }.orEmpty()

    private suspend fun buildRestContexts(s: WorkoutState): Map<String, RestContext> {
        val muscles = QalaCore.exerciseMuscles(s.exercises.map { it.exerciseId }.distinct())
        val checkIn = todaysCheckIn()
        val soreness = checkIn.soreness()
        val fatigue = fatigueByMuscle()
        return s.exercises.associate { ex ->
            val targets = muscles[ex.exerciseId]?.targets.orEmpty()
            ex.key to RestContext(
                soreness = targets.maxOfOrNull { soreness[it] ?: 0 }?.takeIf { it > 0 },
                prs = checkIn?.recovery,
                // G_m over 8 hard set-equivalents is 1, as the engine reads it (readiness.rs fatigue_local); G_m is as of the last build.
                fatigueLocal = targets.mapNotNull { fatigue[it] }.maxOrNull()?.let { (it / 8.0).coerceIn(0.0, 1.0) },
            )
        }
    }

    /**
     * The program's [day] as a workout not yet started, every set at its prescription: what the All exercises grid shows
     * before the workout is opened (during the warm-up). It is not kept and starts nothing. Null when the day has no exercise.
     */
    suspend fun preview(day: Int, vacation: Boolean = false): WorkoutState? {
        gymLoaded.await()
        val planned = (if (vacation) service.planVacation(day) else service.plan(day)) ?: return null
        val rounded = roundedPrescriptions(planned)
        return WorkoutState.open(planned, sessionId = "preview", startedAtMs = env.clock.nowMs(), prescribed = { rounded[it.key] ?: it.sets })
    }

    /**
     * The sets of each lift on a bar in [day] with their weights rounded to what the saved plates can load, by exercise key
     * (D33; pounds on a straight, EZ or trap bar only, other lifts keep the program's numbers). Rust, so off the main thread.
     */
    private suspend fun roundedPrescriptions(day: PlannedDay): Map<String, List<PlannedSet>> {
        val setup = _gym.value.plates
        return withContext(env.work) {
            day.plan.exercises.mapNotNull { ex -> PlateMath.barOf(day.unit, ex.equipment)?.let { ex.key to roundSets(ex.sets, setup, it) } }.toMap()
        }
    }

    /** Only a set whose own unit is pounds is rounded: a kilogram set in a pound program has no inventory to round to. */
    private fun roundSets(sets: List<PlannedSet>, setup: PlateSettings, bar: BarKind): List<PlannedSet> =
        sets.map { s ->
            val w = s.weight
            if (w != null && s.unit == WeightUnit.Lb) s.copy(weight = QalaCore.roundWeight(w, setup.weightOf(bar), setup.plates)) else s
        }

    private fun edit(change: (WorkoutState) -> WorkoutState) = _state.update { it?.let(change) }

    // ---- moving about and the logger ----

    /**
     * Moving off a done set whose numbers were changed saves it (S46): the update script reads it again and its row says "Saved".
     * The numbers themselves are already in the workout, as the steppers write them as they go.
     */
    private fun saveEdit() {
        val ref = _state.value?.unsaved() ?: return
        edit { it.saved() }
        runUpdateScript(ref)
        flashSaved(ref)
    }

    /**
     * Shows "Saved" on the row of [ref] for a moment. Then the logger goes back to [back], the set that was open, unless the lifter
     * has already moved off the saved set by then.
     */
    private fun flashSaved(ref: SetRef, back: SetRef? = null) {
        _saved.value = ref
        scope.launch {
            delay(SavedFlashMs)
            _saved.compareAndSet(ref, null)
            if (back != null) edit { s -> if (s.current == ref.exercise && s.exercise.selected == ref.set) s.show(back.exercise, back.set) else s }
        }
    }

    fun show(exercise: Int, set: Int? = null) { saveEdit(); edit { it.show(exercise, set) } }
    fun pickSet(set: Int) { saveEdit(); edit { it.pickSet(set) } }
    fun stepWeight(direction: Int) = edit { it.stepWeight(direction) }
    fun setWeight(weight: Double) = edit { it.setWeight(weight) }
    fun stepReps(direction: Int) = edit { it.stepReps(direction) }
    fun pickRpe(rpe: Double) = edit { it.pickRpe(rpe) }
    fun toggleJointPain() = edit { it.toggleJointPain() }

    /**
     * Logs the selected set. The first logging of a set starts the rest after it (unless it was the last set of the
     * workout, or automatic rest is off in Settings: then the logger only moves to the next set), runs the program's
     * update script, which may rewrite the sets still to come, and lets a grind lower or drop the sets still to come (S47).
     * Logging a set already done saves it and goes back to the set that was open.
     */
    fun log(): AfterLog {
        val now = env.clock.nowMs()
        // While the warm-up is open the log button logs its step: it ticks the ramp row and starts that step's rest.
        _state.value?.let { s ->
            s.exercise.rampOpen?.let { step ->
                tickRamp(s.current, step)
                return AfterLog.Stay          // the same as ticking its box: the rest runs in the pill, no Rest screen
            }
        }
        val autoRest = _gym.value.rest.auto && _state.value?.backdatedMs == null
        val adjust = _gym.value.rest.adjustLoad
        var result = AfterLog.Stay
        var logged: SetRef? = null
        var back: SetRef? = null
        var partner: String? = null
        _state.update { s ->
            result = AfterLog.Stay
            logged = null
            back = null
            partner = null
            if (s == null) return@update s
            val key = s.exercise.key
            val l = s.log(now, restContexts[key] ?: RestContext(), adjust, ::lowerLoad) ?: return@update s
            logged = l.ref
            back = l.next
            val settled = l.settle(now, autoRest, restContexts)
            result = settled.after
            if (l.next != null && settled.state.inRound(l.ref, l.next)) partner = settled.state.exercises[l.next.exercise].name
            settled.state
        }
        partner?.let(::flashHandoff)
        logged?.let { runUpdateScript(it) }
        if (result == AfterLog.Saved) logged?.let { saved -> flashSaved(saved, back) }
        return result
    }

    private fun flashHandoff(name: String) {
        val text = "Now · $name"
        _handoff.value = text
        scope.launch {
            delay(HandoffFlashMs)
            _handoff.compareAndSet(text, null)
        }
    }

    /** [weight] of [ex] rounded down to what its plates (or its dumbbell steps) can make. */
    private fun lowerLoad(ex: ExerciseState, weight: Double): Double {
        ex.bar?.let { return PlateMath.floor(weight, _gym.value.plates, it) }
        val step = weightStep(ex.unit)
        return Math.floor(weight / step + 1e-9) * step
    }

    /** Ticks ramp step [step] of exercise [exercise] (or takes the tick back); ticking starts its short rest on the same timer as any rest. */
    fun tickRamp(exercise: Int, step: Int) = edit { it.tickRamp(exercise, step, env.clock.nowMs()) }

    /** Opens ramp step [step] of the open exercise ahead of its turn; the log button then logs it. */
    fun pickRamp(step: Int) = edit { it.pickRamp(step) }
    fun stepRamp(direction: Int) = edit { it.stepRamp(direction) }
    fun setRampLoad(weight: Double) = edit { it.setRampLoad(weight) }

    /** Finishes the open exercise's warm-up: the ramp steps left are done without their rests and the logger goes to the work sets. */
    fun finishRamp() = edit { it.finishRamp(it.current, env.clock.nowMs()) }

    private fun runUpdateScript(ref: SetRef) {
        scope.launch {
            scriptLock.withLock {
                val s = _state.value ?: return@withLock
                if (s.programId == VacationProgram.ID) return@withLock
                val ex = s.exercises.getOrNull(ref.exercise)?.takeIf { !it.added } ?: return@withLock      // an added exercise has no program script
                val entry = ex.completedEntry()
                val updated = withContext(env.work) { service.afterSet(s.day, ex.key, entry, ref.set) }
                if (updated != entry) {
                    val planned = ex.bar?.let { bar -> withContext(env.work) { roundSets(plannedSets(updated, ex.unit), _gym.value.plates, bar) } }
                    _state.update { it?.withUpdatedEntry(ref.exercise, updated, planned) }
                }
            }
        }
    }

    /**
     * The plates for the set the rest is for, and how to get there from the set just done, put into the running rest. Both
     * need a bar in pounds: moving to a dumbbell or a cable leaves them out, and the instruction needs the set before it
     * to have been on the same bar. Worked out again whenever [key] changes, so editing either weight moves the sleeve.
     */
    private suspend fun restPlates(key: PlatesKey, setup: PlateSettings) {
        val answer = withContext(env.work) {
            val bar = key.nextBar ?: return@withContext Triple(null, null, null)
            val hint = key.nextWeight?.let { PlateMath.hint(it, setup, bar) }
            val from = key.fromWeight?.takeIf { key.fromBar == bar }
            val change = if (hint != null && from != null) PlateMath.hint(from, setup, bar)?.let { PlateMath.change(it.perSide, key.nextWeight, setup, bar)?.instruction } else null
            Triple(hint?.perSide, change, hint?.total)
        }
        // A weight edited while this was being worked out has a newer key and its own answer coming.
        _state.update { s -> if (s != null && s.platesKey() == key) s.withRestPlates(key.logged, answer.first, answer.second, answer.third) else s }
    }

    // ---- rest ----

    fun addRest(seconds: Int) = edit { it.addRest(seconds) }

    /** Moves the weight of the set the rest is for one step of the unit up ([direction] 1) or down (-1); the sets after it follow as they do on Workout. */
    fun stepRestWeight(direction: Int) = edit { s -> s.rest?.next?.let { s.stepWeightAt(it, direction) } ?: s }
    fun endRest() = edit { it.endRest(env.clock.nowMs()) }

    /**
     * Starts the rest after the done set at [ref] by hand, for a lifter who has Automatic rest off (D34). True when a rest
     * started, which the caller follows by opening Rest.
     */
    fun startRest(ref: SetRef): Boolean {
        val now = env.clock.nowMs()
        var started = false
        _state.update { s ->
            started = false
            if (s == null || s.exercises.getOrNull(ref.exercise)?.sets?.getOrNull(ref.set)?.done != true) return@update s
            started = true
            s.startRest(ref, s.nextOpen(ref), now, restContexts[s.exercises[ref.exercise].key] ?: RestContext())
        }
        return started
    }

    // ---- adding an exercise ----

    private var catalogCache: ExerciseCatalog? = null

    /** The built-in exercise catalog, read from Rust once. */
    suspend fun catalog(): ExerciseCatalog = catalogCache ?: withContext(env.work) { QalaCore.exerciseCatalog() }.also { catalogCache = it }

    /**
     * Adds [exercise] on [equipment] at the end of today's lift, [sets] sets of [reps] reps. It starts at the last weight logged for it, or at the
     * catalog's starting weight when it was never lifted. It is not part of the program, so the scripts never see it (see [WorkoutState.addExercise]).
     */
    suspend fun addExercise(exercise: CatalogExercise, equipment: String?, sets: Int, reps: Int) {
        val start = startOf(exercise, equipment)
        edit { it.addExercise(exercise.id, exercise.title(equipment), equipment, start.unit, start.cls, start.weight, sets, reps, start.lastTime) }
    }

    /** What a lift that joins today's workout starts from: its weight, its class and muscles, and the line of its last time. */
    private class LiftStart(val unit: WeightUnit, val weight: Double?, val cls: ExerciseClass, val muscles: List<String>, val lastTime: String?)

    private suspend fun startOf(exercise: CatalogExercise, equipment: String?): LiftStart {
        val prefs = settings.settings.first()
        val lastSets = service.lastSets(exercise.id, equipment)
        val last = lastSets?.lastOrNull()
        val weight = when {
            last != null -> convertWeight(last.weight, last.unit, prefs.unit)
            equipment == "bodyweight" -> null
            else -> exercise.startingWeight(prefs.unit).takeIf { it > 0.0 }
        }
        val muscles = withContext(env.work) { QalaCore.exerciseMuscles(listOf(exercise.id))[exercise.id] }
        return LiftStart(prefs.unit, weight, exerciseClassOf(exercise.id, prefs.mainLifts, muscles), muscles?.targets.orEmpty(), lastSets?.let(::lastTimeLine))
    }

    private fun CatalogExercise.startingWeight(unit: WeightUnit): Double = if (unit == WeightUnit.Kg) startingWeightKg else startingWeightLb

    /**
     * Swaps exercise [index] for [exercise] on [equipment], for today only (S61): same sets, reps and rests, at the weight last logged for the
     * new lift or its catalog starting weight, with its own warm-up ramp. Nothing happens once the exercise has a set done.
     */
    suspend fun swapToday(index: Int, exercise: CatalogExercise, equipment: String?) {
        val old = _state.value?.exercises?.getOrNull(index)?.takeIf { it.doneCount == 0 } ?: return
        // Back to the lift the plan has there: the planned exercise returns whole, and the program sees it again.
        val orig = old.swappedOut
        if (orig != null && orig.exerciseId == exercise.id && (orig.equipment ?: exercise.defaultEquipment) == (equipment ?: exercise.defaultEquipment)) {
            edit { it.unswapExercise(index) }
            return
        }
        val start = startOf(exercise, equipment)
        // `warmup: none` belongs to the planned slot, and a bar lift standing in for one with no bar does not inherit it.
        val planned = orig ?: old
        val plannedBar = BarKind.of(planned.equipment ?: catalog().exercises.firstOrNull { it.id == planned.exerciseId }?.defaultEquipment)
        val noWarmup = planned.noWarmup && !(plannedBar == null && BarKind.of(equipment ?: exercise.defaultEquipment) != null)
        val ramps = if (old.superset != null || noWarmup) emptyList() else try {
            val first = old.sets.firstOrNull { !it.skipped }
            val plan = withContext(env.work) {
                planWarmupFor(
                    listOf(WarmupExercise(exercise.id, exercise.title(equipment), start.cls, start.muscles, start.weight, first?.targetReps ?: 5.0, first?.let { repsTarget(it.targetReps, it.minReps, it.amrap) }.orEmpty(), null, bar = BarKind.of(equipment ?: exercise.defaultEquipment))),
                    start.unit,
                )
            }
            plan.ramps.firstOrNull()?.takeIf { it.workWeight != null }?.toSets().orEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("WorkoutStore", "the warm-up ramp of the swapped lift could not be planned", e)
            emptyList()
        }
        edit { it.swapExercise(index, exercise.id, exercise.title(equipment), equipment, start.cls, start.weight, start.lastTime, ramps, noWarmup) }
    }

    /**
     * Where the weight step of a swap in the plan starts (S61): a weight the lifter can do for 5 on the new lift, from its best estimated 1RM on this
     * equipment in the history, else the catalog's starting weight. On a bar it is rounded to the plates; otherwise to the nearest half unit.
     */
    suspend fun fiveRepStart(exercise: CatalogExercise, equipment: String?): Double {
        val unit = settings.settings.first().unit
        val history = service.history()
        val best = exerciseSessions(history, liftKey(exercise.id, equipment ?: exercise.defaultEquipment), unit).mapNotNull { it.e1rm }.maxOrNull()
        val raw = best?.let { it * Builtins.FiveRepShare } ?: exercise.startingWeight(unit)
        val setup = _gym.value.plates
        return withContext(env.work) {
            PlateMath.barOf(unit, equipment ?: exercise.defaultEquipment)?.let { QalaCore.roundWeight(raw, setup.weightOf(it), setup.plates) } ?: (Math.round(raw * 2) / 2.0)
        }
    }

    /**
     * Swaps exercise [index] for [exercise] on [equipment] across the plan (S61): every line that names it is renamed (see [LiftService.swapInPlan]),
     * then today's workout is read again from the changed program, so this exercise is the plan's own new one, with its scripts, and the others keep
     * their keys. [fiveRepWeight] is the weight the new lift starts from: every built-in plan writes its weights as a share of the 1RM, so the swap sets it.
     * A lift already swapped for today is renamed from the planned one it stands in for, and stops saying what that was.
     */
    suspend fun swapInPlan(index: Int, exercise: CatalogExercise, equipment: String?, fiveRepWeight: Double?): PlanSwap {
        val s = _state.value ?: return PlanSwap.Refused("There is no workout open.")
        val shown = s.exercises.getOrNull(index)?.takeIf { it.doneCount == 0 }
        val old = shown?.swappedOut ?: shown?.takeIf { !it.added } ?: return PlanSwap.Refused("This exercise cannot be swapped now.")
        val cat = catalog()
        val from = cat.exercises.firstOrNull { it.id == old.exerciseId } ?: return PlanSwap.Refused("This exercise is not in the library.")
        val result = service.swapInPlan(PlanLift(from, old.equipment, cat.equipmentNames), PlanLift(exercise, equipment, cat.equipmentNames), fiveRepWeight)
        if (result != PlanSwap.Swapped) return result
        val planned = service.plan(s.day) ?: return result
        val taken = _state.value?.exercises?.map { it.key }.orEmpty().toSet()
        val ex = planned.plan.exercises.firstOrNull { it.exerciseId == exercise.id && (it.equipment ?: exercise.defaultEquipment) == (equipment ?: exercise.defaultEquipment) && it.key !in taken }
            ?: return result
        val rounded = roundedPrescriptions(planned)
        val ramps = rampsFor(planned)
        val fresh = WorkoutState.exerciseOf(ex, planned.unit, rounded[ex.key] ?: ex.sets, planned.lastTime[ex.oneRepMaxKey]?.let(::lastTimeLine), ramps[ex.key].orEmpty(), planned.past[ex.oneRepMaxKey].orEmpty(), planned.best[ex.oneRepMaxKey])
        edit { it.replacePlanned(index, fresh) }
        return result
    }

    private fun convertWeight(weight: Double, from: WeightUnit, to: WeightUnit): Double = when {
        from == to -> weight
        from == WeightUnit.Kg -> Math.round(weight * 2.2046226218 * 2) / 2.0
        else -> Math.round(weight / 2.2046226218 * 2) / 2.0
    }

    // ---- finishing ----

    /**
     * Saves the workout: the session with its sets and the program moved on, in one transaction (see
     * [LiftService.finish]). Then the draft is cleared. A failure leaves the draft, so Start workout on Today picks the
     * workout up again. Returns null when no workout is open or the save failed.
     */
    suspend fun finish(): FinishOutcome? {
        val s = _state.value ?: return null
        val now = env.clock.nowMs()
        val muscles = try {
            QalaCore.exerciseMuscles(s.exercises.map { it.exerciseId })
        } catch (e: Exception) {
            emptyMap()
        }
        _summary.value = if (s.backdatedMs == null) s.summary(now, muscles) else null
        val outcome = try {
            service.finish(s.toLifted(now))
        } catch (e: Exception) {
            Log.e("WorkoutStore", "saving the workout failed", e)
            _saveError.value = SaveFailed
            return null
        }
        if (outcome.errors.isNotEmpty()) Log.w("WorkoutStore", "the program was not advanced: ${outcome.errors}")
        _saveError.value = null
        close()
        return outcome
    }

    /** The user took the message in (Resume was tapped): the banner goes, the workout stays. */
    fun clearSaveError() { _saveError.value = null }

    /** Throws the workout in progress away without saving anything. */
    fun discard() {
        scope.launch { close() }
    }

    private suspend fun close() = diskLock.withLock {
        _state.value = null
        drafts.clear()
    }

    // ---- the warm-up ----

    /**
     * Opens the draft for [day]'s warm-up on its first action, so the cardio countdown, the ticks and the warm-up's clock are kept
     * with the workout. Looking at the warm-up opens nothing: [warmup] only reads.
     */
    suspend fun startWarmup(day: Int, vacation: Boolean = false): Boolean = open(day, forWarmup = true, vacation = vacation) == Opened.Ready

    /** Starts the cardio countdown at [budgetSec] seconds, the first action of a warm-up that has one. */
    suspend fun startCardio(day: Int, budgetSec: Int, vacation: Boolean = false) {
        if (startWarmup(day, vacation)) edit { it.startCardio(env.clock.nowMs(), budgetSec) }
    }

    /** Lengthens (or shortens) the running cardio countdown by [seconds]. */
    fun addCardio(seconds: Int) = edit { it.addCardio(seconds) }

    /** Ticks a soft-tissue or mobility row, or takes the tick back; the first tick opens the draft. */
    suspend fun flipWarmup(day: Int, id: String, vacation: Boolean = false) {
        if (startWarmup(day, vacation)) edit { it.flipWarmup(id) }
    }

    /**
     * The warm-up for program [day]: the day's exercises, their working weights against the 1RMs, and today's
     * check-in (soreness and recovery). Null when the day has nothing to lift.
     */
    suspend fun warmup(day: Int, vacation: Boolean = false): WarmupView? = withContext(env.work) {
        gymLoaded.await()
        val gym = _gym.value
        val planned = (if (vacation) service.planVacation(day) else service.plan(day)) ?: return@withContext null
        val plan = buildWarmup(planned)
        WarmupView(
            dayName = planned.plan.dayName,
            programName = planned.plan.programName,
            unit = planned.unit,
            plan = plan,
            blocksOff = !vacation && !gym.warmup.enabled,
        )
    }

    private suspend fun buildWarmup(planned: PlannedDay): WarmupPlan {
        val exercises = planned.plan.exercises.map { ex ->
            val top = ex.sets.withIndex().filter { it.value.weight != null }.maxWithOrNull(compareBy({ it.value.weight }, { it.index }))?.value
            WarmupExercise(
                exerciseId = ex.exerciseId,
                name = ex.name,
                cls = ex.cls,
                muscles = planned.muscles[ex.exerciseId]?.targets.orEmpty(),
                weight = top?.weight,
                reps = top?.reps ?: ex.sets.firstOrNull()?.reps ?: 5.0,
                repsLabel = top?.let { repsTarget(it) } ?: ex.sets.firstOrNull()?.let { repsTarget(it) }.orEmpty(),
                reference = oneRepMax(planned.exerciseData, ex, planned.unit),
                bar = BarKind.of(ex.equipment),
            )
        }
        return planWarmupFor(exercises, planned.unit, zeroGear = planned.programId == VacationProgram.ID)
    }

    /** The warm-up of [exercises] for today: today's check-in soreness and recovery, and the lifter's warm-up settings. */
    private suspend fun planWarmupFor(exercises: List<WarmupExercise>, unit: WeightUnit, zeroGear: Boolean = false): WarmupPlan {
        val checkIn = todaysCheckIn()
        val soreness = checkIn.soreness()
        val gym = if (zeroGear) {
            val base = _gym.value
            base.copy(
                equipment = OwnedEquipment(foamRoller = false, percussion = false, bike = false, rower = false, treadmill = false),
                warmup = base.warmup.copy(enabled = true, softTissue = false),
            )
        } else {
            _gym.value
        }
        return planWarmup(warmupInput(exercises, unit, soreness, checkIn?.recovery, gym))
    }

    companion object {
        /** A stored workout older than this is a forgotten one, not a half-finished one. */
        const val DraftHours = 16

        /** A warm-up measured at more than this was a break, not a warm-up. */
        const val WarmupLongestSec = 90 * 60

        /** An event later than this after its moment is not sent: the lifter was away, and the notification said it. */
        const val LateMs = 3_000L

        /** How long a saved set's row says "Saved". */
        const val SavedFlashMs = 1_000L

        /** How long "Now · Bicep Curl" shows after a log inside a superset. */
        const val HandoffFlashMs = 1_600L

        const val SaveFailed = "Couldn't save the workout. It's kept, tap Resume to try again."
    }
}

/** The warm-up screen's content. */
class WarmupView(
    val dayName: String,
    val programName: String,
    val unit: WeightUnit,
    val plan: WarmupPlan,
    /** "Build a warm-up" is off in Settings, so only the ramp sets are here. */
    val blocksOff: Boolean = false,
)
