"""Turn a forecast into a picture that covers a whole number of terminal cells."""

import math
from dataclasses import dataclass
from pathlib import PurePath

import resvg_py

from . import chart
from .forecast import Forecast
from .kitty import Grid

LINE = 20  # points in a line of text; ties the picture's text size to the terminal's
# These stand in for the terminal when writing a file. SVG scales freely, so it needs no extra pixels.
FILE_GRIDS = {"png": Grid(110, 20, 40), "svg": Grid(110, 10, 20)}


@dataclass(frozen=True)
class Picture:
    svg: str
    columns: int
    rows: int

    @property
    def png(self) -> bytes:
        return bytes(resvg_py.svg_to_bytes(svg_string=self.svg))

    def encode(self, format: str) -> bytes:
        """File contents in one of the formats of FILE_GRIDS."""
        return self.png if format == "png" else self.svg.encode()


def file_format(name: str) -> str | None:
    """The format a file's name asks for, or None if it isn't one of ours."""
    suffix = PurePath(name).suffix.lower().removeprefix(".")
    return suffix if suffix in FILE_GRIDS else None


def render(
    fc: Forecast, palette: dict[str, str], grid: Grid, *, graphs: int, icons: bool, fill: bool, credit: str = "",
) -> Picture:
    scale = grid.cell_height / LINE
    rows = math.ceil((chart.height(graphs, icons, credit) + 1) / LINE)
    pixels = (grid.columns * grid.cell_width, rows * grid.cell_height)
    svg = chart.render_svg(fc, palette, pixels, scale, graphs, icons, fill, credit)
    return Picture(svg, grid.columns, rows)
