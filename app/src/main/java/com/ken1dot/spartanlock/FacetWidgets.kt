package com.ken1dot.spartanlock

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.SystemClock
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.background
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Facet (Microsoft Foundry, WP8.1): four widget icons above the clock; tapping one opens its panel. */
internal enum class FacetWidget { CALENDAR, LOCATION, WEATHER, STOPWATCH }

private object FacetIcons {
    private fun outline(name: String, vararg paths: String) = ImageVector.Builder(
        name = name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f
    ).apply {
        paths.forEach {
            addPath(addPathNodes(it), stroke = SolidColor(Color.White), strokeLineWidth = 1.2f,
                strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
        }
    }.build()

    val Calendar = outline("FacetCalendar",
        "M3.5 5h17v11l-5 5h-12z", "M15.5 21v-5h5", "M3.5 9h17", "M8 3v4", "M16 3v4")
    val Location = outline("FacetLocation",
        "M12 15.5s5-5 5-8.7a5 5 0 0 0-10 0c0 3.7 5 8.7 5 8.7z",
        "M10.4 6.8a1.6 1.6 0 1 0 3.2 0a1.6 1.6 0 1 0-3.2 0",
        "M8.2 16.5H5.5l-3 4.5h19l-3-4.5h-2.7")
    val Weather = outline("FacetWeather",
        "M16 1.8v1.7", "M21.4 4l-1.2 1.2", "M23.2 9.2h-1.7", "M10.6 4l1.2 1.2",
        "M12.6 7.6a4 4 0 0 1 7.2 3.6",
        "M5 21h10.5a3.6 3.6 0 0 0 0.3-7.2a5 5 0 0 0-9.6 1.4a2.9 2.9 0 0 0-1.2 5.8z")
    val Stopwatch = outline("FacetStopwatch",
        "M12 22.5a8.3 8.3 0 1 0 0-16.6a8.3 8.3 0 1 0 0 16.6z", "M10 2h4", "M12 2v3.9",
        "M18.7 6.4l1.3-1.3", "M12 14.2l3-4", "M12 8.2v1", "M18 14.2h-1", "M12 20.2v-1", "M6 14.2h1")

    fun of(widget: FacetWidget) = when (widget) {
        FacetWidget.CALENDAR -> Calendar
        FacetWidget.LOCATION -> Location
        FacetWidget.WEATHER -> Weather
        FacetWidget.STOPWATCH -> Stopwatch
    }
}

/** Shared across lock-screen recreations so a running stopwatch keeps going. */
private object Stopwatch {
    var startedAt by mutableLongStateOf(0L)
    var banked by mutableLongStateOf(0L)
    val splits = mutableStateListOf<Long>()
    val running get() = startedAt != 0L
    fun elapsed() = banked + if (running) SystemClock.elapsedRealtime() - startedAt else 0L
    fun toggle() {
        if (running) { banked = elapsed(); startedAt = 0L } else startedAt = SystemClock.elapsedRealtime()
    }
    fun lap() { if (running) splits.add(elapsed()) }
    fun reset() { startedAt = 0L; banked = 0L; splits.clear() }
    /** Lap durations, oldest first, as Facet lists them. */
    fun laps() = splits.mapIndexed { i, split -> split - (splits.getOrNull(i - 1) ?: 0L) }
    fun parts(ms: Long) = String.format(Locale.US, "%02d:%02d:%02d", ms / 3_600_000, ms / 60_000 % 60, ms / 1000 % 60) to
        String.format(Locale.US, ".%03d", ms % 1000)
    fun lapText(ms: Long) = String.format(Locale.US, "%02d: %02d: %02d. %03d",
        ms / 3_600_000, ms / 60_000 % 60, ms / 1000 % 60, ms % 1000)
}

private data class WeatherNow(
    val temp: Int, val feelsLike: Int, val humidity: Int, val high: Int, val low: Int,
    val condition: String, val place: String
)

private fun hasLocation(context: Context) =
    context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

@Suppress("MissingPermission")
private fun lastLocation(context: Context): Location? {
    val manager = context.getSystemService(LocationManager::class.java)
    return manager.getProviders(true)
        .mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
        .maxByOrNull { it.time }
}

@Suppress("DEPRECATION")
private fun address(context: Context, location: Location): Address? = runCatching {
    Geocoder(context).getFromLocation(location.latitude, location.longitude, 1)?.firstOrNull()
}.getOrNull()

private object FacetWeather {
    var current by mutableStateOf<WeatherNow?>(null)
    var status by mutableStateOf("")
    private var fetchedAt = 0L

    suspend fun refresh(context: Context) {
        if (!hasLocation(context)) { status = "Allow location to see the weather"; return }
        if (current != null && SystemClock.elapsedRealtime() - fetchedAt < 30 * 60_000L) return
        if (current == null) status = "getting weather…"
        withContext(Dispatchers.IO) { runCatching { fetch(context) } }
            .onSuccess { current = it; fetchedAt = SystemClock.elapsedRealtime(); status = "" }
            .onFailure { if (current == null) status = "weather unavailable" }
    }

    private fun fetch(context: Context): WeatherNow {
        val location = lastLocation(context) ?: error("No location yet")
        // Coarse position only (~1 km) goes to Open-Meteo, a free, key-less forecast service.
        val lat = String.format(Locale.US, "%.2f", location.latitude)
        val lon = String.format(Locale.US, "%.2f", location.longitude)
        val fahrenheit = Locale.getDefault().country in setOf("US", "LR", "MM")
        val url = URL("https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
            "&current=temperature_2m,apparent_temperature,relative_humidity_2m,weather_code" +
            "&daily=temperature_2m_max,temperature_2m_min&forecast_days=1&timezone=auto" +
            if (fahrenheit) "&temperature_unit=fahrenheit" else "")
        val body = (url.openConnection() as HttpURLConnection).run {
            connectTimeout = 8000; readTimeout = 8000
            try { inputStream.bufferedReader().readText() } finally { disconnect() }
        }
        val json = JSONObject(body)
        val now = json.getJSONObject("current")
        val daily = json.getJSONObject("daily")
        fun round(value: Double) = Math.round(value).toInt()
        val place = address(context, location)?.let { it.locality ?: it.subAdminArea ?: it.adminArea }.orEmpty()
        return WeatherNow(
            round(now.getDouble("temperature_2m")), round(now.getDouble("apparent_temperature")),
            round(now.getDouble("relative_humidity_2m")),
            round(daily.getJSONArray("temperature_2m_max").getDouble(0)),
            round(daily.getJSONArray("temperature_2m_min").getDouble(0)),
            weatherCodeText(now.getInt("weather_code")), place
        )
    }
}

/** WMO weather interpretation codes, as Open-Meteo reports them. */
internal fun weatherCodeText(code: Int) = when (code) {
    0 -> "clear"
    1, 2 -> "partly cloudy"
    3 -> "cloudy"
    45, 48 -> "fog"
    in 51..57 -> "drizzle"
    in 61..67 -> "rain"
    in 71..77 -> "snow"
    in 80..82 -> "showers"
    85, 86 -> "snow showers"
    in 95..99 -> "thunderstorms"
    else -> "—"
}

/** Facet blurs and dims the wallpaper behind an open widget. Draw it between the wallpaper and the clock. */
@Composable
internal fun FacetBackdrop(open: Boolean, wallpaper: @Composable (Modifier) -> Unit) {
    val amount by animateFloatAsState(if (open) 1f else 0f, tween(300), label = "Facet blur")
    if (amount <= 0.001f) return
    wallpaper(Modifier.alpha(amount).blur(28.dp))
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.22f * amount)))
}

/**
 * Facet's widget row and the open widget's panel. [unit] is dp per 480-unit WP pixel; the row
 * sits [rowBottom] units above the bottom, as in Facet (icons centred 230 above the bottom edge).
 */
@Composable
internal fun FacetWidgets(
    open: FacetWidget?, onOpen: (FacetWidget?) -> Unit, unit: Float, use24Hour: Boolean,
    modifier: Modifier = Modifier, rowBottom: Float = 197f
) {
    val context = LocalContext.current
    val quiet = remember { MutableInteractionSource() }
    fun u(value: Float) = (value * unit).dp
    val sp = { value: Float -> (value * unit).sp }

    Box(modifier) {
        open?.let { widget ->
            Box(
                Modifier.align(Alignment.BottomStart).fillMaxWidth()
                    .padding(bottom = u(rowBottom + 65f + 40f))
                    .height(u(390f))
            ) {
                when (widget) {
                    FacetWidget.CALENDAR -> CalendarPanel(sp, ::u, use24Hour)
                    FacetWidget.LOCATION -> LocationPanel(sp, ::u)
                    FacetWidget.WEATHER -> WeatherPanel(sp, ::u)
                    FacetWidget.STOPWATCH -> StopwatchPanel(sp, ::u)
                }
            }
        }
        Row(
            Modifier.align(Alignment.BottomStart).fillMaxWidth()
                .padding(start = u(40f), end = u(40f), bottom = u(rowBottom)),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            FacetWidget.entries.forEach { widget ->
                val dim by animateFloatAsState(if (open == null || open == widget) 1f else 0.4f, tween(250),
                    label = "Facet icon")
                Box(
                    Modifier.size(u(65f)).alpha(dim).clickable(interactionSource = quiet, indication = null,
                        onClickLabel = widget.name.lowercase()) {
                        val next = if (open == widget) null else widget
                        onOpen(next)
                        if ((next == FacetWidget.WEATHER || next == FacetWidget.LOCATION) && !hasLocation(context))
                            (context as? Activity)?.requestPermissions(
                                arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION), 41)
                    },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(FacetIcons.of(widget), contentDescription = widget.name.lowercase(),
                        tint = Color.White, modifier = Modifier.size(u(56f)))
                }
            }
        }
    }
}

private val light = FontWeight.Light

@Composable
private fun Label(text: String, size: TextUnit, alpha: Float = 1f, weight: FontWeight = FontWeight.Normal,
                  modifier: Modifier = Modifier, align: TextAlign? = null) =
    Text(text, modifier, color = Color.White.copy(alpha = alpha), fontSize = size, fontWeight = weight,
        fontFamily = SelawikFamily, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = align)

/** Facet's calendar: a pivot of the day's four parts, each with an hour timeline and its appointments. */
@Composable
private fun CalendarPanel(sp: (Float) -> TextUnit, u: (Float) -> Dp, use24Hour: Boolean) {
    val context = LocalContext.current
    val names = listOf("overnight", "morning", "afternoon", "evening")
    val nowHour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    val currentPart = nowHour / 6
    var part by remember { mutableIntStateOf(currentPart) }
    // Parts before the current one are tomorrow's, so the pivot always looks ahead.
    val window = remember(part) {
        Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, part * 6); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (part < currentPart) add(Calendar.DAY_OF_YEAR, 1)
        }.timeInMillis.let { it to it + 6 * 3_600_000L }
    }
    var events by remember(part) { mutableStateOf<List<UpcomingCalendarEvent>?>(null) }
    LaunchedEffect(part) { events = withContext(Dispatchers.IO) { CalendarEvents.between(context, window.first, window.second) } }
    val now = System.currentTimeMillis()

    Column(Modifier.fillMaxWidth().padding(horizontal = u(34f))) {
        Row(Modifier.clickable { part = (part + 1) % 4 }) {
            Label(names[part], sp(66f), weight = light)
            Spacer(Modifier.width(u(18f)))
            Label(names[(part + 1) % 4], sp(66f), alpha = 0.35f, weight = light)
        }
        Spacer(Modifier.height(u(14f)))
        Canvas(Modifier.fillMaxWidth().padding(horizontal = u(10f)).height(u(42f))) {
            val barTop = size.height * 0.36f
            val barHeight = size.height * 0.64f
            drawRect(Color.White.copy(alpha = 0.45f), Offset(0f, barTop), Size(size.width, barHeight))
            fun x(t: Long) = ((t - window.first).toFloat() / (window.second - window.first)).coerceIn(0f, 1f) * size.width
            events.orEmpty().forEach {
                drawRect(Color.White.copy(alpha = 0.9f), Offset(x(it.beginMillis), barTop),
                    Size((x(it.endMillis) - x(it.beginMillis)).coerceAtLeast(2f), barHeight))
            }
            if (now in window.first until window.second) {
                val mx = x(now)
                val h = barTop * 0.85f
                drawPath(Path().apply { moveTo(mx - h, 0f); lineTo(mx + h, 0f); lineTo(mx, h); close() }, Color.White)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            (0..6).forEach { i ->
                val hour = part * 6 + i
                Label(if (use24Hour) "${hour % 24}" else "${(hour % 12).let { if (it == 0) 12 else it }}", sp(21f))
            }
        }
        Spacer(Modifier.height(u(36f)))
        val list = events ?: return@Column
        val time = SimpleDateFormat(if (use24Hour) "H:mm" else "h:mm", Locale.getDefault())
        if (list.isEmpty()) Label("no ${names[part]} appointments", sp(30f), weight = light,
            modifier = Modifier.fillMaxWidth(), align = TextAlign.Center)
        list.take(4).forEach {
            Row(Modifier.padding(bottom = u(8f))) {
                Label(if (it.allDay) "all day" else time.format(Date(it.beginMillis)), sp(25f), alpha = 0.7f,
                    modifier = Modifier.width(u(92f)))
                Label(it.title, sp(25f))
            }
        }
    }
}

@Composable
private fun WeatherPanel(sp: (Float) -> TextUnit, u: (Float) -> Dp) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { FacetWeather.refresh(context) }
    val weather = FacetWeather.current
    Box(Modifier.fillMaxSize().padding(horizontal = u(34f))) {
        if (weather == null) {
            Label(FacetWeather.status, sp(25f), modifier = Modifier.align(Alignment.Center))
            return@Box
        }
        Column(Modifier.align(Alignment.TopStart)) {
            Label("${weather.temp}°", sp(96f), weight = light)
            Label(weather.condition, sp(30f), weight = light)
        }
        Column(Modifier.align(Alignment.TopEnd).padding(top = u(16f)), horizontalAlignment = Alignment.End) {
            Label("Feels like ${weather.feelsLike}°", sp(21f))
            Label("Humidity ${weather.humidity}%", sp(21f))
        }
        if (weather.place.isNotEmpty()) Label(weather.place, sp(36f), weight = light,
            modifier = Modifier.align(Alignment.Center).padding(top = u(70f)))
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = u(20f)),
            horizontalArrangement = Arrangement.SpaceAround) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Label("${weather.high}°", sp(36f), weight = light); Label("high", sp(18f), alpha = 0.7f)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Label("${weather.low}°", sp(36f), weight = light); Label("low", sp(18f), alpha = 0.7f)
            }
        }
    }
}

@Composable
private fun LocationPanel(sp: (Float) -> TextUnit, u: (Float) -> Dp) {
    val context = LocalContext.current
    var place by remember { mutableStateOf<Pair<Location, Address?>?>(null) }
    var status by remember { mutableStateOf("finding you…") }
    LaunchedEffect(Unit) {
        if (!hasLocation(context)) { status = "Allow location to see where you are"; return@LaunchedEffect }
        place = withContext(Dispatchers.IO) { lastLocation(context)?.let { it to address(context, it) } }
        if (place == null) status = "location unavailable"
    }
    Column(Modifier.fillMaxSize().padding(horizontal = u(34f)), verticalArrangement = Arrangement.Center) {
        val (location, address) = place ?: run { Label(status, sp(25f)); return@Column }
        Label(address?.locality ?: address?.subAdminArea ?: "you are here", sp(56f), weight = light)
        address?.thoroughfare?.let { street ->
            Label(listOfNotNull(address.subThoroughfare, street).joinToString(" "), sp(30f), weight = light)
        }
        address?.adminArea?.let { Label(listOfNotNull(it, address.postalCode).joinToString(" "), sp(25f), alpha = 0.75f) }
        Spacer(Modifier.height(u(18f)))
        Label(String.format(Locale.US, "%.4f, %.4f", location.latitude, location.longitude), sp(21f), alpha = 0.6f)
    }
}

/** Facet's stopwatch: lap list, hr:m:s with dimmed milliseconds, a + lap button, reset and start/stop. */
@Composable
private fun StopwatchPanel(sp: (Float) -> TextUnit, u: (Float) -> Dp) {
    var shown by remember { mutableLongStateOf(Stopwatch.elapsed()) }
    LaunchedEffect(Stopwatch.running) {
        shown = Stopwatch.elapsed()
        while (Stopwatch.running) { delay(31); shown = Stopwatch.elapsed() }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = u(24f)), verticalArrangement = Arrangement.Bottom) {
        val laps = Stopwatch.laps()
        laps.withIndex().toList().takeLast(4).forEach { (i, lap) ->
            val a = if (i == laps.lastIndex) 1f else 0.5f
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Label("lap ${i + 1}", sp(30f), a, light)
                Label(Stopwatch.lapText(lap), sp(30f), a, light)
            }
        }
        val (main, millis) = Stopwatch.parts(shown)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Label(main, sp(66f), weight = light)
            Label(millis, sp(66f), alpha = 0.5f, weight = light, modifier = Modifier.weight(1f))
            Label("+", sp(66f), weight = FontWeight.Bold,
                modifier = Modifier.clickable(enabled = Stopwatch.running) { Stopwatch.lap() })
        }
        Row(Modifier.fillMaxWidth()) {
            listOf("hr" to 0.12f, "m" to 0.14f, "s" to 0.30f, "ms" to 0.3f).forEach { (label, w) ->
                Label(label, sp(18f), alpha = 0.7f, modifier = Modifier.weight(w))
            }
            Label("lap", sp(18f))
        }
        Spacer(Modifier.height(u(18f)))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(u(24f))) {
            @Composable
            fun button(label: String, action: () -> Unit) = Box(
                Modifier.weight(1f).height(u(48f)).border(u(3f), Color.White).clickable(onClick = action),
                contentAlignment = Alignment.Center
            ) { Label(label, sp(21f), weight = FontWeight.Bold) }
            button("reset") { Stopwatch.reset() }
            button(if (Stopwatch.running) "stop" else "start") { Stopwatch.toggle() }
        }
    }
}
