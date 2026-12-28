package io.github.brettviren.tenday

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class ForecastTest {
    private val monday = LocalDate.parse("2026-01-05")
    private val raw = Forecast.sample(monday).put("utc_offset_seconds", -5 * 3600)
    private val us = Units(false)
    private fun at(time: String) = Instant.parse(time)

    @Test fun numbers() {
        assertEquals("–", number(Double.NaN))
        assertEquals("0", number(-0.2))
        assertEquals("0.00", number(-0.004, 2))
        assertEquals("-4", number(-3.6))
        assertEquals(listOf("N", "NE", "N", "W", ""), listOf(0.0, 44.0, 350.0, 270.0, Double.NaN).map(::compass))
        assertEquals(listOf("12 AM", "6 AM", "12 PM", "11 PM"), listOf(0, 6, 12, 23).map(us::hour))
    }

    @Test fun ticks() {
        fun check(low: Double, high: Double, decimals: Int, vararg expected: Double) {
            val (values, places) = makeTicks(low, high, 4)
            org.junit.Assert.assertArrayEquals(expected, values.toDoubleArray(), 1e-6)
            assertEquals(decimals, places)
        }
        check(33.0, 72.0, 0, 30.0, 40.0, 50.0, 60.0, 70.0, 80.0)
        check(29.71, 30.42, 1, 29.6, 29.8, 30.0, 30.2, 30.4, 30.6)
        check(5.0, 5.0, 0, 5.0, 6.0)
    }

    @Test fun nowIsByThePlacesClock() =
        assertEquals(15, Forecast(raw, us, 10, at("2026-01-05T20:30:00Z")).nowIndex)

    @Test fun startsWithTodayEvenWhenFetchedEarlier() {
        val fc = Forecast(raw, us, 5, at("2026-01-08T04:59:00Z")) // still the 7th at the place
        assertEquals(LocalDate.parse("2026-01-07"), fc.startDate)
        assertEquals(5, fc.dayCount)
        assertEquals(23, fc.nowIndex)
        assertEquals("0.13", fc.days()[0].precip) // the third day of the reply
        assertEquals(3, Forecast(raw, us, 5, at("2026-01-12T12:00:00Z")).dayCount) // all that is left
    }

    @Test fun nothingLeft() {
        assertThrows(IllegalArgumentException::class.java) { Forecast(raw, us, 5, at("2026-02-01T00:00:00Z")) }
    }

    @Test fun nights() =
        assertEquals(listOf(0 to 6, 19 to 30, 43 to 48), Forecast(raw, us, 2, at("2026-01-05T12:00:00Z")).nights())

    @Test fun missingNumbers() {
        raw.getJSONObject("daily").put("temperature_2m_max", JSONArray(List(10) { JSONObject.NULL }))
            .put("weather_code", JSONArray(List(10) { JSONObject.NULL }))
        val day = Forecast(raw, us, 1, at("2026-01-05T12:00:00Z")).days().single()
        assertTrue(day.high.isNaN())
        assertEquals(Icon.NONE, day.icon)
    }

    @Test fun snowAndMetric() {
        raw.getJSONObject("daily").put("snowfall_sum", JSONArray(List(10) { 5.08 }))
        val now = at("2026-01-05T12:00:00Z")
        assertEquals("2.0", Forecast(raw, us, 1, now).days()[0].precip)
        assertEquals("5cm", Forecast(raw, Units(true), 1, now).days()[0].precip)
    }

    @Test fun searchResultsByRegion() {
        fun place(name: String, region: String, country: String, code: String, feature: String) = JSONObject()
            .put("name", name).put("admin1", region).put("country", country).put("country_code", code)
            .put("feature_code", feature).put("latitude", 1).put("longitude", 2)
        val reply = JSONObject().put("results", JSONArray(listOf(
            place("Paris Airport", "Texas", "United States", "US", "AIRP"),
            place("Paris", "Île-de-France", "France", "FR", "PPLC"),
            place("Paris", "Texas", "United States", "US", "PPLA2"),
        )))
        fun labels(vararg regions: String) = OpenMeteo.choose(reply, regions.toList()).map { it.label }
        assertEquals("Paris, Île-de-France, France", labels()[0])
        assertEquals("Paris, Texas, United States", labels("tx")[0])
        assertEquals("Paris, Texas, United States", labels("Texas", "USA")[0])
        assertEquals(emptyList<String>(), labels("Spain"))
        assertEquals(emptyList<Place>(), OpenMeteo.choose(JSONObject(), emptyList()))
    }
}
