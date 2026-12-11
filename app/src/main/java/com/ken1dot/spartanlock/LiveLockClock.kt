package com.ken1dot.spartanlock

import android.graphics.Paint
import android.graphics.Bitmap
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.core.content.res.ResourcesCompat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

internal enum class LockTheme(val id: String, val title: String, val detail: String) {
    CLASSIC("classic", "Classic", "The original Spartan lock screen"),
    DIAGONAL("diagonal", "Diagonal", "Clock and calendar details sweep away on a diagonal"),
    BOLD("bold", "Bold", "Bright yellow time with a bold day and date"),
    SPLIT("split", "Split", "A clock tucked into the detail of your wallpaper"),
    ORBIT("orbit", "Orbit", "Three rotating wallpaper rings tell the time"),
    WORDS("words", "Words", "Time and date written out, line by line"),
    MINIMAL("minimal", "Minimal", "Fine typography with a compact day and date"),
    FACET("facet", "Facet", "A light clock beside the date, tucked along the bottom");

    val hasSpecialUnlock: Boolean get() = this == DIAGONAL || this == ORBIT

    companion object {
        fun fromStored(id: String?, legacyDiagonal: Boolean = false): LockTheme =
            if (id == null && legacyDiagonal) DIAGONAL
            else entries.firstOrNull { it.id == id } ?: CLASSIC
    }
}

/** True while any app has an alarm clock set (what W10M's lock screen alarm glyph tracks). */
@Composable
internal fun rememberAlarmSet(): Boolean {
    val context = LocalContext.current
    val alarms = remember(context) { context.getSystemService(AlarmManager::class.java) }
    var set by remember { mutableStateOf(alarms.nextAlarmClock != null) }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) { set = alarms.nextAlarmClock != null }
        }
        ContextCompat.registerReceiver(context, receiver,
            IntentFilter(AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
        set = alarms.nextAlarmClock != null
        onDispose { context.unregisterReceiver(receiver) }
    }
    return set
}

/** W10M alarm-clock glyph centred on (cx, cy), `size` wide. Uses [paint] as a white stroke. */
internal fun android.graphics.Canvas.drawAlarmGlyph(
    cx: Float, cy: Float, size: Float, paint: Paint, color: Int = android.graphics.Color.WHITE
) {
    val s = size / 2f
    paint.color = color
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = size * 0.09f
    paint.strokeCap = Paint.Cap.ROUND
    val faceY = cy + s * 0.08f
    drawCircle(cx, faceY, s * 0.68f, paint)
    drawLine(cx, faceY, cx, faceY - s * 0.38f, paint)
    drawLine(cx, faceY, cx + s * 0.28f, faceY, paint)
    drawLine(cx - s * 0.92f, cy - s * 0.48f, cx - s * 0.5f, cy - s * 0.9f, paint)
    drawLine(cx + s * 0.92f, cy - s * 0.48f, cx + s * 0.5f, cy - s * 0.9f, paint)
    drawLine(cx - s * 0.45f, faceY + s * 0.6f, cx - s * 0.65f, cy + s * 0.92f, paint)
    drawLine(cx + s * 0.45f, faceY + s * 0.6f, cx + s * 0.65f, cy + s * 0.92f, paint)
}

internal fun liveLockSwipeProgress(offset: Float, height: Float): Float =
    if (height > 0f) (-offset / height).coerceIn(0f, 1f) else 0f

internal fun Paint.setLocalizedTypeface(text: String, preferred: Typeface, fallback: Typeface) {
    typeface = if (text.all { it.code < 128 } || hasGlyph(text)) preferred else fallback
}

internal fun numberWords(number: Int): String {
    require(number in 0..59)
    val small = listOf("zero", "one", "two", "three", "four", "five", "six", "seven",
        "eight", "nine", "ten", "eleven", "twelve", "thirteen", "fourteen", "fifteen",
        "sixteen", "seventeen", "eighteen", "nineteen")
    if (number < 20) return small[number]
    val tens = listOf("", "", "twenty", "thirty", "forty", "fifty")[number / 10]
    return tens + if (number % 10 == 0) "" else "-" + small[number % 10]
}

internal fun ordinalWords(day: Int): String {
    require(day in 1..31)
    val small = listOf("", "first", "second", "third", "fourth", "fifth", "sixth",
        "seventh", "eighth", "ninth", "tenth", "eleventh", "twelfth", "thirteenth",
        "fourteenth", "fifteenth", "sixteenth", "seventeenth", "eighteenth", "nineteenth")
    if (day < 20) return small[day]
    if (day == 20) return "twentieth"
    if (day == 30) return "thirtieth"
    return numberWords(day / 10 * 10) + "-" + small[day % 10]
}

/** Local progress makes each piece leave at a different point in the same swipe. */
internal fun themePieceProgress(progress: Float, delay: Float): Float =
    ((progress - delay) / (0.55f - delay)).coerceIn(0f, 1f)

/** Room above the Split baseline for its tallest (250) clock. */
private const val SPLIT_CLOCK_ASCENT = 200f

/** Linear light blend toward [color]: result = base + 2 * blend - 1, per channel. */
internal fun linearLightFilter(color: Int) = android.graphics.ColorMatrixColorFilter(floatArrayOf(
    1f, 0f, 0f, 0f, (2f * android.graphics.Color.red(color) - 255f),
    0f, 1f, 0f, 0f, (2f * android.graphics.Color.green(color) - 255f),
    0f, 0f, 1f, 0f, (2f * android.graphics.Color.blue(color) - 255f),
    0f, 0f, 0f, 1f, 0f
))

private class SplitClockDepthGate {
    private var cachedMask: Bitmap? = null
    private var cachedWallpaper: Bitmap? = null
    private var cachedTime = ""
    private var cachedHeight = 0f
    private var cachedBaseline = 0f
    private var cachedFontSize = 0f
    private var useDepth = false

    fun useDepth(
        mask: Bitmap, wallpaper: Bitmap, time: String, height: Float,
        baseline: Float, fontSize: Float, paint: Paint
    ): Boolean {
        if (mask === cachedMask && wallpaper === cachedWallpaper && time == cachedTime &&
            height == cachedHeight && baseline == cachedBaseline && fontSize == cachedFontSize
        ) return useDepth

        cachedMask = mask
        cachedWallpaper = wallpaper
        cachedTime = time
        cachedHeight = height
        cachedBaseline = baseline
        cachedFontSize = fontSize

        val clockHeight = (SPLIT_CLOCK_ASCENT + 8f).toInt()
        val clock = Bitmap.createBitmap(480, clockHeight, Bitmap.Config.ARGB_8888)
        android.graphics.Canvas(clock).apply {
            paint.color = android.graphics.Color.WHITE
            paint.alpha = 255
            paint.style = Paint.Style.FILL
            paint.textAlign = Paint.Align.RIGHT
            drawText(time, 456f, SPLIT_CLOCK_ASCENT, paint)
        }
        val clockPixels = IntArray(clock.width * clock.height)
        clock.getPixels(clockPixels, 0, clock.width, 0, 0, clock.width, clock.height)
        val maskPixels = IntArray(mask.width * mask.height)
        mask.getPixels(maskPixels, 0, mask.width, 0, 0, mask.width, mask.height)
        val zoom = maxOf(480f / wallpaper.width, height / wallpaper.height)
        val drawnWidth = wallpaper.width * zoom
        val drawnHeight = wallpaper.height * zoom
        val left = (480f - drawnWidth) * 0.5f
        val top = (height - drawnHeight) * 0.5f
        val clockTop = baseline - SPLIT_CLOCK_ASCENT
        var ink = 0L
        var coveredInk = 0L
        for (y in 0 until clock.height) for (x in 0 until clock.width) {
            val alpha = clockPixels[y * clock.width + x] ushr 24
            if (alpha == 0) continue
            ink += alpha
            val screenX = x - left
            val screenY = clockTop + y - top
            if (screenX < 0f || screenY < 0f || screenX >= drawnWidth || screenY >= drawnHeight) continue
            val maskX = (screenX * mask.width / drawnWidth).toInt().coerceIn(0, mask.width - 1)
            val maskY = (screenY * mask.height / drawnHeight).toInt().coerceIn(0, mask.height - 1)
            coveredInk += alpha.toLong() * (maskPixels[maskY * mask.width + maskX] ushr 24)
        }
        clock.recycle()
        useDepth = ink > 0L && coveredInk.toDouble() / (ink * 255.0) < 0.55
        return useDepth
    }
}

private fun UpcomingCalendarEvent.diagonalDateLabel(now: Date, use24Hour: Boolean, locale: Locale): String {
    val zone = if (allDay) TimeZone.getTimeZone("UTC") else TimeZone.getDefault()
    val today = Calendar.getInstance(locale).apply { timeZone = zone; time = now }
    val eventDay = Calendar.getInstance(locale).apply { timeZone = zone; timeInMillis = beginMillis }
    val tomorrow = (today.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, 1) }
    fun Calendar.matches(day: Calendar) = get(Calendar.YEAR) == day.get(Calendar.YEAR) &&
        get(Calendar.DAY_OF_YEAR) == day.get(Calendar.DAY_OF_YEAR)
    val dayLabel = when {
        eventDay.matches(today) -> "Today"
        eventDay.matches(tomorrow) -> "Tomorrow"
        else -> SimpleDateFormat("EEE M/d", locale).apply { timeZone = zone }
            .format(Date(beginMillis))
    }
    val eventLabel = timeLabel(use24Hour)
    val details = if (allDay) eventLabel.substringBefore(" · ")
        else eventLabel.substringAfter(" · ", eventLabel)
    return "$dayLabel: $details"
}

/**
 * Reference geometry uses the Windows Phone 480-wide viewport. The same renderer
 * draws the full lock screen and the gallery, so previews cannot drift from it.
 */
@Composable
internal fun LiveLockClock(
    theme: LockTheme,
    now: Date,
    use24Hour: Boolean,
    progress: () -> Float,
    wallpaper: ImageBitmap?,
    modifier: Modifier = Modifier,
    bottomClearance: Float = 0f,
    animate: Boolean = true,
    nextEvent: UpcomingCalendarEvent? = null,
    notificationStatuses: List<QuickStatus> = emptyList(),
    alarmSet: Boolean = false,
    unlockDrag: () -> Float = { 0f },
    facetOpen: FacetWidget? = null
) {
    if (theme == LockTheme.ORBIT) {
        OrbitClock(now, wallpaper, progress, animate, use24Hour, nextEvent, notificationStatuses, modifier, alarmSet)
        return
    }
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val light = remember(context) { ResourcesCompat.getFont(context, R.font.selawik_light)!! }
    val regular = remember(context) { ResourcesCompat.getFont(context, R.font.selawik_regular)!! }
    val bold = remember(context) { ResourcesCompat.getFont(context, R.font.selawik_bold)!! }
    val dateSlabBlack = remember(context) { ResourcesCompat.getFont(context, R.font.roboto_slab_black)!! }
    val diagonalBase = if (use24Hour && Calendar.getInstance().apply { time = now }
            .get(Calendar.HOUR_OF_DAY) >= 20) 180f else 200f
    val (diagonalTimeSize, diagonalDigitWidth) = remember(bold, locale, diagonalBase) {
        val measure = Paint().apply { typeface = bold; textSize = diagonalBase }
        val digitWidth = (0..9).maxOf { measure.measureText(String.format(locale, "%d", it)) }
        val width = 4f * digitWidth + measure.measureText(":")
        val fit = minOf(1f, 448f / width)
        diagonalBase * fit to digitWidth * fit
    }
    val fallback = remember { Typeface.create("sans-serif", Typeface.NORMAL) }
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG) }
    val iconPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG) }
    val alarmPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    val notificationBitmaps = remember(notificationStatuses) {
        notificationStatuses.map { it to it.icon.asAndroidBitmap() }
    }
    val time = remember(now, use24Hour, locale) {
        SimpleDateFormat(if (use24Hour) "HH:mm" else "h:mm", locale).format(now)
    }
    val day = remember(now, locale) { SimpleDateFormat("EEEE", locale).format(now) }
    val date = remember(now, locale) { SimpleDateFormat("MMMM d", locale).format(now) }
    val shortDate = remember(now, locale) {
        SimpleDateFormat("EEE M/dd", locale).format(now).uppercase(locale)
    }
    val calendar = remember(now) { Calendar.getInstance().apply { this.time = now } }
    val wordLines = remember(now, use24Hour, locale) {
        val hour = if (use24Hour) calendar.get(Calendar.HOUR_OF_DAY)
            else calendar.get(Calendar.HOUR).let { if (it == 0) 12 else it }
        val english = locale.language == "en"
        fun number(value: Int) = if (english) numberWords(value) else String.format(locale, "%d", value)
        val ordinal = if (english) ordinalWords(calendar.get(Calendar.DAY_OF_MONTH))
            else number(calendar.get(Calendar.DAY_OF_MONTH))
        listOf(
            number(hour),
            if (calendar.get(Calendar.MINUTE) == 0 && locale.language == "en") "o'clock"
                else number(calendar.get(Calendar.MINUTE)),
            day + if (locale.language == "en") " the" else "",
            ordinal + if (locale.language == "en") " of" else "",
            SimpleDateFormat("MMMM", locale).format(now)
        )
    }
    val bitmap = remember(wallpaper) { wallpaper?.asAndroidBitmap() }
    val foreground = rememberSplitClockMask(bitmap, theme == LockTheme.SPLIT)
    val maskPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
        }
    }
    val splitCoveragePaint = remember(regular) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = regular }
    }
    val splitDepthGate = remember { SplitClockDepthGate() }
    val overlayShader = remember(bitmap) {
        bitmap?.let { android.graphics.BitmapShader(it, android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP) }
    }
    val overlayMatrix = remember { android.graphics.Matrix() }
    val overlayTint = remember { linearLightFilter(0xFFE4F332.toInt()) }

    Canvas(modifier.clipToBounds().semantics { contentDescription = "$time, $day, $date" }) {
        if (size.width <= 0f || size.height <= 0f) return@Canvas
        val canvas = drawContext.canvas.nativeCanvas
        val scale = size.width / 480f
        val height = size.height / scale
        val diagonalHeight = minOf(height, 800f)
        val p = progress().coerceIn(0f, 1f)
        val first = themePieceProgress(p, 0f)
        val second = themePieceProgress(p, 0.04f)
        canvas.save()
        canvas.scale(scale, scale)
        // Live Lock Screen's swipe: every piece rides the finger plus drag*lift and fades at its own rate.
        val drag = unlockDrag().coerceAtMost(0f)
        val dragProgress = (-drag / height).coerceIn(0f, 1f)
        var pieceAlpha = 1f
        fun piece(lift: Float, fade: Float, draw: () -> Unit) {
            pieceAlpha = (1f - dragProgress * fade).coerceAtLeast(0f)
            canvas.save()
            canvas.translate(0f, drag * lift)
            draw()
            canvas.restore()
            pieceAlpha = 1f
        }
        fun glyph(x: Float, y: Float, size: Float) = canvas.drawAlarmGlyph(x, y, size, alarmPaint,
            ((255 * pieceAlpha).toInt() shl 24) or 0xFFFFFF)
        fun text(
            value: String, x: Float, y: Float, fontSize: Float, font: Typeface = light,
            color: Int = android.graphics.Color.WHITE, align: Paint.Align = Paint.Align.LEFT,
            alpha: Float = 1f, tracking: Float = 0f
        ) {
            if (theme == LockTheme.DIAGONAL || theme == LockTheme.MINIMAL) paint.typeface = font
            else paint.setLocalizedTypeface(value, font, fallback)
            // Keep unusually long localized dates within the viewport.
            paint.textSize = fontSize
            paint.letterSpacing = tracking / fontSize
            val width = paint.measureText(value)
            if (width > 448f) paint.textSize *= 448f / width
            paint.color = color
            paint.alpha = (255 * (alpha * pieceAlpha).coerceIn(0f, 1f)).toInt()
            paint.textAlign = align
            canvas.drawText(value, x, y, paint)
            paint.alpha = 255
            paint.letterSpacing = 0f
        }
        // Live Lock Screen sizes the clock by the hour's digits: (font size, per-glyph tracking).
        val hourText = time.substringBefore(':')
        fun clockSize(single: Float, oneDigitOne: Float, startsWithTwo: Float, otherTwo: Float) = when {
            hourText == "1" -> oneDigitOne
            hourText.length < 2 -> single
            hourText[0] == '2' -> startsWithTwo
            else -> otherTwo
        }
        when (theme) {
            LockTheme.DIAGONAL -> {
                val halfRoot = 0.70710678f
                // Reserve room for two hour digits so the first digit and its details stay put.
                val timeStartDx = -224f
                val timeStartDy = 36f
                val centerOffsetY = height * 0.5f - diagonalHeight * 0.40f - 64f
                canvas.save()
                canvas.scale(1.08f, 1.08f, 240f, height * 0.5f)
                val clockStartX = 245f + (timeStartDx + timeStartDy) * halfRoot
                val clockStartY = diagonalHeight * 0.40f + 15f +
                    (-timeStartDx + timeStartDy) * halfRoot
                val dateAnchorX = clockStartX + diagonalDigitWidth * halfRoot
                val dateAnchorY = clockStartY - diagonalDigitWidth * halfRoot + 24f
                canvas.save()
                canvas.translate(-560f * first, 60f * first + centerOffsetY)
                canvas.rotate(-45f, 245f, diagonalHeight * 0.40f + 15f)
                text(time, 245f + timeStartDx, diagonalHeight * 0.40f + 51f, diagonalTimeSize, bold)
                if (alarmSet) canvas.drawAlarmGlyph(245f + timeStartDx + paint.measureText(time) + 18f,
                    diagonalHeight * 0.40f + 51f - diagonalTimeSize * 0.42f, 26f, alarmPaint)
                canvas.restore()
                canvas.save()
                canvas.translate(560f * second, 30f * second + centerOffsetY)
                canvas.rotate(45f, dateAnchorX, dateAnchorY)
                text(day, dateAnchorX, dateAnchorY, 37.333f, dateSlabBlack)
                text(date, dateAnchorX, dateAnchorY + 42f, 37.333f, dateSlabBlack)
                canvas.restore()
                if (nextEvent != null || notificationBitmaps.isNotEmpty()) {
                    // Diagonal page: the info panel shares the time's tilted frame, under the time,
                    // 116 in from its start, 21.3 text on 25.3 lines, 26 icons with 24 counts.
                    val eventX = 245f + timeStartDx + 116f
                    var lineY = diagonalHeight * 0.40f + 51f + 40f
                    canvas.save()
                    canvas.translate(560f * second, 30f * second + centerOffsetY)
                    canvas.rotate(-45f, 245f, diagonalHeight * 0.40f + 15f)
                    fun fitted(value: String): String {
                        paint.typeface = regular
                        paint.textSize = 21.333f
                        val keep = paint.breakText(value, true, 320f, null)
                        return if (keep >= value.length) value else value.take(keep - 1).trimEnd() + "…"
                    }
                    nextEvent?.let {
                        text(fitted(it.title), eventX, lineY, 21.333f, regular)
                        lineY += 25.333f
                        text(fitted(it.diagonalDateLabel(now, use24Hour, locale)), eventX, lineY, 21.333f, regular)
                        lineY += 9f + 30f
                    }
                    var x = eventX
                    notificationBitmaps.forEach { (status, icon) ->
                        canvas.drawBitmap(icon, null, RectF(x, lineY - 22f, x + 26f, lineY + 4f), iconPaint)
                        text(status.count.toString(), x + 30f, lineY, 24f, regular)
                        x += 30f + paint.measureText(status.count.toString()) + 12f
                    }
                    canvas.restore()
                }
                canvas.restore()
            }
            LockTheme.BOLD -> {
                val yellow = 0xFFE4F332.toInt()
                // Overlay page: 192 bold time (178 for 24h evenings), 53.3 Slab Black day and date.
                val timeSize = if (use24Hour && calendar.get(Calendar.HOUR_OF_DAY) >= 20) 178f else 192f
                val dateBaseline = height * 0.75f + 44f
                val dayBaseline = dateBaseline - 58f
                val timeBaseline = dayBaseline - 58f
                // Text is filled with the wallpaper, linear-light blended toward the accent.
                if (bitmap != null && overlayShader != null) {
                    val zoom = maxOf(480f / bitmap.width, height / bitmap.height)
                    overlayMatrix.setScale(zoom, zoom)
                    overlayMatrix.postTranslate((480f - bitmap.width * zoom) / 2f, (height - bitmap.height * zoom) / 2f)
                    overlayShader.setLocalMatrix(overlayMatrix)
                    paint.shader = overlayShader
                    paint.colorFilter = overlayTint
                }
                if (alarmSet) piece(0.34f, 1.2f) { glyph(30f, timeBaseline - timeSize * 0.72f - 26f, 24f) }
                piece(0.28f, 1.4f) { text(time, 14f, timeBaseline, timeSize, bold, yellow) }
                piece(0.21f, 2f) {
                    text(day, 18f, dayBaseline, 53.333f, dateSlabBlack, yellow)
                    text(date, 18f, dateBaseline, 53.333f, dateSlabBlack, yellow)
                }
                paint.shader = null
                paint.colorFilter = null
            }
            LockTheme.SPLIT -> {
                // Crop page: Segoe WP regular, 230 (250 for "1", 204 for 2x, 208 for 1x), right edge at 456.
                val timeSize = clockSize(230f, 250f, 204f, 208f)
                val tracking = clockSize(-6f, -8f, -6f, -5f)
                val restingBaseline = height * 0.54f
                splitCoveragePaint.textSize = timeSize
                splitCoveragePaint.letterSpacing = tracking / timeSize
                val applyDepth = foreground != null && bitmap != null &&
                    splitDepthGate.useDepth(
                        foreground, bitmap, time, height, restingBaseline, timeSize, splitCoveragePaint
                    )
                // Crop page: the clock lags the swipe (-0.3x) while the wallpaper mask stays pinned to the photo.
                val baseline = restingBaseline - 0.3f * drag
                val layer = if (applyDepth)
                    canvas.saveLayer(0f, baseline - SPLIT_CLOCK_ASCENT, 480f, baseline + 8f, null) else -1
                text(time, 456f, baseline, timeSize, regular, align = Paint.Align.RIGHT, tracking = tracking)
                if (applyDepth) {
                    val zoom = maxOf(480f / bitmap.width, height / bitmap.height)
                    val width = bitmap.width * zoom
                    val imageHeight = bitmap.height * zoom
                    canvas.drawBitmap(foreground, null,
                        RectF((480f - width) / 2f, (height - imageHeight) / 2f,
                            (480f + width) / 2f, (height + imageHeight) / 2f), maskPaint)
                }
                if (layer >= 0) canvas.restoreToCount(layer)
                if (alarmSet) canvas.drawAlarmGlyph(440f, baseline - timeSize * 0.72f - 28f, 32f, alarmPaint)
                text(day, 456f, baseline + 62f, 50f, regular, align = Paint.Align.RIGHT)
                text(date, 456f, baseline + 122f, 50f, regular, align = Paint.Align.RIGHT)
            }
            LockTheme.ORBIT -> Unit
            LockTheme.WORDS -> {
                // W10M's Words face spells the alarm out instead of using a glyph.
                if (alarmSet) piece(0.55f, 2.4f) { text("alarm", 17f, 92f, 50f, bold) }
                wordLines.forEachIndexed { index, line ->
                    piece(0.35f - index * 0.05f, 2.4f) {
                        text(line, 17f,
                            height - 142f - bottomClearance - (4 - index) * 54f, 50f, bold)
                    }
                }
            }
            LockTheme.MINIMAL -> {
                val dateBaseline = height - 111f - bottomClearance
                val timeSize = if (hourText.length > 1 && hourText[0] == '2') 212f else 234f
                val tracking = if (timeSize == 212f) -5f else -8f
                paint.typeface = light
                paint.textSize = 66.667f
                val dateWidth = paint.measureText(shortDate)
                if (dateWidth > 448f) paint.textSize *= 448f / dateWidth
                val dateTop = dateBaseline + paint.fontMetrics.ascent
                paint.typeface = light
                paint.textSize = timeSize
                paint.letterSpacing = tracking / timeSize
                val timeWidth = paint.measureText(time)
                paint.letterSpacing = 0f
                if (timeWidth > 448f) paint.textSize *= 448f / timeWidth
                val timeBaseline = dateTop - paint.fontMetrics.descent + 16f
                val glyphY = timeBaseline - paint.textSize * 0.72f - 26f
                if (alarmSet) piece(0.35f, 1.8f) { glyph(36f, glyphY, 24f) }
                piece(0.28f, 2f) { text(time, 12f, timeBaseline, timeSize, light, tracking = tracking) }
                piece(0.21f, 2.2f) { text(shortDate, 18f, dateBaseline, 66.667f, light) }
            }
            LockTheme.FACET -> {
                // Facet's TimeDatePanel: 90-tall row 150 above the bottom, 40 side margins.
                val top = height - 150f - bottomClearance
                // An open widget dims the clock; the calendar widget keeps the date lit.
                val timeAlpha = if (facetOpen != null) 0.4f else 1f
                val dateAlpha = if (facetOpen != null && facetOpen != FacetWidget.CALENDAR) 0.4f else 1f
                piece(0.21f, 2f) {
                    text(calendar.get(Calendar.DAY_OF_MONTH).toString(), 85f, top + 55f, 75f, light,
                        align = Paint.Align.CENTER, alpha = dateAlpha)
                    text(SimpleDateFormat("EEE", locale).format(now).uppercase(locale), 88f, top + 90f, 34f,
                        light, align = Paint.Align.CENTER, alpha = dateAlpha)
                    paint.strokeWidth = 2f
                    paint.color = android.graphics.Color.WHITE
                    paint.alpha = (255 * pieceAlpha * dateAlpha).toInt()
                    canvas.drawLine(141f, top + 17.5f, 141f, top + 77.5f, paint)
                    paint.alpha = 255
                }
                if (alarmSet) piece(0.34f, 1.4f) { pieceAlpha *= timeAlpha; glyph(440f, top + 11f, 22f) }
                piece(0.28f, 1.6f) {
                    paint.textSize = 124f
                    paint.typeface = light
                    val fit = minOf(1f, 300f / paint.measureText(time))
                    text(time, 290f, top + 95f, 124f * fit, light, align = Paint.Align.CENTER, alpha = timeAlpha)
                }
            }
            LockTheme.CLASSIC -> {
                text(time, 30f, height - 240f, 98f)
                text(SimpleDateFormat("EEEE d MMMM", locale).format(now),
                    30f, height - 192f, 34f)
            }
        }
        canvas.restore()
    }
}
