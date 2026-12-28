package io.github.brettviren.tenday

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.sqrt

/** The web page's weather icons, each drawn in a 32x32 box. */
class Icons(private val palette: Palette) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    fun draw(canvas: Canvas, icon: Icon) = when (icon) {
        Icon.NONE -> Unit
        Icon.SUN -> sun(canvas)
        Icon.PARTLY -> {
            canvas.at(5f, -4f, .85f) { sun(this) }
            canvas.at(-1f, 6f, .85f) { cloud(this) }
        }
        Icon.CLOUD -> cloud(canvas)
        Icon.FOG -> {
            cloud(canvas, -6f)
            lines(canvas, palette.cloud, 2f, 8f, 23f, 24f, 23f, 11f, 27.5f, 21f, 27.5f)
        }
        Icon.DRIZZLE -> {
            cloud(canvas, -5f)
            lines(canvas, palette.rain, 2f, 12f, 23f, 11f, 26f, 20f, 23f, 19f, 26f)
        }
        Icon.RAIN -> {
            cloud(canvas, -5f)
            lines(canvas, palette.rain, 2f, 11f, 23f, 9f, 28f, 17f, 23f, 15f, 28f, 23f, 23f, 21f, 28f)
        }
        Icon.SNOW -> {
            cloud(canvas, -5f)
            fill.color = palette.rain
            for ((x, y) in listOf(10f to 24f, 16f to 24f, 22f to 24f, 13f to 28.5f, 19f to 28.5f)) canvas.drawCircle(x, y, 1.5f, fill)
        }
        Icon.STORM -> {
            cloud(canvas, -5f)
            fill.color = palette.sun
            canvas.drawPath(BOLT, fill)
        }
    }

    /** A small snowflake centred on 0,0, to go beside snow totals. */
    fun flake(canvas: Canvas) = lines(canvas, palette.rain, 1.2f, 0f, -4f, 0f, 4f, -3.5f, -2f, 3.5f, 2f, -3.5f, 2f, 3.5f, -2f)

    private fun sun(canvas: Canvas) {
        fill.color = palette.sun
        canvas.drawCircle(16f, 16f, 6f, fill)
        for (i in 0 until 8) {
            canvas.save()
            canvas.rotate(i * 45f, 16f, 16f)
            lines(canvas, palette.sun, 2f, 16f, 3f, 16f, 7f)
            canvas.restore()
        }
    }

    private fun cloud(canvas: Canvas, dy: Float = 0f) = canvas.at(0f, dy) {
        fill.color = palette.chip
        drawPath(CLOUD, fill)
        stroke.color = palette.cloud
        stroke.strokeWidth = 2f
        drawPath(CLOUD, stroke)
    }

    private fun lines(canvas: Canvas, color: Int, width: Float, vararg points: Float) {
        stroke.color = color
        stroke.strokeWidth = width
        canvas.drawLines(points, stroke)
    }

    private companion object {
        val BOLT = Path().apply {
            moveTo(17f, 19f); lineTo(12f, 25f); lineTo(16f, 25f); lineTo(14f, 30f); lineTo(20f, 23f); lineTo(16f, 23f); lineTo(18f, 19f)
            close()
        }

        val CLOUD = Path().apply {
            moveTo(9f, 24f)
            arc(9f, 24f, 8.7f, 14f, 5f)
            arc(8.7f, 14f, 23f, 12.6f, 7.5f)
            arc(23f, 12.6f, 22.6f, 24f, 5.8f)
            close()
        }

        /** SVG's "A r r 0 0 1 x y": the shorter clockwise arc between two points. */
        fun Path.arc(x0: Float, y0: Float, x1: Float, y1: Float, radius: Float) {
            val half = hypot(x1 - x0, y1 - y0) / 2
            val r = maxOf(radius, half)
            val away = sqrt(r * r - half * half) / (2 * half)
            val cx = (x0 + x1) / 2 - (y1 - y0) * away
            val cy = (y0 + y1) / 2 + (x1 - x0) * away
            fun angle(x: Float, y: Float) = Math.toDegrees(atan2(y - cy, x - cx).toDouble()).toFloat()
            val start = angle(x0, y0)
            arcTo(RectF(cx - r, cy - r, cx + r, cy + r), start, (angle(x1, y1) - start + 360) % 360)
        }
    }
}

/** Draw with the origin moved, then the scale changed. */
inline fun Canvas.at(x: Float, y: Float, scale: Float = 1f, draw: Canvas.() -> Unit) {
    save()
    translate(x, y)
    scale(scale, scale)
    draw()
    restore()
}
