"""Escribe manifest.json: la lista de paquetes que la app descarga.

Uso:
    python make_manifest.py --region atlantico --dist dist/ --bbox region.bbox.json \
        --osm-date 2027-01-03 --base-url https://github.com/<repo>/releases/download/maps-2027-01-04 \
        --out dist/manifest.json

Cada archivo lleva tamaño y SHA-256 para que la app verifique la descarga.
"""
from __future__ import annotations

import argparse
import datetime as dt
import hashlib
import json
import os
import sys

KINDS = {
    "valhalla-": "routing",
    "map-": "map",
    "search-": "search",
    "coverage-": "coverage",
}


def sha256(path: str) -> str:
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def kind_of(filename: str) -> str | None:
    for prefix, kind in KINDS.items():
        if filename.startswith(prefix):
            return kind
    return None


def build_manifest(region: str, dist: str, bbox_file: str, osm_date: str, base_url: str,
                   now: dt.datetime | None = None) -> dict:
    with open(bbox_file, encoding="utf-8") as f:
        bbox = json.load(f)
    files = []
    for name in sorted(os.listdir(dist)):
        kind = kind_of(name)
        if kind is None or region not in name:
            continue
        path = os.path.join(dist, name)
        files.append({
            "kind": kind,
            "name": name,
            "url": f"{base_url.rstrip('/')}/{name}",
            "bytes": os.path.getsize(path),
            "sha256": sha256(path),
        })
    missing = {"routing", "map", "search"} - {f["kind"] for f in files}
    if missing:
        raise SystemExit(f"Faltan paquetes en {dist}: {sorted(missing)}")
    now = now or dt.datetime.now(dt.timezone.utc)
    return {
        "schema": 1,
        "generated_at": now.strftime("%Y-%m-%dT%H:%M:%SZ"),
        "osm_data_date": osm_date,
        "regions": [{"id": region, "name": bbox["name"], "bbox": bbox["bbox"], "files": files}],
    }


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument("--region", required=True)
    ap.add_argument("--dist", required=True)
    ap.add_argument("--bbox", required=True)
    ap.add_argument("--osm-date", required=True)
    ap.add_argument("--base-url", required=True)
    ap.add_argument("--out", required=True)
    args = ap.parse_args(argv)
    manifest = build_manifest(args.region, args.dist, args.bbox, args.osm_date, args.base_url)
    with open(args.out, "w", encoding="utf-8") as f:
        json.dump(manifest, f, ensure_ascii=False, indent=2)
    print(json.dumps(manifest, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    sys.exit(main())
