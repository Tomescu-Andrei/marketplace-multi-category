"""Reproduce the grouped PC holdout, export experimental XGBoost trees and benchmark Java 21."""
import argparse
import hashlib
import json
import os
import platform
import statistics
import subprocess
from pathlib import Path

import numpy as np
import sklearn
import xgboost
from sklearn.linear_model import Ridge
from sklearn.model_selection import GroupKFold

from compare_handheld import metrics
from train_pc_parts import ROOT, SOURCES, dataset, encode

CANDIDATES = ("monitors", "ram")
PARAMS = dict(n_estimators=150, max_depth=5, learning_rate=0.07, random_state=42, n_jobs=2)
PREPARED = ROOT / "prepared"
ASSETS = ROOT.parent / "backend/src/main/resources/valuation"


def write_json(path, value, indent=None):
    raw = (json.dumps(value, indent=indent, allow_nan=False) + "\n").encode()
    path.write_bytes(raw)
    return dict(bytes=len(raw), sha256=hashlib.sha256(raw).hexdigest())


def export(model, numeric, categorical, columns):
    """Only dense, single-output square-error trees from this experiment are supported."""
    learner = json.loads(model.get_booster().save_raw(raw_format="json"))["learner"]
    booster = learner["gradient_booster"]
    if learner["objective"]["name"] != "reg:squarederror" or booster["name"] != "gbtree":
        raise ValueError("Unexpected XGBoost objective or booster")
    base = json.loads(learner["learner_model_param"]["base_score"])
    if len(base) != 1 or len(booster["model"]["trees"]) != PARAMS["n_estimators"]:
        raise ValueError("Expected one output and one tree per boosting round")
    trees = []
    for tree in booster["model"]["trees"]:
        if any(tree["split_type"]):
            raise ValueError("Native categorical splits require a different evaluator")
        trees.append(dict(left=tree["left_children"], right=tree["right_children"],
                          feature=tree["split_indices"], values=tree["split_conditions"]))
    return dict(columns=columns, base=base[0], trees=trees,
                numeric={k: dict(index=i, min=lo, max=hi, mean=mean, scale=sd)
                         for k, (i, lo, hi, mean, sd) in numeric.items()},
                categorical={k: {label: i+j for j, label in enumerate(labels)}
                             for k, (i, labels) in categorical.items()})


def grouped_gain(keys, error_reduction):
    """Resample whole configurations with replacement, weighting each row equally."""
    _, group = np.unique([key.hex() for key in keys], return_inverse=True)
    counts, gain = np.bincount(group), np.bincount(group, weights=error_reduction)
    n = len(counts)
    samples = np.random.default_rng(42).integers(n, size=(5000, n))
    means = gain[samples].sum(axis=1) / counts[samples].sum(axis=1)
    return dict(groups=n, ridge_minus_xgb_mae=float(error_reduction.mean()),
                bootstrap95_usd=np.quantile(means, [.025, .975]).tolist())


def calibrate(slug, attrs, y, keys, train, test, predictions, frozen):
    """Re-estimate an 80% interval specifically for the candidate, using training rows only."""
    indices = np.flatnonzero(train)
    groups = [keys[i].hex() for i in indices]
    oof = np.full(len(y), np.nan)
    for training, validation in GroupKFold(5).split(indices, groups=groups):
        fold = np.zeros(len(y), dtype=bool)
        fold[indices[training]] = True
        x, supported, *_ = encode(slug, attrs, fold)
        valid = indices[validation]
        valid = valid[supported[valid]]
        model = xgboost.XGBRegressor(**PARAMS).fit(x[fold], np.log(y[fold]))
        oof[valid] = np.exp(model.predict(x[valid]).astype(float))
    scored = np.isfinite(oof)
    np.testing.assert_allclose(metrics(y[scored], oof[scored])["mae"],
                               frozen["validation"]["XGBoost"]["mae"], rtol=1e-7)
    factor = np.exp(np.quantile(np.abs(np.log(oof[scored] / y[scored])), .8, method="higher"))
    coverage = np.mean((predictions / factor <= y[test]) & (y[test] <= predictions * factor))
    return dict(validation_rows=int(scored.sum()), factor=factor, holdout_coverage=coverage)


def evaluate(slug, frozen):
    attrs, y, keys, train, audit = dataset(slug, PREPARED / (SOURCES[slug] + ".json"))
    if audit["sha256"] != frozen["sha256"]:
        raise ValueError(f"{slug} data differ from pc-parts-comparison.json")
    x, supported, numeric, categorical, _ = encode(slug, attrs, train)
    test = ~train & supported
    report = dict(sha256=audit["sha256"], rows=int(test.sum()),
                  unsupported=int((~train & ~supported).sum()))
    models = {"Ridge": Ridge(alpha=1, solver="cholesky")}
    if slug in CANDIDATES:
        models["XGBoost"] = xgboost.XGBRegressor(**PARAMS)
    predictions = {}
    for name, model in models.items():
        model.fit(x[train], np.log(y[train]))
        prediction = np.exp(model.predict(x[test]).astype(float))
        report[name] = metrics(y[test], prediction)
        for metric, value in report[name].items():
            np.testing.assert_allclose(value, frozen["test"][name][metric], rtol=1e-7)
        predictions[name] = prediction
        if name == "XGBoost":
            report["export"] = write_json(PREPARED / f"{slug}-trees.json",
                                          export(model, numeric, categorical, x.shape[1]))
    if slug in CANDIDATES:
        report["xgb_interval"] = calibrate(slug, attrs, y, keys, train, test, predictions["XGBoost"], frozen)
        errors = {name: np.abs(values - y[test]) for name, values in predictions.items()}
        report["gain"] = grouped_gain([keys[i] for i in np.flatnonzero(test)],
                                      errors["Ridge"] - errors["XGBoost"])
        cuts = np.quantile(y[train], [.25, .5, .75])
        bands = np.searchsorted(cuts, y[test], side="right")
        report["train_quartiles_usd"] = cuts.tolist()
        report["mae_by_price_band"] = [
            dict(rows=int((bands == i).sum()), **{name: float(e[bands == i].mean())
                                                 for name, e in errors.items()}) for i in range(4)]
    cases = [{"attributes": attrs[i], **{name: values[j] for name, values in predictions.items()}}
             for j, i in enumerate(np.flatnonzero(test))]
    cases.extend({"attributes": attrs[i]} for i in np.flatnonzero(~train & ~supported))
    write_json(PREPARED / f"{slug}-cases.json", cases)
    return report


def benchmark(classpath, slug, model):
    java = str(Path(os.environ["JAVA_HOME"]) / "bin/java") if "JAVA_HOME" in os.environ else "java"
    runs = []
    for _ in range(3):
        data = subprocess.check_output([java, "-cp", classpath, "BenchmarkPcParts", str(PREPARED),
                                        slug, model], text=True)
        runs.append(json.loads(data))
    if len({r["checksum"] for r in runs}) != 1:
        raise ValueError(f"{slug} {model} predictions differed between JVMs")
    timings = ("load_ms", "first_us", "median_us", "p95_us")
    return dict(java_runtime=runs[0]["java"],
                median_of_runs={k: statistics.median(r[k] for r in runs) for k in timings},
                runs=[{k: r[k] for k in timings} for r in runs],
                max_abs_difference_usd=max(r["max_abs_difference_usd"] for r in runs))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--classpath", help="Compiled Java benchmark and dependencies. Omit for export only.")
    args = parser.parse_args()
    frozen = json.loads((ROOT / "pc-parts-comparison.json").read_text())["categories"]
    report = dict(versions=dict(numpy=np.__version__, sklearn=sklearn.__version__,
                                xgboost=xgboost.__version__, python=platform.python_version()),
                  platform=platform.platform(), xgboost_parameters=PARAMS,
                  ridge_resources_bytes=sum((ASSETS / file).stat().st_size for file in
                                            ["pc-parts-v1.json", "pc-parts-v1-intervals.json"]),
                  categories={})
    for slug in SOURCES:
        results = evaluate(slug, frozen[slug])
        print(slug, results.get("gain", {}), flush=True)
        report["categories"][slug] = results
    if args.classpath:
        for slug, results in report["categories"].items():
            for model in ("Ridge", "XGBoost"):
                if model in results:
                    measurements = benchmark(args.classpath, slug, model)
                    results[model]["java"] = measurements
                    print(slug, model, measurements["median_of_runs"], flush=True)
        write_json(ROOT / "pc-inference-study.json", report, indent=2)
