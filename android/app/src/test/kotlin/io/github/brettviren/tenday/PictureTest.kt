package io.github.brettviren.tenday

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.time.Instant
import java.time.LocalDate

/** Draws whole widgets with Android's own graphics code. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp-420dpi")
abstract class Pictures {
    protected val context: Context = RuntimeEnvironment.getApplication()

    protected fun picture(options: WidgetOptions, width: Int, height: Int, backdrop: Boolean = false): Bitmap {
        val raw = Forecast.sample(LocalDate.parse("2026-05-04"))
        val fc = Forecast(raw, Units(options.metric), options.days, Instant.parse("2026-05-04T10:20:00Z"))
        val density = context.resources.displayMetrics.density
        val view = Widgets.build(context, options, fc, "Paris", width, height).apply(context, FrameLayout(context))
        val w = (width * density).toInt()
        val h = (height * density).toInt()
        view.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, w, h)
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
            val canvas = Canvas(it)
            if (backdrop) context.getDrawable(R.drawable.preview_backdrop)!!.apply { setBounds(0, 0, w, h) }.draw(canvas)
            view.draw(canvas)
        }
    }
}

class PictureTest : Pictures() {
    private fun Bitmap.write(name: String) = File("build/pictures/$name.png").apply { parentFile!!.mkdirs() }
        .outputStream().use { compress(Bitmap.CompressFormat.PNG, 100, it) }

    /** Draws the pictures for the widget picker; the README says how to put them in the app. */
    @Test fun previews() = Preset.entries.forEach {
        picture(WidgetOptions.of(it, metric = false), it.width, it.height).write("preview_${it.name.lowercase()}")
    }

    @Test fun looks() {
        val base = WidgetOptions.of(Preset.FIVE_DAYS_GRAPH, metric = true).copy(showClock = true)
        WidgetOptions.BACKGROUNDS.forEach { (name, color) ->
            picture(base.copy(background = color), 360, 300, backdrop = true).write("look_$name")
        }
        val clear = base.copy(background = Color.TRANSPARENT, text = TextColor.DARK)
        picture(clear, 360, 300, backdrop = true).write("look_Transparent_dark")
    }

    @Test fun picturesFitAndroidsMemoryLimit() {
        val screen = context.resources.displayMetrics
        val options = WidgetOptions.of(Preset.EVERYTHING, false)
        val view = Widgets.build(context, options, Forecast(Forecast.sample(), Units(false), 10), "", 900, 900).apply(context, FrameLayout(context))
        val bitmap = (view.findViewById<ImageView>(R.id.chart).drawable as BitmapDrawable).bitmap
        assertTrue(bitmap.byteCount * 2 < screen.widthPixels * screen.heightPixels * 4 * 1.5)
    }

    @Test fun transparentOrColoured() {
        val options = WidgetOptions.of(Preset.STRIP, false)
        assertEquals(0, picture(options.copy(background = Color.TRANSPARENT), 360, 90).getPixel(3, 100))
        assertEquals(0xff10233f.toInt(), picture(options.copy(background = 0xff10233f.toInt()), 360, 90).getPixel(3, 100))
    }
}

class PictureSizesTest : Pictures() {
    /** Nothing should crash or come out blank, whatever the size. */
    @Test fun everySizeAndContent() {
        for (days in listOf(1, 3, 10)) for (graphs in 0..5) for (icons in listOf(true, false))
            for ((w, h) in listOf(110 to 50, 110 to 400, 360 to 60, 360 to 300, 700 to 900)) {
                val options = WidgetOptions(days, graphs, icons, false, background = Color.TRANSPARENT)
                val bitmap = picture(options, w, h)
                val pixels = IntArray(bitmap.width * bitmap.height).also { bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height) }
                assertTrue("$options at $w x $h", pixels.count { Color.alpha(it) > 200 } > 100)
            }
    }
}
