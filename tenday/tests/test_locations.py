import pytest

from tenday import TendayError, locations


def labels(*args, **kwargs):
    return [p.label for p in locations.search(*args, **kwargs)]


def test_saved_lookup_is_the_same_as_the_first(service):
    first = locations.search("Paris")
    assert locations.search("  pARIS ") == first
    assert len(first) == 3 and len(service) == 1


def test_region_is_matched_against_the_saved_name(service):
    labels("Paris")
    assert labels("Paris, TX")[0] == "Paris, Texas, United States"
    assert labels("Paris, France") == ["Paris, Île-de-France, France"]
    assert labels("Paris, Texas, USA")[0] == "Paris, Texas, United States"
    assert len(service) == 1


def test_looking_up_a_region_first_does_not_hide_the_others(service):
    assert labels("Paris, TX")[0] == "Paris, Texas, United States"
    assert labels("Paris")[0] == "Paris, Île-de-France, France"
    assert len(service) == 1


def test_no_saved_match_asks_the_service(service):
    labels("Paris")
    assert labels("Paris, Spain") == []
    assert labels("Nowhere") == labels("Nowhere") == []
    assert [q["name"] for q in service] == ["Paris", "Paris", "Nowhere", "Nowhere"]


def test_recache_replaces_what_was_saved(service):
    locations.save("Paris", [locations.Place("Old", 1, 2)] * 5)
    assert labels("Paris")[0] == "Old"
    assert labels("Paris", recache=True)[0] == "Paris, Île-de-France, France"
    assert len(locations.load("Paris")) == 3
    assert len(service) == 1


def test_find_place(service):
    assert locations.find_place("Paris, TX").lat == 33.66
    assert locations.find_place("1.5,-2").lon == -2
    with pytest.raises(TendayError, match="No place matches 'Nowhere'"):
        locations.find_place("Nowhere")


def test_unusable_file_still_finds_places(service):
    locations.path().parent.mkdir(parents=True)
    locations.path().write_text("this is not a database, " * 50)
    assert len(labels("Paris")) == len(labels("Paris")) == 3


def test_unwritable_cache_still_finds_places(service, monkeypatch, tmp_path):
    (tmp_path / "file").write_text("")
    monkeypatch.setenv("XDG_CACHE_HOME", str(tmp_path / "file"))
    assert len(labels("Paris")) == 3
