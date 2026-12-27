"""Compare regressors and measure out-of-fold error for the deployed Ridge models."""
import json
import sys
from pathlib import Path

import catboost
import numpy as np
import sklearn
import xgboost
from sklearn.ensemble import RandomForestRegressor
from sklearn.linear_model import Ridge
from sklearn.model_selection import GroupKFold

from compare_handheld import metrics
from train_pc_parts import ROOT, SOURCES, dataset, encode


def candidates():
    return {
        "Ridge": Ridge(alpha=1, solver="cholesky"),
        "RandomForest": RandomForestRegressor(n_estimators=100, min_samples_leaf=2, random_state=42, n_jobs=2),
        "XGBoost": xgboost.XGBRegressor(n_estimators=150, max_depth=5, learning_rate=0.07,
                                       random_state=42, n_jobs=2),
        "CatBoost": catboost.CatBoostRegressor(iterations=150, depth=5, learning_rate=0.07,
                                              random_seed=42, thread_count=2, verbose=False,
                                              allow_writing_files=False),
    }


def compare(slug, path):
    attrs, y, keys, train, audit = dataset(slug, path)
    indices = np.flatnonzero(train)
    groups = [keys[i].hex() for i in indices]
    oof = {key: np.full(len(y), np.nan) for key in candidates()}
    for training, validation in GroupKFold(5).split(indices, groups=groups):
        mask = np.zeros(len(y), dtype=bool)
        mask[indices[training]] = True
        x, supported, *_ = encode(slug, attrs, mask)
        val = indices[validation]
        val = val[supported[val]]
        for name, estimator in candidates().items():
            estimator.fit(x[mask], np.log(y[mask]))
            oof[name][val] = np.exp(estimator.predict(x[val]).astype(float))
    valid = np.isfinite(oof["Ridge"])
    cv = {name: metrics(y[valid], values[valid]) for name, values in oof.items()}
    winner = min(cv, key=lambda name: cv[name]["mae"])
    # Empirical central band, estimated without using holdout labels.
    factor = np.exp(np.quantile(np.abs(np.log(oof["Ridge"][valid] / y[valid])), 0.8, method="higher"))
    x, supported, *_ = encode(slug, attrs, train)
    test = ~train & supported
    results = {}
    for name, estimator in candidates().items():
        estimator.fit(x[train], np.log(y[train]))
        predicted = np.exp(estimator.predict(x[test]).astype(float))
        results[name] = metrics(y[test], predicted)
        if name == "Ridge":
            coverage = np.mean((predicted / factor <= y[test]) & (y[test] <= predicted * factor))
    return dict(sha256=audit["sha256"], validation_rows=int(valid.sum()), test_rows=int(test.sum()),
                validation=cv, selected_by_validation_mae=winner, test=results,
                ridge_factor=factor, ridge_holdout_coverage=coverage)


if __name__ == "__main__":
    versions = dict(numpy=np.__version__, sklearn=sklearn.__version__,
                    catboost=catboost.__version__, xgboost=xgboost.__version__)
    report, factors = {}, {}
    for slug, source in SOURCES.items():
        record = compare(slug, Path(sys.argv[1]) / f"{source}.json")
        report[slug] = record
        factors[slug] = record["ridge_factor"]
        print(slug, record["selected_by_validation_mae"], flush=True)
    results = dict(versions=versions, categories=report)
    destination = ROOT.parent / "backend/src/main/resources/valuation/pc-parts-v1-intervals.json"
    for path, data in [(ROOT / "pc-parts-comparison.json", results), (destination, factors)]:
        path.write_text(json.dumps(data, indent=2, allow_nan=False) + "\n", encoding="utf-8")
