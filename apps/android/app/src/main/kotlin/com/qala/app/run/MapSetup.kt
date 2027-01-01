package com.qala.app.run

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.qala.app.BuildConfig
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.hypot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.maplibre.compose.style.BaseStyle

/** One downloaded map archive and what it covers: minLon, minLat, maxLon, maxLat. */
class MapRegion(val file: File, val bbox: DoubleArray) {
    val lat: Double get() = (bbox[1] + bbox[3]) / 2
    val lon: Double get() = (bbox[0] + bbox[2]) / 2

    /** Whether the point is on this map, at least [margin] degrees in from its edge. */
    fun holds(atLat: Double, atLon: Double, margin: Double = 0.0): Boolean =
        atLon >= bbox[0] + margin && atLon <= bbox[2] - margin && atLat >= bbox[1] + margin && atLat <= bbox[3] - margin
}

/**
 * The offline maps (M1, S73): `.pmtiles` regions under `filesDir/map`, each downloaded from the server (`/tiles/region`) for a place the
 * phone has been. They are never assets: a region is tens of megabytes. The style, glyphs and sprites are bundled in `assets/map/`.
 */
object MapSetup {
    /** What looking for a place's map came to. */
    enum class Fetch { Have, Unreachable, Failed }

    /** Bumped when a region arrives or goes, so a map on screen looks again. */
    var version by mutableIntStateOf(0)
        private set

    /** The percent done of the download in flight, null when there is none. */
    var downloading by mutableStateOf<Int?>(null)
        private set

    private val lock = Mutex()

    /** The places already looked up: each is tried once while the app runs, unless the lifter asks. */
    private val tried: MutableSet<String> = ConcurrentHashMap.newKeySet()

    private fun dir(context: Context) = File(context.filesDir, "map")

    /** Every region on the phone, its bounds read from the archive's own header. */
    fun regions(context: Context): List<MapRegion> =
        dir(context).listFiles { f -> f.name.endsWith(".pmtiles") }.orEmpty().mapNotNull(::regionOf)

    /** The region holding a point, the most centred one when two do. */
    fun covering(context: Context, lat: Double, lon: Double, margin: Double = 0.0): MapRegion? =
        regions(context).filter { it.holds(lat, lon, margin) }.minByOrNull { hypot(it.lat - lat, it.lon - lon) }

    fun remove(region: MapRegion) {
        region.file.delete()
        version++
    }

    /**
     * Downloads the map around a point when none holds it with room to spare. A place is tried once per app run; [retry] tries again.
     * Call it from a scope that outlives the screen: a download is not to be cut off by leaving it.
     */
    suspend fun ensure(context: Context, lat: Double, lon: Double, retry: Boolean = false): Fetch {
        // The server's grid. Only the snapped point is sent.
        val gridLat = Math.round(lat / Grid) * Grid
        val gridLon = Math.round(lon / Grid) * Grid
        val name = "at_%.2f_%.2f.pmtiles".format(Locale.US, gridLat, gridLon)
        if (!tried.add(name) && !retry) return Fetch.Failed
        return withContext(Dispatchers.IO) {
            lock.withLock {
                if (covering(context, lat, lon, EdgeMargin) != null) return@withLock Fetch.Have
                val dest = File(dir(context), name)
                val url = "%s/tiles/region?lat=%.2f&lon=%.2f".format(Locale.US, BuildConfig.COACH_BASE_URL, gridLat, gridLon)
                downloading = 0
                val result = fetch(url, File(dir(context), "$name.part"), dest) { done, total ->
                    if (total != null && total > 0) downloading = (done * 100 / total).toInt()
                }
                downloading = null
                if (result == Fetch.Have) version++
                result
            }
        }
    }

    /**
     * The bundled style with a region archive's path in it: `pmtiles://file://` reads it from
     * device storage, `asset://` the bundled glyphs and sprites. Plain text substitution keeps the
     * style a static asset while the archive path stays dynamic.
     */
    fun baseStyle(context: Context, archive: File): BaseStyle {
        val template = context.assets.open("map/style.json").bufferedReader().use { it.readText() }
        val style = KitMap.fold(template) { s, (from, to) -> s.replace(from, to) }
        return BaseStyle.Json(style.replace("__PMTILES_URL__", "pmtiles://file://${archive.absolutePath}"))
    }

    /** A PMTiles v3 header holds the bounds as four little-endian int32s, degrees times ten million, from byte 102. */
    private fun regionOf(file: File): MapRegion? = try {
        val head = ByteArray(127)
        DataInputStream(file.inputStream()).use { it.readFully(head) }
        val at = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN)
        if (String(head, 0, 7) != "PMTiles") null
        else MapRegion(file, DoubleArray(4) { at.getInt(102 + 4 * it) / 1e7 })
    } catch (e: IOException) {
        null
    }

    /**
     * Fetches [url] into [part], resuming it with Range, and renames it to [dest] once complete. [onProgress] gets bytes written so far
     * and the total when the server states one.
     */
    private fun fetch(url: String, part: File, dest: File, onProgress: (Long, Long?) -> Unit): Fetch {
        part.parentFile?.mkdirs()
        val existing = if (part.exists()) part.length() else 0L
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 180_000          // the server cuts a new region before it answers
            if (existing > 0) setRequestProperty("Range", "bytes=$existing-")
        }
        val code = try {
            conn.responseCode
        } catch (e: IOException) {
            return Fetch.Unreachable
        }
        val append = code == HttpURLConnection.HTTP_PARTIAL
        if (code != HttpURLConnection.HTTP_OK && !append) {
            part.delete()
            return Fetch.Failed
        }
        return try {
            if (!append) part.delete()
            val total = conn.headerFields["Content-Range"]?.firstOrNull()?.substringAfterLast('/')?.toLongOrNull()
                ?: conn.contentLengthLong.takeIf { it > 0 }?.let { it + if (append) existing else 0 }
            RandomAccessFile(part, "rw").use { out ->
                if (append) out.seek(existing)
                val buf = ByteArray(64 * 1024)
                var done = if (append) existing else 0L
                conn.inputStream.use { input ->
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        onProgress(done, total)
                    }
                }
            }
            if (total != null && part.length() < total) Fetch.Failed
            else if (part.renameTo(dest)) Fetch.Have else Fetch.Failed
        } catch (e: IOException) {
            Fetch.Failed
        }
    }
}

/** The bundled style's colours and the kit's for the same ground: land, park, water, buildings, paths, casing, roads and other areas. */
private val KitMap = listOf(
    "#F4ECDF" to "#D6C9B1", "#D5E2B8" to "#B9BF92", "#9FD3D0" to "#9FB8B6", "#E7DAC5" to "#CABB9F",
    "#D6C5A9" to "#BFAE8F", "#CBB797" to "#8D7D64", "#FFFFFF" to "#EFE7D6", "#EFE3CF" to "#CABB9F",
)

private const val Grid = 0.05

/** A point this near a region's edge (about 2 km) counts as off it, so the map arrives before the runner reaches the blank. */
private const val EdgeMargin = 0.02
