package io.github.brettviren.tenday

import android.app.PendingIntent
import android.app.WallpaperColors
import android.app.WallpaperManager
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import kotlin.math.sqrt

// Android lists one widget in its picker for each of these classes.
class TwoDaysWidget : Widget()
class StripWidget : Widget()
class FiveDaysWidget : Widget()
class TodayWidget : Widget()
class FiveDaysGraphWidget : Widget()
class ThreeDaysGraphsWidget : Widget()
class TenDaysGraphsWidget : Widget()
class EverythingWidget : Widget()

val PROVIDERS = mapOf(
    Preset.TWO_DAYS to TwoDaysWidget::class.java,
    Preset.STRIP to StripWidget::class.java,
    Preset.FIVE_DAYS to FiveDaysWidget::class.java,
    Preset.TODAY to TodayWidget::class.java,
    Preset.FIVE_DAYS_GRAPH to FiveDaysGraphWidget::class.java,
    Preset.THREE_DAYS_GRAPHS to ThreeDaysGraphsWidget::class.java,
    Preset.TEN_DAYS_GRAPHS to TenDaysGraphsWidget::class.java,
    Preset.EVERYTHING to EverythingWidget::class.java,
)

abstract class Widget : AppWidgetProvider() {
    /** Every hour, after a restart, and when first placed. */
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { Widgets.show(context, it) }
        RefreshJob.schedule(context)
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) =
        Widgets.show(context, id)

    override fun onDeleted(context: Context, ids: IntArray) = WidgetStore(context).delete(ids)
}

/** Draws widgets from saved forecasts; [RefreshJob] keeps those up to date. */
object Widgets {
    private const val HOUR = 3_600_000L
    private const val PADDING = 8
    private const val PLACE_HEIGHT = 20
    private const val CLOCK_HEIGHT = 30

    /** Everything placed and set up. */
    fun all(context: Context): Map<Int, WidgetOptions> {
        val manager = AppWidgetManager.getInstance(context)
        val store = WidgetStore(context)
        return PROVIDERS.values.flatMap { manager.getAppWidgetIds(ComponentName(context, it)).toList() }
            .mapNotNull { id -> store.load(id)?.let { id to it } }.toMap()
    }

    fun showAll(context: Context) = all(context).keys.forEach { show(context, it) }

    fun show(context: Context, id: Int) {
        val options = WidgetStore(context).load(id) ?: return // still being set up
        val place = options.place ?: Shared(context).lastLocation
        val entry = place?.let { ForecastCache(context).load(it) }
        val forecast = entry?.let { runCatching { Forecast(it.forecast, options.metric, options.days) }.getOrNull() }
        val old = if (entry != null && entry.age() > 3 * HOUR) " · ${entry.age() / HOUR} h old" else ""
        val message = when {
            place == null -> "Can't tell where this phone is. Tap to open Ten Day."
            forecast == null -> "Waiting for the forecast"
            else -> null
        }
        val make = { (width, height): Pair<Int, Int> ->
            build(context, options, forecast, (place?.name ?: "") + old, width, height, message)
        }
        val (portrait, landscape) = sizes(context, id)
        val views = if (portrait == landscape) make(portrait) else RemoteViews(make(landscape), make(portrait))
        AppWidgetManager.getInstance(context).updateAppWidget(id, views)
    }

    private fun Forecast(raw: org.json.JSONObject, metric: Boolean, days: Int) = Forecast(raw, Units(metric), days)

    /** Width and height in dp when the phone is upright, and when it's on its side. */
    fun sizes(context: Context, id: Int): Pair<Pair<Int, Int>, Pair<Int, Int>> {
        val preset = WidgetStore(context).preset(id)
        val o = AppWidgetManager.getInstance(context).getAppWidgetOptions(id)
        fun size(width: String, height: String) =
            (o.getInt(width).takeIf { it > 0 } ?: preset.width) to (o.getInt(height).takeIf { it > 0 } ?: preset.height)
        return size(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT) to
            size(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)
    }

    /** The widget's contents at one size in dp. A [message] takes the place of a missing forecast. */
    fun build(
        context: Context, options: WidgetOptions, forecast: Forecast?, title: String,
        width: Int, height: Int, message: String? = null,
    ): RemoteViews {
        val palette = Palette.on(options.background, lightText(context, options))
        val views = RemoteViews(context.packageName, R.layout.widget)

        val clear = Color.alpha(options.background) == 0
        views.setViewVisibility(R.id.fill, if (clear) View.GONE else View.VISIBLE)
        views.setInt(R.id.fill, "setColorFilter", options.background)

        views.setViewVisibility(R.id.header, if (options.showPlace || options.showClock) View.VISIBLE else View.GONE)
        views.setViewVisibility(R.id.place, if (options.showPlace) View.VISIBLE else View.INVISIBLE)
        views.setViewVisibility(R.id.clock, if (options.showClock) View.VISIBLE else View.GONE)
        views.setTextViewText(R.id.place, title)
        listOf(R.id.place, R.id.clock, R.id.message).forEach { views.setTextColor(it, palette.ink) }

        val header = if (options.showClock) CLOCK_HEIGHT else if (options.showPlace) PLACE_HEIGHT else 0
        val chartWidth = width - 2 * PADDING
        val chartHeight = height - 2 * PADDING - header
        val drawn = forecast != null && chartWidth > 0 && chartHeight > 0
        views.setViewVisibility(R.id.chart, if (drawn) View.VISIBLE else View.GONE)
        views.setViewVisibility(R.id.message, if (drawn) View.GONE else View.VISIBLE)
        views.setTextViewText(R.id.message, message ?: "")
        if (drawn) {
            views.setImageViewBitmap(R.id.chart, picture(context, Chart(forecast!!, palette, options.graphs, options.icons), chartWidth, chartHeight))
            views.setContentDescription(R.id.chart, describe(forecast))
        }

        val open = Intent(context, MainActivity::class.java)
        views.setOnClickPendingIntent(android.R.id.background, PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_IMMUTABLE))
        return views
    }

    private fun picture(context: Context, chart: Chart, width: Int, height: Int): Bitmap {
        val screen = context.resources.displayMetrics
        // Android refuses widgets whose pictures, for both orientations, need more memory than 1.5 screens.
        val most = 0.7f * screen.widthPixels * screen.heightPixels
        val scale = minOf(screen.density, sqrt(most / (width * height)))
        val bitmap = Bitmap.createBitmap((width * scale).toInt(), (height * scale).toInt(), Bitmap.Config.ARGB_8888)
        Canvas(bitmap).at(0f, 0f, scale) { chart.draw(this, width.toFloat(), height.toFloat()) }
        return bitmap
    }

    /** For screen readers. */
    private fun describe(forecast: Forecast) = forecast.days().joinToString(". ") {
        "${it.date.dayOfWeek.name.lowercase()}: ${it.icon.name.lowercase()}, high ${number(it.high)}, low ${number(it.low)}"
    }

    private fun lightText(context: Context, options: WidgetOptions): Boolean = when (options.text) {
        TextColor.LIGHT -> true
        TextColor.DARK -> false
        TextColor.AUTO ->
            if (Color.alpha(options.background) > 0) Color.luminance(options.background) < 0.4
            else !wallpaperIsLight(context)
    }

    private fun wallpaperIsLight(context: Context): Boolean {
        val colors: WallpaperColors = WallpaperManager.getInstance(context).getWallpaperColors(WallpaperManager.FLAG_SYSTEM) ?: return false
        return Color.luminance(colors.primaryColor.toArgb()) > 0.5
    }
}
