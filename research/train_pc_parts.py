"""Fit historical USD catalog benchmarks from PC Part Dataset JSON files."""
import hashlib
import json
import re
import sys
from pathlib import Path

import numpy as np
import sklearn
from sklearn.linear_model import Ridge

from compare_handheld import metrics

ROOT = Path(__file__).resolve().parent
REVISION = "c52a04ca9465c83997ed335f7767b09a2005dd26"
SOURCES = {"graphics-cards": "video-card", "monitors": "monitor", "ram": "memory",
           "processors": "cpu", "motherboards": "motherboard", "ssds": "internal-hard-drive"}
PAIRS = {"processors": ("brand", "microarchitecture"), "motherboards": ("socket", "chipset"),
         "ssds": ("drive_format", "drive_interface"), "hdds": ("drive_format", "drive_interface")}


def features(slug, row):
    attrs = {"brand": row["name"].split()[0]}
    if slug == "graphics-cards":
        chip = re.sub(r"^(GeForce |Radeon )| [0-9]+GB$", "", row["chipset"])
        attrs["gpu_model"] = f"{chip} {row['memory']:g} GB"
    elif slug == "monitors":
        attrs.update(screen_inches=row["screen_size"], width_px=row["resolution"][0],
                     height_px=row["resolution"][1], refresh_hz=row["refresh_rate"],
                     panel_type=row["panel_type"])
    elif slug == "ram":
        attrs.update(ddr_type=f"DDR{row['speed'][0]}", speed_mts=row["speed"][1],
                     modules=row["modules"][0], module_gb=row["modules"][1])
    elif slug == "processors":
        attrs.update(microarchitecture=row["microarchitecture"], core_count=row["core_count"],
                     base_clock_ghz=row["core_clock"], tdp_w=row["tdp"])
    elif slug == "motherboards":
        # Chipset is absent from the source schema. Only accept recognizable model tokens.
        chip = re.search(r"\b(TRX40|X[68]70E|B650E|A[356]20|[BHZXQ]\d{3}|H55|H61|H81|Z68|Z87|Z97|X58|X79|X99)(?!\d)",
                         row["name"].upper())
        attrs.update(socket=row["socket"], chipset=chip.group(1) if chip else None,
                     board_format=row["form_factor"], memory_slots=row["memory_slots"],
                     max_memory_gb=row["max_memory"])
    elif slug in {"ssds", "hdds"}:
        for brand in ("Western Digital", "Silicon Power", "SK hynix"):
            if row["name"].lower().startswith(brand.lower() + " "):
                attrs["brand"] = brand
        # SATA drives can use a numeric inch size instead of an M.2 format string.
        attrs.update(capacity_gb=row["capacity"], drive_interface=row["interface"],
                     drive_format=str(row["form_factor"]) if row["form_factor"] else None)
        if slug == "hdds":
            attrs["rpm"] = row["type"]
    else:
        raise ValueError(f"Unknown part category: {slug}")
    return attrs


def dataset(slug, path):
    raw = path.read_bytes()
    rows = json.loads(raw)
    candidates = [r for r in rows if r["type"] == "SSD"] if slug == "ssds" else rows
    if slug == "hdds":
        candidates = [r for r in rows if isinstance(r["type"], int) and r["type"] > 0]
    samples = [(features(slug, r), r["price"]) for r in candidates if r["price"] and r["price"] > 0]
    samples = [(a, p) for a, p in samples if all(a.values())]
    attrs, prices = zip(*samples)
    y = np.array(prices)
    # Split by the complete input vector so duplicate configurations never cross partitions.
    keys = [hashlib.sha256(json.dumps(a, sort_keys=True).lower().encode()).digest() for a in attrs]
    groups = sorted(set(keys))
    held = set(groups[:round(len(groups) / 5)])
    train = np.array([k not in held for k in keys])
    audit = dict(sha256=hashlib.sha256(raw).hexdigest(), source_rows=len(rows),
                 excluded_rows=len(rows)-len(y), held_out_groups=len(held))
    if slug == "ssds":
        audit["excluded_non_ssd_rows"] = len(rows) - len(candidates)
    return attrs, y, keys, train, audit


def encode(slug, attrs, train):
    supported = np.ones(len(attrs), dtype=bool)
    columns, numeric, categorical = [], {}, {}
    for key, example in attrs[0].items():
        if isinstance(example, str):
            values = np.array([a[key].lower() for a in attrs])
            labels = sorted(set(values[train]))
            if key != "brand":
                supported &= np.isin(values, labels)
            categorical[key] = (len(columns), labels)
            columns.extend(values == label for label in labels)
        else:
            values = np.array([a[key] for a in attrs], dtype=float)
            low, high = values[train].min(), values[train].max()
            supported &= (values >= low) & (values <= high)
            logs = np.log(values)
            mean, scale = logs[train].mean(), logs[train].std() or 1
            numeric[key] = (len(columns), low, high, mean, scale)
            columns.append((logs - mean) / scale)

    x = np.column_stack(columns).astype(float)
    pair = None
    # Avoid quoting a price for a combination never observed together in training.
    if slug in PAIRS:
        left, right = PAIRS[slug]
        pairs = [(a[left].lower(), a[right].lower()) for a in attrs]
        seen = {pair for pair, keep in zip(pairs, train) if keep}
        supported &= np.array([pair in seen for pair in pairs])
        allowed = {}
        for key, label in sorted(seen):
            allowed.setdefault(key, []).append(label)
        pair = dict(left=left, right=right, allowed=allowed)
    return x, supported, numeric, categorical, pair


def fit(slug, path):
    attrs, y, _, train, audit = dataset(slug, path)
    x, supported, numeric, categorical, pair = encode(slug, attrs, train)
    reg = Ridge(alpha=1.0, solver="cholesky").fit(x[train], np.log(y[train]))
    model = dict(intercept=reg.intercept_, numeric={}, categorical={})
    for key, (i, low, high, mean, scale) in numeric.items():
        model["numeric"][key] = dict(min=low, max=high, mean=mean, scale=scale, weight=reg.coef_[i])
    for key, (i, labels) in categorical.items():
        model["categorical"][key] = dict(zip(labels, reg.coef_[i:i+len(labels)]))
    if pair:
        model["pair"] = pair
    test = ~train & supported
    predicted = np.exp(reg.predict(x[test]))
    first = np.flatnonzero(test)[0]
    report = dict(**audit, train_rows=int(train.sum()), test_rows=int(test.sum()),
                  unsupported_test_rows=int((~train & ~supported).sum()),
                  test=metrics(y[test], predicted),
                  baseline=metrics(y[test], np.full(test.sum(), np.median(y[train]))),
                  parity_input=attrs[first], parity_expected=predicted[0])
    return model, report


if __name__ == "__main__":
    directory = Path(sys.argv[1])
    models = {}
    reports = dict(revision=REVISION, numpy=np.__version__, sklearn=sklearn.__version__)
    for slug, source in SOURCES.items():
        models[slug], reports[slug] = fit(slug, directory / f"{source}.json")
    destination = ROOT.parent / "backend/src/main/resources/valuation/pc-parts-v1.json"
    for path, data in [(destination, models), (ROOT / "pc-parts-experiment.json", reports)]:
        path.write_text(json.dumps(data, indent=2, allow_nan=False) + "\n", encoding="utf-8")
