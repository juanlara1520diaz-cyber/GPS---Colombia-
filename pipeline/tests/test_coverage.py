from conftest import FIXTURE
from coverage import measure, to_markdown


def test_counts_on_fixture():
    r = measure(FIXTURE, "prueba")
    assert r["road_km_total"] > 8  # ~4,4 km por calle + glorieta
    assert r["road_km_by_class"]["principal"] > 4
    assert r["roundabouts"] == 1
    assert r["toll_booths"] == 1
    assert r["places"]["city"] == 1 and r["places"]["neighbourhood"] == 1
    assert r["pois"]["gasolinera"] == 1
    assert r["municipality_boundaries"] == 1
    assert r["osm_latest_edit"].startswith("2026-12-02")


def test_percentages_are_by_km():
    r = measure(FIXTURE, "prueba")
    # Solo Calle 72 tiene maxspeed: es casi la mitad de los km.
    assert 40 < r["pct_km_with"]["maxspeed"] < 55
    assert r["pct_km_with_by_class"]["maxspeed"]["principal"] == 100.0
    assert r["pct_km_with_by_class"]["maxspeed"]["secundaria"] == 0.0


def test_markdown_mentions_region():
    assert "prueba" in to_markdown(measure(FIXTURE, "prueba"))
