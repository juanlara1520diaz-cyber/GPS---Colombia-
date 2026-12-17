import sqlite3

import pytest

from build_search_index import build
from conftest import FIXTURE


@pytest.fixture(scope="module")
def db(tmp_path_factory):
    path = tmp_path_factory.mktemp("idx") / "search.sqlite"
    build(FIXTURE, str(path))
    con = sqlite3.connect(path)
    yield con
    con.close()


def search(db, text):
    """Igual que la app: normaliza la consulta y busca cada palabra como prefijo."""
    from nomenclature import fold
    query = " ".join(f"{w}*" for w in fold(text).replace('"', " ").split())
    return db.execute(
        "SELECT p.name, p.kind, p.municipality, p.neighbourhood FROM place_fts f "
        "JOIN place p ON p.id = f.docid WHERE place_fts MATCH ? ORDER BY p.rank DESC",
        (query,),
    ).fetchall()


def test_finds_street_by_alias(db):
    names = [r[0] for r in search(db, "cra 54")]
    assert "Carrera 54" in names


def test_finds_intersection(db):
    rows = search(db, "calle 72 carrera 54")
    assert any(r[1] == "interseccion" for r in rows)


def test_poi_gets_municipality_and_neighbourhood(db):
    rows = search(db, "terpel")
    assert rows == [("Estación Terpel 72", "gasolinera", "Barranquilla", "El Prado")]


def test_accents_are_ignored(db):
    assert search(db, "estacion")
    assert search(db, "ESTACIÓN TERP")


def test_fts_is_fts4(db):
    sql = db.execute("SELECT sql FROM sqlite_master WHERE name='place_fts'").fetchone()[0]
    assert "fts4" in sql.lower()


def test_municipality_is_indexed(db):
    kinds = {r[1] for r in search(db, "barranquilla")}
    assert {"municipio", "city"} <= kinds


def test_street_segments_for_addresses(db):
    rows = db.execute("SELECT street_kind, street_number, municipality FROM street_segment ORDER BY 1").fetchall()
    assert ("CL", "72", "Barranquilla") in rows and ("KR", "54", "Barranquilla") in rows
