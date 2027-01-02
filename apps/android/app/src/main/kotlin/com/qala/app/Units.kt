package com.qala.app

import com.qala.data.model.LbPerKg
import com.qala.data.model.WeightUnit
import java.util.Locale
import kotlin.math.roundToInt

/* Numbers, weights and distances as text, shared by every screen. No Compose, so they are unit tested on the JVM. */

internal const val MileM = 1609.344

/** A number to two decimals without a trailing ".0": 150.0 is "150", 112.5 stays "112.5". */
fun trimNumber(x: Double): String {
    val rounded = (x * 100).roundToInt() / 100.0
    return if (rounded % 1.0 == 0.0) rounded.toLong().toString() else "%.2f".format(Locale.US, rounded).trimEnd('0').trimEnd('.')
}

/** "150", "152.5": a lifted weight to one decimal, without a trailing ".0". */
fun formatWeight(weight: Double): String =
    if (weight == Math.rint(weight)) weight.toLong().toString() else "%.1f".format(Locale.US, weight).trimEnd('0').trimEnd('.')

fun oneDecimal(x: Double): String = "%.1f".format(Locale.US, x)

/** Kilograms in the user's unit. */
fun weightValue(unit: WeightUnit, kg: Double): Double = if (unit == WeightUnit.Lb) kg * LbPerKg else kg

/** Kilograms in the user's unit, to one decimal: "178.2". */
fun weightIn(unit: WeightUnit, kg: Double): String = oneDecimal(weightValue(unit, kg))

fun unitName(unit: WeightUnit): String = if (unit == WeightUnit.Lb) "lb" else "kg"

/** The distance unit that goes with the weight unit, as the program settings pair them. */
fun distanceUnit(unit: WeightUnit): String = if (unit == WeightUnit.Lb) "mi" else "km"

/** The meters in one of the user's distance unit: a mile with pounds, a kilometre with kilograms. */
fun unitMeters(unit: WeightUnit): Double = if (unit == WeightUnit.Lb) MileM else 1000.0

/** Meters in the user's distance unit, to one decimal: "4.0". */
fun distanceIn(unit: WeightUnit, meters: Double): String = oneDecimal(meters / unitMeters(unit))
