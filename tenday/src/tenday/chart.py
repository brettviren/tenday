"""Lay out the forecast as one SVG: a strip of days above any number of hourly graphs.

Lengths are in "points", the web page's CSS pixels; the caller scales them to the terminal.
"""

import math
from dataclasses import dataclass, field

from .forecast import Forecast, Series, compass, number
from .theme import FLAKE, ICONS, colorize

GUTTER, MARGIN = 36, 6  # left of and right of the graphs
LEGEND, PLOT, AXIS = 34, 112, 18  # the parts of one graph
GRAPH = LEGEND + PLOT + AXIS
STRIP, ICON = 142, 36  # the days strip with icons, and how much of it they take
CREDIT = 20  # a line below everything else
HOUR_LABELS = 220  # days at least this wide get hour labels
FONTS = "Noto Sans, DejaVu Sans, Liberation Sans, Helvetica Neue, Helvetica, Arial, sans-serif"


@dataclass
class Line:
    data: Series
    color: str
    style: str = ""  # "", "dash", "soft" (faint fill) or "area" (stronger fill)
    width: float = 1.8


@dataclass
class Graph:
    low: float
    high: float
    legend: list[tuple[str, str, str]]  # colour, label, value now
    lines: list[Line] = field(default_factory=list)  # drawn in order, last on top
    bars: list[float] = field(default_factory=list)
    arrows: Series = field(default_factory=list)  # wind directions
    ticks: list[float] | None = None
    decimals: int | None = None  # of tick labels, when ticks are given


def _extent(*series: Series) -> tuple[float, float]:
    values = [v for s in series for v in s if v is not None]
    return (min(values), max(values)) if values else (0, 1)


def make_ticks(low: float, high: float, want: int = 4) -> tuple[list[float], int]:
    """Round tick values covering low..high, and the decimals needed to print them."""
    raw = (high - low) / want or 1
    power = math.floor(math.log10(raw))
    step = next(k * 10**power for k in (1, 2, 5, 10) if k * 10**power >= raw * (1 - 1e-9))
    first = math.floor(low / step + 1e-9)
    last = max(first + 1, math.ceil(high / step - 1e-9))
    return [i * step for i in range(first, last + 1)], max(0, -math.floor(math.log10(step) + 1e-9))


def _temperature(fc: Forecast) -> Graph:
    names = ("temperature_2m", "apparent_temperature", "dew_point_2m")
    temp, feels, dew = (fc.hourly(name, fc.units.temp) for name in names)
    low, high = _extent(temp, feels, dew)
    at = lambda s: number(s[fc.now_index]) + "°"
    return Graph(
        low, high,
        [("temp", "Temp", at(temp)), ("feels", "Feels", at(feels)), ("dew", "Dew point", at(dew))],
        [Line(feels, "feels", "dash"), Line(dew, "dew"), Line(temp, "temp", width=2.4)],
    )


def _humidity(fc: Forecast) -> Graph:
    names = ("precipitation_probability", "cloud_cover", "relative_humidity_2m")
    chance, cloud, humidity = map(fc.hourly, names)
    at = lambda s: number(s[fc.now_index]) + "%"
    return Graph(
        0, 100,
        [("rain", "Precip chance", at(chance)), ("cloud", "Cloud", at(cloud)), ("hum", "Humidity", at(humidity))],
        [Line(cloud, "cloud", "area"), Line(humidity, "hum"), Line(chance, "rain", "soft", 2.4)],
        ticks=[0, 50, 100], decimals=0,
    )


def _precipitation(fc: Forecast) -> Graph:
    rain, metric = fc.hourly("precipitation", fc.units.to_rain), fc.units.metric
    days = len(rain) // 24
    size = 6 if days >= 10 else 3 if days >= 5 else 1
    bars = [sum(v or 0 for v in rain[i : i + size]) for i in range(0, len(rain), size)]
    per = f"{size} h" if size > 1 else "h"
    value = f"{number(bars[fc.now_index // size], 1 if metric else 2)} {fc.units.rain} / {per}"
    return Graph(0, max(2 if metric else 0.1, *bars), [("rain", "Precip", value)], bars=bars)


def _wind(fc: Forecast) -> Graph:
    speed, gusts = (fc.hourly(name, fc.units.to_wind) for name in ("wind_speed_10m", "wind_gusts_10m"))
    direction, now = fc.hourly("wind_direction_10m"), fc.now_index
    return Graph(
        0, _extent(speed, gusts)[1],
        [
            ("wind", "Wind", f"{compass(direction[now])} {number(speed[now])} {fc.units.wind}".strip()),
            ("gust", "Gusts", f"{number(gusts[now])} {fc.units.wind}"),
        ],
        [Line(gusts, "gust", "dash"), Line(speed, "wind", width=2.4)],
        arrows=direction,
    )


def _pressure(fc: Forecast) -> Graph:
    data = fc.hourly("pressure_msl", fc.units.to_pressure)
    value = f"{number(data[fc.now_index], 0 if fc.units.metric else 2)} {fc.units.pressure}"
    return Graph(*_extent(data), [("press", "Pressure", value)], [Line(data, "press")])


# In the order they are shown.
GRAPHS = {
    "temperature": _temperature,
    "chance of precipitation": _humidity,
    "precipitation": _precipitation,
    "wind": _wind,
    "pressure": _pressure,
}


def height(graphs: int, icons: bool, credit: str = "") -> int:
    """Points needed to show this many graphs."""
    return STRIP - (0 if icons else ICON) + graphs * GRAPH + (CREDIT if credit else 0)


def _text(x, y, text, size, color="dim", weight=400, anchor="middle") -> str:
    return (
        f'<text x="{x:.1f}" y="{y:.1f}" font-size="{size}" font-weight="{weight}"'
        f' text-anchor="{anchor}" fill="var(--{color})">{text}</text>'
    )


def _text_width(text: str, size: float, bold: bool = False) -> float:
    """Roughly how wide text will be, as SVG has no way to ask or to flow around shapes."""
    ems = sum(0.3 if c in " .,ijlftrI/-" else 0.85 if c in "mwMW%" else 0.57 for c in text)
    return ems * size * (1.07 if bold else 1)


def _segments(data: Series, x, y) -> list[list[str]]:
    """Points of a line, split wherever data is missing."""
    runs: list[list[str]] = [[]]
    for i, v in enumerate(data):
        if v is None:
            runs.append([])
        else:
            runs[-1].append(f"{x(i + 0.5):.1f} {y(v):.1f}")
    return [run for run in runs if run]


def _strip(fc: Forecast, width: float, icons: bool) -> str:
    days = fc.days()
    column, shift = width / len(days), 0 if icons else ICON
    bottom = STRIP - shift
    out = [f'<path d="M0 0H{width:.1f}" stroke="var(--line)"/>']
    out += [f'<path d="M{i * column:.1f} 0V{bottom}" stroke="var(--line)"/>' for i in range(len(days) + 1)]
    for i, day in enumerate(days):
        x = (i + 0.5) * column
        out.append(_text(x, 21, f"{day.date:%a}", 13, "ink", 700))
        out.append(_text(x, 36, f"{day.date.month}/{day.date.day}", 11))
        if icons:
            out.append(f'<g transform="translate({x - 15:.1f} 43) scale(.9375)">{ICONS[day.icon]}</g>')
        out.append(_text(x, 92 - shift, number(day.high) + "°", 15, "hi", 600))
        out.append(_text(x, 109 - shift, number(day.low) + "°", 14, "lo"))
        wet = day.precip != "–"
        if day.snowy:
            x += 6
            left = x - _text_width(day.precip, 11, True) / 2 - 7
            out.append(f'<g transform="translate({left:.1f} {124 - shift})">{FLAKE}</g>')
        out.append(_text(x, 128 - shift, day.precip, 11, "ink" if wet else "dim", 600 if wet else 400))
    out.append(_text(-5, 128 - shift, fc.units.rain, 11, anchor="end"))
    return "".join(out)


def _background(fc: Forecast, width: float) -> str:
    """Night shading, day lines and time labels, the same behind every graph."""
    hours = len(fc.times)
    x = lambda i: i / hours * width
    out = [
        f'<rect x="{x(a):.1f}" width="{x(b - a):.1f}" height="{PLOT}" fill="var(--night)"/>'
        for a, b in fc.nights()
    ]
    for i in range(0, hours, 24):
        name, y = f"{fc.times[i]:%a}", PLOT + 13
        out.append(f'<path d="M{x(i):.1f} 0V{PLOT}" stroke="var(--line)"/>')
        if x(24) < HOUR_LABELS:
            out.append(_text(x(i + 12), y, name, 10.5))
            continue
        out.append(_text(x(i) + 2, y, name, 10.5, "ink", 600, "start"))
        for j in range(i + 6, min(i + 24, hours), 6):
            out.append(f'<path d="M{x(j):.1f} {PLOT}v3" stroke="var(--dim)"/>')
            out.append(_text(x(j), y, fc.units.hour(fc.times[j]), 10.5))
    out.append(f'<path d="M{width:.1f} 0V{PLOT}" stroke="var(--line)"/>')
    return "".join(out)


def _legend(items: list[tuple[str, str, str]]) -> str:
    out, x = [], 2.0
    for color, label, value in items:
        out.append(f'<rect x="{x:.1f}" y="19" width="12" height="3" rx="1.5" fill="var(--{color})"/>')
        out.append(
            f'<text x="{x + 16:.1f}" y="25" font-size="12" fill="var(--dim)">{label}'
            f' <tspan font-weight="700" fill="var(--ink)">{value}</tspan></text>'
        )
        x += 16 + _text_width(label + " ", 12) + _text_width(value, 12, True) + 14
    return "".join(out)


def _graph(graph: Graph, background: str, hours: int, width: float) -> str:
    x = lambda i: i / hours * width
    if graph.ticks:
        ticks, decimals = graph.ticks, graph.decimals or 0
    else:
        ticks, decimals = make_ticks(graph.low, graph.high)
    head = 18 if graph.arrows else 5
    base = PLOT - 1
    y = lambda v: base - (v - ticks[0]) / (ticks[-1] - ticks[0]) * (base - head)

    out = [background]
    out += [f'<path d="M0 {y(t):.1f}H{width:.1f}" stroke="var(--line)"/>' for t in ticks]
    out += [_text(-5, y(t) + (4 if i else 0), number(t, decimals), 11, anchor="end") for i, t in enumerate(ticks)]

    if graph.bars:
        slot = width / len(graph.bars)
        gap = 2 if slot > 6 else 0.5
        for i, v in enumerate(graph.bars):
            if v <= 0:
                continue
            tall, wide = max(1.5, base - y(v)), slot - gap
            r = min(3, tall, wide / 2)
            out.append(
                f'<path fill="var(--rain)" d="M{i * slot + gap / 2:.1f} {base}v{r - tall:.2f}q0 {-r:.2f} {r:.2f} {-r:.2f}'
                f'h{wide - 2 * r:.2f}q{r:.2f} 0 {r:.2f} {r:.2f}V{base}z"/>'
            )
    for line in graph.lines:
        runs = _segments(line.data, x, y)
        if line.style in ("area", "soft"):
            opacity = 0.28 if line.style == "area" else 0.16
            for run in runs:
                left, right = run[0].split()[0], run[-1].split()[0]
                out.append(
                    f'<path d="M{"L".join(run)}L{right} {base}L{left} {base}Z"'
                    f' fill="var(--{line.color})" opacity="{opacity}"/>'
                )
        dash = ' stroke-dasharray="4 3"' if line.style == "dash" else ""
        path = "".join("M" + "L".join(run) for run in runs)
        if path:
            out.append(
                f'<path d="{path}" fill="none" stroke="var(--{line.color})" stroke-width="{line.width}"'
                f' stroke-linejoin="round"{dash}/>'
            )
    if graph.arrows:
        step = next((s for s in (1, 2, 3, 6, 12) if x(s) >= 15), 12)
        for i in range(step // 2, hours, step):
            if graph.arrows[i] is not None:
                out.append(
                    f'<path transform="translate({x(i + 0.5):.1f} 8) rotate({(graph.arrows[i] + 180) % 360})"'
                    ' d="M0 5V-5M-3-1.5L0-5 3-1.5" fill="none" stroke="var(--dim)" stroke-width="1.4"/>'
                )
    return f'{_legend(graph.legend)}<g transform="translate(0 {LEGEND})">{"".join(out)}</g>'


def render_svg(
    fc: Forecast, palette: dict[str, str], pixels: tuple[int, int], scale: float,
    graphs: int = len(GRAPHS), icons: bool = True, fill: bool = True, credit: str = "",
) -> str:
    """The whole picture, `pixels` in size with `scale` pixels to the point.

    Without `fill` the background is transparent. Any `credit` goes along the bottom.
    """
    full_width, full_height = (n / scale for n in pixels)
    width = full_width - GUTTER - MARGIN
    hours, top = len(fc.times), height(0, icons)
    out = [_strip(fc, width, icons)]
    background = _background(fc, width) if graphs else ""
    for i, make in enumerate(list(GRAPHS.values())[:graphs]):
        out.append(f'<g transform="translate(0 {top + i * GRAPH})">{_graph(make(fc), background, hours, width)}</g>')
        x = (fc.now_index + 0.5) / hours * width
        y = top + i * GRAPH + LEGEND
        out.append(f'<path d="M{x:.1f} {y}V{y + PLOT}" stroke="var(--ink)"/>')
    if credit:
        out.append(_text(0, height(graphs, icons) + 13, credit, 11, anchor="start"))
    backdrop = '<rect width="100%" height="100%" fill="var(--bg)"/>' if fill else ""
    return colorize(
        f'<svg xmlns="http://www.w3.org/2000/svg" width="{pixels[0]}" height="{pixels[1]}"'
        f' viewBox="0 0 {full_width:.3f} {full_height:.3f}" font-family="{FONTS}">'
        f'{backdrop}<g transform="translate({GUTTER} .5)">{"".join(out)}</g></svg>',
        palette,
    )
