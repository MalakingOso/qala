package com.qala.data.program

import com.qala.data.core.CatalogExercise
import com.qala.data.core.ExerciseMuscles
import com.qala.data.core.FinishDayResult
import com.qala.data.core.QalaCore
import com.qala.data.core.dayName
import com.qala.data.core.exerciseCatalog
import com.qala.data.core.ScriptReadings
import com.qala.data.core.finishDay
import com.qala.data.core.runUpdateScript
import com.qala.data.db.LiftEntryEntity
import com.qala.data.model.LiftEntryRecord
import com.qala.data.model.LiftSetRecord
import com.qala.data.model.WeightUnit
import com.qala.data.model.converted
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/*
 * What a program day asks of the lifter, as typed values, and the other way round: what was lifted, as the completed
 * entries LS++'s scripts read. The LS++ entry itself stays a JsonObject beside the typed view, because the update and
 * finish-day scripts want it back whole. Everything here is plain Kotlin and JSON, so it is tested on the JVM; the
 * functions that call the scripts are the only ones that reach Rust.
 */

/** How a lift counts for rest and warm-up (PLAN 6.6, 6.7): a main lift, another compound, or a single-muscle isolation. */
enum class ExerciseClass { Main, Secondary, Isolation }

/** An exercise's class: a main lift is Main, one muscle and no synergists is Isolation, anything else Secondary. */
fun exerciseClassOf(exerciseId: String, mainLifts: List<String>, muscles: ExerciseMuscles?): ExerciseClass = when {
    exerciseId in mainLifts -> ExerciseClass.Main
    muscles != null && muscles.targets.size <= 1 && muscles.synergists.isEmpty() -> ExerciseClass.Isolation
    else -> ExerciseClass.Secondary
}

/** One set the program prescribes. [weight] is null for bodyweight work; [reps] is the target, [minReps] the floor of a range. */
data class PlannedSet(
    val weight: Double?,
    val unit: WeightUnit,
    val reps: Double,
    val minReps: Double?,
    val amrap: Boolean,
    /** The target RPE, when the program names one. */
    val rpe: Double?,
    /** The program's own rest after this set, in seconds. */
    val timerSec: Int?,
)

/** One exercise of a program day: its sets as prescribed, and the LS++ entry they came from. */
data class LiftExercise(
    /** The program exercise key (`t1-squat_barbell`), as the scripts want it. */
    val key: String,
    /** Liftosaur library id. */
    val exerciseId: String,
    val name: String,
    /** Position among the day's used exercises. */
    val index: Int,
    /** `barbell`, `dumbbell`, ... as the entry names it. */
    val equipment: String?,
    val sets: List<PlannedSet>,
    val entry: JsonObject,
    val cls: ExerciseClass = ExerciseClass.Secondary,
    /** The superset group the plan puts this exercise in (`superset: A`); null for a normal exercise. */
    val superset: String? = null,
    /** The plan says `warmup: none`, so the app builds no ramp sets for it. */
    val noWarmup: Boolean = false,
    /** Under double progression, the reps every set has to reach before the weight goes up; null for any other progression. */
    val topReps: Double? = null,
    /** Under double progression, what the weight goes up by, in the entry's unit; null for any other progression. */
    val step: Double? = null,
) {
    /** The key LS++ files this exercise's 1RM under in `exerciseData` (`squat_barbell`). */
    val oneRepMaxKey: String get() = liftKey(exerciseId, equipment)
}

/** `squat_barbell`: one lift for LS++'s `exerciseData` and for the history lookups. A lift with no equipment is a bodyweight one. */
fun liftKey(exerciseId: String, equipment: String?): String = "${exerciseId}_${equipment ?: "bodyweight"}"

private val TierTag = Regex("[a-z0-9]+")

/**
 * What a plan's own label does to an exercise's name. `Supinated Row: Bent Over Row, Barbell` is shown as "Supinated Row". A tier tag
 * (`t1`, `bbb`: lowercase letters and digits, no space) only groups an exercise for the program and keeps the real name.
 */
fun exerciseDisplayName(label: String?, typeName: String): String =
    if (label.isNullOrBlank() || label.matches(TierTag)) typeName else label

/** The name to show for a program exercise: [exerciseDisplayName] with its equipment in front ([CatalogExercise.title]). */
fun exerciseTitle(label: String?, typeName: String, exerciseId: String, equipment: String?): String {
    val shown = exerciseDisplayName(label, typeName)
    return catalogById[exerciseId]?.title(equipment, shown) ?: shown
}

/** The title of a stored lift, by its library id and equipment; null for an id the library does not have. */
fun liftTitle(exerciseId: String, equipment: String?): String? = catalogById[exerciseId]?.title(equipment)

/** A program day ready to lift. */
data class LiftPlan(
    /** 1-based program day. */
    val day: Int,
    val dayName: String,
    /** The program's name without `.md`. */
    val programName: String,
    val exercises: List<LiftExercise>,
)

/** The rest that followed a set (D32): seconds taken, the plan's base, the sum of its adjustments, and the rest it asked for. */
data class LoggedRest(val takenSec: Int, val baseSec: Int, val adjustSec: Int, val plannedSec: Int)

/** One set as the lifter did it. [weight] is null for bodyweight work. */
data class LoggedSet(
    val weight: Double?,
    val reps: Double,
    val rpe: Double? = null,
    val jointPain: Boolean = false,
    val rest: LoggedRest? = null,
    /** Done at a load the app lowered after a grind: the finish-day scripts see it as a miss (`completedReps` 0), the history keeps [reps]. */
    val asMiss: Boolean = false,
)

private fun JsonElement?.double(): Double? = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.doubleOrNull
private fun JsonElement?.bool(): Boolean? = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.booleanOrNull
private fun JsonElement?.obj(): JsonObject? = this as? JsonObject

private fun weightUnitOf(weight: JsonObject?, fallback: WeightUnit): WeightUnit = when (weight?.get("unit")?.jsonPrimitive?.content) {
    "kg" -> WeightUnit.Kg
    "lb" -> WeightUnit.Lb
    else -> fallback
}

/** The working sets of an LS++ history entry, in order. Weights in `%` have already been resolved by the evaluator. */
fun plannedSets(entry: JsonObject, fallbackUnit: WeightUnit = WeightUnit.Lb): List<PlannedSet> =
    entry["sets"]?.jsonArray.orEmpty().map { it.jsonObject }.map { set ->
        val weight = set["weight"].obj()
        PlannedSet(
            weight = weight?.get("value").double(),
            unit = weightUnitOf(weight, fallbackUnit),
            reps = set["reps"].double() ?: 0.0,
            minReps = set["minReps"].double(),
            amrap = set["isAmrap"].bool() == true,
            rpe = set["rpe"].double(),
            timerSec = set["timer"].double()?.toInt(),
        )
    }

/** The largest step the Exciting Lift takes, for a line whose progression is off (a deload). */
private const val LargestStepLb = 10.0

/**
 * [entry] with its loads held to what was last lifted, so a weight never jumps (S73). The lifted weight takes the prescribed one's place when
 * the program asks for more than one step over it (it keeps its old number until a session tops the rep range), and, under double progression,
 * when the lifter went heavier than asked. [progress] is the exercise's, from the evaluated program; [last] is the last session's working sets.
 * The warm-up sets scale with the work.
 */
fun heldToLast(entry: JsonObject, progress: JsonObject?, last: List<LastSet>?): JsonObject {
    val sets = entry["sets"]?.jsonArray.orEmpty().map { it.jsonObject }
    val unit = sets.firstNotNullOfOrNull { it["weight"].obj() }?.let { weightUnitOf(it, WeightUnit.Lb) } ?: return entry
    val prescribed = sets.mapNotNull { set -> set["weight"].obj()?.let { weightIn(it, unit) } }.maxOrNull() ?: return entry
    val lifted = last?.maxOfOrNull { converted(it.weight, it.unit, unit) }?.takeIf { it > 0.0 } ?: return entry
    val step = progress?.get("state").obj()?.get("increment").obj()?.let { weightIn(it, unit) }?.takeIf { it > 0.0 }
        ?: converted(LargestStepLb, WeightUnit.Lb, unit)
    val jumps = prescribed > lifted + step + 0.01
    val wentHeavier = progress?.get("type")?.jsonPrimitive?.content == "dp" && lifted > prescribed + 0.01
    if (prescribed <= 0.0 || !(jumps || wentHeavier)) return entry
    fun scaled(list: JsonElement?) = JsonArray(
        list?.jsonArray.orEmpty().map { element ->
            val set = element.jsonObject
            val weight = set["weight"].obj() ?: return@map set
            val value = weight["value"].double() ?: return@map set
            JsonObject(set + ("weight" to JsonObject(weight + ("value" to jsonNumber(value * lifted / prescribed)))))
        },
    )
    val held = entry + ("sets" to scaled(entry["sets"]))
    return JsonObject(if (entry["warmupSets"] == null) held else held + ("warmupSets" to scaled(entry["warmupSets"])))
}

/**
 * [entry] with each set's target weight put back to [program]'s, for the finish-day scripts. LS++'s progression moves the program's number by
 * what was lifted less the entry's target, so a target the app changed (a held load, a stepper) would be counted on top of it.
 */
fun withProgramWeights(entry: JsonObject, program: JsonObject): JsonObject {
    val prescribed = program["sets"]?.jsonArray.orEmpty().map { it.jsonObject }
    val sets = entry["sets"]?.jsonArray.orEmpty().mapIndexed { i, element ->
        val weight = (prescribed.getOrNull(i) ?: prescribed.lastOrNull())?.get("weight") ?: return@mapIndexed element
        JsonObject(element.jsonObject + ("weight" to weight))
    }
    return JsonObject(entry + ("sets" to JsonArray(sets)))
}

/** A JSON number the way the Rust side writes one: a whole value without its fraction, so entries compare equal after a round trip. */
fun jsonNumber(v: Double): JsonPrimitive = if (v == Math.rint(v) && Math.abs(v) < 1e9) JsonPrimitive(v.toLong()) else JsonPrimitive(v)

/**
 * The entry with the sets in [logged] marked completed, as the scripts read them: `isCompleted`, `completedReps`,
 * `completedWeight` (the set's own unit, else [fallbackUnit]) and `completedRpe` when one was picked. [logged] is
 * aligned with the entry's sets and null for a set that was not done; those stay as the program wrote them. Sets past
 * the end of [logged] are left alone.
 */
fun completeEntry(entry: JsonObject, logged: List<LoggedSet?>, fallbackUnit: WeightUnit = WeightUnit.Lb): JsonObject {
    val sets = entry["sets"]?.jsonArray.orEmpty().mapIndexed { i, element ->
        val set = element.jsonObject
        val done = logged.getOrNull(i) ?: return@mapIndexed set
        val unit = weightUnitOf(set["weight"].obj(), fallbackUnit)
        val extra = LinkedHashMap<String, JsonElement>()
        extra["isCompleted"] = JsonPrimitive(true)
        extra["completedReps"] = jsonNumber(if (done.asMiss) 0.0 else done.reps)
        val completedWeight = if (done.weight != null) {
            JsonObject(mapOf("value" to jsonNumber(done.weight), "unit" to JsonPrimitive(unit.name.lowercase())))
        } else {
            set["weight"]
        }
        if (completedWeight != null) extra["completedWeight"] = completedWeight
        if (done.rpe != null) extra["completedRpe"] = jsonNumber(done.rpe)
        JsonObject(set + extra)
    }
    return JsonObject(entry + ("sets" to JsonArray(sets)))
}

/** [logged] as the records a session stores: the sets that were done, in order, as completed work sets. */
fun liftEntryRecord(exerciseId: String, planned: List<PlannedSet>, logged: List<LoggedSet?>, unit: WeightUnit, equipment: String? = null): LiftEntryRecord =
    LiftEntryRecord(
        exerciseId,
        sets = logged.withIndex().mapNotNull { (i, set) ->
            set ?: return@mapNotNull null
            LiftSetRecord(
                weight = set.weight ?: 0.0,
                unit = planned.getOrNull(i)?.unit ?: unit,
                reps = set.reps,
                rpe = set.rpe,
                targetRpe = planned.getOrNull(i)?.rpe,
                completed = true,
                jointPain = set.jointPain,
                restTakenSec = set.rest?.takenSec,
                restBaseSec = set.rest?.baseSec,
                restAdjustSec = set.rest?.adjustSec,
                restPlannedSec = set.rest?.plannedSec,
            )
        },
        equipment = equipment,
    )

/** The weight a JSON `{value, unit}` holds, in [unit]. */
internal fun weightIn(weight: JsonObject, unit: WeightUnit): Double? =
    weight["value"].double()?.let { converted(it, weightUnitOf(weight, unit), unit) }


/** The 1RM LS++ holds for [exercise] in [exerciseData], in [unit]; null when none is set. */
fun oneRepMax(exerciseData: JsonObject, exercise: LiftExercise, unit: WeightUnit): Double? =
    exerciseData[exercise.oneRepMaxKey].obj()?.get("rm1").obj()?.let { weightIn(it, unit) }

// ---- the script calls, on the program engine ----

/**
 * The day's exercises with their prescribed sets: for each used exercise its history entry from `next_history_entry`,
 * typed, held to [lifted] when it is given ([heldToLast]). Null when the day uses no exercise. [classOf] gives each exercise's [ExerciseClass] (the caller knows the main
 * lifts and the muscle table); the default is [ExerciseClass.Secondary].
 */
fun ProgramEngine.liftPlan(
    p: EvaluatedProgram,
    day: Int,
    programName: String,
    unit: WeightUnit,
    lifted: LastLifted? = null,
    classOf: (exerciseId: String) -> ExerciseClass = { ExerciseClass.Secondary },
): LiftPlan? {
    val used = usedExercises(p, day)
    if (used.isEmpty()) return null
    val exercises = used.map { ex ->
        val entry = entryFor(p, day, ex, lifted)
        val type = entry["exercise"].obj()
        val progress = p.usedViews(day)[ex.index]["progress"] as? JsonObject
        LiftExercise(
            key = ex.key,
            exerciseId = ex.exerciseId,
            name = exerciseTitle(ex.label, type?.get("name")?.jsonPrimitive?.content ?: ex.exerciseId, ex.exerciseId, type?.get("equipment")?.jsonPrimitive?.content),
            index = ex.index,
            equipment = type?.get("equipment")?.jsonPrimitive?.content,
            sets = plannedSets(entry, unit),
            entry = entry,
            cls = classOf(ex.exerciseId),
            superset = ex.superset,
            noWarmup = ex.noWarmup,
            topReps = progress?.takeIf { it["type"]?.jsonPrimitive?.content == "dp" }?.get("state").obj()?.get("maxReps").double(),
            step = (progress?.takeIf { it["type"]?.jsonPrimitive?.content == "dp" }?.get("state").obj()?.get("increment").obj())
                ?.let { weightIn(it, weightUnitOf(it, WeightUnit.Lb)) },
        )
    }
    return LiftPlan(day, QalaCore.dayName(p.program, day)?.let(::dayTitle) ?: "Day $day", programName.removeSuffix(".md"), exercises)
}

/** The entry after the update script ran for the set at [setIndex]; [entry] already has that set completed. */
fun ProgramEngine.afterSet(p: EvaluatedProgram, day: Int, exerciseKey: String, entry: JsonObject, setIndex: Int): JsonObject {
    // LS++ looks the exercise up on the day, and only then through the whole program.
    val program = if (usedExercises(p, day).any { it.key == exerciseKey }) p.only(day) else p.program
    return QalaCore.runUpdateScript(program, day, exerciseKey, entry, setIndex, p.settings)
}

/** Runs the finish-day scripts of the day's completed [entries] and returns the advanced program. [readings] are by programExerciseId. */
fun ProgramEngine.finishDay(p: EvaluatedProgram, day: Int, entries: List<JsonObject>, readings: Map<String, ScriptReadings> = emptyMap()): FinishDayResult =
    QalaCore.finishDay(p.program, day, entries, p.settings, readings = readings)

/** The library exercises by id, read once. */
private val catalogById: Map<String, CatalogExercise> by lazy { QalaCore.exerciseCatalog().exercises.associateBy { it.id } }

/** The lift this stored entry is: its id with its equipment, or with the exercise's default when none was stored. */
fun LiftEntryEntity.liftKey(): String = liftKey(exerciseId, equipment ?: catalogById[exerciseId]?.defaultEquipment)

/** What qala-core files this lift's e1RMs under (`lift_key` in adapter.rs): the bare id on the usual equipment, else [liftKey]. */
fun engineLiftKey(exerciseId: String, equipment: String?): String =
    if (equipment == null || equipment == catalogById[exerciseId]?.defaultEquipment) exerciseId else liftKey(exerciseId, equipment)

/** The equipment in an [engineLiftKey]. */
internal fun equipmentOfEngineKey(key: String): String? =
    key.substringAfter('_', "").ifEmpty { catalogById[key]?.defaultEquipment }
