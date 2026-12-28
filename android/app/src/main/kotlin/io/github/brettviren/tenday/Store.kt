package io.github.brettviren.tenday

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.Locale

/** The latest forecast for each location, one file each. */
class ForecastCache(context: Context) {
    class Entry(val fetched: Long, val forecast: JSONObject) {
        fun age(now: Long = System.currentTimeMillis()) = now - fetched
        fun isFresh(now: Long = System.currentTimeMillis()) = age(now) in 0 until TTL
    }

    private val directory = File(context.filesDir, "forecasts").apply { mkdirs() }

    private fun file(place: Place) =
        AtomicFile(File(directory, "%.3f_%.3f.json".format(Locale.ROOT, place.lat + 0.0, place.lon + 0.0)))

    /** Whatever is saved, however old: an old forecast is better than none when offline. */
    @Synchronized
    fun load(place: Place): Entry? = try {
        val entry = JSONObject(file(place).readFully().decodeToString())
        Entry(entry.getLong("fetched"), entry.getJSONObject("forecast"))
    } catch (e: IOException) {
        null
    } catch (e: JSONException) {
        null
    }

    @Synchronized
    fun save(place: Place, forecast: JSONObject, now: Long = System.currentTimeMillis()) {
        val target = file(place)
        val out = target.startWrite()
        try {
            out.write(JSONObject().put("fetched", now).put("forecast", forecast).toString().toByteArray())
            target.finishWrite(out)
        } catch (e: IOException) {
            target.failWrite(out)
            throw e
        }
        // Past ten days there is nothing left to show.
        directory.listFiles()?.filter { now - it.lastModified() > OpenMeteo.MAX_DAYS * 86_400_000L }?.forEach { it.delete() }
    }

    /** Fetch unless what is saved is fresh. Blocking; throws IOException if it can't. */
    fun refresh(place: Place): Entry {
        load(place)?.takeIf { it.isFresh() }?.let { return it }
        return Entry(System.currentTimeMillis(), OpenMeteo.fetch(place)).also { save(place, it.forecast, it.fetched) }
    }

    companion object {
        const val TTL = 55 * 60_000L // a little under the hourly widget update, so that each one fetches
    }
}

/** Things the app and its widgets share. */
class Shared(context: Context) {
    private val prefs = context.getSharedPreferences("shared", Context.MODE_PRIVATE)

    /** Where the phone was last found, for when its location can't be read. */
    var lastLocation: Place?
        get() = prefs.getString("location", null)?.let { Place.fromJson(JSONObject(it)) }
        set(value) = prefs.edit().putString("location", value?.toJson()?.toString()).apply()

    /** The places and units chosen in the web page, as it stores them. */
    var webPlaces: List<Place>
        get() = JSONArray(prefs.getString("places", "[]")).let { a -> (0 until a.length()).map { Place.fromJson(a.getJSONObject(it)) } }
        set(value) = prefs.edit().putString("places", JSONArray(value.map { it.toJson() }).toString()).apply()

    var metric: Boolean
        get() = prefs.getBoolean("metric", Locale.getDefault().country != "US")
        set(value) = prefs.edit().putBoolean("metric", value).apply()
}
