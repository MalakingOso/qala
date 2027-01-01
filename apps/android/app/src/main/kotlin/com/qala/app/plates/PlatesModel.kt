package com.qala.app.plates

import com.qala.data.core.PlateEntry
import com.qala.data.core.PlateLoad
import com.qala.data.core.PlatePairs
import com.qala.data.model.BarKind
import com.qala.data.model.PlateSettings
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.round

/*
 * The plate calculator's decisions as plain data (DESIGN 7.12): the bars, the target stepping, the
 * arithmetic line, and which sprite a plate is drawn with (PlateLayout.kt places them). No Compose, so
 * all of it is unit tested on the JVM. The plate math itself is Rust (qala-core plates); this file only
 * presents its result.
 */

/** The target the calculator opens on, as the web's does. */
const val DefaultTarget = 245.0
const val TargetStep = 5.0

/** A bar the screen can plan on; [kind] is the one drawn behind the plates. */
data class BarOption(val label: String, val weight: Double, val kind: BarKind)

/**
 * The cells of the bar picker: the two straight bars, then the curl bar and the trap bar at the weights Settings has for them ("EZ 25"). A
 * default bar the picker does not offer (one this app never writes) gets a cell of its own, so the picker never lies
 * about the bar a lift is planned with.
 */
fun barOptions(plates: PlateSettings): List<BarOption> {
    val straight = (PlateSettings.DefaultBarChoices + plates.defaultBar).distinct().map { BarOption(fmtWeight(it), it, BarKind.Straight) }
    return straight + BarOption("EZ ${fmtWeight(plates.ezBar)}", plates.ezBar, BarKind.Ez) + BarOption("Trap ${fmtWeight(plates.trapBar)}", plates.trapBar, BarKind.Trap)
}

/** The cell the calculator shows for the [kind] the screen is on; the straight one is the default bar from Settings. */
fun selectedBarIndex(options: List<BarOption>, plates: PlateSettings, kind: BarKind): Int =
    options.indexOfFirst { it.kind == kind && it.weight == plates.weightOf(kind) }.coerceAtLeast(0)

/** Stepping never goes under the bar, as on the web. */
fun stepTarget(current: Double, steps: Int, barWeight: Double): Double =
    max(barWeight, current + steps * TargetStep)

/** `String(Math.round(n * 100) / 100)` for plate weights. */
fun fmtWeight(n: Double): String {
    val v = round(n * 100) / 100
    return if (v == v.toInt().toDouble()) v.toInt().toString() else v.toString()
}

/** The line under the drawing: "45 bar + 2 × 100 = 245", and when the target itself cannot be loaded. */
data class CalcSummary(val main: String, val hint: String?)

fun calcSummary(bar: BarOption, load: PlateLoad?, target: Double): CalcSummary {
    val barName = when (bar.kind) {
        BarKind.Straight -> "${fmtWeight(bar.weight)} bar"
        BarKind.Ez -> "${fmtWeight(bar.weight)} EZ bar"
        BarKind.Trap -> "${fmtWeight(bar.weight)} trap bar"
    }
    val main = "$barName + 2 × ${fmtWeight(load?.perSideTotal ?: 0.0)} = ${load?.let { fmtWeight(it.total) } ?: "—"}"
    val hint = if (load != null && load.total != target) "nearest you can load to ${fmtWeight(target)}" else null
    return CalcSummary(main, hint)
}

/** The caption that names every plate, for TalkBack and for covered faces. */
fun calcCaption(bar: BarOption, perSide: List<Double>, perSideTotal: Double): String {
    val (alone, on) = when (bar.kind) {
        BarKind.Straight -> "${fmtWeight(bar.weight)} lb bar" to "a ${fmtWeight(bar.weight)} lb bar"
        BarKind.Ez -> "EZ bar" to "the EZ bar"
        BarKind.Trap -> "Trap bar" to "the trap bar"
    }
    if (perSide.isEmpty()) return "$alone, no plates."
    return "${perSide.joinToString(" · ") { fmtWeight(it) }} on each side, ${fmtWeight(perSideTotal)} lb a side, on $on"
}

/** "plenty", "1 pair", "0 pairs": the inventory row's right-hand words. */
fun pairsText(pairs: PlatePairs): String = when (pairs) {
    PlatePairs.Enough -> "plenty"
    is PlatePairs.Count -> {
        val n = pairs.pairs
        "${fmtWeight(n)} ${if (n == 1.0) "pair" else "pairs"}"
    }
}

// ---- sprite choice (plates.tsx THICK / DIAMETER / color rules) ----

/** Thickness in inches (what the renders used). */
val PlateThick: Map<Double, Float> = mapOf(
    55.0 to 3.3f, 45.0 to 2.9f, 35.0 to 2.3f, 25.0 to 1.67f,
    10.0 to 0.94f, 5.0 to 0.75f, 2.5 to 0.6f, 1.25 to 0.5f,
)

private val PlateDiameter: Map<Double, Float> = mapOf(
    55.0 to 17.7f, 45.0 to 17.7f, 35.0 to 17.7f, 25.0 to 17.7f,
    10.0 to 17.7f, 5.0 to 9f, 2.5 to 6.5f, 1.25 to 5f,
)

private val RenderedWeights: List<Double> = PlateThick.keys.sorted()

private val SpriteColors = listOf("red", "blue", "yellow", "green", "white", "charcoal", "silver")

/** Bumper defaults by weight in lb (`BUMPER_COLORS.lb`); anything else is charcoal. */
fun bumperColorLb(weight: Double): String = when (fmtWeight(weight)) {
    "55" -> "red"
    "45" -> "blue"
    "35" -> "yellow"
    "25" -> "green"
    "10" -> "white"
    "5" -> "charcoal"
    "2.5", "1.25" -> "silver"
    else -> "charcoal"
}

/** The plate size to draw for a weight: itself, or the nearest rendered one. */
fun sizeKey(weight: Double): Double =
    if (PlateThick.containsKey(weight)) weight
    else RenderedWeights.reduce { a, b -> if (abs(b - weight) < abs(a - weight)) b else a }

/** Named color for a weight: the inventory's, else the bumper default. */
fun colorName(weight: Double, inventory: List<PlateEntry>): String {
    val named = inventory.firstOrNull { it.weight == weight }?.color?.ifEmpty { null }
        ?: bumperColorLb(weight)
    return when {
        named in SpriteColors -> named
        named == "black" -> "charcoal"
        named == "gray" -> "silver"
        else -> "charcoal"
    }
}

/** The sprite for a plate, in its color if rendered, else the nearest fallback color. */
fun plateSprite(prefix: String, weight: Double, inventory: List<PlateEntry>): PlateSprite? {
    val k = fmtWeight(sizeKey(weight))
    val want = colorName(weight, inventory)
    for (c in listOf(want, "charcoal", "silver", "blue")) {
        PlateSprites.sprites["${prefix}_${k}_$c"]?.let { return it }
    }
    return null
}

/** Face-on sprite height in dp for inventory rows: one size whatever the weight. */
const val FaceChipDp = 38f
