import io
import xml.etree.ElementTree as ET

import pytest
from conftest import NOW, make_raw
from PIL import Image

from tenday import chart, picture
from tenday.forecast import Forecast
from tenday.kitty import Grid
from tenday.theme import DARK, LIGHT

GRID = Grid(100, 9, 21)


def svg(raw, **options):
    return chart.render_svg(Forecast(raw, now=NOW), LIGHT, (1000, 1000), 1, **options)


@pytest.mark.parametrize("low, high, ticks, decimals", [
    (0, 100, [0, 50, 100], 0),
    (33, 72, [30, 40, 50, 60, 70, 80], 0),
    (29.71, 30.42, [29.6, 29.8, 30.0, 30.2, 30.4, 30.6], 1),
    (-3, 8, [-5, 0, 5, 10], 0),
    (5, 5, [5, 6], 0),
])
def test_ticks(low, high, ticks, decimals):
    values, places = chart.make_ticks(low, high)
    assert values == pytest.approx(ticks)
    assert places == decimals


@pytest.mark.parametrize("graphs", range(len(chart.GRAPHS) + 1))
def test_number_of_graphs(raw, graphs):
    text = svg(raw, graphs=graphs)
    ET.fromstring(text)
    titles = ["Temp ", "Precip chance ", "Precip <", "Wind ", "Pressure "]
    assert [t.strip() + " <tspan" in text if "<" not in t else "Precip <tspan" in text for t in titles] == [
        i < graphs for i in range(5)
    ]


def test_icons_can_be_left_out(raw):
    sun = LIGHT["sun"]
    assert sun in svg(raw, graphs=0)
    assert sun not in svg(raw, graphs=0, icons=False)
    assert chart.height(0, False) < chart.height(0, True)


def test_wide_days_get_hour_labels():
    assert "12 PM" in svg(make_raw(2))
    assert "12 PM" not in svg(make_raw(10))


@pytest.mark.parametrize("days", [1, 2, 10])
@pytest.mark.parametrize("graphs, icons", [(0, False), (0, True), (5, True)])
def test_picture_covers_whole_cells(days, graphs, icons):
    fc = Forecast(make_raw(days), now=NOW)
    pic = picture.render(fc, DARK, GRID, graphs=graphs, icons=icons, fill=False)
    image = Image.open(io.BytesIO(pic.png))
    assert image.size == (pic.columns * GRID.cell_width, pic.rows * GRID.cell_height)
    assert pic.columns == GRID.columns


@pytest.mark.parametrize("graphs, icons", [(0, False), (0, True), (5, True)])
def test_credit_has_its_own_space(raw, graphs, icons):
    fc = Forecast(raw, now=NOW)
    make = lambda credit: picture.render(fc, DARK, GRID, graphs=graphs, icons=icons, fill=True, credit=credit)
    plain, credited = make(""), make("Thanks")
    assert credited.rows == plain.rows + 1
    # The drawing is otherwise the same. Not compared as pixels, as smoothing varies with the height.
    before, after = (p.svg.split("<g ", 1)[1].removesuffix("</g></svg>") for p in (plain, credited))
    assert after.startswith(before) and "Thanks" in after.removeprefix(before)
    # The credit is below the rest and isn't cut off.
    after = Image.open(io.BytesIO(credited.png)).convert("RGB")
    top = round(chart.height(graphs, icons) * GRID.cell_height / picture.LINE)
    assert len(after.crop((0, top + 3, after.width, after.height)).getcolors()) > 1
    assert len(after.crop((0, after.height - 2, after.width, after.height)).getcolors()) == 1


def test_fill(raw):
    fc = Forecast(raw, now=NOW)
    corner = lambda fill: Image.open(io.BytesIO(
        picture.render(fc, DARK, GRID, graphs=0, icons=True, fill=fill).png)).convert("RGBA").getpixel((2, 60))
    assert corner(True) == (0x14, 0x18, 0x1D, 255)
    assert corner(False)[3] == 0


def test_missing_hours_leave_gaps(raw):
    for name in raw["hourly"]:
        if name not in ("time", "is_day"):
            raw["hourly"][name][10:20] = [None] * 10
    assert "–" in svg(raw)
    raw["hourly"]["pressure_msl"] = [None] * 240
    ET.fromstring(svg(raw))
