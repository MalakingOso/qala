package com.qala.data.model

import com.qala.data.QalaJson
import com.qala.data.core.DefaultLbPlates
import com.qala.data.core.PlateEntry
import com.qala.data.core.PlatePairs
import com.qala.data.repo.SettingsGroups
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonObject

/*
 * The lifting settings the web's Settings page lists, as typed values with defaults. Each is a settings group of the
 * record store (SettingsGroups), every leaf its own clocked field, so they sync like the training days do. They are not
 * in `SettingsRecord`, which mirrors what the Rust core reads: the core knows nothing of bars or warm-ups.
 *
 * Defaults are what the app did before any of this was a setting: the 45 lb bar and the default plate set (plenty of
 * everything but the 1.25s), a foam roller, a Theragun and a bike, a 15 minute warm-up with soft tissue and the Theragun
 * preferred, and automatic rest with plates shown. A leaf that was never written, or that holds something unreadable,
 * reads as its default, so a damaged row never takes the lifting flow down.
 */

/** The bars plates go on, by the exercise catalog's equipment key. */
enum class BarKind(val equipment: String) {
    Straight("barbell"),
    Ez("ezbar"),
    Trap("trapbar");

    companion object {
        /** The bar [equipment] is, null for a dumbbell, a cable and everything else with no plates to load. */
        fun of(equipment: String?): BarKind? = entries.firstOrNull { it.equipment == equipment }
    }
}

/** A total on one of the bars. The same weight takes different plates on each, so plates are looked up by both. */
data class BarLoad(val bar: BarKind, val weight: Double)

/** What the plate math plans with: what each bar weighs, and the plates the gym has. Pounds only. */
data class PlateSettings(
    val defaultBar: Double = DefaultBar,
    val ezBar: Double = DefaultEzBar,
    val trapBar: Double = DefaultTrapBar,
    val plates: List<PlateEntry> = DefaultLbPlates,
) {
    /** What [bar] weighs empty. */
    fun weightOf(bar: BarKind): Double = when (bar) {
        BarKind.Straight -> defaultBar
        BarKind.Ez -> ezBar
        BarKind.Trap -> trapBar
    }

    /** The 55 lb plates are optional and off until switched on, as on the web: they are in [plates] only while they are on. */
    val uses55: Boolean get() = plates.any { it.weight == OptionalPlate }

    /** The pairs of the plate of [weight], null when there is no such row. */
    fun pairsOf(weight: Double): PlatePairs? = plates.firstOrNull { it.weight == weight }?.pairs

    /** The same inventory with the row for [weight] holding [pairs]; a weight with no row is left alone. */
    fun withPairs(weight: Double, pairs: PlatePairs): PlateSettings =
        copy(plates = plates.map { if (it.weight == weight) it.copy(pairs = pairs) else it })

    /**
     * The same inventory with the 55s on ([pairs] of them) or off ([pairs] null). The row goes in heaviest first and keeps
     * its colour when it comes back, which for a first switch-on is the bumper red.
     */
    fun with55(pairs: Double?): PlateSettings {
        val rest = plates.filter { it.weight != OptionalPlate }
        if (pairs == null) return copy(plates = rest)
        val colour = plates.firstOrNull { it.weight == OptionalPlate }?.color?.ifEmpty { null } ?: Plate55Color
        return copy(plates = listOf(PlateEntry(OptionalPlate, PlatePairs.Count(pairs), colour)) + rest)
    }

    companion object {
        const val DefaultBar = 45.0
        const val DefaultEzBar = 25.0
        const val DefaultTrapBar = 45.0
        const val OptionalPlate = 55.0
        const val Plate55Color = "red"

        /** The bars the default can be: the full bar and the lighter one. */
        val DefaultBarChoices = listOf(45.0, 35.0)

        /** What a bar can weigh at all; the setters refuse anything outside it. */
        val BarRange = 1.0..100.0
    }
}

/** The equipment the lifter owns, which the warm-up builds around. */
data class OwnedEquipment(
    val foamRoller: Boolean = true,
    val percussion: Boolean = true,
    val bike: Boolean = true,
    val rower: Boolean = false,
    val treadmill: Boolean = false,
) {
    fun owns(item: EquipmentItem): Boolean = when (item) {
        EquipmentItem.FoamRoller -> foamRoller
        EquipmentItem.Percussion -> percussion
        EquipmentItem.Bike -> bike
        EquipmentItem.Rower -> rower
        EquipmentItem.Treadmill -> treadmill
    }

    fun with(item: EquipmentItem, owned: Boolean): OwnedEquipment = when (item) {
        EquipmentItem.FoamRoller -> copy(foamRoller = owned)
        EquipmentItem.Percussion -> copy(percussion = owned)
        EquipmentItem.Bike -> copy(bike = owned)
        EquipmentItem.Rower -> copy(rower = owned)
        EquipmentItem.Treadmill -> copy(treadmill = owned)
    }
}

/** One thing the lifter can own; [leaf] is its name in the `equipment` group. */
enum class EquipmentItem(val leaf: String) {
    FoamRoller("foamRoller"),
    Percussion("percussion"),
    Bike("bike"),
    Rower("rower"),
    Treadmill("treadmill"),
}

/** How the warm-up is built. [minutes] is the time for the cardio, soft tissue and mobility blocks; the ramp sets are extra. */
data class WarmupSettings(
    val enabled: Boolean = true,
    val softTissue: Boolean = true,
    val preferPercussion: Boolean = true,
    val minutes: Int = 15,
) {
    companion object {
        /** What the time can be set to. */
        val MinutesRange = 3..60
    }
}

/** How the end of a rest tells the lifter: a buzz, a sound or both (the notification channel and Rest's own haptic). */
enum class RestAlert(val wire: String) {
    Vibrate("vibrate"),
    Sound("sound"),
    Both("both"),
    ;

    companion object {
        fun of(wire: String?) = entries.firstOrNull { it.wire == wire } ?: Vibrate
    }
}

/** A sound the rest timer can play. [Default] is the phone's notification sound, or the soft tick for the warning. */
enum class Chime(val wire: String, val label: String) {
    Default("default", "Default"),
    Pips("pips", "Pips"),
    Bell("bell", "Bell"),
    Marimba("marimba", "Marimba"),
    Rise("rise", "Rise"),
    Bowl("bowl", "Bowl"),
    Buzzer("buzzer", "Buzzer"),
    ;

    companion object {
        fun of(wire: String?) = entries.firstOrNull { it.wire == wire } ?: Default
    }
}

/** What logging a set does. */
data class RestSettings(
    /** Logging a set opens Rest. Off, the logger just moves to the next set. */
    val auto: Boolean = true,
    /** The plates for a set show on its row, on Rest and on the warm-up's ramp steps. */
    val showPlates: Boolean = true,
    val alert: RestAlert = RestAlert.Vibrate,
    /** Seconds before the end of a rest that a short buzz and a soft tick say it is nearly over; 0 is off (S45). */
    val warnSec: Int = 10,
    /** A grind lowers or drops the sets still to come when the rest would run past its cap or it is the second in a row (S47). */
    val adjustLoad: Boolean = true,
    /** The sound of the warning, and of the end of a rest (time to start), when [alert] has sound. */
    val warnChime: Chime = Chime.Default,
    val startChime: Chime = Chime.Default,
) {
    companion object {
        /** What the warning can be set to: off, then seconds before the end. */
        val WarnChoices = listOf(0, 10, 15, 30)
    }
}

/** Light, dark, or whatever the system is set to. The default is Light, as on the web. */
enum class ThemeMode(val wire: String) {
    Light("light"),
    Dark("dark"),
    System("system"),
    ;

    companion object {
        fun of(wire: String?) = entries.firstOrNull { it.wire == wire } ?: Light
    }
}

/** The face titles are set in. */
enum class TitleFont(val wire: String) {
    QalaTest("qalaTest"),
    Faustina("faustina"),
    ;

    companion object {
        fun of(wire: String?) = entries.firstOrNull { it.wire == wire } ?: QalaTest
    }
}

/** How often a run speaks a cue: every half mile or kilometre, every mile or kilometre (the unit of the lifter), or every 5 minutes. */
enum class CueEvery(val wire: String) {
    Half("half"),
    One("one"),
    Time("time"),
    ;

    companion object {
        fun of(wire: String?) = entries.firstOrNull { it.wire == wire } ?: Half
    }
}

/** What the runner on the run map wears. */
enum class RunnerOutfit(val wire: String, val label: String) {
    Ember("ember", "Ember"),
    Dune("dune", "Dune"),
    Night("night", "Night"),
    Tide("tide", "Tide"),
    ;

    companion object {
        fun of(wire: String?) = entries.firstOrNull { it.wire == wire } ?: Ember
    }
}

/** The runner's skin. [Stone], a blue grey, is the default, so the app assumes nothing about anyone. */
enum class RunnerSkin(val wire: String, val label: String) {
    Stone("stone", "Stone"),
    Porcelain("porcelain", "Porcelain"),
    Light("light", "Light"),
    Medium("medium", "Medium"),
    Tan("tan", "Tan"),
    Brown("brown", "Brown"),
    Deep("deep", "Deep"),
    ;

    companion object {
        fun of(wire: String?) = entries.firstOrNull { it.wire == wire } ?: Stone
    }
}

/** What a run does (speak cues and how often, pause itself when you stop) and how its runner looks on the map. */
data class RunningSettings(
    val cues: Boolean = true,
    val cueEvery: CueEvery = CueEvery.Half,
    val autopause: Boolean = true,
    val outfit: RunnerOutfit = RunnerOutfit.Ember,
    val skin: RunnerSkin = RunnerSkin.Stone,
)

data class AppearanceSettings(val theme: ThemeMode = ThemeMode.Light, val titleFont: TitleFont = TitleFont.QalaTest)

/** Everything the lifting flow reads from Settings besides the weight unit. */
data class GymSettings(
    val plates: PlateSettings = PlateSettings(),
    val equipment: OwnedEquipment = OwnedEquipment(),
    val warmup: WarmupSettings = WarmupSettings(),
    val rest: RestSettings = RestSettings(),
    val appearance: AppearanceSettings = AppearanceSettings(),
    val running: RunningSettings = RunningSettings(),
) {
    companion object {
        /** Reads the typed settings from the leaves of each group; a group, leaf or value that is missing or unreadable takes its default. */
        fun from(groups: Map<String, JsonObject>): GymSettings {
            val plates = PlateSettings()
            val bars = groups[SettingsGroups.PLATES]
            val equipment = groups[SettingsGroups.EQUIPMENT]
            val warmup = groups[SettingsGroups.WARMUP]
            val rest = groups[SettingsGroups.REST]
            val look = groups[SettingsGroups.APPEARANCE]
            val running = groups[SettingsGroups.RUNNING]
            val owned = OwnedEquipment()
            val build = WarmupSettings()
            val auto = RestSettings()
            return GymSettings(
                plates = PlateSettings(
                    defaultBar = bars.leaf("defaultBar", Double.serializer(), plates.defaultBar).takeIf { it in PlateSettings.BarRange } ?: plates.defaultBar,
                    ezBar = bars.leaf("ezBar", Double.serializer(), plates.ezBar).takeIf { it in PlateSettings.BarRange } ?: plates.ezBar,
                    trapBar = bars.leaf("trapBar", Double.serializer(), plates.trapBar).takeIf { it in PlateSettings.BarRange } ?: plates.trapBar,
                    plates = bars.leaf("plates", ListSerializer(PlateEntry.serializer()), plates.plates),
                ),
                equipment = OwnedEquipment(
                    foamRoller = equipment.leaf("foamRoller", Boolean.serializer(), owned.foamRoller),
                    percussion = equipment.leaf("percussion", Boolean.serializer(), owned.percussion),
                    bike = equipment.leaf("bike", Boolean.serializer(), owned.bike),
                    rower = equipment.leaf("rower", Boolean.serializer(), owned.rower),
                    treadmill = equipment.leaf("treadmill", Boolean.serializer(), owned.treadmill),
                ),
                warmup = WarmupSettings(
                    enabled = warmup.leaf("enabled", Boolean.serializer(), build.enabled),
                    softTissue = warmup.leaf("softTissue", Boolean.serializer(), build.softTissue),
                    preferPercussion = warmup.leaf("preferPercussion", Boolean.serializer(), build.preferPercussion),
                    minutes = warmup.leaf("minutes", Int.serializer(), build.minutes).coerceIn(WarmupSettings.MinutesRange),
                ),
                rest = RestSettings(
                    auto = rest.leaf("auto", Boolean.serializer(), auto.auto),
                    showPlates = rest.leaf("showPlates", Boolean.serializer(), auto.showPlates),
                    alert = RestAlert.of(rest.leaf("alert", String.serializer(), auto.alert.wire)),
                    warnSec = rest.leaf("warnSec", Int.serializer(), auto.warnSec).takeIf { it in RestSettings.WarnChoices } ?: auto.warnSec,
                    adjustLoad = rest.leaf("adjustLoad", Boolean.serializer(), auto.adjustLoad),
                    warnChime = Chime.of(rest.leaf("warnChime", String.serializer(), auto.warnChime.wire)),
                    startChime = Chime.of(rest.leaf("startChime", String.serializer(), auto.startChime.wire)),
                ),
                running = RunningSettings(
                    cues = running.leaf("cues", Boolean.serializer(), true),
                    cueEvery = CueEvery.of(running.leaf("cueEvery", String.serializer(), CueEvery.Half.wire)),
                    autopause = running.leaf("autopause", Boolean.serializer(), true),
                    outfit = RunnerOutfit.of(running.leaf("outfit", String.serializer(), RunnerOutfit.Ember.wire)),
                    skin = RunnerSkin.of(running.leaf("skin", String.serializer(), RunnerSkin.Stone.wire)),
                ),
                appearance = AppearanceSettings(
                    theme = ThemeMode.of(look.leaf("theme", String.serializer(), ThemeMode.Light.wire)),
                    titleFont = TitleFont.of(look.leaf("titleFont", String.serializer(), TitleFont.QalaTest.wire)),
                ),
            )
        }

        private fun <T> JsonObject?.leaf(name: String, serializer: KSerializer<T>, default: T): T {
            val value = this?.get(name) ?: return default
            return try {
                QalaJson.decodeFromJsonElement(serializer, value)
            } catch (e: IllegalArgumentException) {
                default      // SerializationException is one: a leaf of the wrong shape
            }
        }
    }
}
