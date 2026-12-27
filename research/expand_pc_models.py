"""Reproduce the HDD model, RAM stress test and CPU / SSD feature experiments."""
import argparse
import json
from collections import Counter
from datetime import date

import numpy as np
from sklearn.feature_extraction.text import CountVectorizer
from sklearn.linear_model import Ridge
from sklearn.model_selection import GroupKFold
from xgboost import XGBRegressor

from compare_handheld import metrics
from compare_pc_parts import compare
from study_pc_inference import ASSETS, PARAMS, PREPARED, benchmark, export, write_json
from train_pc_parts import ROOT, SOURCES, dataset, encode, features, fit


def source(slug):
    return PREPARED / (SOURCES[slug] + ".json")


def export_text(slug, candidate, tokens, numeric, categorical):
    """Keep the original numeric and category transforms, replace coefficients."""
    model, _ = fit(slug, source(slug))
    model["intercept"] = candidate.intercept_
    weights = candidate.coef_
    for key, (i, *_) in numeric.items():
        model["numeric"][key]["weight"] = weights[i]
    for key, (i, labels) in categorical.items():
        model["categorical"][key] = dict(zip(labels, weights[i:i+len(labels)]))
    terms = tokens.get_feature_names_out()
    model["tokens"] = dict(zip(terms, weights[-len(terms):]))
    return model


def importance(x, y, estimator, columns):
    """Permute complete one-hot or token blocks together, in supported held-out rows."""
    def error(features):
        prediction = np.exp(estimator.predict(features).astype(float))
        return np.mean(np.abs(prediction - y))
    baseline = error(x)
    result = {}
    for key, block in columns.items():
        rng = np.random.default_rng(42)
        shuffled = x.copy()
        errors = []
        for _ in range(10):
            shuffled[:, block] = x[rng.permutation(len(y)), :][:, block]
            errors.append(error(shuffled))
        result[key] = round(float(np.mean(errors) - baseline), 4)
    return result


def evaluate(slug):
    """Use manufacturer-disjoint folds for the RAM stress test.
    For CPU / SSD keep the old configuration groups and add model-name tokens.
    """
    path = source("ssds" if slug == "hdds" else slug)
    attrs, y, keys, train, audit = dataset(slug, path)
    frozen = json.loads((ROOT / "pc-parts-experiment.json").read_text())
    if audit["sha256"] != frozen["ssds" if slug == "hdds" else slug]["sha256"]:
        raise ValueError(f"{slug} revision changed")
    text = slug in {"processors", "ssds"}
    indices = np.flatnonzero(train)
    if slug == "ram":
        groups = [attrs[i]["brand"].casefold() for i in indices]
    elif text:
        groups = [keys[i].hex() for i in indices]
        rows = [r for r in json.loads(source(slug).read_bytes())
                if (slug != "ssds" or r["type"] == "SSD") and r["price"] and r["price"] > 0
                and all(features(slug, r).values())]
        assert [features(slug, r) for r in rows] == list(attrs)
        names = np.array([r["name"][len(a["brand"]):].strip() for r, a in zip(rows, attrs)])

    def predictions(mask, requested, final=False):
        x, supported, numeric, categorical, _ = encode(slug, attrs, mask)
        blocks = {k: [i] for k, (i, *_) in numeric.items()}
        blocks.update({k: list(range(i, i + len(labels))) for k, (i, labels) in categorical.items()})
        valid = requested[supported[requested]]
        target = np.log(y[mask])
        ridge = Ridge(alpha=1, solver="cholesky").fit(x[mask], target)
        baseline = np.exp(ridge.predict(x[valid]))
        if slug == "ram":
            candidate = XGBRegressor(**PARAMS).fit(x[mask], target)
        elif text:
            tokens = CountVectorizer(min_df=2, binary=True, ngram_range=(1, 2)).fit(names[mask])
            blocks["part_model"] = list(range(x.shape[1], x.shape[1] + len(tokens.vocabulary_)))
            x = np.column_stack((x, tokens.transform(names).toarray()))
            candidate = Ridge(alpha=1, solver="cholesky").fit(x[mask], target)
        else:
            candidate = ridge
        if final:
            result["importance"] = importance(x[valid], y[valid], candidate, blocks)
            values = np.exp(candidate.predict(x[valid]).astype(float))
            cases = [dict(attributes=dict(**attrs[i], part_model=names[i]) if text else attrs[i], expected=v)
                     for i, v in zip(valid, values)]
            write_json(PREPARED / f"{slug}-parity.json", cases)
            if text:
                model = export_text(slug, candidate, tokens, numeric, categorical)
                write_json(ASSETS / f"{slug}-text-v1.json", dict(model=model, factor=result["factor"]), indent=2)
                result["parity_example"] = cases[0]
                result["coverage"] = np.mean((values/result["factor"] <= y[valid]) &
                                             (y[valid] <= values*result["factor"]))
        return valid, np.column_stack((baseline, np.exp(candidate.predict(x[valid]).astype(float))))

    def scores(indices, matrix):
        return dict(rows=len(indices), ridge=metrics(y[indices], matrix[:, 0]),
                    candidate=metrics(y[indices], matrix[:, 1]))

    result = {}
    if not text and slug != "ram":
        predictions(train, np.flatnonzero(~train), final=True)
        return result

    oof = np.full((len(y), 2), np.nan)
    for training, validation in GroupKFold(5).split(indices, groups=groups):
        mask = np.zeros(len(y), dtype=bool)
        mask[indices[training]] = True
        valid, predicted = predictions(mask, indices[validation])
        oof[valid] = predicted
    valid = np.flatnonzero(np.isfinite(oof[:, 0]))
    if text:
        result["factor"] = np.exp(np.quantile(np.abs(np.log(oof[valid, 1] / y[valid])), .8, method="higher"))
    result["validation"] = scores(valid, oof[valid])
    result["test"] = scores(*predictions(train, np.flatnonzero(~train), final=True))
    return result


def ram_model():
    attrs, y, _, train, _ = dataset("ram", source("ram"))
    x, supported, numeric, categorical, _ = encode("ram", attrs, train)
    model = XGBRegressor(**PARAMS).fit(x[train], np.log(y[train]))
    # One real training vector as the reference for grouped Shapley values.
    reference = Counter(map(tuple, x[train])).most_common(1)[0][0]
    study = json.loads((ROOT / "pc-inference-study.json").read_text())["categories"]["ram"]
    asset = export(model, numeric, categorical, x.shape[1])
    asset.update(reference=reference, factor=study["xgb_interval"]["factor"])
    write_json(ASSETS / "ram-xgb-v1.json", asset)
    test = ~train & supported
    values = np.exp(model.predict(x[test]).astype(float))
    np.testing.assert_allclose(metrics(y[test], values)["mae"], study["XGBoost"]["mae"])
    return dict(reference_input=attrs[np.flatnonzero(train & (x == reference).all(axis=1))[0]],
                parity_example=dict(attributes=attrs[np.flatnonzero(test)[0]], expected=values[0]))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--classpath", help="Compiled BenchmarkPcParts and dependencies for active models.")
    args = parser.parse_args()
    results = {slug: evaluate(slug) for slug in (*SOURCES, "hdds")}
    results["ram"].update(ram_model())
    hdd, report = fit("hdds", source("ssds"))
    comparison = compare("hdds", source("ssds"))
    results["hdds"].update(**report, comparison=comparison)
    trained = date.today().isoformat()
    for slug in ("processors", "ssds", "ram", "hdds"):
        results[slug]["trained_on"] = trained
    write_json(ASSETS / "hdds-v1.json", dict(model=hdd, factor=comparison["ridge_factor"]), indent=2)
    write_json(ROOT / "pc-expansion.json", results, indent=2)
    if args.classpath:
        timings = {}
        for slug in results:
            timings[slug] = benchmark(args.classpath, slug, "Active")
            print(slug, timings[slug]["median_of_runs"], flush=True)
        write_json(ROOT / "pc-expansion-latency.json", timings, indent=2)
