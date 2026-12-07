"""Prepare the audited handheld CSV. Run: python research/prepare_handheld.py FILE"""

import argparse
import csv
import hashlib
import io
import json
import platform
from collections import Counter
from decimal import Decimal
from pathlib import Path
from statistics import median

from audit_handheld import read_csv_bytes

ROOT = Path(__file__).resolve().parent
TEXT = {"device_brand", "os", "4g", "5g"}
HARDWARE = ("screen_size", "rear_camera_mp", "front_camera_mp", "internal_memory",
            "ram", "battery", "weight", "release_year")
TARGET = "normalized_used_price"
SEED = 42


def group_id(row):
    parts = [row[key].strip().casefold() for key in sorted(TEXT)]
    parts.extend(str(Decimal(row[key]).normalize()) if row[key] else ""
                 for key in HARDWARE)
    return hashlib.sha256(json.dumps(parts).encode()).hexdigest()


def write_csv(path, fields, rows):
    with path.open("w", newline="", encoding="utf-8") as stream:
        writer = csv.DictWriter(stream, fieldnames=fields)
        writer.writeheader()
        writer.writerows(rows)


def prepare(path):
    data = read_csv_bytes(path)
    digest = hashlib.sha256(data).hexdigest()
    audit = json.loads((ROOT / "handheld-audit.json").read_text(encoding="utf-8-sig"))
    if digest != audit["csv_sha256"]:
        raise ValueError("CSV checksum differs from the audited dataset.")
    reader = csv.DictReader(io.StringIO(data.decode("utf-8-sig")))
    fields = reader.fieldnames
    rows = list(reader)
    groups = [group_id(row) for row in rows]
    sizes = Counter(groups)
    ordered = sorted(sizes, key=lambda group: hashlib.sha256(f"{SEED}:{group}".encode()).digest())
    test_groups = set()
    count = 0
    for group in ordered:
        if count >= round(len(rows) * 0.2):
            break
        test_groups.add(group)
        count += sizes[group]
    splits = {"train": [], "test": []}
    manifest = []
    for position, (row, group) in enumerate(zip(rows, groups), start=1):
        split = "test" if group in test_groups else "train"
        splits[split].append(row)
        manifest.append({"row": position, "group": group, "split": split})
    train_groups = {entry["group"] for entry in manifest if entry["split"] == "train"}
    assert train_groups.isdisjoint(test_groups)
    assert sum(map(len, splits.values())) == audit["rows"]
    numeric = [key for key in fields if key not in TEXT and key != TARGET]
    medians = {key: median(float(row[key]) for row in splits["train"] if row[key])
               for key in numeric}
    out = ROOT / "prepared"
    out.mkdir(exist_ok=True)
    write_csv(out / "manifest.csv", ["row", "group", "split"], manifest)
    for split, subset in splits.items():
        write_csv(out / f"{split}.csv", fields, subset)
        filled = [{k: (v or medians[k]) for k, v in row.items()} for row in subset]
        assert all(all(row.values()) for row in filled)
        write_csv(out / f"{split}-imputed.csv", fields, filled)
    report = dict(csv_sha256=digest, seed=SEED, python=platform.python_version(),
                  rows={name: len(subset) for name, subset in splits.items()},
                  groups={"train": len(train_groups), "test": len(test_groups), "shared": 0},
                  training_medians=medians)
    (ROOT / "handheld-preparation.json").write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(report, indent=2))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("file", type=Path)
    prepare(parser.parse_args().file)
