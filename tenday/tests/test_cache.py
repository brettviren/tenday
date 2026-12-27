import os
from pathlib import Path

import pytest
from conftest import NOW, make_raw

from tenday import cache
from tenday.openmeteo import Place

PARIS = Place("Paris", 48.85, 2.35)
T = NOW.timestamp()  # 15:30 at the place


def test_directory(monkeypatch, tmp_path):
    monkeypatch.setenv("XDG_CACHE_HOME", str(tmp_path))
    assert cache.directory() == tmp_path / "tenday"
    for invalid in ("", "relative/path"):
        monkeypatch.setenv("XDG_CACHE_HOME", invalid)
        assert cache.directory() == Path.home() / ".cache/tenday"
    monkeypatch.delenv("XDG_CACHE_HOME")
    assert cache.directory() == Path.home() / ".cache/tenday"


def test_lasts_one_hour():
    cache.save(PARIS, make_raw(), T)
    assert cache.load(PARIS, T) == make_raw()
    assert cache.load(PARIS, T + 3599) == make_raw()
    assert cache.load(PARIS, T + 3600) is None
    assert cache.load(PARIS, T - 1) is None  # the clock was set back


def test_keyed_by_location_not_name():
    cache.save(PARIS, make_raw(), T)
    assert cache.load(Place("48.85, 2.35", 48.85, 2.35), T) is not None
    assert cache.load(Place("Paris", 33.66, -95.56), T) is None
    assert cache.path(Place("a", -0.0, 0.00001)) == cache.path(Place("b", 0.0, 0.0))


def test_expires_at_the_places_midnight():
    late = T + 8 * 3600  # 23:30
    cache.save(PARIS, make_raw(), late)
    assert cache.load(PARIS, late + 29 * 60) is not None
    assert cache.load(PARIS, late + 31 * 60) is None


def test_ignores_data_from_a_different_query(monkeypatch):
    cache.save(PARIS, make_raw(), T)
    monkeypatch.setitem(cache.openmeteo.FORECAST_QUERY, "hourly", "something_new")
    assert cache.load(PARIS, T) is None


@pytest.mark.parametrize("text", ["", "{", "[]", "{}", '{"forecast": {}}'])
def test_damaged_file_is_ignored(text):
    cache.save(PARIS, make_raw(), T)
    cache.path(PARIS).write_text(text)
    assert cache.load(PARIS, T) is None


def test_saving_removes_only_expired_forecasts():
    old, recent, other = Place("old", 1, 1), Place("recent", 2, 2), cache.directory() / "notes.txt"
    for place, age in ((old, 3601), (recent, 1800)):
        cache.save(place, make_raw(), T)
        os.utime(cache.path(place), (T - age, T - age))
    other.write_text("not ours")
    os.utime(other, (0, 0))
    cache.save(PARIS, make_raw(), T)
    assert {p.name for p in cache.directory().iterdir()} == {
        cache.path(recent).name, cache.path(PARIS).name, "notes.txt"}


def test_unwritable_cache_still_fetches(service, monkeypatch, tmp_path):
    (tmp_path / "file").write_text("")
    monkeypatch.setenv("XDG_CACHE_HOME", str(tmp_path / "file"))
    assert cache.fetch_forecast(PARIS)["daily"]
    assert len(service) == 1
