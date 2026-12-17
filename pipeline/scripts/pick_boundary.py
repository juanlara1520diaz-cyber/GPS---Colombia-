"""Extrae el límite de una región de un archivo OSM y lo guarda como GeoJSON.

Uso (tras filtrar el PBF del país con osmium tags-filter):
    python pick_boundary.py boundary.osm.pbf --iso CO-ATL --buffer-m 500 \
        --out region.geojson --bbox-out region.bbox.json

El margen (buffer) incluye las vías que cruzan el límite, para que una ruta
que sale del departamento no se corte en la frontera.
"""
from __future__ import annotations

import argparse
import json
import sys

import osmium
from shapely import wkb
from shapely.geometry import mapping


class BoundaryFinder(osmium.SimpleHandler):
    def __init__(self, iso: str) -> None:
        super().__init__()
        self.iso = iso
        self.wkb = osmium.geom.WKBFactory()
        self.found = None
        self.name = None

    def area(self, a) -> None:
        if a.tags.get("ISO3166-2") == self.iso and a.tags.get("boundary") == "administrative":
            self.found = wkb.loads(self.wkb.create_multipolygon(a), hex=True)
            self.name = a.tags.get("name")


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument("osm_file")
    ap.add_argument("--iso", required=True, help="código ISO 3166-2, p. ej. CO-ATL")
    ap.add_argument("--buffer-m", type=float, default=500)
    ap.add_argument("--out", required=True)
    ap.add_argument("--bbox-out", required=True)
    args = ap.parse_args(argv)

    finder = BoundaryFinder(args.iso)
    finder.apply_file(args.osm_file, locations=True)
    if finder.found is None:
        print(f"No se encontró el límite {args.iso}", file=sys.stderr)
        return 1
    # ~111 km por grado; suficiente para un margen de cientos de metros.
    geom = finder.found.buffer(args.buffer_m / 111_000)
    with open(args.out, "w", encoding="utf-8") as f:
        json.dump({"type": "FeatureCollection", "features": [
            {"type": "Feature", "properties": {"name": finder.name, "iso": args.iso}, "geometry": mapping(geom)}
        ]}, f)
    minx, miny, maxx, maxy = (round(v, 4) for v in geom.bounds)
    with open(args.bbox_out, "w", encoding="utf-8") as f:
        json.dump({"name": finder.name, "bbox": [minx, miny, maxx, maxy]}, f)
    print(f"{finder.name}: bbox {[minx, miny, maxx, maxy]}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
