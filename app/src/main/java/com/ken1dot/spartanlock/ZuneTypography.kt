package com.ken1dot.spartanlock

import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.semantics.clearAndSetSemantics
import java.util.Date
import java.util.Locale
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.res.ResourcesCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.random.Random

/** Observe the launcher's read-only settings bridge; older/missing launchers keep the classic layout. */
@Composable
internal fun rememberZuneTextEnabled(): Boolean {
    val resolver = LocalContext.current.contentResolver
    var enabled by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    DisposableEffect(resolver) {
        val uri = Uri.parse("content://com.ken1dot.spartanlauncher.accent/lock-settings")
        fun refresh() {
            scope.launch {
                enabled = withContext(Dispatchers.IO) {
                    try {
                        resolver.query(uri, null, null, null, null)?.use {
                            it.moveToFirst() && it.getColumnIndex("zune_text_enabled").let { index ->
                                index >= 0 && it.getInt(index) != 0
                            }
                        } ?: false
                    } catch (_: RuntimeException) { false }
                }
            }
        }
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { refresh() }
        }
        val registered = try {
            resolver.registerContentObserver(uri, false, observer)
            true
        } catch (_: RuntimeException) { false }
        refresh()
        onDispose { if (registered) resolver.unregisterContentObserver(observer) }
    }
    return enabled
}

private const val DiagonalSeconds = 72f
private const val HorizontalSeconds = 32f
private const val CycleSeconds = DiagonalSeconds + HorizontalSeconds

@Composable
internal fun ZuneTypography(media: LockMedia, now: Date, modifier: Modifier = Modifier) {
    val elapsed = remember(media.mediaId, media.title, media.artist, media.album) {
        val diagonal = Random.nextBoolean()
        val start = if (diagonal) 0f else DiagonalSeconds
        val duration = if (diagonal) DiagonalSeconds else HorizontalSeconds
        Animatable(start + 2f + Random.nextFloat() * (duration - 4f))
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(elapsed, media.isPlaying, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            if (!media.isPlaying) return@repeatOnLifecycle
            while (true) {
                val remainingMillis = ((CycleSeconds - elapsed.value) * 1000f).toInt().coerceAtLeast(1)
                elapsed.animateTo(CycleSeconds, tween(remainingMillis, easing = LinearEasing))
                elapsed.snapTo(0f)
            }
        }
    }
    val playbackTime = remember(now, media.playbackState) {
        val state = media.playbackState ?: return@remember ""
        if (state.position < 0L) return@remember ""
        val progress = if (media.isPlaying && state.lastPositionUpdateTime > 0L) {
            (SystemClock.elapsedRealtime() - state.lastPositionUpdateTime).coerceAtLeast(0L) *
                state.playbackSpeed.toDouble()
        } else 0.0
        val seconds = (state.position + progress.toLong()).coerceAtLeast(0L) / 1000L
        "${seconds / 60L}:${(seconds % 60L).toString().padStart(2, '0')}"
    }
    ZuneTypographyFrame(media, playbackTime, remember(elapsed) { { elapsed.value } }, modifier)
}

private data class ZuneRun(val text: String, val typeface: Typeface, val size: Float, val width: Float)

@Composable
private fun ZuneTypographyFrame(
    media: LockMedia,
    playbackTime: String,
    elapsed: () -> Float,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val thin = remember(context) {
        ResourcesCompat.getFont(context, R.font.selawik_light)
            ?: Typeface.create("sans-serif-thin", Typeface.NORMAL)
    }
    val bold = remember(context) {
        ResourcesCompat.getFont(context, R.font.selawik_bold)
            ?: Typeface.create("sans-serif", Typeface.BOLD)
    }
    fun display(value: String) = value.trim().replace(Regex("\\s+"), " ").uppercase(Locale.ROOT)
    val title = remember(media.title) { display(media.title) }
    val artist = remember(media.artist) { display(media.artist) }
    val album = remember(media.album, title) { display(media.album).ifBlank { title } }
    val cover = remember(media.artwork) { media.artwork?.asAndroidBitmap() }
    val artistPhoto = remember(media.artistArtwork) { media.artistArtwork?.asAndroidBitmap() }

    Spacer(modifier.fillMaxSize().clipToBounds().clearAndSetSemantics { }.drawWithCache {
        val scale = size.width / 480f
        val height = if (scale > 0f) size.height / scale else 0f
        val diagonalExtent = hypot(240f, height / 2f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            if (media.isSpotify && (cover != null || artistPhoto != null)) {
                setShadowLayer(7f, 0f, 2f, 0xDC000000.toInt())
            }
        }
        val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val destination = RectF()

        fun run(value: String, typeface: Typeface, textSize: Float): ZuneRun? {
            if (value.isBlank()) return null
            paint.typeface = typeface
            paint.textSize = textSize
            return ZuneRun(value, typeface, textSize, paint.measureText(value))
        }
        val upperAlbum = listOfNotNull(run(album, bold, 110f))
        val artistAlbum = listOfNotNull(run(artist, thin, 79f), run(album, bold, 79f))
        val oversizedTitle = listOfNotNull(run(title, thin, 396f))
        val trackProgress = listOfNotNull(run(title, thin, 36f), run(playbackTime, bold, 36f))
        val largeProgress = listOfNotNull(run(playbackTime, thin, 82f))
        val horizontalAlbum = listOfNotNull(run(album, thin, 84f))
        val horizontalTrack = listOfNotNull(run(title, bold, 88f), run(playbackTime, thin, 82f))
        val horizontalArtist = listOfNotNull(run(artist, thin, 84f))

        onDrawBehind {
            if (scale <= 0f || height <= 0f) return@onDrawBehind
            val canvas = drawContext.canvas.nativeCanvas
            val time = elapsed()
            val diagonal = time < DiagonalSeconds
            val phase = if (diagonal) time else time - DiagonalSeconds
            val duration = if (diagonal) DiagonalSeconds else HorizontalSeconds
            val alpha = (255 * minOf(phase / 0.85f, (duration - phase) / 0.85f, 1f)
                .coerceIn(0f, 1f)).toInt()
            val edge = if (diagonal) diagonalExtent else 240f
            canvas.save()
            canvas.scale(scale, scale)
            canvas.translate(240f, height / 2f)
            if (diagonal) canvas.rotate(45f)

            fun crawl(runs: List<ZuneRun>, y: Float, travel: Float, gap: Float = 30f) {
                if (runs.isEmpty()) return
                val stride = runs.sumOf { (it.width + gap).toDouble() }.toFloat()
                var x = edge - travel
                if (x < -edge) x += floor((-edge - x) / stride) * stride
                paint.alpha = alpha
                while (x < edge) {
                    for (text in runs) {
                        paint.typeface = text.typeface
                        paint.textSize = text.size
                        canvas.drawText(text.text, x, y, paint)
                        x += text.width + gap
                    }
                }
            }

            fun artwork(bitmap: Bitmap?, progress: Float, y: Float, side: Float) {
                if (bitmap == null || progress !in 0f..1f) return
                val x = (edge + side / 2f) * (1f - 2f * progress)
                val fit = side / maxOf(bitmap.width, bitmap.height)
                val halfWidth = bitmap.width * fit / 2f
                val halfHeight = bitmap.height * fit / 2f
                destination.set(x - halfWidth, y - halfHeight, x + halfWidth, y + halfHeight)
                bitmapPaint.alpha = (alpha * 0.87f).toInt()
                canvas.drawBitmap(bitmap, null, destination, bitmapPaint)
            }

            if (diagonal) {
                val middle = height * 0.08f
                artwork(cover ?: artistPhoto, phase / 16f, middle - 183f, 194f)
                artwork(artistPhoto ?: cover, (phase - 52f) / 18f, middle - 183f, 194f)
                crawl(oversizedTitle, middle + 295f, 315f + phase * 81f, gap = 88f)
                crawl(artistAlbum, middle, 130f + phase * 74f)
                crawl(upperAlbum, middle - height * 0.37f, (phase - 15f) * 69f)
                crawl(trackProgress, middle - 66f, (phase - 39f) * 65f, gap = 18f)
                crawl(largeProgress, middle - height * 0.27f, (phase - 56f) * 51f, gap = 330f)
            } else {
                val middle = -height * 0.02f
                artwork(cover ?: artistPhoto, (phase - 8f) / 23f, middle + 205f, 220f)
                crawl(horizontalAlbum, middle - 72f, 72f + phase * 64f)
                crawl(horizontalTrack, middle, 120f + phase * 83f)
                crawl(horizontalArtist, middle + 72f, 37f + phase * 59f)
            }
            canvas.restore()
        }
    })
}

@androidx.compose.ui.tooling.preview.Preview(widthDp = 412, heightDp = 640, backgroundColor = 0xFF08090B, showBackground = true)
@Composable
private fun ZuneTypographyPreview() {
    ZuneTypographyFrame(
        LockMedia(
            "So Heavy I Fell Through the Earth", "Grimes", null, album = "Miss Anthropocene",
            isPlaying = false, canSkipPrevious = true, canSkipNext = true
        ),
        "1:30",
        { 60f }
    )
}

