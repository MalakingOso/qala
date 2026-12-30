package com.qala.data.program

import com.qala.data.core.QalaCore
import com.qala.data.core.changeExerciseName
import com.qala.data.repo.ProgramRepository
import com.qala.data.repo.SettingsRepository
import com.qala.data.repo.WorkoutDraftStore
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** A line that named a lift by a label over another one: how it can be written, its own name now, and both `exerciseData` keys. */
private class Relabel(val written: Set<String>, val name: String, val oldKey: String, val newKey: String)

// The finish-day rewrite drops the equipment when it is the lift's usual one, and can say "Dumbbells" for "Dumbbell".
private val relabels = listOf(
    Relabel(
        setOf("Floor Press: Bench Press, Dumbbell", "Floor Press: Bench Press, Dumbbells"),
        "Floor Press, Dumbbell", "benchPress_dumbbell", "floorPress_dumbbell",
    ),
    Relabel(
        setOf("Supinated Row: Bent Over Row", "Supinated Row: Bent Over Row, Barbell"),
        "Supinated Row, Barbell", "bentOverRow_barbell", "supinatedRow_barbell",
    ),
    Relabel(
        setOf("Chest Supported Row: Seated Row, Leverage Machine"),
        "Chest-Supported Row, Leverage Machine", "seatedRow_leverageMachine", "chestSupportedRow_leverageMachine",
    ),
)

/**
 * Berkley's Exciting Lift used to write three lifts as labels over other ones, so they shared those lifts' info, history and 1RM (S64). A plan
 * started then keeps its progress in its stored text, so the lines are renamed where they are, and what the old lift holds in `exerciseData` is
 * copied to the new lift's key. Run at start-up: it does nothing once no labelled line is left, and waits while a workout is in progress,
 * because the draft belongs to the old lines.
 */
suspend fun upgradeExcitingLift(programs: ProgramRepository, settings: SettingsRepository, drafts: WorkoutDraftStore, engine: ProgramEngine) {
    if (drafts.load() != null) return
    val program = programs.programs.first().firstOrNull { it.id == Builtins.ExcitingLift.id } ?: return
    val data = settings.exerciseData.first()
    val (text, copied) = relabelExcitingLift(program.text, data, engine.settings(settings.settings.first().unit, data)) ?: return
    programs.swapExercise(program.id, text, copied.takeIf { it != data })
}

/**
 * The four-day Exciting Lift a phone already holds becomes the six-day, two-a-day one (S70): the new text is written over the old, each lift
 * that carries over keeps the weight it stands at, and the rotation starts again from today. Only for the program in use, and it waits while
 * a workout is in progress. Run after [upgradeExcitingLift].
 */
suspend fun upgradeExcitingLiftToSixDays(
    programs: ProgramRepository, settings: SettingsRepository, drafts: WorkoutDraftStore, engine: ProgramEngine, nowMs: Long,
) {
    if (drafts.load() != null) return
    val plan = Builtins.ExcitingLift
    val program = programs.active.first()?.takeIf { it.id == plan.id } ?: return
    if (!isFourDay(program.text)) return
    val record = settings.settings.first()
    val data = settings.exerciseData.first()
    val old = engine.evaluate(program.text, program.name, record.unit, data)
    programs.swapExercise(plan.id, plan.text, carryWeights(engine, old, data))
    if (record.trainingWeekdays.size != plan.daysPerWeek) settings.setTrainingWeekdays(plan.defaultWeekdays)
    settings.setActiveProgram(plan.id, nowMs)
}

internal fun isFourDay(text: String) = text.lineSequence().any { it.trim() == "## Upper A" }

/**
 * [data] with the 1RM of every lift the six-day plan keeps set to the weight [old] prescribes for it now, which is what its "100%" asks for.
 * The dumbbell bench takes nothing from the floor press that was once written over it.
 */
internal fun carryWeights(engine: ProgramEngine, old: EvaluatedProgram, data: JsonObject): JsonObject {
    val kept = Builtins.ExcitingLift.startingLifts.map { it.key }.toSet()
    var carried = data
    if (data["benchPress_dumbbell"] != null && data["benchPress_dumbbell"] == data["floorPress_dumbbell"]) {
        carried = JsonObject(carried - "benchPress_dumbbell")
    }
    for (day in 1..old.dayCount) {
        for (exercise in engine.usedExercises(old, day)) {
            val key = liftKey(exercise.exerciseId, exercise.equipment)
            if (key !in kept) continue
            val top = engine.entryFor(old, day, exercise).getValue("sets").jsonArray
                .mapNotNull { it.jsonObject["weight"] as? JsonObject }
                .maxByOrNull { it.getValue("value").jsonPrimitive.double } ?: continue
            if (top.getValue("value").jsonPrimitive.double <= 0.0) continue
            val entry = carried[key] as? JsonObject ?: JsonObject(emptyMap())
            carried = JsonObject(carried + (key to JsonObject(entry + ("rm1" to top))))
        }
    }
    return carried
}

/** [text] and [data] after the upgrade, null when [text] has no labelled line. */
internal fun relabelExcitingLift(text: String, data: JsonObject, lspp: JsonObject): Pair<String, JsonObject>? {
    val lines = text.lineSequence().map { it.substringBefore('/').trim() }.toSet()
    val found = relabels.filter { r -> r.written.any { it in lines } }
    if (found.isEmpty()) return null
    var renamed = text
    var copied = data
    for (r in found) {
        for (old in r.written) renamed = QalaCore.changeExerciseName(renamed, old, r.name, lspp)
        val entry = data[r.oldKey] as? JsonObject ?: continue
        copied = JsonObject(copied + (r.newKey to JsonObject((copied[r.newKey] as? JsonObject).orEmpty() + entry)))
    }
    return renamed to copied
}
