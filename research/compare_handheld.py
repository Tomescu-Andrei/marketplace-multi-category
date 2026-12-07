"""Run from the repo root with Python and NumPy. Uses raw Stage 3 partitions."""
import csv
import json
import platform
from pathlib import Path

import numpy as np

ROOT = Path(__file__).resolve().parent
SEED = 42
TARGET = "normalized_used_price"
CATEGORIES = ("device_brand", "os", "4g", "5g")


def read(name):
    with (ROOT / "prepared" / (name + ".csv")).open(newline="", encoding="utf-8") as file:
        return list(csv.DictReader(file))


def matrix(train, valid, reference, schema=None):
    numeric = [k for k in train[0] if k not in (*CATEGORIES, TARGET)
               and (reference or k != "normalized_new_price")]
    vocab = {k: sorted({r[k] for r in train}) for k in CATEGORIES}

    def numbers(rows):
        return np.array([[float(r[k] or "nan") for k in numeric] for r in rows])

    a = numbers(train)
    medians = np.nanmedian(a, axis=0)
    a = np.where(np.isnan(a), medians, a)
    mean, std = a.mean(0), a.std(0)
    if schema is not None:
        schema.update(numeric=list(zip(numeric, medians, mean, np.where(std, std, 1))), vocab=vocab)

    def transform(rows):
        x = numbers(rows)
        scaled = (np.where(np.isnan(x), medians, x) - mean) / np.where(std, std, 1)
        indicators = [[r[k] == value for k, values in vocab.items() for value in values] for r in rows]
        return np.column_stack((scaled, indicators))

    return transform(train), transform(valid)


def forest(x, y, valid, depth, trees=64, nodes=None):
    """Bootstrap CART regression trees with random column subsets at every split."""
    rng = np.random.default_rng(SEED)
    leaf = 4
    result = np.zeros(len(valid))

    def grow(ids, queries, remaining):
        best, split = -np.inf, None
        if remaining and len(ids) >= 2 * leaf:
            for col in rng.choice(x.shape[1], max(1, x.shape[1] // 3), replace=False):
                order = ids[np.argsort(x[ids, col], kind="stable")]
                vals = x[order, col]
                cuts = np.flatnonzero(vals[:-1] < vals[1:]) + 1
                cuts = cuts[(cuts >= leaf) & (cuts <= len(ids) - leaf)]
                if not len(cuts):
                    continue
                sums = np.cumsum(y[order])
                left = sums[cuts - 1]
                gain = left**2 / cuts + (sums[-1] - left)**2 / (len(ids) - cuts)
                i = np.argmax(gain)
                if gain[i] > best:
                    best = gain[i]
                    cut = cuts[i]
                    split = col, (vals[cut-1] + vals[cut]) / 2, order[:cut], order[cut:]
        if split is None:
            value = y[ids].mean()
            result[queries] += value
            if nodes is not None:
                nodes.append(("leaf", float(value)))
            return
        col, threshold, lo, hi = split
        if nodes is not None:
            nodes.append(("split", int(col), float(threshold)))
        mask = valid[queries, col] <= threshold
        grow(lo, queries[mask], remaining - 1)
        grow(hi, queries[~mask], remaining - 1)

    # Keep training randomness independent of validation rows.
    # Build every branch, including branches without evaluation rows.
    for _ in range(trees):
        grow(rng.integers(len(y), size=len(y)), np.arange(len(valid)), depth)
    return result / trees


def predict(name, x, y, valid, parameter):
    if name == "median":
        return np.full(len(valid), np.median(y))
    if name == "forest":
        return forest(x, y, valid, parameter)
    center = x.mean(axis=0)
    z = x - center
    weights = np.linalg.solve(z.T @ z + parameter * np.eye(x.shape[1]), z.T @ (y - y.mean()))
    return (valid - center) @ weights + y.mean()


def metrics(y, predictions):
    errors = predictions - y
    return dict(mae=float(np.abs(errors).mean()), rmse=float(np.sqrt(np.mean(errors**2))),
                r2=float(1 - errors @ errors / np.sum((y-y.mean())**2)))


def error_analysis(rows, groups, actual, prediction, baseline):
    error = prediction - actual
    unique, group_ids = np.unique(groups, return_inverse=True)
    differences = np.bincount(group_ids, weights=np.abs(baseline - actual) - np.abs(error))
    counts = np.bincount(group_ids)
    rng = np.random.default_rng(SEED)
    draws = rng.integers(len(unique), size=(2000, len(unique)))
    gains = differences[draws].sum(axis=1) / counts[draws].sum(axis=1)
    low, high = np.quantile(actual, [1/3, 2/3])
    slices = {
        "target_band": np.where(actual <= low, "low", np.where(actual <= high, "middle", "high")),
        "brand": np.array([r["device_brand"] for r in rows]),
        "release_year": np.array([r["release_year"] for r in rows]),
        "missing_input": np.array(["yes" if "" in r.values() else "no" for r in rows]),
    }
    results = {}
    for feature, values in slices.items():
        results[feature] = {}
        for value in np.unique(values):
            errors = error[values == value]
            if len(errors) >= 20:
                results[feature][str(value)] = dict(rows=len(errors), mae=float(np.abs(errors).mean()),
                                                    mean_prediction_minus_actual=float(errors.mean()))
    return dict(mae_improvement_95pct_group_bootstrap=np.quantile(gains, [.025, .975]).tolist(),
                target_tertile_cutpoints=[float(low), float(high)], slices_minimum_rows=20, slices=results)


def run():
    rows = read("train")
    manifest = read("manifest")
    groups = np.array([r["group"] for r in manifest if r["split"] == "train"])
    folds = np.array_split(np.random.default_rng(SEED).permutation(np.unique(groups)), 5)
    y = np.array([float(r[TARGET]) for r in rows])
    configs = [("median", False, 0)] + [(model, ref, p) for ref in (False, True)
               for model, params in [("ridge", (1, 10)), ("forest", (6, 10))] for p in params]
    oof = {c: np.empty(len(rows)) for c in configs}
    for fold in folds:
        mask = np.isin(groups, fold)
        a = [r for r, keep in zip(rows, ~mask) if keep]
        b = [r for r, keep in zip(rows, mask) if keep]
        for ref in (False, True):
            x, v = matrix(a, b, ref)
            for c in configs:
                if c[1] == ref:
                    oof[c][mask] = predict(c[0], x, y[~mask], v, c[2])
    scores = {c: metrics(y, preds) for c, preds in oof.items()}
    winner = min(scores, key=lambda c: scores[c]["mae"])
    test = read("test")
    actual = np.array([float(r[TARGET]) for r in test])
    x, v = matrix(rows, test, winner[1])
    prediction = predict(winner[0], x, y, v, winner[2])
    baseline = np.full(len(test), np.median(y))
    test_groups = [r["group"] for r in manifest if r["split"] == "test"]
    report = dict(python=platform.python_version(), numpy=np.__version__, seed=SEED,
                  train=len(rows), test=len(test), group_folds=len(folds),
                  validation=[dict(model=c[0], new_price=c[1], parameter=c[2], **scores[c]) for c in configs],
                  winner=winner, held_out=metrics(actual, prediction), held_out_median=metrics(actual, baseline),
                  errors=error_analysis(test, test_groups, actual, prediction, baseline))
    (ROOT / "handheld-experiments.json").write_text(json.dumps(report, indent=2)+"\n", encoding="utf-8")


if __name__ == "__main__":
    run()
