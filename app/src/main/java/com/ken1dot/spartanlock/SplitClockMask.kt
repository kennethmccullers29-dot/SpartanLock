package com.ken1dot.spartanlock

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalInspectionMode
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.WeakHashMap

private val splitMaskCache = WeakHashMap<Bitmap, Bitmap>()

private fun cachedSplitClockMask(source: Bitmap): Bitmap? {
    synchronized(splitMaskCache) { splitMaskCache[source]?.let { return it } }
    val mask = splitClockMask(source) ?: return null
    synchronized(splitMaskCache) {
        return splitMaskCache[source] ?: mask.also { splitMaskCache[source] = it }
    }
}

private fun splitClockMask(source: Bitmap): Bitmap? {
    val width = minOf(source.width, 512)
    val height = (source.height.toLong() * width / source.width).toInt().coerceAtLeast(1)
    val scaled = Bitmap.createScaledBitmap(source, width, height, true)
    val readable = if (Build.VERSION.SDK_INT >= 26 && scaled.config == Bitmap.Config.HARDWARE)
        scaled.copy(Bitmap.Config.ARGB_8888, false) else scaled
    val segmenter = SubjectSegmentation.getClient(
        SubjectSegmenterOptions.Builder().enableForegroundConfidenceMask().build()
    )
    return try {
        val mask = Tasks.await(segmenter.process(InputImage.fromBitmap(readable, 0)))
            .foregroundConfidenceMask ?: return null
        IntArray(width * height) { index ->
            ((mask.get(index) * 255f).toInt().coerceIn(0, 255) shl 24) or 0x00FFFFFF
        }.let { Bitmap.createBitmap(it, width, height, Bitmap.Config.ARGB_8888) }
    } catch (_: Exception) {
        null
    } finally {
        segmenter.close()
    }
}

@Composable
internal fun rememberSplitClockMask(source: Bitmap?, enabled: Boolean): Bitmap? {
    fun build(bitmap: Bitmap): Bitmap? = try {
        cachedSplitClockMask(bitmap)
    } catch (_: RuntimeException) {
        null
    }
    val cached = remember(source, enabled) {
        if (enabled && source != null) synchronized(splitMaskCache) { splitMaskCache[source] } else null
    }
    if (cached != null) return cached
    if (LocalInspectionMode.current) {
        return remember(source, enabled) { if (enabled && source != null) build(source) else null }
    }
    val result = produceState<Pair<Bitmap, Bitmap?>?>(null, source, enabled) {
        value = null
        if (enabled && source != null) {
            value = withContext(Dispatchers.Default) { source to build(source) }
        }
    }.value
    return result?.takeIf { enabled && it.first === source }?.second
}
