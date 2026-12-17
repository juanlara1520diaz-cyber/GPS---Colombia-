"""Mide la cobertura de OpenStreetMap en una región.

Uso:
    python coverage.py region.osm.pbf --region atlantico --json out.json --markdown out.md

Calcula kilómetros de vía por categoría y qué porcentaje de esos kilómetros
tiene los atributos que la app necesita (límite de velocidad, sentido,
superficie, carriles), además de conteos de glorietas, peajes, direcciones,
barrios y lugares útiles en moto. No estima nada: solo cuenta lo que hay.
"""
from __future__ import annotations

import argparse
import json
import sys
from collections import Counter, defaultdict

import osmium

# Vías por las que puede circular una moto, agrupadas para el informe.
ROAD_CLASSES = {
    "motorway": "troncal", "trunk": "troncal", "motorway_link": "troncal", "trunk_link": "troncal",
    "primary": "principal", "primary_link": "principal",
    "secondary": "secundaria", "secondary_link": "secundaria",
    "tertiary": "terciaria", "tertiary_link": "terciaria",
    "unclassified": "local", "residential": "local", "living_street": "local", "road": "local",
    "service": "servicio",
    "track": "trocha",
}
CLASS_ORDER = ["troncal", "principal", "secundaria", "terciaria", "local", "servicio", "trocha"]
# Atributos medidos como % de kilómetros. "oneway" solo se mide en vías urbanas
# principales, donde un sentido faltante sí cambia la ruta.
ATTRIBUTES = ["maxspeed", "surface", "lanes", "turn:lanes", "name"]

POI_CATEGORIES = {
    "gasolinera": lambda t: t.get("amenity") == "fuel",
    "taller_motos": lambda t: t.get("shop") == "motorcycle" or t.get("shop") == "motorcycle_repair"
    or t.get("craft") == "motorcycle_repair",
    "parqueadero": lambda t: t.get("amenity") in ("parking", "motorcycle_parking"),
    "hospital": lambda t: t.get("amenity") in ("hospital", "clinic"),
    "cajero": lambda t: t.get("amenity") == "atm" or (t.get("amenity") == "bank" and t.get("atm") == "yes"),
}
PLACE_TYPES = ("city", "town", "village", "hamlet", "suburb", "neighbourhood", "quarter", "locality")


class CoverageHandler(osmium.SimpleHandler):
    def __init__(self) -> None:
        super().__init__()
        self.km_by_class: Counter[str] = Counter()
        self.km_with: dict[str, Counter[str]] = defaultdict(Counter)
        self.urban_km = 0.0
        self.urban_km_oneway = 0.0
        self.roundabouts = 0
        self.motorcycle_tagged_ways = 0
        self.motorcycle_no_ways = 0
        self.toll_booths = 0
        self.traffic_signals = 0
        self.speed_cameras = 0
        self.addresses = 0
        self.places: Counter[str] = Counter()
        self.pois: Counter[str] = Counter()
        self.boundaries_level8 = 0
        self.latest_timestamp = ""

    def _stamp(self, obj) -> None:
        ts = obj.timestamp.isoformat() if obj.timestamp else ""
        if ts > self.latest_timestamp:
            self.latest_timestamp = ts

    def _common(self, tags) -> None:
        if "addr:housenumber" in tags:
            self.addresses += 1
        place = tags.get("place")
        if place in PLACE_TYPES:
            self.places[place] += 1
        for cat, test in POI_CATEGORIES.items():
            if test(tags):
                self.pois[cat] += 1

    def node(self, n) -> None:
        self._stamp(n)
        tags = n.tags
        if not tags:
            return
        if tags.get("barrier") == "toll_booth":
            self.toll_booths += 1
        if tags.get("highway") == "traffic_signals":
            self.traffic_signals += 1
        if tags.get("highway") == "speed_camera":
            self.speed_cameras += 1
        self._common(tags)

    def way(self, w) -> None:
        self._stamp(w)
        tags = w.tags
        self._common(tags)
        if tags.get("barrier") == "toll_booth":
            self.toll_booths += 1
        cls = ROAD_CLASSES.get(tags.get("highway", ""))
        if cls is None:
            return
        try:
            km = osmium.geom.haversine_distance(w.nodes) / 1000.0
        except osmium.InvalidLocationError:
            return
        self.km_by_class[cls] += km
        for attr in ATTRIBUTES:
            if attr in tags:
                self.km_with[attr][cls] += km
        if cls in ("principal", "secundaria", "terciaria", "local"):
            self.urban_km += km
            if "oneway" in tags or tags.get("junction") == "roundabout":
                self.urban_km_oneway += km
        if tags.get("junction") == "roundabout":
            self.roundabouts += 1
        if "motorcycle" in tags:
            self.motorcycle_tagged_ways += 1
            if tags.get("motorcycle") == "no":
                self.motorcycle_no_ways += 1

    def relation(self, r) -> None:
        self._stamp(r)
        tags = r.tags
        self._common(tags)
        if tags.get("boundary") == "administrative" and tags.get("admin_level") == "8":
            self.boundaries_level8 += 1


def _pct(part: float, whole: float) -> float:
    return round(100.0 * part / whole, 1) if whole else 0.0


def measure(path: str, region: str) -> dict:
    handler = CoverageHandler()
    handler.apply_file(path, locations=True)
    total_km = sum(handler.km_by_class.values())
    return {
        "region": region,
        "osm_latest_edit": handler.latest_timestamp,
        "road_km_total": round(total_km, 1),
        "road_km_by_class": {c: round(handler.km_by_class[c], 1) for c in CLASS_ORDER},
        "pct_km_with": {
            attr: _pct(sum(handler.km_with[attr].values()), total_km) for attr in ATTRIBUTES
        },
        "pct_km_with_by_class": {
            attr: {c: _pct(handler.km_with[attr][c], handler.km_by_class[c]) for c in CLASS_ORDER}
            for attr in ATTRIBUTES
        },
        "pct_urban_km_with_oneway_info": _pct(handler.urban_km_oneway, handler.urban_km),
        "roundabouts": handler.roundabouts,
        "toll_booths": handler.toll_booths,
        "traffic_signals": handler.traffic_signals,
        "speed_cameras": handler.speed_cameras,
        "ways_with_motorcycle_tag": handler.motorcycle_tagged_ways,
        "ways_motorcycle_no": handler.motorcycle_no_ways,
        "objects_with_housenumber": handler.addresses,
        "places": {p: handler.places[p] for p in PLACE_TYPES},
        "municipality_boundaries": handler.boundaries_level8,
        "pois": {c: handler.pois[c] for c in POI_CATEGORIES},
    }


def to_markdown(report: dict) -> str:
    lines = [
        f"## Cobertura OSM — {report['region']}",
        "",
        f"Última edición incluida: {report['osm_latest_edit'] or 'desconocida'}",
        f"Kilómetros de vía: **{report['road_km_total']}**",
        "",
        "| Categoría | km | % con límite | % con superficie | % con carriles de giro |",
        "| --- | ---: | ---: | ---: | ---: |",
    ]
    by = report["pct_km_with_by_class"]
    for c in CLASS_ORDER:
        lines.append(
            f"| {c} | {report['road_km_by_class'][c]} | {by['maxspeed'][c]} | {by['surface'][c]} | {by['turn:lanes'][c]} |"
        )
    lines += [
        "",
        f"- Vías urbanas con sentido definido: {report['pct_urban_km_with_oneway_info']} % de km",
        f"- Glorietas: {report['roundabouts']} · Peajes: {report['toll_booths']} · Semáforos: {report['traffic_signals']}",
        f"- Vías con etiqueta `motorcycle`: {report['ways_with_motorcycle_tag']} (prohibidas: {report['ways_motorcycle_no']})",
        f"- Objetos con número de casa: {report['objects_with_housenumber']}",
        "- Lugares: " + ", ".join(f"{k} {v}" for k, v in report["places"].items()),
        "- POI: " + ", ".join(f"{k} {v}" for k, v in report["pois"].items()),
    ]
    return "\n".join(lines) + "\n"


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument("osm_file")
    ap.add_argument("--region", required=True)
    ap.add_argument("--json", required=True)
    ap.add_argument("--markdown")
    args = ap.parse_args(argv)
    report = measure(args.osm_file, args.region)
    with open(args.json, "w", encoding="utf-8") as f:
        json.dump(report, f, ensure_ascii=False, indent=2)
    if args.markdown:
        with open(args.markdown, "w", encoding="utf-8") as f:
            f.write(to_markdown(report))
    print(to_markdown(report))
    return 0


if __name__ == "__main__":
    sys.exit(main())
