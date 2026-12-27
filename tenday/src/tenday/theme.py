"""Colours and icons, the same as the Ten Day web page."""

import re

LIGHT = dict(
    bg="#ffffff", ink="#191d22", dim="#5d6671", line="#dfe3e8", night="#eef1f5", chip="#eef1f5",
    temp="#ec4647", feels="#6a4ce2", dew="#00997b", rain="#257de0", cloud="#9aa5b1", hum="#d9601f",
    press="#6a4ce2", wind="#008a17", gust="#6a4ce2", sun="#f2a600", hi="#c62f31", lo="#1b64be",
)
DARK = dict(
    bg="#14181d", ink="#eceff2", dim="#9ba6b2", line="#2c343d", night="#1c2229", chip="#242c35",
    temp="#eb6263", feels="#9887ef", dew="#00a888", rain="#338ced", cloud="#6f7c8a", hum="#e76624",
    press="#9887ef", wind="#0aac23", gust="#9887ef", sun="#e8a317", hi="#f58283", lo="#6aabf1",
)


def colorize(svg: str, palette: dict[str, str]) -> str:
    """Replace every var(--name), as used in the web page's SVG, with its colour."""
    return re.sub(r"var\(--(\w+)\)", lambda m: palette[m[1]], svg)


def _cloud(y=0):
    return (
        f'<path transform="translate(0 {y})" d="M9 24a5 5 0 0 1-.3-10A7.5 7.5 0 0 1 23 12.6 5.8 5.8 0 0 1 22.6 24z"'
        ' fill="var(--chip)" stroke="var(--cloud)" stroke-width="2" stroke-linejoin="round"/>'
    )


def _strokes(path, color="rain", width=2):
    return f'<path d="{path}" fill="none" stroke="var(--{color})" stroke-width="{width}" stroke-linecap="round"/>'


_SUN = '<circle cx="16" cy="16" r="6" fill="var(--sun)"/>' + _strokes(
    "M16 3v4M16 25v4M3 16h4M25 16h4M6.8 6.8l2.8 2.8M22.4 22.4l2.8 2.8M6.8 25.2l2.8-2.8M22.4 9.6l2.8-2.8", "sun"
)

# Beside snow totals, centred on 0,0. Drawn because few text fonts have a snowflake, and one
# missing character makes the renderer change the font of the whole label.
FLAKE = '<path d="M0-4V4M-3.5-2L3.5 2M-3.5 2L3.5-2" stroke="var(--rain)" stroke-width="1.2" stroke-linecap="round"/>'

# Each is drawn in a 32x32 box.
ICONS = {
    "": "",
    "sun": _SUN,
    "partly": f'<g transform="translate(5 -4) scale(.85)">{_SUN}</g>'
    f'<g transform="translate(-1 6) scale(.85)">{_cloud()}</g>',
    "cloud": _cloud(),
    "fog": _cloud(-6) + _strokes("M8 23h16M11 27.5h10", "cloud"),
    "drizzle": _cloud(-5) + _strokes("M12 23l-1 3M20 23l-1 3"),
    "rain": _cloud(-5) + _strokes("M11 23l-2 5M17 23l-2 5M23 23l-2 5"),
    "snow": _cloud(-5) + _strokes("M10 24h.01M16 24h.01M22 24h.01M13 28.5h.01M19 28.5h.01", width=3),
    "storm": _cloud(-5) + '<path d="M17 19l-5 6h4l-2 5 6-7h-4l2-4z" fill="var(--sun)"/>',
}
