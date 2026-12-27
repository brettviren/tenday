"""A made-up forecast, and a local stand-in for the Open-Meteo service."""

import json
import math
import threading
from datetime import datetime, timedelta, timezone
from http.server import BaseHTTPRequestHandler, HTTPServer
from urllib.parse import parse_qs, urlparse

import pytest

from tenday import openmeteo

START = datetime(2026, 1, 5)  # a Monday
NOW = datetime(2026, 1, 5, 20, 30, tzinfo=timezone.utc)  # 15:30 at UTC-5

PLACES = [
    dict(name="Paris Airport", admin1="Texas", country="United States", country_code="US",
         latitude=33.6, longitude=-95.4, feature_code="AIRP"),
    dict(name="Paris", admin1="Île-de-France", country="France", country_code="FR",
         latitude=48.85, longitude=2.35, feature_code="PPLC"),
    dict(name="Paris", admin1="Texas", country="United States", country_code="US",
         latitude=33.66, longitude=-95.56, feature_code="PPLA2"),
]


def make_raw(days=10, start=START):
    hours = range(days * 24)
    wave = lambda base, size, period: [round(base + size * math.sin(i / period), 1) for i in hours]
    return {
        "utc_offset_seconds": -5 * 3600,
        "hourly": {
            "time": [(start + timedelta(hours=i)).isoformat(timespec="minutes") for i in hours],
            "temperature_2m": wave(8, 6, 4),
            "apparent_temperature": wave(6, 7, 4),
            "dew_point_2m": wave(3, 3, 6),
            "relative_humidity_2m": wave(60, 20, 7),
            "precipitation_probability": wave(40, 35, 9),
            "precipitation": [max(0, v) for v in wave(0, 1, 8)],
            "cloud_cover": wave(50, 45, 11),
            "pressure_msl": wave(1012, 8, 20),
            "wind_speed_10m": wave(15, 8, 9),
            "wind_gusts_10m": wave(25, 12, 9),
            "wind_direction_10m": wave(180, 150, 30),
            "is_day": [int(7 <= i % 24 < 17) for i in hours],
        },
        "daily": {
            "time": [f"{start + timedelta(days=i):%Y-%m-%d}" for i in range(days)],
            "weather_code": [0, 2, 3, 61, 95, 71, 45, 51, 1, 80][:days],
            "temperature_2m_max": [14.0] * days,
            "temperature_2m_min": [-0.2] * days,
            "precipitation_sum": [0, 0, 0, 8, 12, 4, 0, 0.1, 0, 25.4][:days],
            "snowfall_sum": [0, 0, 0, 0, 0, 5.08, 0, 0, 0, 0][:days],
        },
    }


@pytest.fixture(autouse=True)
def cache_home(monkeypatch, tmp_path):
    """Keep tests out of the user's own cache."""
    monkeypatch.setenv("XDG_CACHE_HOME", str(tmp_path / "cache"))


@pytest.fixture
def raw():
    return make_raw()


@pytest.fixture
def service(monkeypatch):
    """Serve PLACES and make_raw() over HTTP; yields the list of queries received."""
    queries = []

    class Handler(BaseHTTPRequestHandler):
        def do_GET(self):
            url = urlparse(self.path)
            query = {k: v[0] for k, v in parse_qs(url.query).items()}
            queries.append(query)
            status = 200
            if url.path == "/search":
                reply = {"results": PLACES} if query["name"].lower() == "paris" else {}
            elif query["latitude"] == "1.0":
                status, reply = 400, {"error": True, "reason": "No such luck"}
            else:
                today = datetime.now(timezone.utc) - timedelta(hours=5)
                start = datetime(today.year, today.month, today.day)
                reply = make_raw(int(query["forecast_days"]), start)
            self.send_response(status)
            self.end_headers()
            self.wfile.write(json.dumps(reply).encode())

        def log_message(self, *args):
            pass

    server = HTTPServer(("127.0.0.1", 0), Handler)
    threading.Thread(target=server.serve_forever, args=(0.01,), daemon=True).start()
    base = f"http://127.0.0.1:{server.server_port}"
    monkeypatch.setattr(openmeteo, "GEOCODE_URL", f"{base}/search")
    monkeypatch.setattr(openmeteo, "FORECAST_URL", f"{base}/forecast")
    yield queries
    server.shutdown()
    server.server_close()
