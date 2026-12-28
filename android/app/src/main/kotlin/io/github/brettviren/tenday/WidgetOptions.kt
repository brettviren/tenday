package io.github.brettviren.tenday

import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.Color
import org.json.JSONObject

/** The widgets offered in the picker. Each is only a starting point: all of it can be changed. */
enum class Preset(val days: Int, val graphs: Int, val icons: Boolean, val width: Int, val height: Int) {
    TWO_DAYS(2, 0, true, 170, 180),
    STRIP(5, 0, false, 360, 90),
    FIVE_DAYS(5, 0, true, 360, 180),
    TODAY(1, 1, false, 360, 200),
    FIVE_DAYS_GRAPH(5, 1, true, 360, 280),
    THREE_DAYS_GRAPHS(3, 3, false, 360, 380),
    TEN_DAYS_GRAPHS(10, 2, true, 360, 380),
    EVERYTHING(10, 5, true, 360, 580),
}

enum class TextColor { AUTO, LIGHT, DARK }

data class WidgetOptions(
    val days: Int,
    val graphs: Int,
    val icons: Boolean,
    val metric: Boolean,
    val place: Place? = null, // null follows the phone
    val showPlace: Boolean = true,
    val showClock: Boolean = false,
    val background: Int = BACKGROUNDS.getValue("Slate"),
    val text: TextColor = TextColor.AUTO,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("days", days).put("graphs", graphs).put("icons", icons).put("metric", metric)
        .put("place", place?.toJson()).put("showPlace", showPlace).put("showClock", showClock)
        .put("background", background).put("text", text.name)

    companion object {
        val BACKGROUNDS = linkedMapOf(
            "Transparent" to Color.TRANSPARENT,
            "White" to 0xffffffff.toInt(), "Cream" to 0xfffaf3e3.toInt(), "Sky" to 0xffdcebfa.toInt(), "Mint" to 0xffdff3e6.toInt(),
            "Black" to 0xff000000.toInt(), "Slate" to 0xff14181d.toInt(), "Navy" to 0xff10233f.toInt(),
            "Forest" to 0xff10291f.toInt(), "Plum" to 0xff2a1933.toInt(),
        )

        fun of(preset: Preset, metric: Boolean) = WidgetOptions(preset.days, preset.graphs, preset.icons, metric)

        fun fromJson(j: JSONObject) = WidgetOptions(
            j.getInt("days"), j.getInt("graphs"), j.getBoolean("icons"), j.getBoolean("metric"),
            j.optJSONObject("place")?.let(Place::fromJson), j.getBoolean("showPlace"), j.getBoolean("showClock"),
            j.getInt("background"), TextColor.valueOf(j.getString("text")),
        )
    }
}

/** Each placed widget's options, by widget id. */
class WidgetStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("widgets", Context.MODE_PRIVATE)

    /** Null until the widget has been set up. */
    fun load(id: Int): WidgetOptions? = prefs.getString("$id", null)?.let { WidgetOptions.fromJson(JSONObject(it)) }

    fun save(id: Int, options: WidgetOptions) = prefs.edit().putString("$id", options.toJson().toString()).apply()

    fun delete(ids: IntArray) = prefs.edit().apply { ids.forEach { remove("$it") } }.apply()

    fun preset(id: Int): Preset {
        val provider = AppWidgetManager.getInstance(context).getAppWidgetInfo(id)?.provider?.className
        return PROVIDERS.entries.firstOrNull { it.value.name == provider }?.key ?: Preset.FIVE_DAYS
    }
}
