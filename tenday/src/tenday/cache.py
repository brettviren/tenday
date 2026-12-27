"""Keep fetched forecasts for an hour, one file per location, in the XDG cache directory.

Lookups of place names are kept in the same directory by the locations module.
"""

import json
import os
import tempfile
import time
from datetime import datetime, timedelta, timezone
from pathlib import Path

from . import openmeteo

TTL = 3600  # seconds


def directory() -> Path:
    base = Path(os.environ.get("XDG_CACHE_HOME", ""))
    if not base.is_absolute():  # unset, or invalid according to the XDG specification
        base = Path.home() / ".cache"
    return base / "tenday"


def path(place: openmeteo.Place) -> Path:
    # Four decimals is about 10 m. Adding zero turns -0.0 into 0.0.
    lat, lon = (round(v, 4) + 0.0 for v in (place.lat, place.lon))
    return directory() / f"forecast_{lat:.4f}_{lon:.4f}.json"


def load(place: openmeteo.Place, now: float) -> dict | None:
    """The saved forecast, unless it is missing, unreadable or out of date."""
    try:
        entry = json.loads(path(place).read_text())
        forecast = entry["forecast"]
        if entry["query"] != openmeteo.FORECAST_QUERY or not 0 <= now - entry["fetched"] < TTL:
            return None
        # A forecast starts on the day it was fetched, so it is no use past the place's midnight.
        local = datetime.fromtimestamp(now, timezone.utc) + timedelta(seconds=forecast["utc_offset_seconds"])
        return forecast if forecast["daily"]["time"][0] == f"{local:%Y-%m-%d}" else None
    except (OSError, ValueError, KeyError, IndexError, TypeError):
        return None


def save(place: openmeteo.Place, forecast: dict, now: float) -> None:
    """Save a forecast and drop expired ones. A cache that can't be written is only a slower one."""
    target = path(place)
    entry = {"fetched": now, "query": openmeteo.FORECAST_QUERY, "forecast": forecast}
    try:
        target.parent.mkdir(mode=0o700, parents=True, exist_ok=True)
        # Written aside then renamed, so another tenday never reads half a file.
        with tempfile.NamedTemporaryFile("w", dir=target.parent, prefix="forecast_", suffix=".tmp", delete=False) as out:
            json.dump(entry, out)
        os.replace(out.name, target)
        for old in target.parent.glob("forecast_*"):
            if now - old.stat().st_mtime >= TTL:
                old.unlink(missing_ok=True)
    except OSError:
        pass


def fetch_forecast(place: openmeteo.Place, recache: bool = False, now: float | None = None) -> dict:
    """The raw forecast for a place, from the cache if it is fresh and not told to `recache`."""
    now = time.time() if now is None else now
    forecast = None if recache else load(place, now)
    if forecast is None:
        forecast = openmeteo.fetch_forecast(place)
        save(place, forecast, now)
    return forecast
