package com.qala.app.run

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.qala.data.core.RunStepKind
import com.qala.data.model.RunnerOutfit
import com.qala.data.model.RunnerSkin
import com.qala.design.animationsEnabled
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/*
 * The runner on the run map, in Settings and on the treadmill. The frames are Blender renders (assets/3d/build_runner.py) packed
 * into sheets in `assets/runner`: a base layer holding everything but the skin, and a skin layer rendered grey that is tinted and
 * added onto it.
 */

/** The dot that stands for a skin tone in Settings. */
val RunnerSkin.swatch: Color
    get() = Color(
        when (this) {
            RunnerSkin.Stone -> 0xFF8C93AD
            RunnerSkin.Porcelain -> 0xFFF2D3BC
            RunnerSkin.Light -> 0xFFE0AC86
            RunnerSkin.Medium -> 0xFFC68A5E
            RunnerSkin.Tan -> 0xFFA56B43
            RunnerSkin.Brown -> 0xFF7C4A2D
            RunnerSkin.Deep -> 0xFF4E2E1E
        },
    )

/** How the runner moves; [periodNs] is one loop of its sheet. */
enum class Gait(val id: String, val periodNs: Long) {
    Stand("stand", 3_200_000_000),
    Walk("walk", 1_100_000_000),
    Run("run", 666_666_667),
}

/**
 * Standing when paused, stopped or with no pace yet; walking on a walk step or at a walking speed; otherwise running. The line
 * between walk and run depends on [was], so a speed that hovers there doesn't flicker.
 */
internal fun gaitOf(paused: Boolean, step: RunStepKind?, speedMps: Double?, was: Gait): Gait = when {
    paused || speedMps == null || speedMps < 0.5 -> Gait.Stand
    step == RunStepKind.Walk || speedMps < (if (was == Gait.Run) 2.0 else 2.3) -> Gait.Walk
    else -> Gait.Run
}

/** One outfit in one skin: a tinted sheet and its frame count for each gait. [ground] is how far down a frame the feet land. */
class RunnerSprites(val frame: IntSize, val cols: Int, val ground: Float, val sheets: Map<Gait, Pair<ImageBitmap, Int>>)

/** The sprites, loaded and tinted off the main thread. The old ones stay up until new ones are ready. */
@Composable
fun rememberRunner(outfit: RunnerOutfit, skin: RunnerSkin): State<RunnerSprites?> {
    val context = LocalContext.current
    return produceState<RunnerSprites?>(null, outfit, skin) {
        value = withContext(Dispatchers.IO) { loadRunner(context, outfit, skin) }
    }
}

private fun asset(context: Context, path: String) = context.assets.open("runner/$path")

private fun json(context: Context, path: String) = JSONObject(asset(context, path).bufferedReader().use { it.readText() })

private fun bitmap(context: Context, name: String, mutable: Boolean = false) = asset(context, "$name.webp").use {
    BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inMutable = mutable })!!
}

/** The base sheet with the skin sheet tinted and added onto it, by the fit for [skin] in [meta]. */
private fun dressed(context: Context, meta: JSONObject, skin: RunnerSkin, base: String, bare: String): ImageBitmap {
    val tone = meta.getJSONObject("tones").getJSONObject(skin.wire)
    val gain = tone.getJSONArray("gain")
    val offset = tone.getJSONArray("offset")
    val tint = Paint().apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)
        colorFilter = ColorMatrixColorFilter(
            FloatArray(20).also { m ->
                for (c in 0..2) {
                    m[c * 6] = gain.getDouble(c).toFloat()
                    m[c * 5 + 4] = offset.getDouble(c).toFloat() * 255
                }
                m[18] = 1f
            },
        )
    }
    val sheet = bitmap(context, base, mutable = true)
    val grey = bitmap(context, bare)
    android.graphics.Canvas(sheet).drawBitmap(grey, 0f, 0f, tint)
    grey.recycle()
    return sheet.asImageBitmap()
}

private fun loadRunner(context: Context, outfit: RunnerOutfit, skin: RunnerSkin): RunnerSprites {
    val meta = json(context, "runner.json")
    val height = 150
    val sheets = Gait.entries.associateWith { gait ->
        val name = "${outfit.wire}_${gait.id}"
        dressed(context, meta, skin, "${name}_base_$height", "${name}_skin_$height") to meta.getJSONObject("frames").getInt(gait.id)
    }
    return RunnerSprites(
        IntSize(meta.getJSONObject("widths").getInt("$height"), height),
        meta.getInt("cols"),
        meta.getDouble("ground").toFloat(),
        sheets,
    )
}

/** One layer of the treadmill picture: [count] frames of [size] in a sheet of [cols], drawn at [at] on the picture. */
class Layer(val sheet: ImageBitmap, val at: IntOffset, val size: IntSize, val cols: Int, val count: Int)

/**
 * The runner on the treadmill, rendered as one scene (`assets/runner/treadmill`): the still treadmill, the belt with the runner's
 * shadow, and the runner with whatever the frame hides cut out, bottom to top on a picture of [size].
 */
class TreadmillSprites(val size: IntSize, val frames: Int, val layers: List<Layer>)

/** The treadmill scene for one outfit and skin, loaded off the main thread. */
@Composable
fun rememberTreadmill(outfit: RunnerOutfit, skin: RunnerSkin): State<TreadmillSprites?> {
    val context = LocalContext.current
    return produceState<TreadmillSprites?>(null, outfit, skin) {
        value = withContext(Dispatchers.IO) { loadTreadmill(context, outfit, skin) }
    }
}

private fun loadTreadmill(context: Context, outfit: RunnerOutfit, skin: RunnerSkin): TreadmillSprites {
    val meta = json(context, "treadmill/treadmill.json")
    val frames = meta.getInt("frames")
    fun layer(kind: String, sheet: ImageBitmap, count: Int): Layer {
        val p = meta.getJSONObject("layers").getJSONObject(kind)
        return Layer(sheet, IntOffset(p.getInt("x"), p.getInt("y")), IntSize(p.getInt("w"), p.getInt("h")), p.getInt("cols"), count)
    }
    val name = "treadmill/${outfit.wire}"
    return TreadmillSprites(
        IntSize(meta.getInt("width"), meta.getInt("height")),
        frames,
        listOf(
            layer("still", bitmap(context, "treadmill/still").asImageBitmap(), 1),
            layer("belt", bitmap(context, "treadmill/belt").asImageBitmap(), frames),
            layer("runner", dressed(context, meta, skin, "${name}_base", "${name}_skin"), frames),
        ),
    )
}

/** Which of [count] frames is showing when a loop of them takes [periodNs]. Always the first when animations are off. */
@Composable
private fun loopFrame(periodNs: Long, count: Int, key: Any): Int {
    val context = LocalContext.current
    val animate = remember { animationsEnabled(context) }
    var frame by remember(key, periodNs) { mutableIntStateOf(0) }
    LaunchedEffect(key, periodNs, animate) {
        if (!animate || count < 2) return@LaunchedEffect
        val start = withFrameNanos { it }
        while (true) withFrameNanos { frame = ((it - start) % periodNs * count / periodNs).toInt() }
    }
    return frame
}

/** The treadmill scene, fitted inside [modifier] and running: every layer on the same frame. */
@Composable
fun TreadmillFigure(sprites: TreadmillSprites, modifier: Modifier) {
    val frame = loopFrame(Gait.Run.periodNs, sprites.frames, sprites)
    Canvas(modifier) {
        val k = minOf(size.width / sprites.size.width, size.height / sprites.size.height)
        val left = (size.width - sprites.size.width * k) / 2
        for (layer in sprites.layers) {
            val f = frame % layer.count
            drawImage(
                layer.sheet,
                srcOffset = IntOffset(f % layer.cols * layer.size.width, f / layer.cols * layer.size.height),
                srcSize = layer.size,
                dstOffset = IntOffset((left + layer.at.x * k).roundToInt(), (layer.at.y * k).roundToInt()),
                dstSize = IntSize((layer.size.width * k).roundToInt(), (layer.size.height * k).roundToInt()),
            )
        }
    }
}

/**
 * The runner filling the height of [modifier], moving as [gait], with a soft shadow under the feet. A still frame when
 * animations are off. It faces right unless [mirrored].
 */
@Composable
fun RunnerFigure(sprites: RunnerSprites, gait: Gait, modifier: Modifier, mirrored: Boolean = false) {
    val (sheet, count) = sprites.sheets.getValue(gait)
    val frame = loopFrame(gait.periodNs, count, sprites)
    Canvas(modifier) {
        val width = size.height * sprites.frame.width / sprites.frame.height
        val left = (size.width - width) / 2
        val ground = size.height * sprites.ground
        val shadow = Size(width * 0.8f, size.height * 0.09f)
        val middle = Offset(size.width / 2, ground)
        scale(1f, shadow.height / shadow.width, middle) {
            drawCircle(Brush.radialGradient(listOf(Color(0x473C1E0A), Color.Transparent), middle, shadow.width / 2), shadow.width / 2, middle)
        }
        scale(if (mirrored) -1f else 1f, 1f, center) {
            drawImage(
                sheet,
                srcOffset = IntOffset(frame % sprites.cols * sprites.frame.width, frame / sprites.cols * sprites.frame.height),
                srcSize = sprites.frame,
                dstOffset = IntOffset(left.roundToInt(), 0),
                dstSize = IntSize(width.roundToInt(), size.height.roundToInt()),
            )
        }
    }
}
