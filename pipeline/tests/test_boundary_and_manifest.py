import datetime as dt
import json

import pytest

from conftest import FIXTURE
from make_manifest import build_manifest
from pick_boundary import main as pick_boundary


def test_pick_boundary(tmp_path):
    out, bbox = tmp_path / "r.geojson", tmp_path / "r.bbox.json"
    assert pick_boundary([FIXTURE, "--iso", "CO-ATL", "--buffer-m", "0", "--out", str(out), "--bbox-out", str(bbox)]) == 0
    data = json.loads(bbox.read_text())
    assert data["name"] == "Atlántico"
    assert data["bbox"] == [-74.85, 10.95, -74.75, 11.05]
    assert json.loads(out.read_text())["features"][0]["geometry"]["type"] in ("Polygon", "MultiPolygon")


def test_missing_boundary_fails(tmp_path):
    assert pick_boundary([FIXTURE, "--iso", "CO-XXX", "--out", str(tmp_path / "a"), "--bbox-out", str(tmp_path / "b")]) == 1


def _dist(tmp_path, names):
    dist = tmp_path / "dist"
    dist.mkdir()
    for n in names:
        (dist / n).write_bytes(b"abc")
    bbox = tmp_path / "bbox.json"
    bbox.write_text(json.dumps({"name": "Atlántico", "bbox": [-75.2, 10.3, -74.7, 11.1]}))
    return dist, bbox


def test_manifest(tmp_path):
    dist, bbox = _dist(tmp_path, ["valhalla-atlantico.tar", "map-atlantico.pmtiles",
                                  "search-atlantico.sqlite", "coverage-atlantico.json", "otro.txt"])
    m = build_manifest("atlantico", str(dist), str(bbox), "2027-01-03", "https://x/rel/",
                       now=dt.datetime(2027, 1, 4, 6, 0, tzinfo=dt.timezone.utc))
    files = {f["kind"]: f for f in m["regions"][0]["files"]}
    assert set(files) == {"routing", "map", "search", "coverage"}
    assert files["map"]["url"] == "https://x/rel/map-atlantico.pmtiles"
    assert files["map"]["sha256"] == "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
    assert m["generated_at"] == "2027-01-04T06:00:00Z"


def test_manifest_requires_core_packages(tmp_path):
    dist, bbox = _dist(tmp_path, ["map-atlantico.pmtiles"])
    with pytest.raises(SystemExit):
        build_manifest("atlantico", str(dist), str(bbox), "2027-01-03", "https://x")
