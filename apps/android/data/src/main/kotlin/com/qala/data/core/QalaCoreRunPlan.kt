package com.qala.data.core

import com.qala.data.model.Availability
import com.qala.data.model.DaySkip
import com.qala.data.model.RunZone
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonClassDiscriminator
import uniffi.qala_ffi.evaluateRunPlan as ffiEvaluateRunPlan
import uniffi.qala_ffi.generateRunPlan as ffiGenerateRunPlan
import uniffi.qala_ffi.runningFlags as ffiRunningFlags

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
    val zone: RunZone,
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
    val skips: List<DaySkip>,
    val availability: Availability,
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
    skips: List<DaySkip>,
    availability: Availability,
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
