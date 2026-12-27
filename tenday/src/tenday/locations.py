"""Turn what the user typed into places, remembering lookups in an SQLite file.

The service is always asked for a bare name or postal code and returns every match; any
region is applied here. So the full answer is saved under each name, and looking up
"Paris, TX" can use what "Paris" saved. Places don't move, so entries never expire.
"""

import sqlite3
from contextlib import closing
from dataclasses import astuple, fields
from pathlib import Path

from . import TendayError, cache, openmeteo
from .openmeteo import Place

COLUMNS = ", ".join(field.name for field in fields(Place))
SCHEMA = """
CREATE TABLE IF NOT EXISTS lookup (
    query TEXT, rank INTEGER,  -- what was asked, and the place's position in the answer
    name TEXT, lat REAL, lon REAL, region TEXT, country TEXT, country_code TEXT,
    PRIMARY KEY (query, rank)
) WITHOUT ROWID
"""


def path() -> Path:
    return cache.directory() / "locations.sqlite"


def _key(name: str) -> str:
    return " ".join(name.split()).casefold()


def _connect() -> sqlite3.Connection:
    path().parent.mkdir(mode=0o700, parents=True, exist_ok=True)
    db = sqlite3.connect(path())
    try:
        db.execute(SCHEMA)
    except sqlite3.Error:
        db.close()
        raise
    return db


def load(name: str) -> list[Place]:
    """The saved places for a name, best first; empty if there are none."""
    try:
        with closing(_connect()) as db:
            rows = db.execute(f"SELECT {COLUMNS} FROM lookup WHERE query = ? ORDER BY rank", [_key(name)])
            return [Place(*row) for row in rows]
    except (OSError, sqlite3.Error):
        return []


def save(name: str, places: list[Place]) -> None:
    """Replace what is saved for a name. A cache that can't be written is only a slower one."""
    marks = ", ".join("?" * (2 + len(fields(Place))))
    rows = [(_key(name), rank, *astuple(place)) for rank, place in enumerate(places)]
    try:
        with closing(_connect()) as db, db:
            db.execute("DELETE FROM lookup WHERE query = ?", [_key(name)])
            db.executemany(f"INSERT INTO lookup (query, rank, {COLUMNS}) VALUES ({marks})", rows)
    except (OSError, sqlite3.Error):
        pass


def search(query: str, recache: bool = False) -> list[Place]:
    """Places matching "NAME", "NAME, REGION" or a postal code, best first.

    Asks the service only if nothing saved matches, or if told to `recache`.
    """
    name, *regions = (part.strip() for part in query.split(","))
    matching = lambda places: [p for p in places if all(p.is_in(r) for r in regions if r)]
    found = [] if recache else matching(load(name))
    if not found:
        places = openmeteo.geocode(name)
        save(name, places)
        found = matching(places)
    return found


def find_place(text: str, recache: bool = False) -> Place:
    """The single best place for what the user typed."""
    place = openmeteo.parse_coordinates(text)
    if place:
        return place
    places = search(text, recache)
    if not places:
        raise TendayError(f"No place matches {text!r}. Try just the city name or a ZIP code.")
    return places[0]
