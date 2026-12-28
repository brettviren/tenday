package io.github.brettviren.tenday

import android.graphics.Color

/** Colours of the web page's light and dark themes, fitted to the background they are drawn on. */
class Palette private constructor(
    val ink: Int, val dim: Int, val line: Int, val night: Int, val chip: Int,
    /** Drawn around text that has to stand out from a wallpaper; 0 for none. */
    val shadow: Int,
    val temp: Int, val feels: Int, val dew: Int, val rain: Int, val cloud: Int, val humidity: Int,
    val wind: Int, val sun: Int, val high: Int, val low: Int,
) {
    val pressure get() = feels
    val gust get() = feels

    companion object {
        /** For [background], which can be [Color.TRANSPARENT], with either light or dark text. */
        fun on(background: Int, lightText: Boolean): Palette {
            val clear = Color.alpha(background) == 0
            val ink = Color.parseColor(if (lightText) "#eceff2" else "#191d22")
            // Over a wallpaper these are see-through; over a colour, mixing gives the same look.
            fun faint(strength: Float) =
                Color.argb((255 * (if (clear) strength * 1.5f else strength)).toInt(), Color.red(ink), Color.green(ink), Color.blue(ink))
            val shadow = if (!clear) 0 else if (lightText) 0xb0000000.toInt() else 0xb0ffffff.toInt()
            val dim = faint(if (clear) 0.6f else 0.68f)
            fun series(vararg colors: String) = colors.map(Color::parseColor)
            val c = if (lightText) series(
                "#eb6263", "#9887ef", "#00a888", "#338ced", "#8a97a5", "#e76624", "#0aac23", "#e8a317", "#f58283", "#6aabf1",
            ) else series(
                "#ec4647", "#6a4ce2", "#00997b", "#257de0", "#9aa5b1", "#d9601f", "#008a17", "#f2a600", "#c62f31", "#1b64be",
            )
            return Palette(
                ink, dim, faint(0.14f), faint(0.07f), faint(0.1f), shadow,
                c[0], c[1], c[2], c[3], c[4], c[5], c[6], c[7], c[8], c[9],
            )
        }
    }
}
