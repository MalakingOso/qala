package com.qala.app.plates

import com.qala.data.core.DefaultLbPlates
import com.qala.data.core.PlateEntry
import com.qala.data.model.BarKind
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min

/*
 * Where every sprite of the loaded bar sits, as plain data with no Compose. It mirrors apps/web/src/shared/plates.tsx (PlateDrawing),
 * which places the same Blender renders by the same inches-along-the-bar geometry.
 */

/** The drawing's height in dp; the bottom strip holds the covered plates' weights. */
const val DrawHeightDp = 226f
private const val LabelHeight = 18f
private const val MaxScale = 0.4f

/** The z of the sleeve's end sprite: it stands over the plates, clipped to the bore (see [PlateLayout.bore]). */
const val SleeveEndZ = 40

/** The z of the bar behind the plates. */
const val BackZ = 2

/** Where an unlabelled drawing hangs from: the inner 45's top sits this far under the top of its box. */
private const val TopInset = 4f

/** The sleeve's radius in inches and the camera's turn round the plate's normal, from the Blender scene (`SLEEVE_R`, `COS_AZ` in plates.tsx). */
private const val SleeveRadiusIn = 0.985f
private const val CameraAzimuthDeg = 52.0

/** The least bar an empty drawing leaves room for behind the collar's face, in sprite pixels (seven inches). */
private const val CollarReachPx = 133f

/** One sprite placed in the drawing: its image box in dp and its stacking order. */
data class SpriteDraw(val sprite: PlateSprite, val left: Float, val top: Float, val width: Float, val height: Float, val z: Int)

/** A weight written under an inner plate whose face the next plate covers. */
data class PlateLabel(val text: String, val centerX: Float, val top: Float)

/** An ellipse in the drawing's dp: the soft floor the loaded bar sits on, and the sleeve's bore in the outer plate's face. */
data class Ellipse(val cx: Float, val cy: Float, val rx: Float, val ry: Float)

/**
 * [bore] is the hole the sleeve comes out of, in the outermost plate's face; the sleeve's end sprite is clipped to it plus everything
 * to its right, so the steel stands out of the hub and is not drawn across the plate. [depth] is the height the drawing needs for the
 * fullest sleeve; see [sleeveDepth]. [fadeFrom] is where the bar, whose picture runs on past the drawing's left edge, starts to come out of
 * nothing.
 */
data class PlateLayout(val draws: List<SpriteDraw>, val labels: List<PlateLabel>, val floor: Ellipse?, val bore: Ellipse?, val depth: Float, val fadeFrom: Float = 0f)

/** A bar's sprite in its finish: black, or [silver] for a dark ground. */
private fun barSprite(name: String, silver: Boolean): PlateSprite = PlateSprites.sprites.getValue(if (silver) "${name}_silver" else name)

/** The collar and all that stands behind it, in one picture. */
private fun backOf(bar: BarKind, silver: Boolean = false): PlateSprite = when (bar) {
    BarKind.Straight -> barSprite("bar_back", silver)
    BarKind.Ez -> barSprite("ez_back", silver)
    BarKind.Trap -> barSprite("trap_back", silver)
}

/** How far the drawing reaches above the axis in sprite pixels: a full plate, or the trap bar's handles, which stand higher. */
private fun reachUp(bar: BarKind): Float = max(PlateSprites.sprites.getValue("plate_45_blue").oy, backOf(bar).oy)

/** The drawing's scale if only the [height] held it: what the plates are drawn at unless the width is the tighter limit. */
private fun heightScale(height: Float, labelH: Float): Float =
    min(MaxScale, (height - labelH - 6f) / PlateSprites.sprites.getValue("plate_45_blue").h.toFloat())

/** How far below its axis a plate sprite reaches, the deepest of them (the 55). */
private val DeepestPlate: Float = PlateSprites.sprites.filterKeys { it.startsWith("plate_") }.values.maxOf { it.h - it.oy }

/**
 * The height a drawing of [height] dp needs so the plates and the floor under them stay inside it, whatever is on the bar: the deepest
 * plate at the sleeve's full length along the bar's slope, and the floor's reach under it. It depends on the size alone, never on the
 * load or the width, so the numbers set under the drawing do not move as the weight steps (S46); the trap [bar] stands taller. A [labelled] drawing centres in its
 * box and keeps its strip for weights, so it needs no more than [height]; neither kind is ever shorter than [height].
 */
fun sleeveDepth(height: Float, labelled: Boolean, bar: BarKind = BarKind.Straight): Float {
    if (labelled) return height
    val s = heightScale(height, 0f)
    val axisY = TopInset + reachUp(bar) * s
    val reach = axisY + (PlateSprites.SLEEVE_LEN * PlateSprites.AXIS_Y + DeepestPlate) * s
    return max(height, reach + FloorBelowPlatePx * s + FloorPad)
}

/** The floor ellipse is `10 s + 4` tall either side of a centre `6 s` above the plate's bottom, so it reaches `4 s + 4` dp under it. */
private const val FloorBelowPlatePx = 4f
private const val FloorPad = 4f

/**
 * Where every sprite goes for one loaded side, in a drawing [width] dp wide.
 * `u` is inches along the bar from the collar's face; a sprite's `ox, oy` is the
 * point on its image that sits on the axis at `u`.
 * A [labelled] drawing centres in [height]; an unlabelled one hangs from the top, so what sits under it (the per-side numbers)
 * can start at [PlateLayout.depth] and clear the plates at any load. [silver] is the bar's finish for a dark ground.
 */
fun plateLayout(perSide: List<Double>, bar: BarKind, width: Float, inventory: List<PlateEntry> = DefaultLbPlates, height: Float = DrawHeightDp, labelled: Boolean = true, silver: Boolean = false): PlateLayout {
    val depth = sleeveDepth(height, labelled, bar)
    if (width <= 0f) return PlateLayout(emptyList(), emptyList(), null, null, depth)
    val ax = PlateSprites.AXIS_X
    val ay = PlateSprites.AXIS_Y
    val tile = PlateSprites.TILE_IN
    val endIn = PlateSprites.END_IN
    val thick = perSide.map { PlateThick[sizeKey(it)] ?: 1f }
    val starts = ArrayList<Float>(perSide.size)
    var u = 0f
    for (t in thick) {
        starts.add(u)
        u += t
    }
    val uOuter = u
    val tip = if (perSide.isNotEmpty()) 4.2f else 6.0f
    val uEnd = uOuter + tip
    val back = backOf(bar, silver)
    val trap = bar == BarKind.Trap                                     // its sleeves are the frame's own finish, the others' chrome
    val endSprite = if (trap) barSprite("trap_end", silver) else PlateSprites.sprites.getValue("sleeve_end")
    val plateSprites = perSide.map { plateSprite("plate", it, inventory) }
    val widest = max(plateSprites.maxOfOrNull { it?.ox ?: 0f } ?: 0f, CollarReachPx)
    val leftPx = widest + 1.2f * ax
    val rightPx = (uEnd - endIn) * ax + (endSprite.w - endSprite.ox)
    val needW = leftPx + rightPx
    val labelH = if (labelled) LabelHeight else 0f
    val s = min(heightScale(height, labelH), (width - 8f) / needW)
    val p0x = (width - needW * s) / 2f + leftPx * s
    val p0y = if (labelled) (height - labelH) / 2f + 6f else TopInset + reachUp(bar) * s
    fun at(uu: Float): Pair<Float, Float> = (p0x + uu * ax * s) to (p0y + uu * ay * s)
    fun draw(sprite: PlateSprite, uu: Float, z: Int): SpriteDraw {
        val (x, y) = at(uu)
        return SpriteDraw(sprite, x - sprite.ox * s, y - sprite.oy * s, sprite.w * s, sprite.h * s, z)
    }
    val draws = ArrayList<SpriteDraw>()
    draws.add(draw(back, 0f, BackZ))
    val sleeve = if (trap) barSprite("trap_tile", silver) else PlateSprites.sprites.getValue("sleeve_tile")
    var su = 0f
    while (su < uOuter + 0.1f) {
        draws.add(draw(sleeve, su, 3))
        su += tile
    }
    plateSprites.forEachIndexed { i, sp -> if (sp != null) draws.add(draw(sp, starts[i], 10 + i)) }
    draws.add(draw(endSprite, uEnd - endIn, SleeveEndZ))
    var lowest = p0y
    plateSprites.forEachIndexed { i, sp ->
        if (sp != null) lowest = max(lowest, at(starts[i]).second + (sp.h - sp.oy) * s)
    }
    val labels = ArrayList<PlateLabel>()
    var lastX = Float.NEGATIVE_INFINITY
    for (i in 0 until (if (labelled) (perSide.size - 1).coerceAtLeast(0) else 0)) {
        val sp = plateSprites[i] ?: continue
        val x = at(starts[i]).first - sp.ox * s + (thick[i] * ax * s) / 2f
        if (x - lastX < 16f) continue
        lastX = x
        labels.add(PlateLabel(fmtWeight(perSide[i]), x, lowest + 4f))
    }
    val floor = if (perSide.isEmpty()) null else Ellipse(
        cx = at(uOuter / 2f).first + 20f * s,
        cy = lowest - 6f * s,
        rx = max(40f, (uOuter * ax + 330f) * s * 0.55f),
        ry = 10f * s + FloorPad,
    )
    val bore = if (perSide.isEmpty()) null else at(uOuter).let { (x, y) ->
        val ry = SleeveRadiusIn * PlateSprites.PX_PER_IN * s
        Ellipse(x, y, ry * cos(Math.toRadians(CameraAzimuthDeg)).toFloat(), ry)
    }
    return PlateLayout(draws, labels, floor, bore, depth, fadeFrom = max(0f, p0x - back.ox * s))
}
