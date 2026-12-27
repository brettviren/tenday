"""Forecast data in display units, and the rules for summarising it."""

from dataclasses import dataclass
from datetime import datetime, timedelta, timezone

Series = list[float | None]


@dataclass(frozen=True)
class Units:
    metric: bool = False

    @property
    def wind(self) -> str:
        return "km/h" if self.metric else "mph"

    @property
    def rain(self) -> str:
        return "mm" if self.metric else "in"

    @property
    def pressure(self) -> str:
        return "hPa" if self.metric else "in"

    def temp(self, v):
        return v if self.metric else v * 9 / 5 + 32

    def to_wind(self, v):
        return v if self.metric else v / 1.609344

    def to_rain(self, v):
        return v if self.metric else v / 25.4

    def to_snow(self, v):
        return v if self.metric else v / 2.54

    def to_pressure(self, v):
        return v if self.metric else v * 0.02953

    def hour(self, t: datetime) -> str:
        if self.metric:
            return f"{t.hour:02}:00"
        return f"{t.hour % 12 or 12} {'AM' if t.hour < 12 else 'PM'}"


def number(v: float | None, decimals: int = 0) -> str:
    """Format a value, with a dash for missing data and never "-0"."""
    if v is None:
        return "–"
    text = f"{v:.{decimals}f}"
    return text.lstrip("-") if float(text) == 0 else text


def compass(degrees: float | None) -> str:
    if degrees is None:
        return ""
    return ("N", "NE", "E", "SE", "S", "SW", "W", "NW")[round(degrees / 45) % 8]


@dataclass(frozen=True)
class Day:
    date: datetime
    icon: str
    high: float | None
    low: float | None
    precip: str  # ready to show; "–" when dry
    snowy: bool  # precip is a depth of snow, not rain


class Forecast:
    """Wraps an Open-Meteo reply. Times are naive datetimes in the place's local time."""

    def __init__(
        self, raw: dict, units: Units = Units(), now: datetime | None = None, days: int | None = None
    ):
        """Keep only the first `days` days, if given."""
        if days:
            raw = raw | {
                "hourly": {k: v[: days * 24] for k, v in raw["hourly"].items()},
                "daily": {k: v[:days] for k, v in raw["daily"].items()},
            }
        self.raw, self.units = raw, units
        self.times = [datetime.fromisoformat(t) for t in raw["hourly"]["time"]]
        utc = now or datetime.now(timezone.utc)
        self.local_now = (utc + timedelta(seconds=raw["utc_offset_seconds"])).replace(tzinfo=None)

    @property
    def now_index(self) -> int:
        """Index of the current hour, clamped to the data."""
        hours = (self.local_now - self.times[0]) // timedelta(hours=1)
        return max(0, min(len(self.times) - 1, hours))

    def hourly(self, name: str, convert=lambda v: v) -> Series:
        return [None if v is None else convert(v) for v in self.raw["hourly"][name]]

    def nights(self) -> list[tuple[int, int]]:
        """Runs of dark hours as [start, end) indices."""
        runs, start = [], None
        for i, light in enumerate([*self.raw["hourly"]["is_day"], 1]):
            if light == 0 and start is None:
                start = i
            elif light != 0 and start is not None:
                runs.append((start, i))
                start = None
        return runs

    def days(self) -> list[Day]:
        daily = self.raw["daily"]
        convert = lambda v: None if v is None else self.units.temp(v)
        return [
            Day(
                datetime.fromisoformat(date),
                icon_name(self._day_code(i)),
                convert(daily["temperature_2m_max"][i]),
                convert(daily["temperature_2m_min"][i]),
                *self._precip(daily["precipitation_sum"][i] or 0, daily["snowfall_sum"][i] or 0),
            )
            for i, date in enumerate(daily["time"])
        ]

    def _precip(self, rain_mm: float, snow_cm: float) -> tuple[str, bool]:
        u = self.units
        rain, snow = u.to_rain(rain_mm), u.to_snow(snow_cm)
        if snow >= (0.5 if u.metric else 0.2):
            return (number(snow) + "cm" if u.metric else number(snow, 1)), True
        if rain < (0.1 if u.metric else 0.005):
            return "–", False
        return number(rain, 1 if u.metric else 2), False

    def _day_code(self, i: int) -> int | None:
        """The daily code reports the worst hour; on an effectively dry day use daytime cloud."""
        daily = self.raw["daily"]
        code = daily["weather_code"][i]
        if code is None or code < 51 or code >= 95 or (daily["precipitation_sum"][i] or 0) >= 0.25:
            return code
        clouds = [c for c in self.raw["hourly"]["cloud_cover"][i * 24 + 8 : i * 24 + 18] if c is not None]
        mean = sum(clouds) / (len(clouds) or 1)
        return 0 if mean < 15 else 1 if mean < 35 else 2 if mean < 75 else 3


def icon_name(code: int | None) -> str:
    """Icon for a WMO weather code."""
    if code is None:
        return ""
    if code in (56, 57, 66, 67):  # freezing drizzle and rain
        return "snow"
    for limit, name in (
        (1, "sun"), (2, "partly"), (3, "cloud"), (48, "fog"), (55, "drizzle"),
        (65, "rain"), (77, "snow"), (82, "rain"), (86, "snow"),
    ):
        if code <= limit:
            return name
    return "storm"
