package com.qala.data.core

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonClassDiscriminator
import uniffi.qala_ffi.RunRecorder as FfiRunRecorder
import uniffi.qala_ffi.evaluateRunPlan as ffiEvaluateRunPlan
import uniffi.qala_ffi.generateRunPlan as ffiGenerateRunPlan
import uniffi.qala_ffi.processRun as ffiProcessRun
import uniffi.qala_ffi.runningFlags as ffiRunningFlags

// ---- run pipeline (qala-core run/; docs/rust-core.md R1) ----
// The Rust port is the pipeline (the TS oracle was deleted, S28); these DTOs are its Kotlin face,
// checked by the frozen vectors in testdata/golden/run. Distances are metres, times seconds, speeds m/s.

/** One raw GPS fix. [t] is seconds on the fix source's own clock (elapsedRealtimeNanos), never callback time. */
@Serializable
data class RunFix(
    val t: Double,
    val lat: Double,
    val lon: Double,
    /** Horizontal accuracy in metres (Android's 68% radius). */
    val acc: Double,
    val hr: Double? = null,
    val cad: Double? = null,
    val ele: Double? = null,
)

@Serializable
data class RunFilterOptions(
    val accuracyGateM: Double? = null,
    val speedGateMps: Double? = null,
    val reanchorCount: Int? = null,
    val accelNoise: Double? = null,
)

@Serializable
data class RunAutoPauseOptions(
    val lowMps: Double? = null,
    val lowHoldSec: Double? = null,
    val highMps: Double? = null,
    val highHoldSec: Double? = null,
)

@Serializable
data class RunSplitOptions(val splitM: Double? = null, val minPartialM: Double? = null)

@Serializable
data class RunGuidedOptions(val toleranceMps: Double? = null, val promptCooldownSec: Double? = null)

/** Periodic audio cues. Metres and moving seconds: the app converts the user's 0.5 or 1 mile setting. */
@Serializable
data class RunCueOptions(val everyDistM: Double? = null, val everySec: Double? = null)

@Serializable
enum class RunStepKind {
    @SerialName("warmup") Warmup,
    @SerialName("work") Work,
    @SerialName("walk") Walk,
    @SerialName("recover") Recover,
    @SerialName("cooldown") Cooldown,
}

@Serializable
enum class RunStepIntensity {
    @SerialName("conversational") Conversational,
    @SerialName("easy") Easy,
    @SerialName("steady") Steady,
    @SerialName("threshold") Threshold,
    @SerialName("interval") Interval,
}

@Serializable
data class RunWorkoutStep(
    val kind: RunStepKind,
    val distanceM: Double? = null,
    val seconds: Double? = null,
    val targetMps: Double? = null,
    val paceLoMps: Double? = null,
    val paceHiMps: Double? = null,
    val hrZone: Double? = null,
    val repeat: Double? = null,
    val intensity: RunStepIntensity? = null,
)

@Serializable
data class RunWorkoutSpec(val steps: List<RunWorkoutStep>)

/** Everything optional; the defaults are the documented values. */
@Serializable
data class RunOpts(
    val filter: RunFilterOptions? = null,
    val autopause: RunAutoPauseOptions? = null,
    val splits: RunSplitOptions? = null,
    /** Shorthand that wins over [splits]`.splitM`. Default one mile. */
    val splitM: Double? = null,
    val workout: RunWorkoutSpec? = null,
    val guided: RunGuidedOptions? = null,
    val cues: RunCueOptions? = null,
)

/** A workout step after repeat expansion, as the events carry it. */
@Serializable
data class RunExpandedStep(
    val kind: RunStepKind,
    val distanceM: Double? = null,
    val seconds: Double? = null,
    val targetMps: Double? = null,
    val paceLoMps: Double? = null,
    val paceHiMps: Double? = null,
    val hrZone: Double? = null,
    val repeat: Double? = null,
    val intensity: RunStepIntensity? = null,
    val index: Int,
)

/** What the phone speaks or shows: guided-workout events and the periodic cues, one `type` discriminator. */
@Serializable
sealed interface RunEvent {
    @Serializable @SerialName("stepStart")
    data class StepStart(val stepIndex: Int, val step: RunExpandedStep) : RunEvent

    @Serializable @SerialName("stepEnd")
    data class StepEnd(val stepIndex: Int) : RunEvent

    @Serializable @SerialName("workoutComplete")
    data object WorkoutComplete : RunEvent

    @Serializable @SerialName("speedUp")
    data class SpeedUp(val stepIndex: Int, val cueSpeedMps: Double) : RunEvent

    @Serializable @SerialName("slowDown")
    data class SlowDown(val stepIndex: Int, val cueSpeedMps: Double) : RunEvent

    @Serializable @SerialName("backInZone")
    data class BackInZone(val stepIndex: Int, val cueSpeedMps: Double) : RunEvent

    /** The [n]th distance mark (every `everyDistM` metres). */
    @Serializable @SerialName("distanceCue")
    data class DistanceCue(val n: Long, val distM: Double, val movingSec: Double, val avgPaceSecPerM: Double? = null) : RunEvent

    /** The [n]th time mark (every `everySec` moving seconds). */
    @Serializable @SerialName("timeCue")
    data class TimeCue(val n: Long, val distM: Double, val movingSec: Double, val avgPaceSecPerM: Double? = null) : RunEvent
}

@Serializable
data class RunPace(val speedMps: Double, val paceSecPerM: Double)

@Serializable
data class RunStepRemaining(val distM: Double? = null, val sec: Double? = null)

@Serializable
data class RunLiveStep(val step: RunExpandedStep, val remaining: RunStepRemaining)

/** The numbers the Live screen shows, as of the last accepted fix. */
@Serializable
data class RunLive(
    val points: Int,
    val distM: Double,
    /** Moving seconds as known now: an auto-pause already takes its time out. */
    val movingSec: Double,
    val elapsedSec: Double,
    /** 20 s window pace; null while the window is under 5 s. */
    val current: RunPace? = null,
    /** 30 s window pace, the one the cues use. */
    val cue: RunPace? = null,
    val avg: RunPace? = null,
    val paused: Boolean,
    val step: RunLiveStep? = null,
    val workoutComplete: Boolean,
)

@Serializable
data class RunPushResult(val events: List<RunEvent>, val live: RunLive)

@Serializable
data class RunPoint(
    val t: Double,
    val lat: Double,
    val lon: Double,
    val speedMps: Double,
    val distM: Double,
    val acc: Double,
    val hr: Double? = null,
    val cad: Double? = null,
    val ele: Double? = null,
    /** True when the segment from the previous point spans a re-anchor jump and was not counted. */
    val gap: Boolean = false,
)

@Serializable
data class RunPause(val startT: Double, val endT: Double)

@Serializable
data class RunSplit(
    val index: Int,
    val distM: Double,
    val sec: Double,
    val cumDistM: Double,
    val cumSec: Double,
    val hrAvg: Double? = null,
)

/** The processed run: everything the Summary and the engine handoff need. */
@Serializable
data class ProcessedRun(
    val distanceM: Double,
    val movingSec: Double,
    val elapsedSec: Double,
    val avgSpeedMps: Double,
    val currentSpeedMps: Double? = null,
    val cueSpeedMps: Double? = null,
    val splits: List<RunSplit>,
    val paused: List<RunPause>,
    val points: List<RunPoint>,
    /** Guided events only; periodic cues are not part of the batch result. */
    val guidedEvents: List<RunEvent>,
)

@Serializable
private data class ProcessRunRequest(val fixes: List<RunFix>, val opts: RunOpts? = null)

@Serializable
private data class RecorderRequest(val opts: RunOpts? = null)

/** The whole pipeline over stored fixes (the Summary screen, a recomputation after a filter change). */
fun QalaCore.processRun(fixes: List<RunFix>, opts: RunOpts? = null): ProcessedRun = call(
    ProcessRunRequest.serializer(), ProcessedRun.serializer(), ProcessRunRequest(fixes, opts), ::ffiProcessRun,
)

/**
 * The live recorder behind the foreground service: push one fix at a time and get the events and live
 * numbers back. Each call is a JSON round trip of a few hundred bytes and costs microseconds in Rust.
 * Calls are serialised inside the library, but a recorder belongs to one run: use [close] (or `use { }`)
 * when the run is over.
 *
 * Recovery after a process kill: build a new recorder and push the stored fixes in order, then replay any
 * [advance] calls at the same points (they are not in the fixes, so the service persists them). The
 * guided clock is causal, so the replay gives the cues the live run gave.
 */
class RunRecorder(opts: RunOpts? = null) : AutoCloseable {
    private val ffi: FfiRunRecorder = FfiRunRecorder(QalaCore.request(RecorderRequest.serializer(), RecorderRequest(opts)))

    /** One raw fix; the events it produced and the live numbers. Throws `QalaException.Evaluation` after [finish]. */
    fun pushFix(fix: RunFix): RunPushResult = decode(RunPushResult.serializer(), ffi.pushFix(QalaCore.request(RunFix.serializer(), fix)))

    /** Ends the current guided step by hand (a step with no distance or time); no-op before the first fix. */
    fun advance(): RunPushResult = decode(RunPushResult.serializer(), ffi.advance())

    /** Advances an indoor/treadmill run on a monotonic moving clock (seconds) with no GPS fixes. */
    fun tick(elapsedSec: Double): RunPushResult =
        decode(RunPushResult.serializer(), ffi.tick(QalaCore.request(TickRequest.serializer(), TickRequest(elapsedSec))))

    /** The batch result over everything pushed. Repeatable; pushing afterwards is an error. */
    fun finish(): ProcessedRun = decode(ProcessedRun.serializer(), ffi.finish())

    override fun close() = ffi.close()

    private fun <T> decode(serializer: kotlinx.serialization.KSerializer<T>, response: String): T =
        com.qala.data.QalaJson.decodeFromJsonElement(serializer, QalaCore.unwrap(response))
}

@Serializable
private data class TickRequest(val elapsedSec: Double)

// ---- Beginner & race run plans + running growth flags (R7 / PLAN 16c) ----

@Serializable
enum class RunPlanTrack {
    @SerialName("beginnerWalkRun") BeginnerWalkRun,
    @SerialName("race10k") Race10k,
    @SerialName("raceMarathon") RaceMarathon,
}

@Serializable
enum class BeginnerAbility {
    @SerialName("fresh") Fresh,
    @SerialName("someJogging") SomeJogging,
    @SerialName("tenMin") TenMin,
}

@OptIn(ExperimentalSerializationApi::class)
@Serializable
@JsonClassDiscriminator("kind")
sealed interface PaceSourceDto {
    @Serializable @SerialName("none")
    data object None : PaceSourceDto

    @Serializable @SerialName("criticalSpeed")
    data class CriticalSpeed(val thresholdMps: Double) : PaceSourceDto

    @Serializable @SerialName("recentRace")
    data class RecentRace(val distanceM: Double, val seconds: Double, val thresholdMps: Double, val caveat: String) : PaceSourceDto

    @Serializable @SerialName("comfortablePace")
    data class ComfortablePace(val easyMps: Double, val thresholdMps: Double, val caveat: String) : PaceSourceDto
}

@OptIn(ExperimentalSerializationApi::class)
@Serializable
@JsonClassDiscriminator("when")
sealed interface WeekAdvanceRuleDto {
    @Serializable @SerialName("completed")
    data class Completed(val requiredRuns: Int) : WeekAdvanceRuleDto

    @Serializable @SerialName("continuousRun")
    data class ContinuousRun(val seconds: Int, val requiredRuns: Int) : WeekAdvanceRuleDto
}

@Serializable
enum class RunWorkoutKindDto {
    @SerialName("walkRun") WalkRun,
    @SerialName("easy") Easy,
    @SerialName("long") Long,
    @SerialName("tempo") Tempo,
    @SerialName("intervals") Intervals,
    @SerialName("surges") Surges,
    @SerialName("race") Race,
}

@Serializable
data class PlannedRunDayDto(
    val dayOfWeek: Int,
    val label: String,
    val workoutType: RunWorkoutKindDto,
    val zone: com.qala.data.model.RunZone,
    val distanceM: Double,
    val targetSec: Int,
    val isWalkRun: Boolean,
    val steps: List<RunWorkoutStep>,
    val summary: String,
    val fueling: String? = null,
    val hybridNote: String? = null,
    val noHeavyLowerDaysAfter: Int = 0,
)

@Serializable
data class RunPlanWeekDto(
    val week: Int,
    val title: String,
    val downWeek: Boolean,
    val taperWeek: Boolean,
    val advance: WeekAdvanceRuleDto,
    val days: List<PlannedRunDayDto>,
)

@Serializable
data class StructuredRunPlan(
    val id: String,
    val name: String,
    val track: RunPlanTrack,
    val startDate: String,
    val raceDate: String? = null,
    val paceSource: PaceSourceDto,
    val runsPerWeek: Int,
    val runWeekdays: List<Int>,
    val hybridPriority: String,
    val weeks: List<RunPlanWeekDto>,
    val assumptions: List<String> = emptyList(),
    val hybridNotes: List<String> = emptyList(),
)

@Serializable
data class GenerateRunPlanInput(
    val track: RunPlanTrack,
    val startDate: String,
    val runsPerWeek: Int? = null,
    val runWeekdays: List<Int>? = null,
    val liftingWeekdays: List<Int> = emptyList(),
    val hybridPriority: String? = null,
    val beginnerAbility: BeginnerAbility? = null,
    val raceDate: String? = null,
    val criticalSpeedMps: Double? = null,
    val recentRaceDistanceM: Double? = null,
    val recentRaceSec: Double? = null,
    val comfortableEasyMps: Double? = null,
    val currentWeeklyM: Double? = null,
    val currentLongestM: Double? = null,
    val canRunContinuousMin: Int? = null,
)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
@JsonClassDiscriminator("status")
sealed interface GenerateRunPlanResult {
    @Serializable @SerialName("generated")
    data class Generated(val plan: StructuredRunPlan) : GenerateRunPlanResult

    @Serializable @SerialName("refused")
    data class Refused(val code: String, val reason: String, val recommendation: String) : GenerateRunPlanResult
}

@Serializable
enum class RunPlanOutcome {
    @SerialName("passed") Passed,
    @SerialName("repeat") Repeat,
    @SerialName("painExit") PainExit,
}

@Serializable
data class RunPlanLogEntry(
    val id: String,
    val date: String,
    val distanceM: Double = 0.0,
    val movingSec: Double = 0.0,
    val stub: Boolean = false,
    val completedStepsAll: Boolean = false,
    val continuousRunSec: Double = 0.0,
)

@Serializable
data class ResolvedNextRun(
    val date: String,
    val planWeek: Int,
    val totalWeeks: Int,
    val weekNote: String? = null,
    val paceCaveat: String? = null,
    val day: PlannedRunDayDto,
)

@Serializable
data class RunPlanStatus(
    val currentWeek: Int,
    val totalWeeks: Int,
    val repeating: Boolean,
    val repeatReason: String? = null,
    val planComplete: Boolean,
    val viewedWeek: Int? = null,
    val viewedWeekNote: String? = null,
    val resolvedDays: List<PlannedRunDayDto> = emptyList(),
    val nextRun: ResolvedNextRun? = null,
)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
@JsonClassDiscriminator("status")
sealed interface RunningFlagStatus {
    @Serializable @SerialName("noBaseline")
    data class NoBaseline(val reason: String) : RunningFlagStatus

    @Serializable @SerialName("ok")
    data class Ok(val value: Double, val threshold: Double) : RunningFlagStatus

    @Serializable @SerialName("flagged")
    data class Flagged(val value: Double, val threshold: Double, val priorInjuryWeighted: Boolean, val heuristicNote: String) : RunningFlagStatus
}

@Serializable
data class RunningFlags(
    val longRunSpike: RunningFlagStatus,
    val twoWeekVolumeJump: RunningFlagStatus,
    val isHeuristic: Boolean = true,
)

@Serializable
data class RunLogDto(
    val date: String,
    val distanceM: Double,
    val movingSec: Double,
    val descentM: Double = 0.0,
    val z: Double = 0.5,
)

@Serializable
private data class GenerateRunPlanEnvelope(val request: GenerateRunPlanInput)

@Serializable
private data class EvaluateRunPlanEnvelope(
    val plan: StructuredRunPlan,
    val runs: List<RunPlanLogEntry>,
    val skips: List<com.qala.data.model.DaySkip>,
    val availability: com.qala.data.model.Availability,
    val outcomes: Map<String, RunPlanOutcome>,
    val today: String,
    val weekOffset: Int = 0,
)

@Serializable
private data class RunningFlagsEnvelope(
    val runs: List<RunLogDto>,
    val candidateDistanceM: Double,
    val nowIso: String,
    val priorRunningInjury: Boolean = false,
)

fun QalaCore.generateRunPlan(input: GenerateRunPlanInput): GenerateRunPlanResult = call(
    GenerateRunPlanEnvelope.serializer(), GenerateRunPlanResult.serializer(), GenerateRunPlanEnvelope(input), ::ffiGenerateRunPlan,
)

fun QalaCore.evaluateRunPlan(
    plan: StructuredRunPlan,
    runs: List<RunPlanLogEntry>,
    skips: List<com.qala.data.model.DaySkip>,
    availability: com.qala.data.model.Availability,
    outcomes: Map<String, RunPlanOutcome>,
    today: String,
    weekOffset: Int = 0,
): RunPlanStatus = call(
    EvaluateRunPlanEnvelope.serializer(),
    RunPlanStatus.serializer(),
    EvaluateRunPlanEnvelope(plan, runs, skips, availability, outcomes, today, weekOffset),
    ::ffiEvaluateRunPlan,
)

fun QalaCore.runningFlags(
    runs: List<RunLogDto>,
    candidateDistanceM: Double,
    nowIso: String,
    priorRunningInjury: Boolean = false,
): RunningFlags = call(
    RunningFlagsEnvelope.serializer(),
    RunningFlags.serializer(),
    RunningFlagsEnvelope(runs, candidateDistanceM, nowIso, priorRunningInjury),
    ::ffiRunningFlags,
)
