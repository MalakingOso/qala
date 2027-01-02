package com.qala.data.program

import com.qala.data.core.QalaCore
import com.qala.data.core.dayName
import com.qala.data.core.nextEntry
import com.qala.data.core.programDay
import java.util.concurrent.ConcurrentHashMap
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** An evaluated program with the settings it was evaluated under; both go back into later LS++ calls untouched. */
class EvaluatedProgram(
    val program: JsonObject,
    val settings: JsonObject,
    /** Days over all weeks of the program: the length of the rotation. */
    val dayCount: Int,
    private val uidSeed: Long = 0,
) {
    // A program never changes once evaluated, and the calls below depend on nothing else, so each answer is asked for once.
    private val slices = ConcurrentHashMap<Int, JsonObject>()
    private val views = ConcurrentHashMap<Int, List<JsonObject>>()
    private val entries = ConcurrentHashMap<Triple<Int, String, Int>, JsonObject>()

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

    /** The LS++ exercises [day] uses, in order: not marked unused, with a known exercise type. Empty for a missing day. */
    internal fun usedViews(day: Int): List<JsonObject> = views.getOrPut(day) {
        QalaCore.programDay(only(day), day)?.getValue("exercises")?.jsonArray.orEmpty()
            .map { it.jsonObject }
            .filter { it["notused"]?.jsonPrimitive?.booleanOrNull != true && it["exerciseType"].let { t -> t != null && t !is JsonNull } }
    }

    /** The history entry [day] prescribes for the exercise [key], the one at [index] among the day's used exercises. */
    internal fun entryFor(day: Int, key: String, index: Int): JsonObject = entries.getOrPut(Triple(day, key, index)) {
        QalaCore.nextEntry(only(day), day, key, index, settings, uidSeed)
    }

    /** The days that are the second session of the training day before them ([afternoonDays]). Empty for a one-a-day program. */
    val afternoons: Set<Int> by lazy { afternoonDays((1..dayCount).map { QalaCore.dayName(program, it).orEmpty() }) }

    /** The number of days in each week of the program. */
    val weekSizes: List<Int> by lazy { program["weeks"]?.jsonArray?.map { it.jsonObject["days"]?.jsonArray?.size ?: 0 }.orEmpty() }

    /** Which week of the program holds [day], from 0; null for a day past its end. */
    fun weekIndexOf(day: Int): Int? {
        var first = 1
        weekSizes.forEachIndexed { week, size ->
            if (day < first + size) return week
            first += size
        }
        return null
    }

    /** The days of the program week that holds [day]; the first week for a day the program lacks. */
    fun weekOf(day: Int): IntRange {
        val week = weekIndexOf(day) ?: return 1..(weekSizes.firstOrNull() ?: 0)
        val first = 1 + weekSizes.take(week).sum()
        return first until first + weekSizes[week]
    }
}

private val Half = Regex("\\b(AM|PM|A\\.M\\.|P\\.M\\.)(?!\\w)")
private val Spaces = Regex(" {2,}")

/** The letter that ends a heading's name, before its half and any note in brackets: the B of "Legs B PM (deload)". */
private val DayLetter = Regex("(?<= )[A-D](?=( (AM|PM))?( \\(|$))")

/** A heading as a screen shows it: "Legs B AM" reads "Legs [B] A.M.". Stored plan text keeps its own names, which [afternoonDays] matches on. */
fun dayTitle(heading: String): String = heading.replace(DayLetter, "[$0]").replace(Half) { if (it.value.startsWith("A")) "A.M." else "P.M." }

/** The name both sessions of a two-a-day share: "Legs A PM (deload)" is "Legs A (deload)". */
fun trainingDayName(session: String): String = session.replace(Half, "").replace(Spaces, " ").trim()

/**
 * The 1-based days that are a two-a-day's second session: a heading with "PM" straight after the same heading with "AM" (S70).
 * "Pull A AM" then "Pull A PM" is one training day with two sessions; [names] holds every day's heading in order.
 */
fun afternoonDays(names: List<String>): Set<Int> = (2..names.size).filter { day ->
    val am = names[day - 2]
    val pm = names[day - 1]
    Half.find(am)?.value == "AM" && Half.find(pm)?.value == "PM" && am.replace(Half, "") == pm.replace(Half, "")
}.toSet()
