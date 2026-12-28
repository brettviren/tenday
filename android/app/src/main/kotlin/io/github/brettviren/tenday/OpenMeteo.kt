package io.github.brettviren.tenday

import android.net.Uri
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class Place(val name: String, val lat: Double, val lon: Double, val area: String = "") {
    val label get() = listOf(name, area).filter { it.isNotEmpty() }.joinToString(", ")

    fun toJson(): JSONObject = JSONObject().put("name", name).put("lat", lat).put("lon", lon).put("area", area)

    companion object {
        /** Also reads the places saved by the web page, which have no area. */
        fun fromJson(j: JSONObject) = Place(j.getString("name"), j.getDouble("lat"), j.getDouble("lon"), j.optString("area"))
    }
}

/** Finds places and fetches forecasts. Blocking; everything can throw IOException. */
object OpenMeteo {
    const val MAX_DAYS = 10
    private const val HOURLY = "temperature_2m,apparent_temperature,dew_point_2m,relative_humidity_2m," +
        "precipitation_probability,precipitation,cloud_cover,pressure_msl,wind_speed_10m,wind_gusts_10m," +
        "wind_direction_10m,is_day"
    private const val DAILY = "weather_code,temperature_2m_max,temperature_2m_min,precipitation_sum,snowfall_sum"

    private val US_STATES = ("Alabama:al,Alaska:ak,Arizona:az,Arkansas:ar,California:ca,Colorado:co,Connecticut:ct," +
        "Delaware:de,District of Columbia:dc,Florida:fl,Georgia:ga,Hawaii:hi,Idaho:id,Illinois:il,Indiana:in,Iowa:ia," +
        "Kansas:ks,Kentucky:ky,Louisiana:la,Maine:me,Maryland:md,Massachusetts:ma,Michigan:mi,Minnesota:mn," +
        "Mississippi:ms,Missouri:mo,Montana:mt,Nebraska:ne,Nevada:nv,New Hampshire:nh,New Jersey:nj,New Mexico:nm," +
        "New York:ny,North Carolina:nc,North Dakota:nd,Ohio:oh,Oklahoma:ok,Oregon:or,Pennsylvania:pa,Rhode Island:ri," +
        "South Carolina:sc,South Dakota:sd,Tennessee:tn,Texas:tx,Utah:ut,Vermont:vt,Virginia:va,Washington:wa," +
        "West Virginia:wv,Wisconsin:wi,Wyoming:wy").split(",").associate { it.substringBefore(":") to it.substringAfter(":") }

    private fun get(url: String, vararg params: Pair<String, Any>): JSONObject {
        val uri = Uri.parse(url).buildUpon().apply { params.forEach { (k, v) -> appendQueryParameter(k, v.toString()) } }
        val connection = URL(uri.build().toString()).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 15_000
            connection.setRequestProperty("User-Agent", "tenday") // the default gives away the phone's model
            if (connection.responseCode != 200) throw IOException("HTTP ${connection.responseCode}")
            return JSONObject(connection.inputStream.bufferedReader().readText())
        } catch (e: JSONException) {
            throw IOException(e)
        } finally {
            connection.disconnect()
        }
    }

    fun fetch(place: Place): JSONObject = get(
        "https://api.open-meteo.com/v1/forecast", "latitude" to place.lat, "longitude" to place.lon,
        "timezone" to "auto", "forecast_days" to MAX_DAYS, "hourly" to HOURLY, "daily" to DAILY,
    )

    /** Places matching "NAME", "NAME, REGION" or a postal code, best first. */
    fun search(query: String): List<Place> {
        val parts = query.split(",").map { it.trim() }
        return choose(
            get("https://geocoding-api.open-meteo.com/v1/search", "name" to parts[0], "count" to 50, "language" to "en", "format" to "json"),
            parts.drop(1).filter { it.isNotEmpty() },
        )
    }

    fun choose(reply: JSONObject, regions: List<String>): List<Place> {
        val results = reply.optJSONArray("results") ?: return emptyList()
        return (0 until results.length()).map { results.getJSONObject(it) }
            .filter { r -> regions.all { isIn(r, it) } }
            .sortedBy { !it.optString("feature_code").startsWith("PPL") } // towns before airports, parks and the like
            .map {
                val area = listOf(it.optString("admin1"), it.optString("country")).filter { s -> s.isNotEmpty() }.distinct()
                Place(it.getString("name"), it.getDouble("latitude"), it.getDouble("longitude"), area.joinToString(", "))
            }
    }

    private fun isIn(result: JSONObject, area: String): Boolean {
        val region = result.optString("admin1")
        val code = result.optString("country_code")
        return listOfNotNull(region, US_STATES[region], result.optString("country"), code, "USA".takeIf { code == "US" })
            .any { it.equals(area, true) || area.length > 2 && it.startsWith(area, true) }
    }
}
