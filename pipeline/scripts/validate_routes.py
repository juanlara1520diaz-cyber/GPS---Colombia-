"""Comprueba que las teselas recién generadas resuelven rutas de control.

Uso (con valhalla_service corriendo en localhost:8002):
    python validate_routes.py pipeline/regions/atlantico.routes.json --url http://localhost:8002

Cada ruta de control indica origen, destino y un rango de distancia aceptable.
Si alguna falla, el script termina con error y el flujo NO publica los mapas.
Las coordenadas de control son aproximadas: solo deben caer cerca de una vía.
"""
from __future__ import annotations

import argparse
import json
import sys
import time
import urllib.error
import urllib.request


def route(url: str, origin: list[float], dest: list[float], costing: str) -> dict:
    body = json.dumps({
        "locations": [{"lat": origin[0], "lon": origin[1]}, {"lat": dest[0], "lon": dest[1]}],
        "costing": costing,
        "units": "kilometers",
        "language": "es-ES",
    }).encode()
    req = urllib.request.Request(f"{url}/route", data=body, headers={"Content-Type": "application/json"})
    with urllib.request.urlopen(req, timeout=30) as resp:
        return json.load(resp)


def wait_for(url: str, seconds: int = 60) -> None:
    deadline = time.time() + seconds
    while time.time() < deadline:
        try:
            urllib.request.urlopen(f"{url}/status", timeout=5)
            return
        except (urllib.error.URLError, ConnectionError):
            time.sleep(2)
    raise SystemExit(f"Valhalla no respondió en {url}")


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument("routes_file")
    ap.add_argument("--url", default="http://localhost:8002")
    args = ap.parse_args(argv)
    with open(args.routes_file, encoding="utf-8") as f:
        checks = json.load(f)
    wait_for(args.url)

    failures = 0
    for c in checks:
        label = c["name"]
        try:
            trip = route(args.url, c["from"], c["to"], c.get("costing", "motorcycle"))["trip"]
        except urllib.error.HTTPError as e:
            print(f"FALLA  {label}: HTTP {e.code} {e.read().decode(errors='replace')[:200]}")
            failures += 1
            continue
        km = trip["summary"]["length"]
        minutes = trip["summary"]["time"] / 60
        maneuvers = sum(len(leg["maneuvers"]) for leg in trip["legs"])
        ok = c["min_km"] <= km <= c["max_km"]
        status = "OK   " if ok else "FALLA"
        print(f"{status}  {label}: {km:.1f} km, {minutes:.0f} min, {maneuvers} maniobras "
              f"(esperado {c['min_km']}–{c['max_km']} km)")
        if ok and maneuvers:
            first = trip["legs"][0]["maneuvers"][0].get("instruction", "")
            print(f"       primera instrucción: {first}")
        failures += 0 if ok else 1
    print(f"{len(checks) - failures}/{len(checks)} rutas de control correctas")
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
