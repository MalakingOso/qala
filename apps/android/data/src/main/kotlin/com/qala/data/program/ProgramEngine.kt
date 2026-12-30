package com.qala.data.program

import com.qala.data.core.PlannedExercise
import com.qala.data.core.QalaCore
import com.qala.data.core.dayCount
import com.qala.data.core.dayName
import com.qala.data.core.evaluateProgramText
import com.qala.data.core.liftoscriptSettings
import com.qala.data.core.nextEntry
import com.qala.data.core.loadableFor
import com.qala.data.core.programDay
import com.qala.data.model.PlateSettings
import com.qala.data.model.WeightUnit
import java.util.concurrent.ConcurrentHashMap
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** An evaluated program with the settings it was evaluated under; both go back into later LS++ calls untouched. */
class EvaluatedProgram(
    val program: JsonObject,
    val settings: JsonObject,
    /** Days over all weeks of the program: the length of the rotation. */
    val dayCount: Int,
) {
    private val slices = ConcurrentHashMap<Int, JsonObject>()

    /**
     * [program] with the exercises of [day] alone, which is all a per-day call reads. Every call sends its program across to Rust, and a
     * block of 72 days is half a megabyte. The weeks and days keep their places, so day numbers read the same.
     */
    fun only(day: Int): JsonObject = slices.getOrPut(day) {
        var number = 0
        val weeks = program.getValue("weeks").jsonArray.map { week ->
            val days = week.jsonObject.getValue("days").jsonArray.map { d ->
                if (++number == day) d else JsonObject(d.jsonObject + ("exercises" to JsonArray(emptyList())))
            }
            JsonObject(week.jsonObject + ("days" to JsonArray(days)))
        }
        JsonObject(program + ("weeks" to JsonArray(weeks)))
    }

    /** The days that are the second session of the training day before them ([afternoonDays]). Empty for a one-a-day program. */
    val afternoons: Set<Int> by lazy { afternoonDays((1..dayCount).map { QalaCore.dayName(program, it).orEmpty() }) }

    /** The days of the program week that holds [day]; the first week for a day the program lacks. */
    fun weekOf(day: Int): IntRange {
        var first = 1
        val weeks = program.getValue("weeks").jsonArray.map { it.jsonObject.getValue("days").jsonArray.size }
        for (size in weeks) {
            if (day < first + size) return first until first + size
            first += size
        }
        return 1..(weeks.firstOrNull() ?: 0)
    }
}

private val Half = Regex("\\b(AM|PM)\\b")

/** The name both sessions of a two-a-day share: "Legs A PM (deload)" is "Legs A (deload)". */
fun trainingDayName(session: String): String = session.replace(Half, "").replace(Regex(" {2,}"), " ").trim()

/**
 * The 1-based days that are a two-a-day's second session: a heading with "PM" straight after the same heading with "AM" (S70).
 * "Pull A AM" then "Pull A PM" is one training day with two sessions; [names] holds every day's heading in order.
 */
fun afternoonDays(names: List<String>): Set<Int> = (2..names.size).filter { day ->
    val am = names[day - 2]
    val pm = names[day - 1]
    Half.find(am)?.value == "AM" && Half.find(pm)?.value == "PM" && am.replace(Half, "") == pm.replace(Half, "")
}.toSet()

/**
 * The heaviest working set of a day's main lift. [weight] is null for a set with no weight (bodyweight work),
 * in [unit]; [sets] is how many working sets the exercise has; [amrap] marks an as-many-as-possible set.
 */
data class TopSet(val weight: Double?, val unit: WeightUnit, val reps: Double, val amrap: Boolean, val sets: Int)

/**
 * What the Today hero says about a lift day, read from the evaluated program: the day's heading, its main lift
 * and that lift's top set. [programName] is the program's name without a `.md` suffix.
 */
data class LiftHero(
    val programName: String,
    val dayName: String,
    val exerciseId: String,
    val exerciseName: String,
    val topSet: TopSet,
    /** Exercises the day uses, and their working sets in all. */
    val exerciseCount: Int,
    val setCount: Int,
    /** `barbell`, `dumbbell`, `cable`... as the LS++ entry names the main lift; null when it does not say. */
    val equipment: String? = null,
)

/** The hero with its top set at what the saved plates can load (D33). Rust: off the main thread. */
fun LiftHero.roundedTo(setup: PlateSettings): LiftHero {
    val w = topSet.weight ?: return this
    return copy(topSet = topSet.copy(weight = QalaCore.loadableFor(w, topSet.unit, equipment, setup)))
}

/** An exercise of a program day: its name and the sets the program prescribes for it now. */
data class ExerciseOverview(
    val exerciseId: String,
    val name: String,
    val sets: List<PlannedSet>,
    val warmups: List<PlannedSet>,
    /** `barbell`, `dumbbell`, `cable`... as the LS++ entry names it; null when it does not say. */
    val equipment: String? = null,
)

/** The day with the sets of its barbell lifts at what the saved plates can load (D33). Rust: off the main thread. */
fun DayOverview.roundedTo(setup: PlateSettings): DayOverview = copy(
    exercises = exercises.map { ex ->
        fun round(s: PlannedSet) = s.weight?.let { s.copy(weight = QalaCore.loadableFor(it, s.unit, ex.equipment, setup)) } ?: s
        ex.copy(sets = ex.sets.map(::round), warmups = ex.warmups.map(::round))
    },
)

/**
 * What a program day prescribes, for the Plan screen: the day's heading, which exercise leads it (the Today hero's main
 * lift) and every exercise with its sets. The weights are the ones the program holds now: LS++ moves them when a
 * session finishes, so a later day's loads can be higher by the time it comes round.
 */
data class DayOverview(
    val dayName: String,
    val mainExerciseId: String,
    val mainExerciseName: String,
    val exercises: List<ExerciseOverview>,
)

/** One exercise a program day uses. [index] is its position among the day's used exercises, as `next_history_entry` wants it. */
data class DayExercise(val key: String, val exerciseId: String, val index: Int, val label: String? = null, val superset: String? = null, val equipment: String? = null, val noWarmup: Boolean = false)

/**
 * LS++ evaluation for the app: program text in, days and exercises out. Evaluation is the expensive call, so
 * the last few results are kept by (text, unit, 1RMs). Everything here is Rust and JSON work: call it off the
 * main thread. A program text with errors still evaluates; its `errors` stay in [EvaluatedProgram.program].
 */
class ProgramEngine(private val uidSeed: Long = 0, private val cacheSize: Int = 4) {
    private data class Key(val text: String, val name: String, val unit: WeightUnit, val exerciseData: JsonObject)

    private val cache = object : LinkedHashMap<Key, EvaluatedProgram>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, EvaluatedProgram>) = size > cacheSize
    }

    /** LS++ settings for a unit and the 1RMs (`exerciseData`) that percentage weights resolve against. */
    fun settings(unit: WeightUnit, exerciseData: JsonObject): JsonObject {
        val base = QalaCore.liftoscriptSettings(unit.name.lowercase(), if (unit == WeightUnit.Kg) "km" else "mi")
        return JsonObject(base + ("exerciseData" to exerciseData))
    }

    fun evaluate(text: String, name: String, unit: WeightUnit, exerciseData: JsonObject): EvaluatedProgram {
        val key = Key(text, name, unit, exerciseData)
        synchronized(cache) { cache[key] }?.let { return it }
        val settings = settings(unit, exerciseData)
        val program = QalaCore.evaluateProgramText(text, name, settings, uidSeed)
        val evaluated = EvaluatedProgram(program, settings, QalaCore.dayCount(program))
        synchronized(cache) { cache[key] = evaluated }
        return evaluated
    }

    /** The exercises a day uses, in order: not marked unused, with a known exercise type. Empty for a missing day. */
    fun usedExercises(p: EvaluatedProgram, day: Int): List<DayExercise> = exercisesOf(usedViews(p, day))

    private fun exercisesOf(views: List<JsonObject>): List<DayExercise> =
        views.mapIndexed { index, e ->
            DayExercise(
                key = e.getValue("key").jsonPrimitive.content,
                exerciseId = e.getValue("exerciseType").jsonObject.getValue("id").jsonPrimitive.content,
                index = index,
                label = e["label"]?.jsonPrimitive?.contentOrNull,
                superset = (e["superset"] as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() },
                equipment = e.getValue("exerciseType").jsonObject["equipment"]?.jsonPrimitive?.contentOrNull,
                noWarmup = noWarmup(e),
            )
        }

    /** `warmup: none`: LS++ holds `warmupSets` as an empty list, and leaves it out when no line says. A reused line's counts, as in LS++. */
    private fun noWarmup(e: JsonObject): Boolean {
        val sets = e["warmupSets"] ?: ((e["reuse"] as? JsonObject)?.get("exercise") as? JsonObject)?.get("warmupSets")
        return (sets as? JsonArray)?.isEmpty() == true
    }

    private fun usedViews(p: EvaluatedProgram, day: Int): List<JsonObject> {
        val view = QalaCore.programDay(p.only(day), day) ?: return emptyList()
        return view.getValue("exercises").jsonArray
            .map { it.jsonObject }
            .filter { it["notused"]?.jsonPrimitive?.booleanOrNull != true && it["exerciseType"].let { t -> t != null && t !is JsonNull } }
    }

    /** The history entry (working sets and warm-ups, weights resolved) a day prescribes for one exercise. */
    fun entryFor(p: EvaluatedProgram, day: Int, exercise: DayExercise): JsonObject =
        QalaCore.nextEntry(p.only(day), day, exercise.key, exercise.index, p.settings, uidSeed)

    /**
     * What a day plans, for the week load: per exercise its working-set count and, when the program
     * prescribes one, the target RPE of its first set.
     */
    fun planned(p: EvaluatedProgram, day: Int): List<PlannedExercise> =
        usedExercises(p, day).map { ex ->
            val sets = entryFor(p, day, ex).getValue("sets").jsonArray
            PlannedExercise(
                exerciseId = ex.exerciseId,
                sets = sets.size.toDouble(),
                targetRpe = (sets.firstOrNull()?.jsonObject?.get("rpe") as? JsonPrimitive)?.doubleOrNull,
            )
        }

    /**
     * The day's heading, main lift and every used exercise with its prescribed working and warm-up sets. Null for a day the
     * program lacks or one that uses no exercise. [withSets] false leaves the sets empty and skips the per-exercise calls,
     * for a caller that only wants the names.
     */
    fun dayOverview(p: EvaluatedProgram, day: Int, mainLifts: List<String>, unit: WeightUnit, withSets: Boolean = true): DayOverview? {
        val views = usedViews(p, day)
        if (views.isEmpty()) return null
        val used = exercisesOf(views)
        val main = mainIndex(used, mainLifts)
        val exercises = used.mapIndexed { i, ex ->
            val entry = if (withSets) entryFor(p, day, ex) else JsonObject(emptyMap())
            ExerciseOverview(
                exerciseId = ex.exerciseId,
                name = exerciseTitle(ex.label, views[i].getValue("exerciseType").jsonObject.getValue("name").jsonPrimitive.content, ex.exerciseId, ex.equipment),
                sets = plannedSets(entry, unit),
                warmups = plannedSets(JsonObject(mapOf("sets" to (entry["warmupSets"] ?: JsonArray(emptyList())))), unit),
                equipment = views[i].getValue("exerciseType").jsonObject["equipment"]?.jsonPrimitive?.contentOrNull,
            )
        }
        return DayOverview(
            dayName = QalaCore.dayName(p.program, day) ?: "Day $day",
            mainExerciseId = used[main].exerciseId,
            mainExerciseName = exercises[main].name,
            exercises = exercises,
        )
    }

    private fun mainIndex(used: List<DayExercise>, mainLifts: List<String>): Int =
        used.indexOfFirst { it.exerciseId in mainLifts }.takeIf { it >= 0 } ?: 0

    private fun weightOf(set: JsonObject): Double? = (set["weight"] as? JsonObject)?.get("value")?.jsonPrimitive?.doubleOrNull

    private fun unitOf(set: JsonObject): WeightUnit =
        if ((set["weight"] as? JsonObject)?.get("unit")?.jsonPrimitive?.content == "kg") WeightUnit.Kg else WeightUnit.Lb

    /**
     * The Today hero for a lift day: the day's heading, the day's main lift (the first used exercise that is one of
     * [mainLifts], else the first used exercise) and its top set, the heaviest working set, the last one on a tie so
     * an as-many-as-possible set closing the sets is the one shown. Null when the day has no exercise with sets.
     */
    fun liftHero(p: EvaluatedProgram, day: Int, mainLifts: List<String>, programName: String): LiftHero? {
        val views = usedViews(p, day)
        if (views.isEmpty()) return null
        val used = exercisesOf(views)
        val main = mainIndex(used, mainLifts)
        val entries = used.map { ex -> entryFor(p, day, ex).getValue("sets").jsonArray.map { it.jsonObject } }
        val sets = entries[main]
        if (sets.isEmpty()) return null
        val top = sets.withIndex().maxWithOrNull(compareBy<IndexedValue<JsonObject>> { weightOf(it.value) ?: Double.NEGATIVE_INFINITY }.thenBy { it.index })!!.value
        val unit = unitOf(top)
        return LiftHero(
            programName = programName.removeSuffix(".md"),
            dayName = QalaCore.dayName(p.program, day) ?: "Day $day",
            exerciseId = used[main].exerciseId,
            exerciseName = views[main].getValue("exerciseType").jsonObject.getValue("name").jsonPrimitive.content,
            topSet = TopSet(
                weight = weightOf(top),
                unit = unit,
                reps = top["reps"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
                amrap = top["isAmrap"]?.jsonPrimitive?.booleanOrNull == true,
                sets = sets.size,
            ),
            exerciseCount = used.size,
            setCount = entries.sumOf { it.size },
            equipment = views[main].getValue("exerciseType").jsonObject["equipment"]?.jsonPrimitive?.contentOrNull,
        )
    }
}
