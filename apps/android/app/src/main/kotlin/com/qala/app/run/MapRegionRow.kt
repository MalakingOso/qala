package com.qala.app.run

import androidx.compose.foundation.clickable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.qala.app.AppContainer
import com.qala.app.BuildConfig
import com.qala.data.db.MetaEntity
import com.qala.data.db.MetaKeys
import com.qala.design.GroupRow
import com.qala.design.LinkButton
import com.qala.design.Qala
import com.qala.design.QalaText
import com.qala.design.QalaType
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private sealed interface Region {
    data object Missing : Region
    data class Present(val bytes: Long) : Region
    data class Fetching(val done: Long, val total: Long?) : Region
    data class Failed(val bytes: Long) : Region
}

/**
 * The Offline map area row of Running: the region and its size, or "Not downloaded". A tap
 * downloads `${serverUrl}/tiles/annarbor.pmtiles` with Range resume and a progress line; a tap on
 * a downloaded region offers Remove. The path lives in the install-local meta table, not in
 * synced settings. The region is a constant for now ([MapSetup]).
 */
@Composable
fun MapRegionRow(container: AppContainer) {
    val context = LocalContext.current
    val dest = remember { MapSetup.regionFile(context) }
    // A download lands in a .part file and is renamed when complete, so a cut one is never mistaken for a map.
    val part = remember { File(dest.parentFile, dest.name + ".part") }
    var region by remember { mutableStateOf<Region>(Region.Missing) }
    var confirmRemove by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val at = container.database.metaDao().get(MetaKeys.MAP_REGION_PATH)?.let(::File)
        val file = if (at != null && at.exists()) at else if (dest.exists()) {
            // Adopted: a region put there before the meta key existed.
            container.database.metaDao().put(MetaEntity(MetaKeys.MAP_REGION_PATH, dest.absolutePath))
            dest
        } else null
        region = if (file != null) Region.Present(file.length()) else Region.Missing
    }
    fun download() {
        confirmRemove = false
        container.scope.launch {
            val ok = fetchRegion("${BuildConfig.COACH_BASE_URL}/tiles/${MapSetup.REGION_FILE}", part, dest) { done, total ->
                region = Region.Fetching(done, total)
            }
            if (ok) {
                container.database.metaDao().put(MetaEntity(MetaKeys.MAP_REGION_PATH, dest.absolutePath))
                region = Region.Present(dest.length())
            } else {
                region = Region.Failed(part.length())
            }
        }
    }
    fun remove() {
        container.scope.launch {
            dest.delete()
            part.delete()
            container.database.metaDao().remove(MetaKeys.MAP_REGION_PATH)
            confirmRemove = false
            region = Region.Missing
        }
    }
    val (summary, action) = when (val r = region) {
        Region.Missing -> "Not downloaded" to "Get"
        is Region.Present -> if (confirmRemove) "Remove this map?" to "Yes" else "${MapSetup.REGION_NAME} · ${sizeText(r.bytes)}" to "Remove"
        is Region.Fetching -> (if (r.total != null && r.total > 0) "Downloading… ${((r.done * 100) / r.total).toInt()}%" else "Downloading…") to ""
        is Region.Failed -> "Download failed, tap to retry" to "Retry"
    }
    GroupRow(
        Modifier
            .clickable(role = Role.Button, onClickLabel = if (action.isEmpty()) summary else "$action offline map") {
                when (region) {
                    is Region.Present -> if (confirmRemove) remove() else confirmRemove = true
                    is Region.Fetching -> Unit
                    else -> download()
                }
            }
            .semantics { contentDescription = "Offline map, $summary" },
        last = true,
    ) {
        QalaText("Offline map", Modifier.weight(1f), QalaType.body, maxLines = 1)
        QalaText(summary, style = QalaType.hint, color = Qala.colors.fgMuted, maxLines = 1)
        if (action.isNotEmpty()) {
            LinkButton(
                action,
                onClick = {
                    when (region) {
                        is Region.Present -> if (confirmRemove) remove() else confirmRemove = true
                        is Region.Fetching -> Unit
                        else -> download()
                    }
                },
                Modifier.semantics { contentDescription = "$action the offline map" },
            )
        }
    }
}

private fun sizeText(bytes: Long): String =
    if (bytes >= 1_000_000) "%.1f MB".format(java.util.Locale.US, bytes / 1_000_000.0)
    else "%d KB".format(java.util.Locale.US, bytes / 1_000)

/**
 * Fetches [url] into [part], resuming it with Range, and renames it to [dest] once complete. Returns true on a complete file.
 * [onProgress] gets bytes written so far and the total when the server states one.
 */
private suspend fun fetchRegion(url: String, part: File, dest: File, onProgress: (Long, Long?) -> Unit): Boolean =
    withContext(Dispatchers.IO) {
        try {
            part.parentFile?.mkdirs()
            val existing = if (part.exists()) part.length() else 0L
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 30_000
                if (existing > 0) setRequestProperty("Range", "bytes=$existing-")
            }
            conn.connect()
            val append = conn.responseCode == HttpURLConnection.HTTP_PARTIAL
            if (conn.responseCode != HttpURLConnection.HTTP_OK && !append) return@withContext false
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
            if (total != null && part.length() < total) return@withContext false
            dest.delete()
            part.renameTo(dest)
        } catch (e: Exception) {
            false
        }
    }
