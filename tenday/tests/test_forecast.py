import pytest
from conftest import NOW, make_raw

from tenday.forecast import Forecast, Units, compass, icon_name, number


def test_number():
    assert number(None) == "–"
    assert number(-0.2) == "0"
    assert number(-0.004, 2) == "0.00"
    assert number(-3.6) == "-4"


def test_compass():
    assert [compass(d) for d in (0, 44, 350, 270, None)] == ["N", "NE", "N", "W", ""]


@pytest.mark.parametrize("code, icon", [
    (0, "sun"), (2, "partly"), (3, "cloud"), (45, "fog"), (53, "drizzle"), (57, "snow"),
    (63, "rain"), (66, "snow"), (75, "snow"), (81, "rain"), (85, "snow"), (96, "storm"), (None, ""),
])
def test_icon_name(code, icon):
    assert icon_name(code) == icon


def test_now_uses_the_places_clock(raw):
    assert Forecast(raw, now=NOW).now_index == 15


def test_now_is_clamped_to_the_data(raw):
    assert Forecast(raw, now=NOW.replace(year=2025)).now_index == 0
    assert Forecast(raw, now=NOW.replace(year=2027)).now_index == 239


def test_first_days_only(raw):
    fc = Forecast(raw, days=3)
    assert (len(fc.times), len(fc.days()), len(fc.hourly("cloud_cover"))) == (72, 3, 72)
    assert len(raw["hourly"]["time"]) == 240  # the original is untouched


def test_nights():
    assert Forecast(make_raw(2)).nights() == [(0, 7), (17, 31), (41, 48)]


def test_days_us(raw):
    days = Forecast(raw).days()
    assert (days[0].high, number(days[0].low)) == (57.2, "32")
    assert [d.precip for d in days] == ["–", "–", "–", "0.31", "0.47", "2.0", "–", "–", "–", "1.00"]
    assert [d.snowy for d in days].index(True) == 5


def test_days_metric(raw):
    days = Forecast(raw, Units(metric=True)).days()
    assert [d.precip for d in days[3:8]] == ["8.0", "12.0", "5cm", "–", "0.1"]


def test_dry_day_with_a_wet_code_shows_daytime_cloud(raw):
    raw["daily"]["precipitation_sum"][3] = 0.1
    raw["hourly"]["cloud_cover"] = [5] * 240
    assert Forecast(raw).days()[3].icon == "sun"


def test_missing_values(raw):
    for name in ("weather_code", "temperature_2m_max", "precipitation_sum", "snowfall_sum"):
        raw["daily"][name][0] = None
    day = Forecast(raw).days()[0]
    assert (day.icon, day.high, day.precip) == ("", None, "–")
