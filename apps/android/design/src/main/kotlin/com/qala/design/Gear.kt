package com.qala.design

import android.content.res.Resources
import android.graphics.ImageDecoder
import android.util.LruCache
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * One of the owner's equipment renders (DECISIONS L14) scaled to fit inside [width] by [height], keeping its shape, as
 * the web's `GearImage` does. A decorative picture next to a row that names the thing, so it has no description. A bar is
 * silver on a dark ground ([onDark]) and black on a light one.
 */
@Composable
fun GearImage(gear: QalaGear, modifier: Modifier = Modifier, width: Dp = 72.dp, height: Dp = 44.dp, onDark: Boolean = Qala.onDark) {
    val k = minOf(width.value / gear.width, height.value / gear.height)
    val resources = LocalResources.current
    val px = with(LocalDensity.current) { (gear.width * k).dp.roundToPx() }
    val drawable = if (onDark) gear.onDark else gear.drawable
    Image(
        bitmap = remember(drawable, px) { decoded(resources, drawable, px) },
        contentDescription = null,
        modifier = modifier.size((gear.width * k).dp, (gear.height * k).dp),
        contentScale = ContentScale.Fit,
    )
}

private val Decoded = LruCache<Pair<Int, Int>, ImageBitmap>(16)

/** A render decoded to the [width] in pixels it is drawn at. The file is large enough for the workout page, and shrunk on the GPU to a row's thumbnail its thin tubes break up. */
private fun decoded(resources: Resources, @DrawableRes drawable: Int, width: Int): ImageBitmap =
    Decoded[drawable to width] ?: ImageDecoder.decodeBitmap(ImageDecoder.createSource(resources, drawable)) { decoder, info, _ ->
        val full = info.size
        if (width in 1 until full.width) decoder.setTargetSize(width, (full.height * width / full.width).coerceAtLeast(1))
    }.asImageBitmap().also { Decoded.put(drawable to width, it) }

/** A fixed-size slot for a render, so rows line up whether or not the item has one. */
@Composable
fun GearSlot(gear: QalaGear?, modifier: Modifier = Modifier, width: Dp = 72.dp, height: Dp = 44.dp, onDark: Boolean = Qala.onDark) {
    Box(modifier.size(width, height), contentAlignment = Alignment.Center) {
        if (gear != null) GearImage(gear, width = width, height = height, onDark = onDark)
    }
}
