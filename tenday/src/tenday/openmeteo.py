"""Find places and fetch forecasts from https://open-meteo.com."""

import json
import re
from dataclasses import dataclass
from urllib.error import HTTPError
from urllib.parse import urlencode
from urllib.request import urlopen

from . import TendayError

GEOCODE_URL = "https://geocoding-api.open-meteo.com/v1/search"
FORECAST_URL = "https://api.open-meteo.com/v1/forecast"
TIMEOUT = 15

MAX_DAYS = 10
HOURLY = (
    "temperature_2m,apparent_temperature,dew_point_2m,relative_humidity_2m,"
    "precipitation_probability,precipitation,cloud_cover,pressure_msl,"
    "wind_speed_10m,wind_gusts_10m,wind_direction_10m,is_day"
)
DAILY = "weather_code,temperature_2m_max,temperature_2m_min,precipitation_sum,snowfall_sum"
# Everything asked for apart from the location.
FORECAST_QUERY = dict(timezone="auto", forecast_days=MAX_DAYS, hourly=HOURLY, daily=DAILY)

US_STATES = dict(
    item.split(":")
    for item in (
        "Alabama:al,Alaska:ak,Arizona:az,Arkansas:ar,California:ca,Colorado:co,"
        "Connecticut:ct,Delaware:de,District of Columbia:dc,Florida:fl,Georgia:ga,"
        "Hawaii:hi,Idaho:id,Illinois:il,Indiana:in,Iowa:ia,Kansas:ks,Kentucky:ky,"
        "Louisiana:la,Maine:me,Maryland:md,Massachusetts:ma,Michigan:mi,Minnesota:mn,"
        "Mississippi:ms,Missouri:mo,Montana:mt,Nebraska:ne,Nevada:nv,New Hampshire:nh,"
        "New Jersey:nj,New Mexico:nm,New York:ny,North Carolina:nc,North Dakota:nd,"
        "Ohio:oh,Oklahoma:ok,Oregon:or,Pennsylvania:pa,Rhode Island:ri,"
        "South Carolina:sc,South Dakota:sd,Tennessee:tn,Texas:tx,Utah:ut,Vermont:vt,"
        "Virginia:va,Washington:wa,West Virginia:wv,Wisconsin:wi,Wyoming:wy"
    ).split(",")
)


@dataclass(frozen=True)
class Place:
    name: str
    lat: float
    lon: float
    region: str = ""
    country: str = ""

    @property
    def label(self) -> str:
        return ", ".join(dict.fromkeys(filter(None, (self.name, self.region, self.country))))


def _get(url: str, **params) -> dict:
    try:
        with urlopen(f"{url}?{urlencode(params)}", timeout=TIMEOUT) as reply:
            return json.load(reply)
    except HTTPError as err:
        try:
            reason = json.load(err)["reason"]
        except (ValueError, KeyError, TypeError):
            reason = f"HTTP {err.code}"
        raise TendayError(f"Open-Meteo refused the request: {reason}") from err
    except (OSError, ValueError) as err:
        raise TendayError(f"Couldn't reach Open-Meteo: {err}") from err


def parse_coordinates(text: str) -> Place | None:
    """Return a Place for "LAT,LON" text, or None if it is not that."""
    number = r"([+-]?\d+(?:\.\d+)?)"
    match = re.fullmatch(rf"\s*{number}\s*,\s*{number}\s*", text)
    if not match:
        return None
    lat, lon = map(float, match.groups())
    if abs(lat) > 90 or abs(lon) > 180:
        raise TendayError(f"{lat:g},{lon:g} is not a valid latitude,longitude.")
    return Place(f"{lat:g}, {lon:g}", lat, lon)


def _matches(result: dict, hint: str) -> bool:
    region = result.get("admin1", "")
    code = result.get("country_code", "")
    names = [region, US_STATES.get(region), result.get("country"), code]
    if code == "US":
        names.append("USA")
    return any(
        name and (name.lower() == hint or len(hint) > 2 and name.lower().startswith(hint))
        for name in names
    )


def search(query: str) -> list[Place]:
    """Places matching "NAME", "NAME, REGION" or a postal code, best first."""
    name, *hints = (part.strip() for part in query.split(","))
    results = _get(GEOCODE_URL, name=name, count=50, language="en", format="json").get("results", [])
    for hint in filter(None, hints):
        results = [r for r in results if _matches(r, hint.lower())]
    # Towns before airports, parks and the like; otherwise keep the service's ranking.
    results.sort(key=lambda r: not (r.get("feature_code") or "").startswith("PPL"))
    return [
        Place(r["name"], r["latitude"], r["longitude"], r.get("admin1", ""), r.get("country", ""))
        for r in results
    ]


def find_place(text: str) -> Place:
    """The single best place for what the user typed."""
    place = parse_coordinates(text)
    if place:
        return place
    places = search(text)
    if not places:
        raise TendayError(f"No place matches {text!r}. Try just the city name or a ZIP code.")
    return places[0]


def fetch_forecast(place: Place) -> dict:
    """The raw forecast for MAX_DAYS, always in metric units and the place's own local time."""
    return _get(FORECAST_URL, latitude=place.lat, longitude=place.lon, **FORECAST_QUERY)
