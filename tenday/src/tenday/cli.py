"""Command line interface."""

import sys
from dataclasses import replace

import click
from click.core import ParameterSource

from . import TendayError, cache, kitty, openmeteo, picture
from .chart import GRAPHS
from .forecast import Forecast, Units
from .theme import DARK, LIGHT

CONTEXT = dict(help_option_names=["-h", "--help"], auto_envvar_prefix="TENDAY")
MIN_COLUMNS = 40


class Group(click.Group):
    """Reports the package's own errors without a traceback."""

    def invoke(self, ctx):
        try:
            return super().invoke(ctx)
        except TendayError as err:
            raise click.ClickException(str(err)) from err


@click.group(cls=Group, context_settings=CONTEXT)
@click.version_option(package_name="tenday")
def main():
    """Weather forecasts drawn in a kitty terminal.

    Weather data by Open-Meteo.com, CC BY 4.0.
    """


@main.command()
@click.argument("place", nargs=-1, envvar="TENDAY_SHOW_PLACE")
@click.option("-d", "--days", type=click.IntRange(1, openmeteo.MAX_DAYS), default=openmeteo.MAX_DAYS, show_default=True,
              help="Days to show, starting today.")
@click.option("-g", "--graphs", type=click.IntRange(0, len(GRAPHS)), default=len(GRAPHS), show_default=True,
              help=f"Hourly graphs to show, in this order: {', '.join(GRAPHS)}.")
@click.option("--icons/--no-icons", default=True, show_default=True, help="Show a weather icon for each day.")
@click.option("-u", "--units", type=click.Choice(["us", "metric"]), default="us", show_default=True)
@click.option("-t", "--theme", type=click.Choice(["light", "dark", "auto"]), default="auto", show_default=True,
              help="auto matches the terminal's background.")
@click.option("-w", "--width", type=click.IntRange(MIN_COLUMNS), metavar="COLUMNS",
              help="Width of the picture.  [default: the terminal's]")
@click.option("-o", "--output", type=click.File("wb"), metavar="FILE",
              help="Write a PNG file instead of drawing in the terminal.")
@click.pass_context
def show(ctx, place, days, graphs, icons, units, theme, width, output):
    """Show the forecast for PLACE.

    PLACE is a city, "city, region", postal code or LAT,LON. Put -- before a
    LAT,LON that starts with a minus sign. If several places share a name, use
    "tenday find" to tell them apart.

    To set your own defaults use environment variables, such as
    TENDAY_SHOW_PLACE or TENDAY_SHOW_UNITS.
    """
    if not place:
        if all(ctx.get_parameter_source(name) == ParameterSource.DEFAULT for name in ctx.params):
            click.echo(ctx.get_help())
            return
        raise click.UsageError("Give a PLACE to show.")

    grid, dark = picture.FILE_GRID, theme == "dark"
    if not output:
        if not sys.stdout.isatty():
            raise click.UsageError("Output is not a terminal. Use -o FILE to write a PNG.")
        terminal = kitty.probe()
        if not terminal.graphics:
            raise click.ClickException(
                "This terminal doesn't support kitty graphics (tmux and screen block them). "
                "Use -o FILE to write a PNG."
            )
        grid = kitty.grid(sys.stdout.fileno())
        if theme == "auto":
            dark = terminal.dark
        # Reaching the last column would wrap the cursor and leave a blank line.
        width = min(width or grid.columns, grid.columns - 1)
    if width:
        grid = replace(grid, columns=width)

    where = openmeteo.find_place(" ".join(place))
    fc = Forecast(cache.fetch_forecast(where), Units(units == "metric"), days=days)
    pic = picture.render(
        fc, DARK if dark else LIGHT, grid, graphs=graphs, icons=icons,
        fill=bool(output) or theme != "auto",
    )
    now = fc.local_now
    heading = f"{click.style(where.label, bold=True)}  {now:%a %b} {now.day}, {fc.units.hour(now)}"
    credit = click.style("Weather data by Open-Meteo.com, CC BY 4.0", dim=True)
    if output:
        output.write(pic.png)
        click.echo(f"{heading}\n{credit}", err=True)
        return
    click.echo(heading)
    sys.stdout.flush()
    sys.stdout.buffer.write(kitty.encode_png(pic.png, pic.columns, pic.rows) + b"\n")
    sys.stdout.flush()
    click.echo(credit)


@main.command(no_args_is_help=True)
@click.argument("query", nargs=-1, required=True)
def find(query):
    """List places matching QUERY, best match first.

    The first is the one "tenday show" uses. To show another, give "tenday show"
    its region too, or the coordinates listed here.
    """
    places = openmeteo.search(" ".join(query))
    if not places:
        raise TendayError(f"No place matches {' '.join(query)!r}.")
    for place in places:
        click.echo(f"{f'{place.lat:g},{place.lon:g}':<20} {place.label}")
