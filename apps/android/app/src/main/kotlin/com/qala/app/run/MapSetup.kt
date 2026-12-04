package com.qala.app.run

import android.content.Context
import java.io.File
import org.maplibre.compose.style.BaseStyle

/**
 * The offline map region (M1): one region for now, Ann Arbor, Michigan. The `.pmtiles` archive is
 * downloaded to [regionFile] (the app's files dir, never assets: it is 10 MB and it changes when
 * the region does); the style, glyphs and sprites are bundled in `assets/map/`. Swapping the
 * region later is one extract command plus [REGION_NAME], [REGION_FILE] and [REGION_BBOX].
 */
object MapSetup {
    /** The region name shown in Settings. The only region for now. */
    const val REGION_NAME = "Ann Arbor"

    /** The archive name under `filesDir/map/` and under the repo's `tiles/` dir. */
    const val REGION_FILE = "annarbor.pmtiles"

    /** minLon, minLat, maxLon, maxLat: the city limits plus a few km margin, extract `--maxzoom 15`. */
    val REGION_BBOX = doubleArrayOf(-83.90, 42.18, -83.60, 42.38)

    /** The planet build the region was extracted from. */
    const val REGION_SOURCE = "https://build.protomaps.com/20261130.pmtiles"

    /** Where the region archive lives on this install. */
    fun regionFile(context: Context): File = File(File(context.filesDir, "map"), REGION_FILE)

    /**
     * The bundled style with the region archive's path in it: `pmtiles://file://` reads it from
     * device storage, `asset://` the bundled glyphs and sprites. Plain text substitution keeps the
     * style a static asset while the archive path stays dynamic.
     */
    fun baseStyle(context: Context, archive: File = regionFile(context)): BaseStyle {
        val template = context.assets.open("map/style.json").bufferedReader().use { it.readText() }
        return BaseStyle.Json(template.replace("__PMTILES_URL__", "pmtiles://file://${archive.absolutePath}"))
    }
}
