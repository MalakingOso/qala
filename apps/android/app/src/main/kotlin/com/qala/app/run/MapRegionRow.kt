package com.qala.app.run

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.location.LocationRequest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.qala.app.AppContainer
import com.qala.design.GroupRow
import com.qala.design.LinkButton
import com.qala.design.Qala
import com.qala.design.QalaText
import com.qala.design.QalaType
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The offline maps of Running: a row that downloads the map for where the phone is, and one per downloaded region with its size and
 * Remove (asked twice). Regions also arrive by themselves when a run starts somewhere without one ([MapSetup]).
 */
@Composable
fun MapRegionRow(container: AppContainer) {
    val context = LocalContext.current.applicationContext
    var note by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<String?>(null) }
    val regions by produceState(emptyList<Pair<MapRegion, String>>(), MapSetup.version) {
        value = withContext(Dispatchers.IO) { MapSetup.regions(context).map { it to placeName(context, it) } }
    }
    fun download() {
        note = "Finding where you are…"
        locate(context) { at ->
            if (at == null) {
                note = "No location fix. Try outdoors."
            } else {
                note = null
                container.scope.launch {
                    note = when (MapSetup.ensure(context, at.latitude, at.longitude, retry = true)) {
                        MapSetup.Fetch.Have -> "The map for here is downloaded."
                        MapSetup.Fetch.Unreachable -> "Server unreachable. Is Tailscale on?"
                        MapSetup.Fetch.Failed -> "Download failed. Try again."
                    }
                }
            }
        }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        if (granted.values.any { it }) download() else note = "Allow location to get the map for here."
    }
    val percent = MapSetup.downloading
    Column {
        GroupRow(last = regions.isEmpty()) {
            Column(Modifier.weight(1f)) {
                QalaText("Offline map", style = QalaType.body, maxLines = 1)
                QalaText(
                    percent?.let { "Downloading… $it%" } ?: note ?: if (regions.isEmpty()) "Not downloaded" else "Downloaded for ${regions.size} ${if (regions.size == 1) "area" else "areas"}",
                    style = QalaType.hint,
                    color = Qala.colors.fgMuted,
                )
            }
            if (percent == null) {
                LinkButton(
                    "Get for here",
                    onClick = {
                        if (granted(context, Manifest.permission.ACCESS_COARSE_LOCATION)) download()
                        else ask.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                    },
                    Modifier.semantics { contentDescription = "Download map for my location" },
                )
            }
        }
        regions.forEachIndexed { i, (region, name) ->
            val asking = confirm == region.file.name
            GroupRow(last = i == regions.lastIndex) {
                QalaText(if (asking) "Remove this map?" else name, Modifier.weight(1f), QalaType.body, maxLines = 1)
                QalaText("%.0f MB".format(Locale.US, region.file.length() / 1_000_000.0), style = QalaType.hint, color = Qala.colors.fgMuted)
                LinkButton(
                    if (asking) "Yes" else "Remove",
                    onClick = { if (asking) MapSetup.remove(region) else confirm = region.file.name },
                    Modifier.semantics { contentDescription = "Remove the map of $name" },
                )
            }
        }
    }
}

/** The town at the middle of a region, else its coordinates. Blocking: call it off the main thread. */
@Suppress("DEPRECATION")
private fun placeName(context: Context, region: MapRegion): String = runCatching {
    Geocoder(context).getFromLocation(region.lat, region.lon, 1)?.firstOrNull()?.locality
}.getOrNull() ?: "%.2f, %.2f".format(Locale.US, region.lat, region.lon)

/** One position, now: null when none could be had. */
@SuppressLint("MissingPermission")
private fun locate(context: Context, done: (Location?) -> Unit) {
    val manager = context.getSystemService(LocationManager::class.java)
    val provider = if (manager.hasProvider(LocationManager.FUSED_PROVIDER)) LocationManager.FUSED_PROVIDER else LocationManager.GPS_PROVIDER
    // High accuracy on purpose: the default is balanced, which the fused provider answers from wifi and cells only, so without those it
    // never answers, however good the GPS.
    val request = LocationRequest.Builder(1_000).setQuality(LocationRequest.QUALITY_HIGH_ACCURACY).setDurationMillis(30_000).build()
    try {
        manager.getCurrentLocation(provider, request, null, context.mainExecutor) { done(it) }
    } catch (e: SecurityException) {
        done(null)
    }
}
