package com.qala.app.plates

import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qala.data.core.PlateEntry
import com.qala.data.model.BarKind
import com.qala.design.Qala
import com.qala.design.QalaText
import com.qala.design.QalaType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The sprites decoded so far, shared by every drawing, so a plate already seen is not decoded again for each row and page that shows it. */
private val SpriteCache = LruCache<String, ImageBitmap>(40)

private fun cachedSprites(files: List<String>): Map<String, ImageBitmap> =
    files.mapNotNull { file -> SpriteCache.get(file)?.let { file to it } }.toMap()

private fun decodeSprite(context: Context, file: String): ImageBitmap? =
    try {
        context.assets.open("plates/$file").use { BitmapFactory.decodeStream(it)?.asImageBitmap() }?.also { SpriteCache.put(file, it) }
    } catch (_: Exception) {
        null
    }

/**
 * The sprites in [files], decoded off the main thread from the copied Blender renders in `assets/plates`. The ones already decoded
 * stay, so a plate that is swapped for another never leaves a hole while its image loads.
 */
@Composable
internal fun rememberSprites(files: List<String>): State<Map<String, ImageBitmap>> {
    val context = LocalContext.current
    return produceState(remember { cachedSprites(files) }, files) {
        value = value + cachedSprites(files)
        val missing = files.filter { it !in value }
        if (missing.isNotEmpty()) {
            value = value + withContext(Dispatchers.IO) { missing.mapNotNull { file -> decodeSprite(context, file)?.let { file to it } }.toMap() }
        }
    }
}

/**
 * The loaded sleeve at a fixed [height]: the one place the plate sprites are laid out. A drawing that is not [labelled] is hung from
 * the top of its box and the box is as tall as the fullest sleeve needs ([sleeveDepth]), which can be a little over [height]; whatever
 * is set under it then clears the plates and the floor at any load. With [animated] each plate slides to its
 * place as the load changes and a new plate slides on, so a stepper that moves the weight moves only the plates. The
 * [labelled] weights under the inner plates are for the large drawing; a small one leaves them to the numbers beside it. The bar runs back from the
 * collar and fades out toward the edge.
 * On a dark ground the bar is silver, on a light one black ([Qala.onDark]).
 * [floorColor] replaces the ellipse the bar sits on (a dark one, over the wash), and [labelColor] the weights under the plates (a light
 * one, over a dark ground).
 */
@Composable
fun LoadedSleeve(
    perSide: List<Double>,
    inventory: List<PlateEntry>,
    modifier: Modifier = Modifier,
    height: Dp = DrawHeightDp.dp,
    bar: BarKind = BarKind.Straight,
    labelled: Boolean = false,
    animated: Boolean = true,
    description: String? = null,
    floorColor: Color? = null,
    labelColor: Color? = null,
) {
    val c = Qala.colors
    val silver = Qala.onDark
    BoxWithConstraints(
        modifier
            .height(sleeveDepth(height.value, labelled, bar).dp)
            .semantics { if (description != null) contentDescription = description else hideFromAccessibility() },
    ) {
        val layout = remember(perSide, bar, maxWidth, inventory, height, labelled, silver) { plateLayout(perSide, bar, maxWidth.value, inventory, height.value, labelled, silver) }
        // The plates on the bar when the drawing is first shown are there already; only what is loaded after that slides on.
        val there = remember { layout.draws.map { it.z }.filter { it in PlateZ }.toSet() }
        val bitmaps by rememberSprites(layout.draws.map { it.sprite.file }.distinct())
        layout.floor?.let { floor ->
            Canvas(Modifier.fillMaxSize()) {
                drawOval(
                    color = floorColor ?: c.bgRecessed,
                    topLeft = Offset((floor.cx - floor.rx).dp.toPx(), (floor.cy - floor.ry).dp.toPx()),
                    size = Size((floor.rx * 2).dp.toPx(), (floor.ry * 2).dp.toPx()),
                )
            }
        }
        for (draw in layout.draws.filter { it.z < SleeveEndZ }.sortedBy { it.z }) {
            val bitmap = bitmaps[draw.sprite.file] ?: continue
            if (animated && draw.z in PlateZ) {
                key(draw.z) { PlateSpriteImage(bitmap, draw, there = draw.z in there) }
            } else {
                StillSprite(bitmap, draw, fadeFrom = layout.fadeFrom.takeIf { draw.z == BackZ })
            }
        }
        // The sleeve's end is one sprite with the tube's last inches and its cap, which starts inside the plate stack: clipped to the bore
        // and what lies past the outer face, so the steel comes out of the hub and is not drawn across the plate.
        val bore = layout.bore
        Box(
            Modifier.fillMaxSize().drawWithContent {
                if (bore == null) {
                    drawContent()
                } else {
                    val cx = bore.cx.dp.toPx()
                    val cy = bore.cy.dp.toPx()
                    val rx = bore.rx.dp.toPx()
                    val ry = bore.ry.dp.toPx()
                    // Two shapes of one winding, so where they overlap they stay filled: the oval of the bore and everything right of its centre.
                    val hole = Path().apply {
                        fillType = PathFillType.NonZero
                        addOval(Rect(cx - rx, cy - ry, cx + rx, cy + ry))
                        addRect(Rect(cx, 0f, size.width, size.height))
                    }
                    clipPath(hole) { this@drawWithContent.drawContent() }
                }
            },
        ) {
            for (draw in layout.draws.filter { it.z >= SleeveEndZ }) {
                val bitmap = bitmaps[draw.sprite.file] ?: continue
                StillSprite(bitmap, draw)
            }
        }
        for (label in layout.labels) {
            QalaText(
                label.text,
                style = QalaType.log.copy(fontSize = 10.sp),
                color = labelColor ?: Qala.colors.fgMuted,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .offset(x = (label.centerX - 14f).dp, y = label.top.dp)
                    .width(28.dp),
            )
        }
    }
}

/** The z of the plate sprites in [plateLayout]: 10 and up for the plates, the sleeve and bar below, the sleeve end above. */
private val PlateZ = 10..39

/** A sprite that never moves: the bar, the sleeve and its end. With [fadeFrom] it comes in from nothing over [FadeDp] from there. */
@Composable
private fun StillSprite(bitmap: ImageBitmap, draw: SpriteDraw, fadeFrom: Float? = null) {
    Image(
        bitmap = bitmap,
        contentDescription = null,
        modifier = Modifier
            .offset(x = draw.left.dp, y = draw.top.dp)
            .size(width = draw.width.dp, height = draw.height.dp)
            .then(
                if (fadeFrom == null) {
                    Modifier
                } else {
                    Modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
                        drawContent()
                        val from = (fadeFrom - draw.left).dp.toPx()
                        drawRect(Brush.horizontalGradient(0.2f to Color.Transparent, 1f to Color.Black, startX = from, endX = from + FadeDp.dp.toPx()), blendMode = BlendMode.DstIn)
                    }
                },
            ),
        contentScale = ContentScale.FillBounds,
    )
}

private const val FadeDp = 56f

/** One plate: it glides to its place when the layout moves it, and slides on from the end of the sleeve when it is new. Its place and its fade are read in layout and draw, so a frame of the slide recomposes nothing. */
@Composable
private fun PlateSpriteImage(bitmap: ImageBitmap, draw: SpriteDraw, there: Boolean) {
    val spec = spring<Float>(stiffness = Spring.StiffnessMediumLow)
    val left by animateFloatAsState(draw.left, spec, label = "plate-left")
    val top by animateFloatAsState(draw.top, spec, label = "plate-top")
    val width by animateFloatAsState(draw.width, spec, label = "plate-width")
    val height by animateFloatAsState(draw.height, spec, label = "plate-height")
    var arrived by remember { mutableStateOf(there) }
    LaunchedEffect(Unit) { arrived = true }
    val slide by animateFloatAsState(if (arrived) 0f else SlideInDp, spec, label = "plate-slide")
    val shown by animateFloatAsState(if (arrived) 1f else 0f, spec, label = "plate-alpha")
    Image(
        bitmap = bitmap,
        contentDescription = null,
        modifier = Modifier
            .offset { IntOffset((left + slide).dp.roundToPx(), top.dp.roundToPx()) }
            .size(width = width.dp, height = height.dp)
            .graphicsLayer { alpha = shown; clip = true },
        contentScale = ContentScale.FillBounds,
    )
}

private const val SlideInDp = 24f
