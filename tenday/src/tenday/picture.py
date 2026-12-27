"""Turn a forecast into a PNG that covers a whole number of terminal cells."""

import math
from dataclasses import dataclass

import resvg_py

from . import chart
from .forecast import Forecast
from .kitty import Grid

LINE = 20  # points in a line of text; ties the picture's text size to the terminal's
FILE_GRID = Grid(110, 20, 40)  # stands in for the terminal when writing a file


@dataclass(frozen=True)
class Picture:
    png: bytes
    columns: int
    rows: int


def render(
    fc: Forecast, palette: dict[str, str], grid: Grid, *, graphs: int, icons: bool, fill: bool
) -> Picture:
    scale = grid.cell_height / LINE
    rows = math.ceil((chart.height(graphs, icons) + 1) / LINE)
    pixels = (grid.columns * grid.cell_width, rows * grid.cell_height)
    svg = chart.render_svg(fc, palette, pixels, scale, graphs, icons, fill)
    return Picture(bytes(resvg_py.svg_to_bytes(svg_string=svg)), grid.columns, rows)
