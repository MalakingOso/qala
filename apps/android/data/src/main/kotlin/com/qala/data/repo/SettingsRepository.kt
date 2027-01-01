package com.qala.data.repo

import com.qala.data.QalaJson
import com.qala.data.core.PlateEntry
import com.qala.data.core.RunPlanOutcome
import com.qala.data.core.StructuredRunPlan
import com.qala.data.db.QalaDatabase
import com.qala.data.db.SettingsEntity
import com.qala.data.model.CueEvery
import com.qala.data.model.EquipmentItem
import com.qala.data.model.GymSettings
import com.qala.data.model.PlateSettings
import com.qala.data.model.Chime
import com.qala.data.model.RestAlert
import com.qala.data.model.RestSettings
import com.qala.data.model.RunPlan
import com.qala.data.model.RunPlanDay
import com.qala.data.model.RunnerOutfit
import com.qala.data.model.RunnerSkin
import com.qala.data.model.SettingsRecord
import com.qala.data.model.ThemeMode
import com.qala.data.model.TitleFont
import com.qala.data.model.WarmupSettings
import com.qala.data.model.WeightUnit
import com.qala.data.model.toRunPlanDay
import com.qala.data.sync.RecordType
import com.qala.data.sync.RecordWriter
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

/** The settings groups in use. A group is one record; each leaf is a clocked field of it. */
object SettingsGroups {
    /** `unit`, `mainLifts`, `trainingWeekdays`: the leaves of qala-core's `SettingsRecord`. */
    const val TRAINING = "training"

    /** `days`: the run plan, a JSON list of [RunPlanDay]. */
    const val RUN_PLAN = "runPlan"

    /** `exerciseData`: LS++ `ISettings.exerciseData`, the 1RMs that percentage weights resolve against. */
    const val LSPP = "lspp"

    /** `defaultBar`, `ezBar`, `trapBar` and `plates` (a JSON list of `PlateEntry`): what the plate math plans with. See [GymSettings]. */
    const val PLATES = "plates"

    /** One boolean per [EquipmentItem]: what the lifter owns. */
    const val EQUIPMENT = "equipment"

    /** `enabled`, `softTissue`, `preferPercussion`, `minutes`: how the warm-up is built. */
    const val WARMUP = "warmup"

    /** `auto` (logging a set opens Rest), `showPlates` (plate hints are shown), `alert` (vibrate, sound or both), `warnSec` (the warning before a rest ends, 0 off) and `adjustLoad` (a grind lowers the sets to come). */
    const val REST = "rest"

    /** `cues` (speak cues), `cueEvery` (half, one or time) and `autopause`: what a run does. `outfit` and `skin`: its runner on the map. */
    const val RUNNING = "running"

    /** `theme` (light, dark, system) and `titleFont` (qalaTest, faustina). */
    const val APPEARANCE = "appearance"

    /** `activeId` (the program in use) and `since` (when it was picked, in epoch ms). Not in [TRAINING], which decodes into the Rust `SettingsRecord`. */
    const val PROGRAM = "program"

    fun id(group: String) = "settings-$group"
}

/** The program the lifter picked and when. Both are null until a plan is picked; the first program by id is then the one in use. */
data class ActiveProgram(val id: String? = null, val sinceMs: Long? = null)

/** Settings as live reads of the groups and suspend writes of single leaves. */
class SettingsRepository(
    private val db: QalaDatabase,
    private val writer: RecordWriter,
    private val env: RepoEnv = RepoEnv(),
) {
    private val groups: Flow<Map<String, JsonObject>> = db.settingsDao().observeAll()
        .map { rows -> rows.associate { it.id.removePrefix("settings-") to leaves(it) } }
        .flowOn(Dispatchers.Default)

    /** One typed value read from the groups, emitted when it changes. */
    private fun <T> value(read: (Map<String, JsonObject>) -> T): Flow<T> = groups.map { read(it) }.distinctUntilChanged().flowOn(Dispatchers.Default)

    /** The settings the Rust core reads; leaves never written take the core's defaults. */
    val settings: Flow<SettingsRecord> = value { g ->
        g[SettingsGroups.TRAINING]?.let { QalaJson.decodeFromJsonElement(SettingsRecord.serializer(), it) } ?: SettingsRecord()
    }

    val runPlan: Flow<RunPlan> = value { g ->
        val days = g[SettingsGroups.RUN_PLAN]?.get("days")
        if (days == null || days is JsonNull) RunPlan() else RunPlan(QalaJson.decodeFromJsonElement(ListSerializer(RunPlanDay.serializer()), days))
    }

    /** The structured multi-week run plan (Track 1 walk-run or Track 2 10K/Marathon), null when none is active. */
    val activeRunPlan: Flow<StructuredRunPlan?> = value { g ->
        val raw = g[SettingsGroups.RUN_PLAN]?.get("active")
        if (raw == null || raw is JsonNull) null
        else try { QalaJson.decodeFromJsonElement(StructuredRunPlan.serializer(), raw) } catch (_: IllegalArgumentException) { null }
    }

    /** Recorded pass/repeat/pain-exit outcomes keyed by run id. */
    val runPlanOutcomes: Flow<Map<String, RunPlanOutcome>> = value { g -> outcomes(g[SettingsGroups.RUN_PLAN]) }

    /** Bars, plates, equipment, warm-up and rest settings; every leaf never written takes its default. */
    val gym: Flow<GymSettings> = value { GymSettings.from(it) }

    /** LS++ `exerciseData` (1RMs per exercise), an empty object until set. */
    val exerciseData: Flow<JsonObject> = value { g -> (g[SettingsGroups.LSPP]?.get("exerciseData") as? JsonObject) ?: JsonObject(emptyMap()) }

    val activeProgram: Flow<ActiveProgram> = value { g ->
        val leaves = g[SettingsGroups.PROGRAM]
        ActiveProgram((leaves?.get("activeId") as? JsonPrimitive)?.contentOrNull, (leaves?.get("since") as? JsonPrimitive)?.longOrNull)
    }

    suspend fun setUnit(unit: WeightUnit) =
        leaf(SettingsGroups.TRAINING, "unit", QalaJson.encodeToJsonElement(WeightUnit.serializer(), unit))

    /** 0 is Monday, 6 is Sunday. */
    suspend fun setTrainingWeekdays(days: List<Int>) {
        require(days.all { it in 0..6 }) { "weekdays are 0 (Monday) to 6 (Sunday)" }
        leaf(SettingsGroups.TRAINING, "trainingWeekdays", QalaJson.encodeToJsonElement(ListSerializer(Int.serializer()), days.sorted().distinct()))
    }

    suspend fun setMainLifts(exerciseIds: List<String>) =
        leaf(SettingsGroups.TRAINING, "mainLifts", QalaJson.encodeToJsonElement(ListSerializer(String.serializer()), exerciseIds))

    suspend fun setRunPlan(plan: RunPlan) {
        require(plan.days.all { it.dayOfWeek in 0..6 && it.distanceM >= 0 }) { "a run plan day needs a weekday 0..6 and a distance" }
        leaf(SettingsGroups.RUN_PLAN, "days", QalaJson.encodeToJsonElement(ListSerializer(RunPlanDay.serializer()), plan.days))
    }

    /** Activates a structured multi-week run plan, clearing prior outcomes and updating week 1's `days`. */
    suspend fun setActiveRunPlan(plan: StructuredRunPlan) = writes.withLock {
        withContext(env.work) {
            val week1 = plan.weeks.firstOrNull()?.days.orEmpty().map {
                it.toRunPlanDay(planWeek = 1, totalWeeks = plan.weeks.size)
            }
            writer.put(
                RecordType.SETTINGS,
                SettingsGroups.id(SettingsGroups.RUN_PLAN),
                mapOf(
                    "active" to QalaJson.encodeToJsonElement(StructuredRunPlan.serializer(), plan),
                    "outcomes" to JsonObject(emptyMap()),
                    "days" to QalaJson.encodeToJsonElement(ListSerializer(RunPlanDay.serializer()), week1),
                ),
            )
        }
    }

    /** Clears the active structured run plan and its days. */
    suspend fun clearActiveRunPlan() = writes.withLock {
        withContext(env.work) {
            writer.put(
                RecordType.SETTINGS,
                SettingsGroups.id(SettingsGroups.RUN_PLAN),
                mapOf(
                    "active" to JsonNull,
                    "outcomes" to JsonObject(emptyMap()),
                    "days" to QalaJson.encodeToJsonElement(ListSerializer(RunPlanDay.serializer()), emptyList()),
                ),
            )
        }
    }

    /** Records a user or automatic week-advancement outcome for one logged run. */
    suspend fun recordRunPlanOutcome(runId: String, outcome: RunPlanOutcome) = writes.withLock {
        withContext(env.work) {
            val row = db.settingsDao().row(SettingsGroups.id(SettingsGroups.RUN_PLAN))
            val updated = outcomes(row?.let(::leaves)) + (runId to outcome)
            writer.put(
                RecordType.SETTINGS,
                SettingsGroups.id(SettingsGroups.RUN_PLAN),
                mapOf("outcomes" to QalaJson.encodeToJsonElement(Outcomes, updated)),
            )
        }
    }

    suspend fun setExerciseData(exerciseData: JsonObject) = leaf(SettingsGroups.LSPP, "exerciseData", exerciseData)

    /** The program in use and when it was picked, in one write so a reader never sees one without the other. */
    suspend fun setActiveProgram(id: String, sinceMs: Long) = writes.withLock {
        withContext(env.work) {
            writer.put(RecordType.SETTINGS, SettingsGroups.id(SettingsGroups.PROGRAM), mapOf("activeId" to JsonPrimitive(id), "since" to JsonPrimitive(sinceMs)))
        }
    }

    // ---- bars and plates ----

    /** The bar every barbell lift is planned with; the screen offers 45 and 35. */
    suspend fun setDefaultBar(weight: Double) {
        require(weight in PlateSettings.BarRange) { "a bar weighs ${PlateSettings.BarRange}" }
        leaf(SettingsGroups.PLATES, "defaultBar", JsonPrimitive(weight))
    }

    suspend fun setEzBar(weight: Double) {
        require(weight in PlateSettings.BarRange) { "a bar weighs ${PlateSettings.BarRange}" }
        leaf(SettingsGroups.PLATES, "ezBar", JsonPrimitive(weight))
    }

    suspend fun setTrapBar(weight: Double) {
        require(weight in PlateSettings.BarRange) { "a bar weighs ${PlateSettings.BarRange}" }
        leaf(SettingsGroups.PLATES, "trapBar", JsonPrimitive(weight))
    }

    /** The whole inventory, one row a plate weight; the list is one field, so a write replaces it. */
    suspend fun setPlates(plates: List<PlateEntry>) {
        require(plates.all { it.weight > 0.0 }) { "a plate weighs something" }
        require(plates.map { it.weight }.distinct().size == plates.size) { "one row for each plate weight" }
        leaf(SettingsGroups.PLATES, "plates", QalaJson.encodeToJsonElement(ListSerializer(PlateEntry.serializer()), plates))
    }

    // ---- equipment ----

    suspend fun setOwned(item: EquipmentItem, owned: Boolean) = leaf(SettingsGroups.EQUIPMENT, item.leaf, JsonPrimitive(owned))

    // ---- warm-up ----

    /** Off, the warm-up builds no cardio, soft tissue or mobility; the ramp sets stay. */
    suspend fun setWarmupEnabled(on: Boolean) = leaf(SettingsGroups.WARMUP, "enabled", JsonPrimitive(on))

    suspend fun setSoftTissue(on: Boolean) = leaf(SettingsGroups.WARMUP, "softTissue", JsonPrimitive(on))

    suspend fun setPreferPercussion(on: Boolean) = leaf(SettingsGroups.WARMUP, "preferPercussion", JsonPrimitive(on))

    suspend fun setWarmupMinutes(minutes: Int) {
        require(minutes in WarmupSettings.MinutesRange) { "a warm-up takes ${WarmupSettings.MinutesRange} minutes" }
        leaf(SettingsGroups.WARMUP, "minutes", JsonPrimitive(minutes))
    }

    // ---- rest ----

    suspend fun setAutoRest(on: Boolean) = leaf(SettingsGroups.REST, "auto", JsonPrimitive(on))

    suspend fun setShowPlates(on: Boolean) = leaf(SettingsGroups.REST, "showPlates", JsonPrimitive(on))

    suspend fun setRestAlert(alert: RestAlert) = leaf(SettingsGroups.REST, "alert", JsonPrimitive(alert.wire))

    suspend fun setRestWarning(seconds: Int) {
        require(seconds in RestSettings.WarnChoices) { "the rest warning is off, 10, 15 or 30 seconds" }
        leaf(SettingsGroups.REST, "warnSec", JsonPrimitive(seconds))
    }

    suspend fun setWarnChime(chime: Chime) = leaf(SettingsGroups.REST, "warnChime", JsonPrimitive(chime.wire))

    suspend fun setStartChime(chime: Chime) = leaf(SettingsGroups.REST, "startChime", JsonPrimitive(chime.wire))

    suspend fun setAdjustLoad(on: Boolean) = leaf(SettingsGroups.REST, "adjustLoad", JsonPrimitive(on))

    // ---- running ----

    suspend fun setRunCues(on: Boolean) = leaf(SettingsGroups.RUNNING, "cues", JsonPrimitive(on))

    suspend fun setCueEvery(every: CueEvery) = leaf(SettingsGroups.RUNNING, "cueEvery", JsonPrimitive(every.wire))

    suspend fun setAutopause(on: Boolean) = leaf(SettingsGroups.RUNNING, "autopause", JsonPrimitive(on))

    suspend fun setRunnerOutfit(outfit: RunnerOutfit) = leaf(SettingsGroups.RUNNING, "outfit", JsonPrimitive(outfit.wire))

    suspend fun setRunnerSkin(skin: RunnerSkin) = leaf(SettingsGroups.RUNNING, "skin", JsonPrimitive(skin.wire))

    // ---- appearance ----

    suspend fun setTheme(theme: ThemeMode) = leaf(SettingsGroups.APPEARANCE, "theme", JsonPrimitive(theme.wire))

    suspend fun setTitleFont(font: TitleFont) = leaf(SettingsGroups.APPEARANCE, "titleFont", JsonPrimitive(font.wire))

    /**
     * Writes one after another, in the order they reach this lock. A caller that launches its writes undispatched from the
     * main thread (a stepper tapped twice fast) therefore gets them stored in tap order, so a slow first write never lands
     * over a faster second one.
     */
    private val writes = Mutex()

    private suspend fun leaf(group: String, leaf: String, value: JsonElement) = writes.withLock {
        withContext(env.work) {
            writer.put(RecordType.SETTINGS, SettingsGroups.id(group), mapOf(leaf to value))
        }
    }

    /** The last text parsed for each row: every typed flow above reads all the groups, so one write would parse each row eight times. */
    private val parsed = ConcurrentHashMap<String, Pair<String, JsonObject>>()

    private fun leaves(row: SettingsEntity): JsonObject {
        parsed[row.id]?.let { (text, leaves) -> if (text == row.valuesJson) return leaves }
        return (QalaJson.parseToJsonElement(row.valuesJson) as JsonObject).also { parsed[row.id] = row.valuesJson to it }
    }

    private fun outcomes(runPlanGroup: JsonObject?): Map<String, RunPlanOutcome> {
        val raw = runPlanGroup?.get("outcomes")
        if (raw == null || raw is JsonNull) return emptyMap()
        return try { QalaJson.decodeFromJsonElement(Outcomes, raw) } catch (_: IllegalArgumentException) { emptyMap() }
    }

    private companion object {
        val Outcomes = MapSerializer(String.serializer(), RunPlanOutcome.serializer())
    }
}
