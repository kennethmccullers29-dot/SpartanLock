package com.ken1dot.spartanlock

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap

private val wallpaperUri = Uri.parse("content://com.ken1dot.spartanlauncher.accent/wallpaper")
private val wallpaperCacheLock = Any()
private var cachedWallpaper: ImageBitmap? = null

/** Last decoded wallpaper, so a fresh lock screen never draws a transparent first frame. */
internal fun cachedLauncherWallpaper(): ImageBitmap? = synchronized(wallpaperCacheLock) { cachedWallpaper }

internal fun loadLauncherWallpaper(context: Context): ImageBitmap? = try {
    val bitmap = if (Build.VERSION.SDK_INT >= 28) {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, wallpaperUri)) {
            decoder, info, _ ->
            val largestSide = maxOf(info.size.width, info.size.height)
            decoder.setTargetSampleSize(maxOf(1, (largestSide + 2047) / 2048))
        }
    } else {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(wallpaperUri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        }
        val largestSide = maxOf(bounds.outWidth, bounds.outHeight)
        val sample = maxOf(1, (largestSide + 2047) / 2048)
        context.contentResolver.openInputStream(wallpaperUri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        }
    }
    bitmap?.let { decoded ->
        synchronized(wallpaperCacheLock) {
            cachedWallpaper?.let { previous ->
                if (runCatching { previous.asAndroidBitmap().sameAs(decoded) }.getOrDefault(false)) {
                    return@synchronized previous
                }
            }
            decoded.asImageBitmap().also { cachedWallpaper = it }
        }
    }
} catch (_: Exception) {
    null
}
