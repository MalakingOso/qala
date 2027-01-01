package com.qala.app.stats

import android.content.res.AssetManager
import android.graphics.BitmapFactory
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.qala.app.exercise.ExerciseSession
import com.qala.design.CapsText
import com.qala.design.ContentMaxWidth
import com.qala.design.Kit
import com.qala.design.KitBox
import com.qala.design.KitType
import com.qala.design.LocalSheetCover
import com.qala.design.OnCard
import com.qala.design.Qala
import com.qala.design.QalaText
import com.qala.design.SecondaryButton
import com.qala.design.pressed
import kotlin.math.roundToInt

/** The name stamped round the top of a mark plate. */
private val Stamps = mapOf("squat" to "SQUAT", "benchPress" to "BENCH", "deadlift" to "DEADLIFT", "overheadPress" to "PRESS")

/** The day [weight] was first on the bar, null if it never was. [sessions] are the lift's, on a barbell, oldest first. */
internal fun stampedOn(sessions: List<ExerciseSession>, weight: Int): String? = sessions.firstOrNull { (it.heaviest?.weight ?: 0.0) >= weight }?.date

/**
 * `.q-rackbox`: the lift's plate marks. One lifted is a plate stamped with the day, which opens large; one the estimate has passed is a
 * ringed peg with a wash of its colour; the rest wait. [estimates] is each day and its estimated 1RM, oldest first.
 */
@Composable
internal fun RackCard(lift: String, sessions: List<ExerciseSession>, estimates: List<Pair<String, Double>>, onPlate: (Int) -> Unit) {
    val now = estimates.lastOrNull()?.second?.roundToInt() ?: return
    val rack = rackFor(lift, now) ?: return
    val ready = rack.firstOrNull { stampedOn(sessions, it.weight) == null && it.weight <= now }
    KitBox("Your rack") {
        val c = Qala.colors
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            rack.forEach { mark ->
                val date = stampedOn(sessions, mark.weight)
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (date != null) {
                        MarkPlate(
                            lift, mark, date,
                            Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .clickable(role = Role.Button, onClickLabel = "See it large") { onPlate(mark.weight) }
                                .semantics { contentDescription = "${mark.weight} pound plate, stamped" },
                        )
                    } else {
                        Peg(mark, ready = mark.weight <= now)
                    }
                    Spacer(Modifier.height(4.dp))
                    QalaText("${mark.weight}", style = KitType.title(17, 1.1f), color = c.fg, maxLines = 1)
                    val state = when {
                        date != null -> "lifted"
                        mark.weight <= now -> "ready"
                        else -> "${mark.weight - now} to go"
                    }
                    QalaText(state, style = KitType.mono(10f), color = c.fgMuted, maxLines = 1)
                }
            }
        }
        val line = if (ready != null) {
            val passed = estimates.firstOrNull { it.second.roundToInt() >= ready.weight }?.first ?: estimates.last().first
            "Your estimate passed ${ready.weight} on ${dayLabel(passed)}."
        } else {
            val tap = if (rack.any { stampedOn(sessions, it.weight) != null }) " Tap one to see it." else ""
            "A plate is stamped the first time you lift that weight.$tap"
        }
        QalaText(line, Modifier.padding(top = 8.dp), KitType.ui(12f, italic = true), c.fgMuted)
    }
}

/** An empty peg in a dashed ring of the mark's colour: washed with it when the estimate has passed the mark, faded until then. */
@Composable
private fun Peg(mark: PlateMark, ready: Boolean) {
    val art = rememberArt("peg")
    Canvas(Modifier.fillMaxWidth().aspectRatio(1f).semantics { contentDescription = "${mark.weight} pound peg, empty" }) {
        val alpha = if (ready) 1f else 0.4f
        plate(art, alpha)
        val radius = size.minDimension * 0.45f - 1.dp.toPx()
        if (ready) drawCircle(mark.ink.copy(alpha = 0.18f), radius)
        val dash = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))
        drawCircle(mark.ink, radius, style = Stroke(2.dp.toPx(), pathEffect = dash), alpha = alpha)
    }
}

private fun DrawScope.plate(art: ImageBitmap, alpha: Float = 1f) =
    drawImage(art, dstSize = IntSize(size.width.toInt(), size.height.toInt()), alpha = alpha)

private val Art = HashMap<String, ImageBitmap>()
private var lettering: Typeface? = null

private fun art(assets: AssetManager, name: String): ImageBitmap = Art.getOrPut(name) {
    assets.open("marks/$name.webp").use { BitmapFactory.decodeStream(it) }.apply { setHasMipMap(true) }.asImageBitmap()
}

@Composable
private fun rememberArt(name: String): ImageBitmap {
    val assets = LocalContext.current.assets
    return remember(name) { art(assets, name) }
}

/**
 * A mark reached: a blank bumper with the lift round the top, the weight either side of the hub and the day round the bottom, placed
 * as `build_sprites.py --marks` stamps them in the mock's art (in its 384 px square).
 */
@Composable
private fun MarkPlate(lift: String, mark: PlateMark, date: String, modifier: Modifier = Modifier) {
    val assets = LocalContext.current.assets
    val art = rememberArt(mark.art)
    val face = remember { lettering ?: Typeface.createFromAsset(assets, "marks/montserrat_marks.ttf").also { lettering = it } }
    val name = Stamps[lift].orEmpty()
    val day = dayLabel(date).uppercase()
    Canvas(modifier) {
        plate(art)
        drawIntoCanvas { canvas ->
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = face
                color = if (mark.art == "white") 0xFF0F1421.toInt() else 0xFFEDF2FF.toInt()
                textAlign = Paint.Align.CENTER
                setShadowLayer(2f, 0f, 1.5f, 0x59000000)
            }
            val cx = 197.5f
            val cy = 196.5f
            val ring = RectF(cx - 112f, cy - 112f, cx + 112f, cy + 112f)
            canvas.nativeCanvas.run {
                save()
                scale(size.width / 384f, size.height / 384f)
                paint.textSize = 42f
                drawText("${mark.weight}", cx - 100f, cy + 14.7f, paint)
                drawText("${mark.weight}", cx + 100f, cy + 14.7f, paint)
                paint.letterSpacing = 0.09f
                // A path through twelve o'clock for the name, one through six for the day, so both read upright.
                paint.textSize = if (name.length < 6) 35.4f else 30f
                drawTextOnPath(name, Path().apply { addArc(ring, 180f, 180f) }, 0f, paint.textSize * 0.35f, paint)
                paint.textSize = 27.6f
                drawTextOnPath(day, Path().apply { addArc(ring, 180f, -180f) }, 0f, paint.textSize * 0.35f, paint)
                restore()
            }
        }
    }
}

/** `.q-bigplate`: a stamped plate held up over the dimmed page, with what it is. */
@Composable
internal fun BigPlate(lift: String, liftName: String, mark: PlateMark, date: String, onClose: () -> Unit) {
    val cover = LocalSheetCover.current
    DisposableEffect(cover) {
        cover(1)
        onDispose { cover(-1) }
    }
    BackHandler(onBack = onClose)
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color(8, 5, 3, 168))
                .clickable(remember { MutableInteractionSource() }, indication = null, onClickLabel = "Close", onClick = onClose),
        )
        OnCard {
            val c = Qala.colors
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .widthIn(max = ContentMaxWidth)
                    .fillMaxWidth()
                    .drawBehind {
                        drawRect(Kit.Card)
                        drawRect(Kit.Red, Offset.Zero, Size(size.width, 6.dp.toPx()))
                    }
                    .pointerInput(Unit) { detectTapGestures { } }          // a tap on the sheet is not a tap on the dimming
                    .semantics { paneTitle = "$liftName, ${mark.weight} pounds" }
                    .navigationBarsPadding()
                    .padding(start = 14.dp, end = 14.dp, top = 20.dp, bottom = 26.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                MarkPlate(lift, mark, date, Modifier.fillMaxWidth(0.78f).aspectRatio(1f))
                Spacer(Modifier.height(6.dp))
                CapsText("${mark.weight} lb", style = KitType.title(34, 1.05f).pressed(), color = c.fg, isHeading = true)
                Spacer(Modifier.height(6.dp))
                QalaText(
                    "$liftName. ${mark.said.replaceFirstChar { it.uppercase() }}.",
                    style = KitType.ui(13f, FontWeight.Normal),
                    color = c.fg,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(10.dp))
                SecondaryButton("Close", onClose)
            }
        }
    }
}
