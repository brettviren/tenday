package io.github.brettviren.tenday

import org.json.JSONArray
import org.json.JSONObject
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Locale
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/** Converts from the metric units everything is fetched in. */
class Units(val metric: Boolean) {
    val wind = if (metric) "km/h" else "mph"
    val rain = if (metric) "mm" else "in"
    val pressure = if (metric) "hPa" else "in"

    fun temp(v: Double) = if (metric) v else v * 9 / 5 + 32
    fun toWind(v: Double) = if (metric) v else v / 1.609344
    fun toRain(v: Double) = if (metric) v else v / 25.4
    fun toSnow(v: Double) = if (metric) v else v / 2.54
    fun toPressure(v: Double) = if (metric) v else v * 0.02953

    fun hour(hour: Int) =
        if (metric) "%02d:00".format(Locale.ROOT, hour) else "${(hour + 11) % 12 + 1} ${if (hour < 12) "AM" else "PM"}"
}

/** Format a value, with a dash for missing data and never "-0". */
fun number(v: Double, decimals: Int = 0): String {
    if (v.isNaN()) return "–"
    val text = "%.${decimals}f".format(Locale.ROOT, v)
    return if (text.toDouble() == 0.0) text.removePrefix("-") else text
}

fun compass(degrees: Double) =
    if (degrees.isNaN()) "" else listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")[(degrees / 45).roundToInt() % 8]

enum class Icon { NONE, SUN, PARTLY, CLOUD, FOG, DRIZZLE, RAIN, SNOW, STORM }

/** Icon for a WMO weather code; null is missing data. */
fun iconFor(code: Int?): Icon = when {
    code == null -> Icon.NONE
    code in listOf(56, 57, 66, 67) -> Icon.SNOW // freezing drizzle and rain
    code <= 1 -> Icon.SUN
    code <= 2 -> Icon.PARTLY
    code <= 3 -> Icon.CLOUD
    code <= 48 -> Icon.FOG
    code <= 55 -> Icon.DRIZZLE
    code <= 65 -> Icon.RAIN
    code <= 77 -> Icon.SNOW
    code <= 82 -> Icon.RAIN
    code <= 86 -> Icon.SNOW
    else -> Icon.STORM
}

/** [precip] is ready to show, "–" when dry, and is a depth of snow if [snowy]. */
class Day(
    val date: LocalDate, val icon: Icon, val high: Double, val low: Double, val precip: String, val snowy: Boolean,
)

/**
 * An Open-Meteo reply in display units: up to [days] days, starting with today at the place.
 * Missing numbers are NaN. Fails if the reply has nothing for today or later.
 */
class Forecast(raw: JSONObject, val units: Units, days: Int, now: Instant = Instant.now()) {
    private val hourly = raw.getJSONObject("hourly")
    private val daily = raw.getJSONObject("daily")
    private val firstDay: Int
    val dayCount: Int
    val hours get() = dayCount * 24
    val startDate: LocalDate

    /** Index of the current hour, clamped to the data. */
    val nowIndex: Int

    init {
        val local = LocalDateTime.ofInstant(now, ZoneOffset.UTC).plusSeconds(raw.getLong("utc_offset_seconds"))
        val dates = daily.getJSONArray("time")
        val all = (0 until dates.length()).map { LocalDate.parse(dates.getString(it)) }
        firstDay = all.indexOfFirst { it >= local.toLocalDate() }
        require(firstDay >= 0) { "The forecast is over" }
        dayCount = minOf(days, all.size - firstDay)
        startDate = all[firstDay]
        nowIndex = Duration.between(startDate.atStartOfDay(), local).toHours().toInt().coerceIn(0, hours - 1)
    }

    fun hourly(name: String, convert: (Double) -> Double = { it }): DoubleArray {
        val values = hourly.getJSONArray(name)
        return DoubleArray(hours) { convert(values.optDouble(firstDay * 24 + it)) } // NaN stays NaN
    }

    /** Runs of dark hours as (start, end) indices, the end not included. */
    fun nights(): List<Pair<Int, Int>> {
        val dark = hourly("is_day").map { it == 0.0 }
        val starts = dark.indices.filter { dark[it] && !dark.getOrElse(it - 1) { false } }
        return starts.map { s -> s to ((s until hours).firstOrNull { !dark[it] } ?: hours) }
    }

    fun days(): List<Day> = (0 until dayCount).map { i ->
        val at = { name: String -> daily.getJSONArray(name).optDouble(firstDay + i) }
        val rain = at("precipitation_sum").orZero()
        val (precip, snowy) = precip(units.toRain(rain), units.toSnow(at("snowfall_sum").orZero()))
        Day(
            startDate.plusDays(i.toLong()), iconFor(dayCode(i, at("weather_code"), rain)),
            units.temp(at("temperature_2m_max")), units.temp(at("temperature_2m_min")), precip, snowy,
        )
    }

    private fun precip(rain: Double, snow: Double): Pair<String, Boolean> = when {
        snow >= (if (units.metric) 0.5 else 0.2) -> (if (units.metric) number(snow) + "cm" else number(snow, 1)) to true
        rain < (if (units.metric) 0.1 else 0.005) -> "–" to false
        else -> number(rain, if (units.metric) 1 else 2) to false
    }

    /** The daily code reports the worst hour; on an effectively dry day use daytime cloud. */
    private fun dayCode(i: Int, code: Double, rain: Double): Int? {
        if (code.isNaN()) return null
        if (code < 51 || code >= 95 || rain >= 0.25) return code.toInt()
        val clouds = hourly("cloud_cover").slice(i * 24 + 8 until i * 24 + 18).filterNot { it.isNaN() }
        val mean = if (clouds.isEmpty()) 0.0 else clouds.average()
        return if (mean < 15) 0 else if (mean < 35) 1 else if (mean < 75) 2 else 3
    }

    companion object {
        private fun Double.orZero() = if (isNaN()) 0.0 else this

        /** A made-up reply for previews, starting on [start]. */
        fun sample(start: LocalDate = LocalDate.now(ZoneOffset.UTC)): JSONObject {
            val days = OpenMeteo.MAX_DAYS
            fun wave(base: Double, size: Double, period: Double, phase: Double = 0.0) = JSONArray(
                (0 until days * 24).map { ((base + size * sin(2 * PI * (it - phase) / period)) * 10).roundToInt() / 10.0 })
            val hourly = JSONObject()
                .put("time", JSONArray((0 until days * 24).map { start.atStartOfDay().plusHours(it.toLong()).toString() }))
                .put("temperature_2m", wave(17.0, 5.0, 24.0, 9.0))
                .put("apparent_temperature", wave(16.0, 6.0, 24.0, 9.0))
                .put("dew_point_2m", wave(9.0, 2.5, 60.0))
                .put("relative_humidity_2m", wave(62.0, 20.0, 24.0, 21.0))
                .put("precipitation_probability", wave(42.0, 38.0, 80.0, 50.0))
                .put("precipitation", JSONArray((0 until days * 24).map { maxOf(0.0, 2.5 * sin(2 * PI * (it - 55) / 80.0) - 1) }))
                .put("cloud_cover", wave(50.0, 45.0, 80.0, 45.0))
                .put("pressure_msl", wave(1014.0, 7.0, 130.0))
                .put("wind_speed_10m", wave(14.0, 6.0, 50.0))
                .put("wind_gusts_10m", wave(24.0, 10.0, 50.0))
                .put("wind_direction_10m", wave(200.0, 90.0, 160.0))
                .put("is_day", JSONArray((0 until days * 24).map { if (it % 24 in 6..18) 1 else 0 }))
            val daily = JSONObject()
                .put("time", JSONArray((0 until days).map { start.plusDays(it.toLong()).toString() }))
                .put("weather_code", JSONArray(listOf(1, 2, 61, 63, 3, 2, 95, 80, 45, 0)))
                .put("temperature_2m_max", JSONArray(listOf(22, 23, 19, 18, 20, 22, 24, 21, 19, 22)))
                .put("temperature_2m_min", JSONArray(listOf(12, 13, 12, 10, 9, 11, 14, 13, 11, 11)))
                .put("precipitation_sum", JSONArray(listOf(0, 0, 3.4, 14.2, 0, 0, 8.1, 5.5, 0, 0)))
                .put("snowfall_sum", JSONArray(List(days) { 0 }))
            return JSONObject().put("utc_offset_seconds", 0).put("hourly", hourly).put("daily", daily)
        }
    }
}
