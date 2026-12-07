"""Fit the refurbished-laptop benchmark: python research/train_laptops.py FILE"""
import csv
import hashlib
import json
import sys
from pathlib import Path

import numpy as np

from audit_laptops import FEATURES, audit
from compare_handheld import metrics

ROOT = Path(__file__).resolve().parent
NUMERIC = ["RAM", "Storage", "Screen"]
CATEGORICAL = [key for key in FEATURES if key not in NUMERIC]


def train(path):
    profile = audit(path)
    with path.open(encoding="utf-8-sig", newline="") as stream:
        rows = [r for r in csv.DictReader(stream) if r["Status"].strip().lower() == "refurbished"]
    original_count = len(rows)
    rows = [r for r in rows if all(np.isfinite(float(r[k])) and float(r[k]) > 0 for k in NUMERIC)]
    profile["excluded_invalid_numeric_specs"] = original_count - len(rows)
    keys = [tuple(r[k].strip().lower() for k in FEATURES) for r in rows]
    groups = sorted(set(keys), key=lambda k: hashlib.sha256(json.dumps(k).encode()).digest())
    held = set(groups[:round(len(groups) / 5)])
    split = np.array([k in held for k in keys])
    y = np.array([float(r["Final Price"]) for r in rows])
    if not np.all(np.isfinite(y) & (y > 0)):
        raise ValueError("Invalid training prices")
    # Fixed penalty selected before evaluation. Fit vocabulary and scales on training only.
    x = np.log(np.array([[float(r[k]) for k in NUMERIC] for r in rows]))
    mean, scale = x[~split].mean(0), x[~split].std(0)
    scale[scale == 0] = 1
    parts = [(x - mean) / scale]
    vocab = {}
    for k in CATEGORICAL:
        values = np.array([r[k].strip().lower() for r in rows])
        vocab[k] = sorted(set(values[~split]))
        parts.append(values[:, None] == vocab[k])
    design = np.column_stack(parts)
    a = design[~split]
    log_price = np.log(y[~split])
    centered = a - a.mean(0)
    weights = np.linalg.solve(centered.T @ centered + 5 * np.eye(a.shape[1]),
                              centered.T @ (log_price - log_price.mean()))
    intercept = float(log_price.mean() - a.mean(0) @ weights)
    prediction = np.exp(design[split] @ weights + intercept)
    model = dict(intercept=intercept, numeric={}, categorical={})
    for i, k in enumerate(NUMERIC):
        model["numeric"][k] = [float(mean[i]), float(scale[i]), float(weights[i])]
    offset = len(NUMERIC)
    for k, labels in vocab.items():
        model["categorical"][k] = dict(zip(labels, weights[offset:offset+len(labels)]))
        offset += len(labels)
    dest = ROOT.parent / "backend/src/main/resources/valuation/laptop-v1.json"
    dest.write_text(json.dumps(model, indent=2, allow_nan=False)+"\n", encoding="utf-8")
    first = np.flatnonzero(split)[0]
    report = dict(audit=profile, train_rows=int((~split).sum()), test_rows=int(split.sum()),
                  test_groups=len(held), test=metrics(y[split], prediction),
                  baseline=metrics(y[split], np.full(split.sum(), np.median(y[~split]))),
                  parity_input={k: rows[first][k] for k in FEATURES}, parity_expected=float(prediction[0]))
    (ROOT / "laptop-experiment.json").write_text(json.dumps(report, indent=2)+"\n", encoding="utf-8")
    print(json.dumps(report, indent=2))


if __name__ == "__main__":
    train(Path(sys.argv[1]))
