package com.qala.data.program

import com.qala.data.core.CatalogExercise
import com.qala.data.core.ExerciseMuscles
import com.qala.data.core.changeExerciseName
import com.qala.data.core.QalaCore
import com.qala.data.core.exerciseMuscles
import com.qala.data.db.LiftSessionWithEntries
import com.qala.data.db.ProgramEntity
import com.qala.data.model.BarKind
import com.qala.data.model.WeightUnit
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import com.qala.data.repo.NewLiftSession
import com.qala.data.repo.ProgramAdvance
import com.qala.data.repo.ProgramRepository
import com.qala.data.repo.RepoEnv
import com.qala.data.repo.SessionRepository
import com.qala.data.repo.SettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import uniffi.qala_ffi.QalaException

/** What the lifter did last time on one exercise: one set of the most recent session that had it. */
data class LastSet(val weight: Double, val unit: WeightUnit, val reps: Double)

/** The last session's working sets of each lift, by [liftKey]; null for one never lifted. */
typealias LastLifted = (liftKey: String) -> List<LastSet>?

/** The working sets of the most recent session with this lift, null when it was never lifted. [history] is oldest first. */
fun lastSetsIn(history: List<LiftSessionWithEntries>, key: String): List<LastSet>? {
    for (s in history.asReversed()) {
        if (s.session.stub) continue
        val entry = s.entries.sortedBy { it.entry.position }.firstOrNull { it.entry.liftKey() == key } ?: continue
        val sets = entry.sets.filter { it.completed && !it.warmup }.sortedBy { it.position }
        if (sets.isNotEmpty()) return sets.map { LastSet(it.weight, if (it.unit == "kg") WeightUnit.Kg else WeightUnit.Lb, it.reps) }
    }
    return null
}

/** The heaviest work set of each of the last [sessions] sessions with this lift, oldest first, in [unit]. [history] is oldest first. */
fun topWeightsIn(history: List<LiftSessionWithEntries>, key: String, unit: WeightUnit, sessions: Int = 4): List<Double> =
    history.asReversed().asSequence()
        .filter { !it.session.stub && !it.session.deleted }
        .mapNotNull { s -> s.entries.firstOrNull { it.entry.liftKey() == key }?.sets?.filter { it.completed && !it.warmup }?.maxOfOrNull { Math.round(converted(it.weight, if (it.unit == "kg") WeightUnit.Kg else WeightUnit.Lb, unit) * 2) / 2.0 } }
        .take(sessions)
        .toList()
        .asReversed()

/** Epley, the engine's fallback shape: a single is itself, and sets past twelve reps say too little about a max. */
fun e1rmOf(weight: Double, reps: Double): Double? = when {
    weight <= 0 || reps < 1 || reps > 12 -> null
    reps <= 1.0 -> weight
    else -> weight * (1 + reps / 30.0)
}

/** The best estimated 1RM any work set of this lift ever gave, in [unit]; null when it has not been lifted with a weight. */
fun bestE1rmIn(history: List<LiftSessionWithEntries>, key: String, unit: WeightUnit): Double? =
    history.asSequence()
        .filter { !it.session.stub && !it.session.deleted }
        .flatMap { s -> s.entries.asSequence().filter { it.entry.liftKey() == key } }
        .flatMap { it.sets.asSequence().filter { set -> set.completed && !set.warmup } }
        .mapNotNull { e1rmOf(converted(it.weight, if (it.unit == "kg") WeightUnit.Kg else WeightUnit.Lb, unit), it.reps.toDouble()) }
        .maxOrNull()

/** What holds a plan's loads to the last ones lifted ([heldToLast]): [history] for the Exciting Lift, null for any other plan. */
fun heldBy(programId: String?, history: List<LiftSessionWithEntries>): LastLifted? =
    if (programId != Builtins.ExcitingLift.id) null else { key -> lastSetsIn(history, key) }

/** A program day with what the lifting screens need around it. Built once when a workout opens. */
class PlannedDay(
    val programId: String,
    val plan: LiftPlan,
    val unit: WeightUnit,
    val mainLifts: List<String>,
    /** LS++ `exerciseData`, the 1RMs percentage weights resolve against. */
    val exerciseData: JsonObject,
    /** Engine muscle ids by exercise id; null for an id the core does not know. */
    val muscles: Map<String, ExerciseMuscles?>,
    /** The working sets of the most recent session with each exercise, by [liftKey] (id and equipment); absent when never lifted. */
    val lastTime: Map<String, List<LastSet>>,
    /** [topWeightsIn] for each of the day's lifts. */
    val past: Map<String, List<Double>> = emptyMap(),
    /** [bestE1rmIn] for each of the day's lifts that has one. */
    val best: Map<String, Double> = emptyMap(),
)

/** One exercise of a finished workout: the LS++ entry it came from and what was done, aligned with the entry's sets. */
class LiftedExercise(
    val exerciseId: String,
    val key: String,
    val entry: JsonObject,
    val planned: List<PlannedSet>,
    /** One per prescribed set; null for a set that was not done. */
    val sets: List<LoggedSet?>,
    /** Added by the lifter on the day, not part of the program: it is saved with the session but the finish-day scripts never see it. */
    val added: Boolean = false,
    /** `barbell`, `dumbbell`, ...; null when the entry does not say. It files the session's sets under that lift, not under its namesake. */
    val equipment: String? = null,
)

/** A workout to save. [sessionId] is minted when the workout opens, so saving it twice rewrites one session. */
class LiftedSession(
    val sessionId: String,
    val programId: String?,
    val day: Int,
    val startedAtMs: Long,
    val finishedAtMs: Long,
    val exercises: List<LiftedExercise>,
    /** The time split in seconds (warm-up, lifting, resting), null for a part that was not measured. */
    val warmupSec: Int? = null,
    val liftSec: Int? = null,
    val restSec: Int? = null,
)

/**
 * The session as the repository stores it: every exercise with a done set, its sets in order as completed work sets.
 * Exercises nothing was done on are left out, as are the sets that were not logged. [minutes] is the wall time from
 * start to finish.
 */
fun LiftedSession.toNewLiftSession(unit: WeightUnit): NewLiftSession = NewLiftSession(
    startedAtMs = startedAtMs,
    programDayIndex = day,
    entries = exercises
        .filter { ex -> ex.sets.any { it != null } }
        .map { liftEntryRecord(it.exerciseId, it.planned, it.sets, unit, it.equipment) },
    minutes = Math.round((finishedAtMs - startedAtMs).coerceAtLeast(0) / 60_000.0).toDouble(),
    id = sessionId,
    warmupSec = warmupSec,
    liftSec = liftSec,
    restSec = restSec,
    programId = programId.takeIf { it == VacationProgram.ID },
)

/** The outcome of renaming a lift across the plan: it is [Swapped] and the program stored, or [Refused] with the reason to show and nothing written. */
sealed interface PlanSwap {
    data object Swapped : PlanSwap

    data class Refused(val reason: String) : PlanSwap
}

/** A lift to name in a plan: a library exercise on one piece of equipment, with the display names that put it in text. */
class PlanLift(val exercise: CatalogExercise, val equipment: String?, private val equipmentNames: Map<String, String>) {
    /** The lift's key in LS++'s `exerciseData` and in the history lookups. */
    val key: String get() = liftKey(exercise.id, equipment ?: exercise.defaultEquipment)

    /** The name the lifter reads. */
    val title: String get() = exercise.title(equipment)

    /** The name as a plan line writes it: bare for the exercise's usual equipment, else with the equipment after a comma ("Bench Press, Dumbbell"). */
    val written: String
        get() = if (equipment == null || equipment == exercise.defaultEquipment) exercise.name else "${exercise.name}, ${equipmentNames[equipment] ?: equipment}"

    /** Loaded on a bar, so the weight is reached through warm-up sets. */
    val onBar: Boolean get() = BarKind.of(equipment ?: exercise.defaultEquipment) != null

    /** The names [text]'s lines give this lift, labels included. */
    fun writtenIn(text: String): Set<String> =
        text.lineSequence().map { it.substringBefore('/').trim() }.filter { it.substringAfter(':').trim() in forms }.toSet()

    /** Every way a plan can write this lift: the bare name only when the equipment is the usual one, and always the name with its equipment. */
    val forms: Set<String>
        get() = buildSet {
            if (equipment == null || equipment == exercise.defaultEquipment) add(exercise.name)
            (equipment ?: exercise.defaultEquipment)?.let {
                add("${exercise.name}, ${equipmentNames[it] ?: it}")
                // After a finished day LS++ writes the gym's own name for the rack back into the text.
                if (it == "dumbbell") add("${exercise.name}, Dumbbells")
            }
        }
}

/** What a finish did. [errors] is what the finish-day scripts said went wrong; the program is then left as it was. */
data class FinishOutcome(
    val sessionId: String,
    /** True when this call wrote the session; false when it was already stored and nothing ran. */
    val saved: Boolean,
    /** True when the program's text moved on with the session. */
    val advanced: Boolean,
    /** The 1-based program day that follows, when the program advanced. */
    val nextDay: Int?,
    val errors: List<String> = emptyList(),
)

/**
 * The lifting flow's reads and writes around the program: the day to lift, the update script after a set, and the
 * finish that saves the session together with the program's next state. Rust and JSON work, so everything runs on
 * the environment's work dispatcher.
 */
class LiftService(
    private val programs: ProgramRepository,
    private val settings: SettingsRepository,
    private val sessions: SessionRepository,
    private val engine: ProgramEngine,
    private val env: RepoEnv = RepoEnv(),
) {
    private class Loaded(
        val program: ProgramEntity,
        val evaluated: EvaluatedProgram,
        val unit: WeightUnit,
        val mainLifts: List<String>,
        val exerciseData: JsonObject,
    )

    private suspend fun load(): Loaded? {
        val program = programs.active.first() ?: return null
        val s = settings.settings.first()
        val data = settings.exerciseData.first()
        return Loaded(program, engine.evaluate(program.text, program.name, s.unit, data), s.unit, s.mainLifts, data)
    }

    /** Every stored lift session, for what the rest planner learns from past rests (D32). */
    suspend fun history(): List<LiftSessionWithEntries> = sessions.liftSessions.first()

    /** Whether a session with this id is stored, so a draft whose workout was already saved can be dropped. */
    suspend fun sessionExists(id: String): Boolean = sessions.exists(id)

    /** The active program's id, null with no program. */
    suspend fun activeProgramId(): String? = programs.active.first()?.id

    /** The 1-based [day] of the active program, ready to lift; null with no program or when the day uses no exercise. */
    suspend fun plan(day: Int): PlannedDay? = withContext(env.work) {
        val l = load() ?: return@withContext null
        buildPlannedDay(l.program.id, l.program.name, l.evaluated, day, l.unit, l.mainLifts, l.exerciseData)
    }

    /** The 1-based [day] (`1..3`) of the built-in vacation bodyweight program, ready to lift. */
    suspend fun planVacation(day: Int): PlannedDay? = withContext(env.work) {
        val s = settings.settings.first()
        val emptyData = JsonObject(emptyMap())
        val evaluated = engine.evaluate(VacationProgram.TEXT, VacationProgram.NAME, s.unit, emptyData)
        buildPlannedDay(VacationProgram.ID, VacationProgram.NAME, evaluated, day, s.unit, s.mainLifts, emptyData)
    }

    private suspend fun buildPlannedDay(
        programId: String,
        programName: String,
        evaluated: EvaluatedProgram,
        day: Int,
        unit: WeightUnit,
        mainLifts: List<String>,
        exerciseData: JsonObject,
    ): PlannedDay? {
        val ids = engine.usedExercises(evaluated, day).map { it.exerciseId }
        val muscles = QalaCore.exerciseMuscles(ids)
        val history = sessions.liftSessions.first()
        val plan = engine.liftPlan(evaluated, day, programName, unit, heldBy(programId, history)) { id -> exerciseClassOf(id, mainLifts, muscles[id]) }
            ?: return null
        return PlannedDay(
            programId = programId,
            plan = plan,
            unit = unit,
            mainLifts = mainLifts,
            exerciseData = exerciseData,
            muscles = muscles,
            lastTime = plan.exercises.map { it.oneRepMaxKey }.distinct().mapNotNull { k -> lastSetsIn(history, k)?.let { k to it } }.toMap(),
            past = plan.exercises.map { it.oneRepMaxKey }.distinct().associateWith { topWeightsIn(history, it, unit) },
            best = plan.exercises.map { it.oneRepMaxKey }.distinct().mapNotNull { k -> bestE1rmIn(history, k, unit)?.let { k to it } }.toMap(),
        )
    }

    /**
     * The entry after the program's update script ran for the set at [setIndex]; [entry] has that set completed.
     * Returns [entry] unchanged when the program has gone, or the script failed (the lift goes on at the prescribed sets).
     */
    suspend fun afterSet(day: Int, exerciseKey: String, entry: JsonObject, setIndex: Int): JsonObject = withContext(env.work) {
        val l = load() ?: return@withContext entry
        try {
            engine.afterSet(l.evaluated, day, exerciseKey, entry, setIndex)
        } catch (e: QalaException) {
            entry
        }
    }

    /**
     * Saves [lifted] and moves the program on, in one transaction: the session with its sets, the finish-day scripts'
     * new program text and any 1RM they changed. A session already stored under the same id is left alone, so a
     * finish that landed before a crash is not run again. When the scripts fail, or the program is not the one the
     * workout was built from, the session is still saved and the program stays as it was; [FinishOutcome.errors] says why.
     */
    suspend fun finish(lifted: LiftedSession): FinishOutcome = withContext(env.work) {
        if (sessions.exists(lifted.sessionId)) return@withContext FinishOutcome(lifted.sessionId, saved = false, advanced = false, nextDay = null)
        if (lifted.programId == VacationProgram.ID) {
            val unit = settings.settings.first().unit
            val id = sessions.saveLiftSession(lifted.toNewLiftSession(unit), advance = null)
            return@withContext FinishOutcome(id, saved = true, advanced = false, nextDay = null)
        }
        val l = load()
        val errors = ArrayList<String>()
        var advance: ProgramAdvance? = null
        var nextDay: Int? = null
        if (l != null && lifted.programId != null && l.program.id == lifted.programId) {
            try {
                val held = l.program.id == Builtins.ExcitingLift.id
                val prescribed = engine.usedExercises(l.evaluated, lifted.day).associateBy { it.key }
                val entries = lifted.exercises
                    .filter { ex -> !ex.added && ex.sets.any { it != null } }
                    .map { ex ->
                        val done = completeEntry(ex.entry, ex.sets, l.unit)
                        val own = prescribed[ex.key]?.takeIf { held }
                        if (own == null) done else withProgramWeights(done, engine.entryFor(l.evaluated, lifted.day, own))
                    }
                val fd = engine.finishDay(l.evaluated, lifted.day, entries)
                errors += fd.errors
                if (fd.errors.isEmpty()) {
                    advance = ProgramAdvance(
                        programId = l.program.id,
                        text = fd.plannerText,
                        exerciseData = if (fd.exerciseData.isEmpty()) null else JsonObject(l.exerciseData + fd.exerciseData),
                    )
                    nextDay = fd.nextDay
                }
            } catch (e: QalaException) {
                errors += e.message ?: "the finish-day scripts failed"
            }
        }
        val id = sessions.saveLiftSession(lifted.toNewLiftSession(l?.unit ?: WeightUnit.Lb), advance)
        FinishOutcome(id, saved = true, advanced = advance != null, nextDay = nextDay, errors = errors)
    }

    /**
     * Swaps [from] for [to] in every line of the active program that names it (S61): the text is rewritten by LS++'s own rename, so the lift's
     * progress script stays attached to the new name, and, when [fiveRepWeight] is given, the new lift's 1RM is set so that weight is what it
     * starts from. Nothing is written unless the renamed program evaluates without new errors, no longer uses [from] and uses [to]; [to] must
     * not already be somewhere in the plan, or two lifts would merge into one and share its progress. Returns what was done.
     */
    suspend fun swapInPlan(from: PlanLift, to: PlanLift, fiveRepWeight: Double?): PlanSwap = withContext(env.work) {
        val l = load() ?: return@withContext PlanSwap.Refused("There is no program to change.")
        if (from.key == to.key) return@withContext PlanSwap.Refused("That is the same lift.")
        fun keysOf(p: EvaluatedProgram) = (1..p.dayCount).flatMap { d -> engine.usedExercises(p, d) }.map { liftKey(it.exerciseId, it.equipment) }.toSet()
        val before = keysOf(l.evaluated)
        if (from.key !in before) return@withContext PlanSwap.Refused("${from.title} is not in this plan.")
        if (to.key in before) return@withContext PlanSwap.Refused("${to.title} is already in this plan. Swapping would merge the two.")
        // A line may carry a label ("Supinated Row: Bent Over Row, Barbell"), which is part of what the rename matches, so each written name is renamed as it stands.
        val written = from.writtenIn(l.program.text)
        if (written.isEmpty()) return@withContext PlanSwap.Refused("${from.title} is not written in this plan's text.")
        // A dumbbell slot is often `warmup: none`, which a barbell lift taking its place must not inherit.
        var text = if (to.onBar && !from.onBar) withWarmups(l.program.text, written) else l.program.text
        for (name in written) {
            val target = if (':' in name) name.substringBefore(':') + ": " + to.written else to.written
            text = QalaCore.changeExerciseName(text, name, target, l.evaluated.settings)
        }
        if (text == l.program.text) return@withContext PlanSwap.Refused("The plan was not changed.")
        val after = try {
            engine.evaluate(text, l.program.name, l.unit, l.exerciseData)
        } catch (e: QalaException) {
            return@withContext PlanSwap.Refused("The renamed plan does not work: ${e.message}")
        }
        fun errorCount(p: EvaluatedProgram) = (p.program["errors"] as? JsonArray)?.size ?: 0
        if (errorCount(after) > errorCount(l.evaluated)) return@withContext PlanSwap.Refused("The renamed plan has errors, so nothing was changed.")
        val used = keysOf(after)
        if (from.key in used || to.key !in used) return@withContext PlanSwap.Refused("Some lines could not be renamed, so nothing was changed.")
        val data = fiveRepWeight?.let { w ->
            val rm1 = buildJsonObject {
                // Rounded up, as the starting-weights step does: LS++ rounds a prescribed weight down to the plates.
                put("value", Math.ceil(w / Builtins.FiveRepShare * 100) / 100.0)
                put("unit", l.unit.name.lowercase())
            }
            val entry = l.exerciseData[to.key] as? JsonObject ?: JsonObject(emptyMap())
            JsonObject(l.exerciseData + (to.key to JsonObject(entry + ("rm1" to rm1))))
        }
        programs.swapExercise(l.program.id, text, data)
        PlanSwap.Swapped
    }

    /** The sets of the last session with this lift, null when it was never lifted: where an added or swapped-in exercise starts. */
    suspend fun lastSets(exerciseId: String, equipment: String?): List<LastSet>? =
        withContext(env.work) { lastSetsIn(sessions.liftSessions.first(), liftKey(exerciseId, equipment)) }
}

/** [text] with `warmup: none` taken off every line that names one of [names]. */
internal fun withWarmups(text: String, names: Set<String>): String = text.lines().joinToString("\n") { line ->
    if (line.substringBefore('/').trim() !in names) line
    else line.split('/').filterNot { it.trim() == "warmup: none" }.joinToString("/").trimEnd()
}
