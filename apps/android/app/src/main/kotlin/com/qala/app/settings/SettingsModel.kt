package com.qala.app.settings

import com.qala.app.plates.fmtWeight
import com.qala.app.plates.pairsText
import com.qala.app.skip.happens
import com.qala.app.skip.reasonTitle
import com.qala.app.today.muscleName
import com.qala.app.today.shortDate
import com.qala.data.core.PlatePairs
import com.qala.data.model.AppearanceSettings
import com.qala.data.model.CueEvery
import com.qala.data.model.EquipmentItem
import com.qala.data.model.GymSettings
import com.qala.data.model.OwnedEquipment
import com.qala.data.model.PlateSettings
import com.qala.data.model.RestAlert
import com.qala.data.model.RestSettings
import com.qala.data.model.RunningSettings
import com.qala.data.model.SkipReason
import com.qala.data.model.ThemeMode
import com.qala.data.model.TitleFont
import com.qala.data.model.WarmupSettings
import com.qala.data.model.WeightUnit
import com.qala.data.today.DayStatus
import com.qala.data.today.StatusSpan
import com.qala.design.QalaGear
import kotlin.math.floor

/*
 * What the Settings groups say and do, as plain data (DESIGN 7.13): the training status line and its hint, the unit
 * choices, the bar and plate steppers, the equipment rows, and which warm-up rows mean anything right now. No Compose and
 * no storage, so the copy and the stepping are unit tested on the JVM. The weekday picker has its own file (WeekdayModel).
 * The rows the web has that Android leaves out are named in the screen's header comment.
 */

// ---- training status ----

/** The status row: the reason it shows an icon for (null when training as usual), the sentence, and the hint beside it. */
data class StatusLine(val reason: SkipReason?, val text: String, val hint: String) {
    /** Whether Set active has anything to end. */
    val set: Boolean get() = reason != null
}

/**
 * What is on today, in the web's words (`statusLine` in skipStatus.tsx): "Sick until Oct 9.", "On Vacation until you say
 * so.", "Injured today: Quads." and "Active." when nothing is. The hint says what it means for the plan: training as
 * usual, the plan shifts (vacation, sick), the plan holds (a break, scheduling), or train around it (an injury).
 */
fun statusLine(status: DayStatus?): StatusLine {
    if (status == null) return StatusLine(null, "Active.", "training as usual")
    val title = reasonTitle(status.reason)
    val muscle = status.muscle?.let { muscleName(it).replaceFirstChar { c -> c.uppercase() } }
    val text = when (val span = status.span) {
        StatusSpan.OneDay -> if (status.reason == SkipReason.Injured && muscle != null) "Injured today: $muscle." else "$title today."
        is StatusSpan.Range -> {
            val until = span.until?.let { "until ${shortDate(it)}" } ?: "until you say so"
            if (status.reason == SkipReason.Injured && muscle != null) "Injured: $muscle $until." else "$title $until."
        }
    }
    val hint = when {
        status.reason == SkipReason.Injured -> "train around it"
        status.reason == SkipReason.Vacation && status.vacationWorkout -> "bodyweight · plan shifts"
        status.shifts -> "plan shifts"
        else -> "plan holds"
    }
    return StatusLine(status.reason, text, hint)
}

/** What the status does to the plan, in the skip sheet's words: the line under its name on the status page. */
fun statusEffect(status: DayStatus): String {
    val how = when (val span = status.span) {
        StatusSpan.OneDay -> "today"
        is StatusSpan.Range -> span.until?.let { "until ${shortDate(it)}" } ?: "until you resume"
    }
    return happens(status.reason, status.muscle, how, status.shifts, status.vacationWorkout)
}

// ---- units ----

val UnitChoices = listOf(WeightUnit.Lb, WeightUnit.Kg)

val UnitLabels = listOf("lb", "kg")

/** The Appearance pickers, in [com.qala.data.model.ThemeMode] and [com.qala.data.model.TitleFont] order, and the line that shows the title face. */
val ThemeLabels = listOf("Light", "Dark", "System")
val TitleFontLabels = listOf("Qala Test", "Faustina")
val AlertLabels = listOf("Vibrate", "Sound", "Both")

/** The rest warning: off, or this many seconds before the end (S45). Matches [com.qala.data.model.RestSettings.WarnChoices]. */
val WarnLabels = listOf("Off", "10 s", "15 s", "30 s")

/** The cue choices in [com.qala.data.model.CueEvery] order, in the lifter's distance unit. */
fun cueLabels(unit: WeightUnit): List<String> = if (unit == WeightUnit.Kg) listOf("0.5 km", "1 km", "5 min") else listOf("0.5 mi", "1 mi", "5 min")
const val TitleSample = "Lower A · 245 × 4"

/** The distance and pace units that go with the weight unit, as the rest of the app pairs them (miles with pounds). */
fun distanceAndPace(unit: WeightUnit): String = if (unit == WeightUnit.Kg) "km · min/km" else "mi · min/mi"

/** Said under Units while the weight is kilograms: the bar and plate settings, the calculator and the plate hints are pounds only. */
const val KilogramPlatesNote = "Bars and plates are in pounds. Plate hints are off while the unit is kg."

fun kilogramPlatesNote(unit: WeightUnit): String? = if (unit == WeightUnit.Kg) KilogramPlatesNote else null

// ---- bars ----

val DefaultBarLabels: List<String> = PlateSettings.DefaultBarChoices.map { "${fmtWeight(it)} lb" }

/** Which cell of the picker the default bar is, null for a bar the picker does not offer. */
fun defaultBarIndex(bar: Double): Int? = PlateSettings.DefaultBarChoices.indexOf(bar).takeIf { it >= 0 }

/** The stepper of a bar whose weight is set by hand. Trap bars come in odd weights, so that one goes by the pound. */
enum class BarStep(val by: Double, val range: ClosedFloatingPointRange<Double>) {
    Ez(2.5, 10.0..45.0),
    Trap(1.0, 35.0..80.0);

    fun from(current: Double, direction: Int): Double = (current + direction * by).coerceIn(range)

    fun can(current: Double, direction: Int): Boolean = from(current, direction) != current
}

fun barText(weight: Double): String = "${fmtWeight(weight)} lb"

// ---- plates ----

/** Pair counts go up to this and then to plenty. */
const val MaxPairs = 12.0

/** One pair more or fewer: a count stops at nothing below and at [MaxPairs] above, where the next step is plenty. */
fun stepPairs(pairs: PlatePairs, direction: Int): PlatePairs = when (pairs) {
    PlatePairs.Enough -> if (direction < 0) PlatePairs.Count(MaxPairs) else PlatePairs.Enough
    is PlatePairs.Count -> {
        val next = floor(pairs.pairs) + direction
        when {
            next < 0.0 -> PlatePairs.Count(0.0)
            next > MaxPairs -> PlatePairs.Enough
            else -> PlatePairs.Count(next)
        }
    }
}

fun canStepPairs(pairs: PlatePairs, direction: Int): Boolean = stepPairs(pairs, direction) != pairs

/** A row of the inventory (never the 55s, which have a row of their own), with what its stepper may do. */
data class PlateRow(val weight: Double, val pairs: PlatePairs, val canLess: Boolean, val canMore: Boolean) {
    val label: String get() = "${fmtWeight(weight)} lb"
}

fun plateRows(settings: PlateSettings): List<PlateRow> =
    settings.plates.filter { it.weight != PlateSettings.OptionalPlate }.map {
        PlateRow(it.weight, it.pairs, canStepPairs(it.pairs, -1), canStepPairs(it.pairs, 1))
    }

fun PlateSettings.stepped(weight: Double, direction: Int): PlateSettings =
    pairsOf(weight)?.let { withPairs(weight, stepPairs(it, direction)) } ?: this

/** The 55s' pair count while they are on, one or more; null while they are off. */
fun pairs55(settings: PlateSettings): Double? = (settings.pairsOf(PlateSettings.OptionalPlate) as? PlatePairs.Count)?.pairs

/** The 55s step between one pair and [MaxPairs]: fewer than one is switching them off, and plenty is not offered. */
private fun step55(now: Double, direction: Int): Double = (floor(now) + direction).coerceIn(1.0, MaxPairs)

fun PlateSettings.stepped55(direction: Int): PlateSettings = pairs55(this)?.let { with55(step55(it, direction)) } ?: this

fun canStep55(settings: PlateSettings, direction: Int): Boolean = pairs55(settings)?.let { step55(it, direction) != it } ?: false

/** The 55 row's right-hand words: "off for now", or the pairs. */
fun text55(settings: PlateSettings): String = pairs55(settings)?.let { pairsText(PlatePairs.Count(it)) } ?: "off for now"

// ---- equipment ----

/** The five rows in the web's order, each with its picture. */
data class EquipmentRow(val item: EquipmentItem, val label: String, val gear: QalaGear)

val EquipmentRows = listOf(
    EquipmentRow(EquipmentItem.FoamRoller, "Foam roller", QalaGear.Roller),
    EquipmentRow(EquipmentItem.Percussion, "Theragun", QalaGear.Theragun),
    EquipmentRow(EquipmentItem.Bike, "Bike", QalaGear.Bike),
    EquipmentRow(EquipmentItem.Rower, "Rower", QalaGear.Rower),
    EquipmentRow(EquipmentItem.Treadmill, "Treadmill", QalaGear.Treadmill),
)

// ---- warm-up ----

/**
 * Which warm-up rows mean something right now. With the warm-up off nothing below it does anything, and the Theragun
 * preference needs soft tissue on and a Theragun to prefer. The rows stay in place, dimmed, so the list does not jump.
 */
data class WarmupRows(val softTissue: Boolean, val preferPercussion: Boolean, val time: Boolean)

fun warmupRows(warmup: WarmupSettings, equipment: OwnedEquipment): WarmupRows = WarmupRows(
    softTissue = warmup.enabled,
    preferPercussion = warmup.enabled && warmup.softTissue && equipment.percussion,
    time = warmup.enabled,
)

const val WarmupMinuteStep = 5
val WarmupMinuteRange = 5..30

/** The next multiple of five up or down from [current], inside 5 to 30 (a stored 12 goes to 15 or to 10). */
fun stepWarmupMinutes(current: Int, direction: Int): Int {
    val next = if (direction > 0) (current / WarmupMinuteStep + 1) * WarmupMinuteStep else ((current - 1) / WarmupMinuteStep) * WarmupMinuteStep
    return next.coerceIn(WarmupMinuteRange)
}

fun canStepWarmupMinutes(current: Int, direction: Int): Boolean = stepWarmupMinutes(current, direction) != current

fun minutesText(minutes: Int): String = "$minutes min"

// ---- hub ----

/** The three buckets the Settings hub groups its sections under, in hub order. */
enum class SettingsCategory(val title: String) {
    Training("Training"),
    Gym("Gym & gear"),
    RunningApp("Running & app"),
}

/**
 * One drill-down page of Settings. The hub lists each section once, under its [category], with a one-line
 * summary of the stored value; the section's own page then holds the rows that used to run down one long
 * scroll. Titles match the group titles the single-page screen used, so a lifter looking for "Your plates"
 * or "Rest timer" finds the same words.
 */
enum class SettingsSection(val title: String, val category: SettingsCategory) {
    Status("Training status", SettingsCategory.Training),
    Days("Training days", SettingsCategory.Training),
    Warmup("Warm-up", SettingsCategory.Training),
    Rest("Rest timer", SettingsCategory.Training),
    Units("Units", SettingsCategory.Gym),
    Bars("Bars and plates", SettingsCategory.Gym),
    Plates("Your plates", SettingsCategory.Gym),
    Equipment("Equipment you own", SettingsCategory.Gym),
    Running("Running", SettingsCategory.RunningApp),
    Appearance("Appearance", SettingsCategory.RunningApp),
    About("About", SettingsCategory.RunningApp),
}

/** The hub's categories in order, each with its sections in order. Every section appears exactly once. */
val SettingsHub: List<Pair<SettingsCategory, List<SettingsSection>>> =
    SettingsCategory.entries.map { category -> category to SettingsSection.entries.filter { it.category == category } }

fun statusSummary(line: StatusLine?): String = when {
    line == null -> "Getting today ready"
    line.reason == null -> "${line.text.removeSuffix(".")} · ${line.hint}"
    else -> reasonTitle(line.reason)
}

fun unitsSummary(unit: WeightUnit): String = "${UnitLabels[UnitChoices.indexOf(unit)]} · ${distanceAndPace(unit)}"

fun barsSummary(plates: PlateSettings): String = "${barText(plates.defaultBar)} bar · EZ ${barText(plates.ezBar)} · trap ${barText(plates.trapBar)}"

/** How many sizes there are pairs of, the 55s counted apart. */
fun platesSummary(plates: PlateSettings): String {
    val sizes = plates.plates.count { it.weight != PlateSettings.OptionalPlate && it.pairs != PlatePairs.Count(0.0) }
    return if (plates.uses55) "$sizes sizes · 55 lb on" else "$sizes sizes"
}

fun equipmentSummary(equipment: OwnedEquipment): String {
    val owned = EquipmentRows.count { equipment.owns(it.item) }
    return "$owned of ${EquipmentRows.size} owned"
}

fun warmupSummary(warmup: WarmupSettings): String =
    if (!warmup.enabled) "Off" else if (warmup.softTissue) "${minutesText(warmup.minutes)} · soft tissue" else minutesText(warmup.minutes)

fun restSummary(rest: RestSettings): String {
    val alert = AlertLabels[RestAlert.entries.indexOf(rest.alert).coerceAtLeast(0)]
    return if (rest.auto) "Automatic · $alert" else "By hand · $alert"
}

fun runningSummary(running: RunningSettings, unit: WeightUnit): String =
    if (!running.cues) {
        "Cues off"
    } else {
        val every = cueLabels(unit)[CueEvery.entries.indexOf(running.cueEvery).coerceAtLeast(0)]
        if (running.autopause) "Every $every · auto-pause on" else "Every $every"
    }

fun appearanceSummary(appearance: AppearanceSettings): String =
    "${ThemeLabels[ThemeMode.entries.indexOf(appearance.theme).coerceAtLeast(0)]} · ${TitleFontLabels[TitleFont.entries.indexOf(appearance.titleFont).coerceAtLeast(0)]}"

/** The hub row's one-line summary for [section], from the values the hub is showing (pending edits included). */
fun sectionSummary(
    section: SettingsSection,
    status: StatusLine?,
    days: List<Int>,
    unit: WeightUnit,
    gym: GymSettings,
): String = when (section) {
    SettingsSection.Status -> statusSummary(status)
    SettingsSection.Days -> weekdaySummary(days)
    SettingsSection.Warmup -> warmupSummary(gym.warmup)
    SettingsSection.Rest -> restSummary(gym.rest)
    SettingsSection.Units -> unitsSummary(unit)
    SettingsSection.Bars -> barsSummary(gym.plates)
    SettingsSection.Plates -> platesSummary(gym.plates)
    SettingsSection.Equipment -> equipmentSummary(gym.equipment)
    SettingsSection.Running -> runningSummary(gym.running, unit)
    SettingsSection.Appearance -> appearanceSummary(gym.appearance)
    SettingsSection.About -> "Map credits"
}
