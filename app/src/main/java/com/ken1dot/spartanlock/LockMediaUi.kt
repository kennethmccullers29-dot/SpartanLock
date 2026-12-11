package com.ken1dot.spartanlock

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.Image
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import android.content.Intent
import android.net.Uri

@Composable
internal fun LockMediaArtwork(
    media: LockMedia?,
    image: ImageBitmap?,
    alignForDepth: Boolean,
    modifier: Modifier = Modifier
) {
    if (image == null) return
    val transition = rememberInfiniteTransition(label = "Artist artwork drift")
    val horizontal by transition.animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(14_000), RepeatMode.Reverse),
        label = "Horizontal artwork drift"
    )
    val vertical by transition.animateFloat(
        initialValue = 1f,
        targetValue = -1f,
        animationSpec = infiniteRepeatable(tween(19_000), RepeatMode.Reverse),
        label = "Vertical artwork drift"
    )
    // Alternate album art with the artist picture (when the session provides one) via a slow crossfade.
    val artist = if (alignForDepth) null else media?.artistArtwork?.takeUnless { it === image }
    val showArtist = remember(media?.title, media?.artist, media?.album) { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(showArtist, artist != null, media?.isPlaying) {
        showArtist.value = false
        if (artist == null || media?.isPlaying != true) return@LaunchedEffect
        while (true) { kotlinx.coroutines.delay(12_000); showArtist.value = !showArtist.value }
    }
    val artistAlpha by androidx.compose.animation.core.animateFloatAsState(
        if (showArtist.value && artist != null) 1f else 0f, tween(1_400), label = "Artist crossfade")
    Box(modifier.fillMaxSize().clipToBounds()) {
        val baseAlpha = if (artist == null) 1f else 1f - artistAlpha
        listOfNotNull(image to baseAlpha, artist?.let { it to artistAlpha }).forEach { (bmp, a) ->
        if (a > 0.001f) Image(
            bitmap = bmp,
            filterQuality = androidx.compose.ui.graphics.FilterQuality.High,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().graphicsLayer {
                alpha = a
                if (media?.artwork != null && !alignForDepth) {
                    scaleX = 1.16f
                    scaleY = 1.16f
                    if (media.isPlaying) {
                        translationX = horizontal * 20.dp.toPx()
                        translationY = vertical * 14.dp.toPx()
                    }
                }
            }
        )
        }
    }
}

@Composable
internal fun LockPausedArtworkSetting() {
    val context = LocalContext.current
    val preferences = remember(context) { context.getSharedPreferences("lock_theme", android.content.Context.MODE_PRIVATE) }
    val hide = rememberHideMusicArtworkWhenPaused()
    Row(Modifier.fillMaxWidth().padding(top = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Hide music artwork while paused", color = Color.White,
                fontFamily = SelawikFamily, fontSize = 13.sp)
            Text("Show the lock screen wallpaper instead", color = Color(0xFF999999),
                fontFamily = SelawikFamily, fontSize = 11.sp)
        }
        Switch(checked = hide, onCheckedChange = {
            preferences.edit().putBoolean("hide_music_artwork_paused", it).apply()
        })
    }
}

@Composable
internal fun rememberHideMusicArtworkWhenPaused(): Boolean {
    val context = LocalContext.current
    val preferences = remember(context) { context.getSharedPreferences("lock_theme", android.content.Context.MODE_PRIVATE) }
    var hide by remember(preferences) { mutableStateOf(preferences.getBoolean("hide_music_artwork_paused", false)) }
    DisposableEffect(preferences) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "hide_music_artwork_paused") hide = preferences.getBoolean(key, false)
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return hide
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LockMediaControls(media: LockMedia) {
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth()) {
        Text(
            text = media.title,
            color = Color.White,
            fontFamily = SelawikFamily,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.fillMaxWidth().basicMarquee(),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip
        )
        if (media.artist.isNotBlank()) {
            Text(
                text = media.artist,
                color = Color.White.copy(alpha = 0.84f),
                fontFamily = SelawikFamily,
                fontSize = 13.sp,
                modifier = Modifier.fillMaxWidth().basicMarquee(),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip
            )
        }
        Spacer(Modifier.height(7.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            MediaButton("Previous track", MediaGlyph.Previous, media.canSkipPrevious) {
                LockMediaStore.previous()
            }
            MediaButton(
                if (media.isPlaying) "Pause" else "Play",
                if (media.isPlaying) MediaGlyph.Pause else MediaGlyph.Play,
                true
            ) {
                LockMediaStore.togglePlayback()
            }
            MediaButton("Next track", MediaGlyph.Next, media.canSkipNext) {
                LockMediaStore.next()
            }
        }
        media.spotifyArtistUrl?.let { artistUrl ->
            Text(
                "View artist on Spotify",
                color = Color.White.copy(alpha = 0.78f),
                fontFamily = SelawikFamily,
                fontSize = 11.sp,
                modifier = Modifier.padding(top = 4.dp).clickable {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(artistUrl)))
                }
            )
        }
    }
}

private enum class MediaGlyph { Previous, Play, Pause, Next }

@Composable
private fun MediaButton(
    label: String,
    glyph: MediaGlyph,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier.size(40.dp).clickable(
            enabled = enabled,
            onClickLabel = label,
            onClick = onClick
        ),
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.size(22.dp).graphicsLayer { alpha = if (enabled) 1f else 0.4f }) {
            when (glyph) {
                MediaGlyph.Play -> triangle(0.2f, 0.15f, 0.8f, 0.5f, 0.2f, 0.85f)
                MediaGlyph.Pause -> {
                    drawRect(Color.White, Offset(size.width * 0.2f, size.height * 0.17f),
                        Size(size.width * 0.2f, size.height * 0.66f))
                    drawRect(Color.White, Offset(size.width * 0.6f, size.height * 0.17f),
                        Size(size.width * 0.2f, size.height * 0.66f))
                }
                MediaGlyph.Previous -> {
                    drawRect(Color.White, Offset(size.width * 0.14f, size.height * 0.16f),
                        Size(size.width * 0.11f, size.height * 0.68f))
                    triangle(0.79f, 0.16f, 0.27f, 0.5f, 0.79f, 0.84f)
                }
                MediaGlyph.Next -> {
                    triangle(0.21f, 0.16f, 0.73f, 0.5f, 0.21f, 0.84f)
                    drawRect(Color.White, Offset(size.width * 0.75f, size.height * 0.16f),
                        Size(size.width * 0.11f, size.height * 0.68f))
                }
            }
        }
    }
}

private fun DrawScope.triangle(
    x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float
) {
    val path = Path().apply {
        moveTo(size.width * x1, size.height * y1)
        lineTo(size.width * x2, size.height * y2)
        lineTo(size.width * x3, size.height * y3)
        close()
    }
    drawPath(path, Color.White)
}
