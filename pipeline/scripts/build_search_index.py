"""Genera el índice de búsqueda sin conexión (SQLite FTS5) de una región.

Uso:
    python build_search_index.py region.osm.pbf --out search-atlantico.sqlite

Incluye municipios, barrios, centros poblados, calles (con alias de
nomenclatura: "Cra 54" = "Carrera 54"), intersecciones ("Calle 72 con
Carrera 54") y lugares con nombre (gasolineras, talleres, hospitales...).
El esquema es el de la Fase 3 con dos cambios: columnas `aliases` y `osm_ref`, y
FTS4 con texto normalizado en lugar de FTS5 (FTS5 no está en todos los Android).
"""
from __future__ import annotations

import argparse
import itertools
import math
import os
import sqlite3
import sys
from collections import defaultdict
from dataclasses import dataclass, field

import osmium
from shapely import wkb
from shapely.geometry import Point
from shapely.strtree import STRtree

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from nomenclature import aliases, fold, parse_street  # noqa: E402

SCHEMA = """
CREATE TABLE place (
  id INTEGER PRIMARY KEY,
  osm_ref TEXT,
  name TEXT NOT NULL,
  aliases TEXT NOT NULL DEFAULT '',
  kind TEXT NOT NULL,
  lat REAL NOT NULL, lon REAL NOT NULL,
  municipality TEXT,
  divipola TEXT,
  neighbourhood TEXT,
  rank INTEGER NOT NULL DEFAULT 0
);
-- FTS4 (no FTS5): viene en el SQLite de todos los Android. El texto se guarda ya
-- normalizado (minúsculas, sin tildes) con nomenclature.fold, y la app normaliza la
-- consulta igual; así el tokenizador "simple" basta. docid = place.id.
CREATE VIRTUAL TABLE place_fts USING fts4(name, aliases, municipality, neighbourhood);
CREATE TABLE street_segment (
  street_kind TEXT NOT NULL,
  street_number TEXT NOT NULL,
  cross_from TEXT, cross_to TEXT,
  lat1 REAL, lon1 REAL, lat2 REAL, lon2 REAL,
  municipality TEXT
);
CREATE INDEX street_idx ON street_segment(municipality, street_kind, street_number);
CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT NOT NULL);
"""

ROADS = {
    "motorway", "trunk", "primary", "secondary", "tertiary", "unclassified", "residential",
    "living_street", "road", "service", "motorway_link", "trunk_link", "primary_link",
    "secondary_link", "tertiary_link", "track",
}
PLACE_RANK = {
    "city": 100, "town": 80, "village": 60, "suburb": 50, "quarter": 48,
    "neighbourhood": 45, "hamlet": 40, "locality": 30,
}
NEIGHBOURHOOD_KINDS = ("suburb", "quarter", "neighbourhood")
POI_KEYS = ("amenity", "shop", "tourism", "leisure", "craft", "office", "healthcare")


def poi_kind(tags) -> str | None:
    amenity = tags.get("amenity")
    if amenity == "fuel":
        return "gasolinera"
    if amenity in ("hospital", "clinic"):
        return "hospital"
    if amenity == "atm" or (amenity == "bank" and tags.get("atm") == "yes"):
        return "cajero"
    if amenity in ("parking", "motorcycle_parking"):
        return "parqueadero"
    if tags.get("shop") in ("motorcycle", "motorcycle_repair") or tags.get("craft") == "motorcycle_repair":
        return "taller_motos"
    for key in POI_KEYS:
        if key in tags:
            return f"{key}:{tags[key]}"
    return None


@dataclass
class Row:
    osm_ref: str
    name: str
    kind: str
    lat: float
    lon: float
    rank: int
    aliases: list[str] = field(default_factory=list)


class Collector(osmium.SimpleHandler):
    def __init__(self) -> None:
        super().__init__()
        self.wkb = osmium.geom.WKBFactory()
        self.rows: list[Row] = []
        self.municipalities: list[tuple[str, str, object]] = []  # (name, divipola, polygon)
        self.street_pieces: dict[str, list[tuple[float, list[tuple[float, float]]]]] = defaultdict(list)
        self.node_streets: dict[int, set[str]] = defaultdict(set)
        self.node_coords: dict[int, tuple[float, float]] = {}

    def node(self, n) -> None:
        tags = n.tags
        name = tags.get("name")
        if not name:
            return
        place = tags.get("place")
        if place in PLACE_RANK:
            self.rows.append(Row(f"n{n.id}", name, place, n.location.lat, n.location.lon, PLACE_RANK[place]))
            return
        kind = poi_kind(tags)
        if kind:
            self.rows.append(Row(f"n{n.id}", name, kind, n.location.lat, n.location.lon, 20))

    def way(self, w) -> None:
        tags = w.tags
        name = tags.get("name")
        if not name or tags.get("highway") not in ROADS:
            return
        try:
            coords = [(nd.lat, nd.lon) for nd in w.nodes]
            length = osmium.geom.haversine_distance(w.nodes)
        except osmium.InvalidLocationError:
            return
        self.street_pieces[name].append((length, coords))
        for nd in w.nodes:
            self.node_streets[nd.ref].add(name)
            self.node_coords[nd.ref] = (nd.lat, nd.lon)

    def area(self, a) -> None:
        tags = a.tags
        name = tags.get("name")
        if not name:
            return
        try:
            poly = wkb.loads(self.wkb.create_multipolygon(a), hex=True)
        except Exception:  # geometría rota en OSM: se ignora el objeto
            return
        ref = f"{'w' if a.from_way() else 'r'}{a.orig_id()}"
        if tags.get("boundary") == "administrative" and tags.get("admin_level") == "8":
            self.municipalities.append((name, tags.get("divipola", ""), poly))
            self.rows.append(Row(ref, name, "municipio", poly.centroid.y, poly.centroid.x, 90))
            return
        place = tags.get("place")
        if place in PLACE_RANK:
            c = poly.representative_point()
            self.rows.append(Row(ref, name, place, c.y, c.x, PLACE_RANK[place]))
            return
        kind = poi_kind(tags)
        if kind:
            c = poly.representative_point()
            self.rows.append(Row(ref, name, kind, c.y, c.x, 20))


def _street_rows(col: Collector) -> list[Row]:
    rows = []
    for name, pieces in col.street_pieces.items():
        length, coords = max(pieces, key=lambda p: p[0])
        lat, lon = coords[len(coords) // 2]
        total_km = sum(p[0] for p in pieces) / 1000
        rows.append(Row(f"street:{name}", name, "calle", lat, lon, min(39, 10 + int(total_km * 3)), aliases(name)))
    return rows


def _intersection_rows(col: Collector) -> list[Row]:
    rows, seen = [], set()
    for node_id, names in col.node_streets.items():
        if len(names) < 2:
            continue
        lat, lon = col.node_coords[node_id]
        for a, b in itertools.combinations(sorted(names), 2):
            key = (a, b, round(lat, 2), round(lon, 2))
            if key in seen:
                continue
            seen.add(key)
            rows.append(Row(f"n{node_id}", f"{a} con {b}", "interseccion", lat, lon, 10, aliases(a) + aliases(b)))
    return rows


class NeighbourhoodIndex:
    """Barrio más cercano a un punto (máx. 1,5 km), con rejilla simple."""

    CELL = 0.02  # grados, ~2,2 km

    def __init__(self, rows: list[Row]) -> None:
        self.grid: dict[tuple[int, int], list[Row]] = defaultdict(list)
        for r in rows:
            if r.kind in NEIGHBOURHOOD_KINDS:
                self.grid[self._cell(r.lat, r.lon)].append(r)

    def _cell(self, lat: float, lon: float) -> tuple[int, int]:
        return (int(math.floor(lat / self.CELL)), int(math.floor(lon / self.CELL)))

    def nearest(self, lat: float, lon: float, max_m: float = 1500) -> str | None:
        ci, cj = self._cell(lat, lon)
        best, best_d = None, max_m
        for di in (-1, 0, 1):
            for dj in (-1, 0, 1):
                for r in self.grid.get((ci + di, cj + dj), []):
                    dx = (r.lon - lon) * 111_320 * math.cos(math.radians(lat))
                    dy = (r.lat - lat) * 110_540
                    d = math.hypot(dx, dy)
                    if d < best_d:
                        best, best_d = r.name, d
        return best


def build(osm_path: str, out_path: str) -> dict:
    col = Collector()
    col.apply_file(osm_path, locations=True)
    rows = col.rows + _street_rows(col) + _intersection_rows(col)

    tree = STRtree([m[2] for m in col.municipalities]) if col.municipalities else None
    hoods = NeighbourhoodIndex(rows)

    if os.path.exists(out_path):
        os.remove(out_path)
    db = sqlite3.connect(out_path)
    db.executescript(SCHEMA)
    for r in rows:
        muni, divipola = None, None
        if tree is not None:
            hits = tree.query(Point(r.lon, r.lat), predicate="within")
            if len(hits):
                muni, divipola, _ = col.municipalities[int(hits[0])]
        hood = None if r.kind in NEIGHBOURHOOD_KINDS else hoods.nearest(r.lat, r.lon)
        alias_text = " | ".join(r.aliases)
        cur = db.execute(
            "INSERT INTO place (osm_ref, name, aliases, kind, lat, lon, municipality, divipola, neighbourhood, rank)"
            " VALUES (?,?,?,?,?,?,?,?,?,?)",
            (r.osm_ref, r.name, alias_text, r.kind, r.lat, r.lon, muni, divipola or None, hood, r.rank),
        )
        db.execute(
            "INSERT INTO place_fts (docid, name, aliases, municipality, neighbourhood) VALUES (?,?,?,?,?)",
            (cur.lastrowid, fold(r.name), fold(alias_text), fold(muni or ""), fold(hood or "")),
        )
        if r.kind == "calle":
            street = parse_street(r.name)
            if street:
                for _, coords in col.street_pieces[r.name]:
                    (lat1, lon1), (lat2, lon2) = coords[0], coords[-1]
                    db.execute(
                        "INSERT INTO street_segment (street_kind, street_number, lat1, lon1, lat2, lon2, municipality)"
                        " VALUES (?,?,?,?,?,?,?)",
                        (street.kind, street.number + (f" {street.suffix}" if street.suffix else ""),
                         lat1, lon1, lat2, lon2, muni),
                    )
    db.execute("INSERT INTO place_fts(place_fts) VALUES('optimize')")
    counts = dict(db.execute("SELECT kind, COUNT(*) FROM place GROUP BY kind").fetchall())
    db.execute("INSERT INTO meta VALUES ('schema', '1')")
    db.commit()
    db.execute("VACUUM")
    db.close()
    return counts


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument("osm_file")
    ap.add_argument("--out", required=True)
    args = ap.parse_args(argv)
    counts = build(args.osm_file, args.out)
    total = sum(counts.values())
    print(f"{total} lugares indexados en {args.out}")
    for kind in ("municipio", "city", "town", "village", "suburb", "neighbourhood", "calle", "interseccion",
                 "gasolinera", "taller_motos", "parqueadero", "hospital", "cajero"):
        print(f"  {kind}: {counts.get(kind, 0)}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
