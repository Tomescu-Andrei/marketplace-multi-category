"""Export searchable specifications only. See valuation/pc-catalog-LICENSE.txt."""
import gzip
import hashlib
import json
import sys
from pathlib import Path

from train_pc_parts import ROOT, SOURCES, features


def build(slug, rows):
    unique = {}
    for row in rows:
        if slug == "ssds" and row["type"] != "SSD":
            continue
        if slug == "hdds" and not (isinstance(row["type"], int) and row["type"] > 0):
            continue
        if not row["price"] or row["price"] <= 0:
            continue
        specs = features(slug, row)
        if not all(specs.values()):
            continue
        name = " ".join(row["name"].split())
        if slug in {"ssds", "hdds", "processors", "motherboards"}:
            specs["part_model"] = name[len(specs["brand"]):].strip()
            if not specs["part_model"]:
                continue
        key = (name.lower(), json.dumps(specs, sort_keys=True).lower())
        unique[key] = {"name": name, "attributes": specs}
    return [unique[key] for key in sorted(unique)]


if __name__ == "__main__":
    catalog = {}
    audit = json.loads((ROOT / "pc-parts-experiment.json").read_text())
    audit["hdds"] = audit["ssds"]
    for slug, source in {**SOURCES, "hdds": "internal-hard-drive"}.items():
        raw = (Path(sys.argv[1]) / f"{source}.json").read_bytes()
        if hashlib.sha256(raw).hexdigest() != audit[slug]["sha256"]:
            raise ValueError(f"Unexpected data revision for {slug}")
        catalog[slug] = build(slug, json.loads(raw))
        print(slug, len(catalog[slug]))
    data = json.dumps(catalog, separators=(",", ":"), allow_nan=False).encode()
    dest = ROOT.parent / "backend/src/main/resources/valuation/pc-catalog.json.gz"
    dest.write_bytes(gzip.compress(data, mtime=0))
