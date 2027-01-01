package com.qala.app.run

import kotlin.math.roundToInt
import com.qala.data.model.RunPlanDay
import com.qala.app.today.distanceUnit
import com.qala.data.core.RunLiveStep
import com.qala.data.core.RunStepIntensity
import com.qala.data.core.RunStepKind
import com.qala.data.core.RunWorkoutStep
import com.qala.data.model.WeightUnit
import java.util.Locale

/* A run's numbers and steps as text, shared by its screens. */

internal const val MileM = 1609.344

/** Metres in the lifter's distance unit: a mile with pounds, a kilometre with kilograms. */
internal fun unitM(unit: WeightUnit) = if (unit == WeightUnit.Kg) 1000.0 else MileM

/** Two decimals in the lifter's distance unit: "3.07". */
fun distanceText(meters: Double, unit: WeightUnit): String = "%.2f".format(Locale.US, meters / unitM(unit))

/** A height in the lifter's units: "212 m", or "696 ft" with pounds. */
fun heightText(meters: Double, unit: WeightUnit): String = if (unit == WeightUnit.Kg) "${meters.toInt()} m" else "${(meters * 3.28084).roundToInt()} ft"

private val Kilometres = Regex("""(\d+(?:\.\d+)?) km\b""")

/** A plan's sentences are written once, in kilometres (its fuelling note names a mile mark); this says them in the lifter's units. */
fun inUnits(text: String, unit: WeightUnit): String =
    if (unit == WeightUnit.Kg) text.replace("from mile 4", "from 6 km")
    else Kilometres.replace(text) { "%.1f mi".format(Locale.US, it.groupValues[1].toDouble() * 1000.0 / MileM) }

fun RunPlanDay.inUnits(unit: WeightUnit): RunPlanDay = copy(summary = summary?.let { inUnits(it, unit) }, fueling = fueling?.let { inUnits(it, unit) })

/** "9:12": seconds per metre as minutes and seconds per mile (or kilometre); a dash when there is no pace yet. */
fun paceText(secPerM: Double?, unit: WeightUnit): String {
    if (secPerM == null || !secPerM.isFinite() || secPerM <= 0) return "—"
    val total = (secPerM * unitM(unit)).toInt()
    return "${total / 60}:${(total % 60).toString().padStart(2, '0')}"
}

/** "42:07", or "1:02:07" from an hour. */
fun elapsedText(seconds: Double): String {
    val total = seconds.toInt().coerceAtLeast(0)
    val h = total / 3600
    val m = total % 3600 / 60
    val s = total % 60
    return if (h > 0) "$h:${m.toString().padStart(2, '0')}:${s.toString().padStart(2, '0')}" else "$m:${s.toString().padStart(2, '0')}"
}

internal fun stepLabel(kind: RunStepKind, intensity: RunStepIntensity?): String = when (kind) {
    RunStepKind.Warmup -> "Warm-up"
    RunStepKind.Work -> if (intensity == RunStepIntensity.Conversational) "Run" else "Work"
    RunStepKind.Walk -> "Walk"
    RunStepKind.Recover -> "Recover"
    RunStepKind.Cooldown -> "Cool-down"
}

/** What is left of the live step: a time, a distance, or "Open" when it ends by hand. */
internal fun remainingText(step: RunLiveStep, unit: WeightUnit): String =
    step.remaining.sec?.let(::elapsedText) ?: step.remaining.distM?.let { "${distanceText(it, unit)} ${distanceUnit(unit)}" } ?: "Open"

/** How long a step is, as a time or a distance; empty when it has neither. */
internal fun amountText(step: RunWorkoutStep, unit: WeightUnit): String =
    step.seconds?.let(::elapsedText) ?: step.distanceM?.let { "${distanceText(it, unit)} ${distanceUnit(unit)}" }.orEmpty()
