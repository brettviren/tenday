package io.github.brettviren.tenday

import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

/** Round tick values covering low..high, and the decimals needed to print them. */
fun makeTicks(low: Double, high: Double, want: Int): Pair<List<Double>, Int> {
    val raw = ((high - low) / want).takeIf { it > 0 } ?: 1.0
    val power = 10.0.pow(floor(log10(raw)))
    val step = listOf(1, 2, 5, 10).map { it * power }.first { it >= raw * (1 - 1e-9) }
    val first = floor(low / step + 1e-9).toInt()
    val last = maxOf(first + 1, ceil(high / step - 1e-9).toInt())
    return (first..last).map { it * step } to maxOf(0, -floor(log10(step) + 1e-9).toInt())
}

/**
 * Draws a strip of days above hourly graphs, filling whatever space it is given.
 *
 * Lengths are in dp. When space is short the graphs get flatter, then everything smaller.
 */
class Chart(private val fc: Forecast, private val palette: Palette, private val graphs: Int, private val icons: Boolean) {
    private enum class Style { PLAIN, DASH, SOFT, AREA }
    private class Line(val data: DoubleArray, val color: Int, val style: Style = Style.PLAIN, val width: Float = 1.8f)
    private class Legend(val color: Int, val label: String, val value: String)
    private class Graph(
        val low: Double, val high: Double, val legend: List<Legend>,
        val lines: List<Line> = emptyList(), // drawn in order, last on top
        val bars: List<Double> = emptyList(),
        val arrows: DoubleArray? = null, // wind directions
        val ticks: List<Double>? = null,
    )

    private val units = fc.units
    private val iconArt = Icons(palette)
    private val gutter = if (graphs > 0) GUTTER else 0f
    private val text = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
    }

    fun draw(canvas: Canvas, width: Float, height: Float) {
        val columns = fc.dayCount
        // Dates are the first thing to go when only a low strip fits.
        val dates = graphs > 0 || height >= stripHeight(true)
        val strip = stripHeight(dates)
        val least = minOf(height / (strip + graphs * MIN_GRAPH), width / (gutter + columns * MIN_COLUMN))
        val roomy = minOf(height / (strip + graphs * ROOMY_GRAPH), width / (gutter + columns * ROOMY_COLUMN))
        val scale = if (least < 1) least else roomy.coerceIn(1f, MAX_SCALE)
        val w = width / scale
        val h = height / scale
        canvas.at(gutter * scale, 0f, scale) {
            if (graphs == 0) {
                translate(0f, (h - strip) / 2)
                strip(this, w, strip, dates)
                return@at
            }
            val plotWidth = w - gutter - 1
            strip(this, plotWidth, strip, dates)
            val each = (h - strip) / graphs
            GRAPHS.take(graphs).forEachIndexed { i, make ->
                at(0f, strip + i * each) { graph(this, make(), plotWidth, each - LEGEND - AXIS) }
            }
        }
    }

    private fun stripHeight(dates: Boolean) = STRIP - (if (icons) 0f else ICON) - (if (dates) 0f else DATE)

    // ---- what each graph shows

    private fun temperature(): Graph {
        val temp = fc.hourly("temperature_2m", units::temp)
        val feels = fc.hourly("apparent_temperature", units::temp)
        val dew = fc.hourly("dew_point_2m", units::temp)
        val (low, high) = extent(temp, feels, dew)
        val now = { s: DoubleArray -> number(s[fc.nowIndex]) + "°" }
        return Graph(
            low, high,
            listOf(Legend(palette.temp, "Temp", now(temp)), Legend(palette.feels, "Feels", now(feels)), Legend(palette.dew, "Dew point", now(dew))),
            listOf(Line(feels, palette.feels, Style.DASH), Line(dew, palette.dew), Line(temp, palette.temp, width = 2.4f)),
        )
    }

    private fun chance(): Graph {
        val chance = fc.hourly("precipitation_probability")
        val cloud = fc.hourly("cloud_cover")
        val humidity = fc.hourly("relative_humidity_2m")
        val now = { s: DoubleArray -> number(s[fc.nowIndex]) + "%" }
        return Graph(
            0.0, 100.0,
            listOf(Legend(palette.rain, "Precip chance", now(chance)), Legend(palette.cloud, "Cloud", now(cloud)), Legend(palette.humidity, "Humidity", now(humidity))),
            listOf(Line(cloud, palette.cloud, Style.AREA), Line(humidity, palette.humidity), Line(chance, palette.rain, Style.SOFT, 2.4f)),
            ticks = listOf(0.0, 50.0, 100.0),
        )
    }

    private fun precipitation(): Graph {
        val rain = fc.hourly("precipitation", units::toRain)
        val size = if (fc.dayCount >= 10) 6 else if (fc.dayCount >= 5) 3 else 1
        val bars = rain.toList().chunked(size) { hours -> hours.sumOf { if (it.isNaN()) 0.0 else it } }
        val value = number(bars[fc.nowIndex / size], if (units.metric) 1 else 2)
        return Graph(
            0.0, maxOf(if (units.metric) 2.0 else 0.1, bars.max()),
            listOf(Legend(palette.rain, "Precip", "$value ${units.rain} / ${if (size > 1) "$size h" else "h"}")), bars = bars,
        )
    }

    private fun wind(): Graph {
        val speed = fc.hourly("wind_speed_10m", units::toWind)
        val gusts = fc.hourly("wind_gusts_10m", units::toWind)
        val direction = fc.hourly("wind_direction_10m")
        val now = fc.nowIndex
        return Graph(
            0.0, extent(speed, gusts).second,
            listOf(
                Legend(palette.wind, "Wind", "${compass(direction[now])} ${number(speed[now])} ${units.wind}".trim()),
                Legend(palette.gust, "Gusts", "${number(gusts[now])} ${units.wind}"),
            ),
            listOf(Line(gusts, palette.gust, Style.DASH), Line(speed, palette.wind, width = 2.4f)),
            arrows = direction,
        )
    }

    private fun pressure(): Graph {
        val data = fc.hourly("pressure_msl", units::toPressure)
        val (low, high) = extent(data)
        val value = "${number(data[fc.nowIndex], if (units.metric) 0 else 2)} ${units.pressure}"
        return Graph(low, high, listOf(Legend(palette.pressure, "Pressure", value)), listOf(Line(data, palette.pressure)))
    }

    private fun extent(vararg series: DoubleArray): Pair<Double, Double> {
        val values = series.flatMap { it.toList() }.filterNot { it.isNaN() }
        return if (values.isEmpty()) 0.0 to 1.0 else values.min() to values.max()
    }

    // ---- drawing

    private fun label(
        canvas: Canvas, s: String, x: Float, y: Float, size: Float,
        color: Int = palette.dim, bold: Boolean = false, align: Paint.Align = Paint.Align.CENTER,
    ): Float {
        text.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        text.textSize = size
        text.color = color
        text.textAlign = align
        if (palette.shadow != 0) text.setShadowLayer(2f, 0f, 0f, palette.shadow)
        canvas.drawText(s, x, y, text)
        return text.measureText(s)
    }

    private fun dayName(i: Int) = fc.startDate.plusDays(i.toLong()).dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)

    private fun strip(canvas: Canvas, width: Float, height: Float, dates: Boolean) {
        val column = width / fc.dayCount
        stroke.setLine(palette.line, 1f)
        for (i in (if (graphs > 0) 0 else 1)..(if (graphs > 0) fc.dayCount else fc.dayCount - 1))
            canvas.drawLine(i * column, 0f, i * column, height, stroke)
        fc.days().forEachIndexed { i, day ->
            val x = (i + .5f) * column
            var y = 15f
            label(canvas, dayName(i), x, y, 13f, palette.ink, true)
            if (dates) {
                y += DATE
                label(canvas, "${day.date.monthValue}/${day.date.dayOfMonth}", x, y, 11f)
            }
            if (icons) {
                canvas.at(x - 15, y + 5, .9375f) { iconArt.draw(this, day.icon) }
                y += ICON
            }
            label(canvas, number(day.high) + "°", x, y + 18, 15f, palette.high, true)
            label(canvas, number(day.low) + "°", x, y + 35, 14f, palette.low)
            val wet = day.precip != "–"
            // With no gutter for the unit it goes on each number.
            val unit = if (gutter > 0 || !wet || day.precip.endsWith("cm")) "" else if (units.metric) "mm" else "″"
            val shift = if (day.snowy) 6f else 0f
            val wide = label(canvas, day.precip + unit, x + shift, y + 52, 11f, if (wet) palette.ink else palette.dim, wet)
            if (day.snowy) canvas.at(x + shift - wide / 2 - 7, y + 48) { iconArt.flake(this) }
            if (i == 0 && gutter > 0) label(canvas, units.rain, -5f, y + 52, 11f, align = Paint.Align.RIGHT)
        }
    }

    private fun graph(canvas: Canvas, graph: Graph, width: Float, plot: Float) {
        legend(canvas, graph.legend, width)
        canvas.at(0f, LEGEND) {
            background(this, width, plot)
            val (ticks, decimals) = graph.ticks?.let { it to 0 } ?: makeTicks(graph.low, graph.high, if (plot < 70) 2 else 4)
            val head = if (graph.arrows != null) 18f else 5f
            val base = plot - 1
            val x = { i: Float -> i / fc.hours * width }
            val y = { v: Double -> (base - (v - ticks.first()) / (ticks.last() - ticks.first()) * (base - head)).toFloat() }

            ticks.forEachIndexed { i, tick ->
                stroke.setLine(palette.line, 1f)
                drawLine(0f, y(tick), width, y(tick), stroke)
                label(this, number(tick, decimals), -5f, y(tick) + if (i > 0) 4 else 0, 11f, align = Paint.Align.RIGHT)
            }
            bars(this, graph.bars, width, base, y)
            graph.lines.forEach { line(this, it, x, y, base) }
            graph.arrows?.let { arrows(this, it, x) }

            stroke.setLine(palette.ink, 1f)
            drawLine(x(fc.nowIndex + .5f), 0f, x(fc.nowIndex + .5f), plot, stroke)
        }
    }

    /** Night shading, day lines and time labels, the same behind every graph. */
    private fun background(canvas: Canvas, width: Float, plot: Float) {
        val x = { i: Int -> i.toFloat() / fc.hours * width }
        fill.color = palette.night
        for ((start, end) in fc.nights()) canvas.drawRect(x(start), 0f, x(end), plot, fill)
        val y = plot + 12
        for (day in 0 until fc.dayCount) {
            val i = day * 24
            stroke.setLine(palette.line, 1f)
            canvas.drawLine(x(i), 0f, x(i), plot, stroke)
            if (x(24) < HOUR_LABELS) {
                label(canvas, dayName(day), x(i + 12), y, 10.5f)
                continue
            }
            label(canvas, dayName(day), x(i) + 2, y, 10.5f, palette.ink, true, Paint.Align.LEFT)
            for (hour in 6..18 step 6) {
                stroke.setLine(palette.dim, 1f)
                canvas.drawLine(x(i + hour), plot, x(i + hour), plot + 3, stroke)
                label(canvas, units.hour(hour), x(i + hour), y, 10.5f)
            }
        }
        stroke.setLine(palette.line, 1f)
        canvas.drawLine(width, 0f, width, plot, stroke)
    }

    /** As many of the items as fit, the most important being first. */
    private fun legend(canvas: Canvas, items: List<Legend>, width: Float) {
        var x = 2f
        for (item in items) {
            text.textSize = 12f
            text.typeface = Typeface.DEFAULT
            val name = text.measureText(item.label + " ")
            text.typeface = Typeface.DEFAULT_BOLD
            val wide = 16 + name + text.measureText(item.value)
            if (x > 2 && x + wide > width) break
            fill.color = item.color
            canvas.drawRoundRect(x, LEGEND - 11, x + 12, LEGEND - 8, 1.5f, 1.5f, fill)
            label(canvas, item.label, x + 16, LEGEND - 5, 12f, align = Paint.Align.LEFT)
            label(canvas, item.value, x + 16 + name, LEGEND - 5, 12f, palette.ink, true, Paint.Align.LEFT)
            x += wide + 12
        }
    }

    private fun bars(canvas: Canvas, bars: List<Double>, width: Float, base: Float, y: (Double) -> Float) {
        if (bars.isEmpty()) return
        val slot = width / bars.size
        val gap = if (slot > 6) 2f else .5f
        fill.color = palette.rain
        bars.forEachIndexed { i, v ->
            if (v <= 0) return@forEachIndexed
            val top = minOf(y(v), base - 1.5f)
            val r = minOf(3f, base - top, (slot - gap) / 2)
            val path = Path().apply {
                addRoundRect(i * slot + gap / 2, top, (i + 1) * slot - gap / 2, base, floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f), Path.Direction.CW)
            }
            canvas.drawPath(path, fill)
        }
    }

    private fun line(canvas: Canvas, line: Line, x: (Float) -> Float, y: (Double) -> Float, base: Float) {
        // Runs of known hours, so that missing data leaves a gap.
        val runs = mutableListOf<MutableList<Int>>()
        for (i in line.data.indices) {
            if (line.data[i].isNaN()) continue
            if (i == 0 || line.data[i - 1].isNaN()) runs += mutableListOf<Int>()
            runs.last() += i
        }
        for (run in runs) {
            val path = Path()
            run.forEachIndexed { n, i ->
                if (n == 0) path.moveTo(x(i + .5f), y(line.data[i])) else path.lineTo(x(i + .5f), y(line.data[i]))
            }
            if (line.style == Style.AREA || line.style == Style.SOFT) {
                fill.color = line.color
                fill.alpha = if (line.style == Style.AREA) 71 else 41
                canvas.drawPath(Path(path).apply {
                    lineTo(x(run.last() + .5f), base)
                    lineTo(x(run.first() + .5f), base)
                    close()
                }, fill)
            }
            stroke.setLine(line.color, line.width)
            if (line.style == Style.DASH) stroke.pathEffect = DashPathEffect(floatArrayOf(4f, 3f), 0f)
            canvas.drawPath(path, stroke)
        }
    }

    private fun arrows(canvas: Canvas, directions: DoubleArray, x: (Float) -> Float) {
        val step = listOf(1, 2, 3, 6, 12).firstOrNull { x(it.toFloat()) >= 15 } ?: 12
        for (i in step / 2 until fc.hours step step) {
            if (directions[i].isNaN()) continue
            canvas.at(x(i + .5f), 8f) {
                rotate((directions[i].toFloat() + 180) % 360)
                stroke.setLine(palette.dim, 1.4f)
                drawLines(floatArrayOf(0f, 5f, 0f, -5f, -3f, -1.5f, 0f, -5f, 0f, -5f, 3f, -1.5f), stroke)
            }
        }
    }

    private fun Paint.setLine(color: Int, width: Float) {
        this.color = color
        strokeWidth = width
        pathEffect = null
    }

    companion object {
        /** In the order they are shown. */
        val GRAPH_NAMES = listOf("temperature", "chance of precipitation", "precipitation", "wind", "pressure")
        private val GRAPHS: List<Chart.() -> Graph> =
            listOf({ temperature() }, { chance() }, { precipitation() }, { wind() }, { pressure() })

        private const val GUTTER = 32f
        private const val STRIP = 124f // the days, with dates and icons, and then what each of those takes
        private const val ICON = 36f
        private const val DATE = 14f
        private const val LEGEND = 24f // above each graph's plot
        private const val AXIS = 16f // below it
        private const val MIN_GRAPH = LEGEND + 46 + AXIS
        private const val ROOMY_GRAPH = LEGEND + 112 + AXIS
        private const val MIN_COLUMN = 31f
        private const val ROOMY_COLUMN = 56f
        private const val MAX_SCALE = 1.8f
        private const val HOUR_LABELS = 220 // days at least this wide get hour labels
    }
}
