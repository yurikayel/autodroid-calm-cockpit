package com.example.autodroid.feature.weather.ui

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import com.example.autodroid.R
import com.example.autodroid.feature.weather.domain.model.DailyForecast
import com.example.autodroid.feature.weather.domain.model.Location
import com.example.autodroid.feature.weather.domain.model.RankedActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.time.Duration.Companion.milliseconds

/**
 * Renders [ShareWeatherFlyer] into a [androidx.compose.ui.graphics.layer.GraphicsLayer],
 * captures a PNG bitmap, and launches the system share sheet.
 *
 * Kept in the UI layer so domain stays free of Android Intents.
 */
@Composable
internal fun ShareWeatherCapture(
    location: Location,
    days: List<DailyForecast>,
    selectedDayIndex: Int,
    rankedActivities: List<RankedActivity>,
    onComplete: (ShareWeatherOutcome) -> Unit,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    val context = LocalContext.current
    val graphicsLayer = rememberGraphicsLayer()
    var laidOut by remember { mutableIntStateOf(0) }
    val currentOnComplete by rememberUpdatedState(onComplete)

    // Transparent dialog gives the card a real window to measure/draw into before capture.
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .drawWithContent {
                    val contentDrawScope = this
                    graphicsLayer.record {
                        contentDrawScope.drawContent()
                    }
                    // Keep a faint draw so the layer is valid; dialog is brief and mostly unnoticed.
                    drawLayer(graphicsLayer)
                }
                .onGloballyPositioned { laidOut++ }
        ) {
            ShareWeatherFlyer(
                location = location,
                days = days,
                selectedDayIndex = selectedDayIndex,
                rankedActivities = rankedActivities
            )
        }
    }

    // Keyed on Unit so later layout passes cannot restart (and strand) the capture. The whole
    // capture is time-boxed, PNG work runs on [ioDispatcher], and [onComplete] always fires.
    LaunchedEffect(Unit) {
        var outcome = ShareWeatherOutcome(shared = false)
        try {
            outcome = withTimeoutOrNull(SHARE_CAPTURE_TIMEOUT_MS.milliseconds) {
                snapshotFlow { laidOut }.first { it > 0 }
                // Let Compose finish recording into the graphics layer.
                delay(64.milliseconds)
                val bitmap = graphicsLayer.toImageBitmap().asAndroidBitmap()
                val prepared = withContext(ioDispatcher) {
                    prepareShareImage(context, bitmap, location.name)
                }
                prepared?.let {
                    startShareChooser(context, it.file, location.name)
                    ShareWeatherOutcome(shared = true, savedToDownloads = it.savedToDownloads)
                }
            } ?: ShareWeatherOutcome(shared = false)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            outcome = ShareWeatherOutcome(shared = false)
        } finally {
            currentOnComplete(outcome)
        }
    }
}

/** Cached PNG ready for the share sheet, plus whether a Downloads copy was written. */
internal class PreparedShareImage(val file: File, val savedToDownloads: Boolean)

/**
 * Blocking file work for a share: writes [bitmap] to the cache for FileProvider and copies it
 * into Downloads when possible (a Downloads failure does not prevent sharing). Call off the
 * main thread. Returns null when the cache PNG cannot be written.
 */
internal fun prepareShareImage(context: Context, bitmap: Bitmap, cityName: String): PreparedShareImage? {
    return try {
        val file = writeSharePng(context, bitmap) ?: return null
        val savedToDownloads = saveBitmapToDownloads(
            context,
            bitmap,
            buildDownloadsFileName(cityName)
        )
        PreparedShareImage(file, savedToDownloads)
    } catch (_: Exception) {
        null
    }
}

/** Compresses [bitmap] as PNG into the app cache; returns null if compression fails. */
private fun writeSharePng(context: Context, bitmap: Bitmap): File? {
    val dir = File(context.cacheDir, "shared_images").apply { mkdirs() }
    val file = File(dir, "weather_share_${System.currentTimeMillis()}.png")
    FileOutputStream(file).use { out ->
        if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) return null
    }
    return file
}

/** Launches the system share sheet for the cached PNG, granting read URI permission. */
private fun startShareChooser(context: Context, file: File, cityName: String) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, context.getString(R.string.share_weather_subject, cityName))
        putExtra(Intent.EXTRA_TEXT, context.getString(R.string.share_weather_text, cityName))
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(
        Intent.createChooser(send, context.getString(R.string.share_weather_chooser))
    )
}

/**
 * Saves [bitmap] into the public Downloads folder through MediaStore (API 29+, which is the
 * app's minSdk, so no storage permission is needed).
 */
internal fun saveBitmapToDownloads(context: Context, bitmap: Bitmap, fileName: String): Boolean {
    return try {
        saveBitmapToDownloadsMediaStore(context, bitmap, fileName)
    } catch (_: Exception) {
        false
    }
}

/** Writes into MediaStore Downloads without a storage permission. */
private fun saveBitmapToDownloadsMediaStore(
    context: Context,
    bitmap: Bitmap,
    fileName: String
): Boolean {
    val resolver = context.contentResolver
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
        put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
        put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    }
    val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return false
    val success = runCatching {
        val wrote = resolver.openOutputStream(uri)?.use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        } == true
        if (wrote) {
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            true
        } else {
            resolver.delete(uri, null, null)
            false
        }
    }.getOrElse {
        runCatching { resolver.delete(uri, null, null) }
        false
    }
    return success
}

/** Builds `AutoDroid_{city}_{yyyy-MM-dd}.png` for Downloads and share cache files. */
internal fun buildDownloadsFileName(cityName: String, date: Date = Date()): String {
    val city = sanitizeCityForFilename(cityName)
    val datePart = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(date)
    return "AutoDroid_${city}_$datePart.png"
}

/** Keeps alphanumeric characters from [cityName] so the file name is filesystem-safe. */
internal fun sanitizeCityForFilename(cityName: String): String {
    val sanitized = cityName
        .replace(Regex("[^A-Za-z0-9]+"), "_")
        .trim('_')
        .take(40)
    return sanitized.ifEmpty { "City" }
}

/** Capture budget; the ViewModel watchdog is longer and only catches a capture that never ran. */
private const val SHARE_CAPTURE_TIMEOUT_MS = 10_000
