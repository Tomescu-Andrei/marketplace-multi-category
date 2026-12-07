"""Fit the stage 4 winner, export its preprocessing and trees, and produce parity cases."""
import json
from pathlib import Path

import numpy as np

from compare_handheld import ROOT, TARGET, forest, matrix, metrics, read


def export():
    experiment = json.loads((ROOT / "handheld-experiments.json").read_text())
    model, reference, depth = experiment["winner"]
    if model != "forest":
        raise ValueError("This exporter expects the selected regression forest.")
    train, test = read("train"), read("test")
    special = [dict(test[0], device_brand="unseen", os="unseen", ram="", weight=""),
               dict(test[0], normalized_new_price="", days_used="0", battery="0")]
    cases = test + special
    schema, nodes = {}, []
    x, valid = matrix(train, cases, reference, schema)
    predictions = forest(x, np.array([float(r[TARGET]) for r in train]), valid, depth, nodes=nodes)
    scores = metrics(np.array([float(r[TARGET]) for r in test]), predictions[:len(test)])
    if any(abs(v - experiment["held_out"][k]) > 1e-12 for k, v in scores.items()):
        raise ValueError("Rebuilt forest does not reproduce the selected model metrics.")
    params = [("num", name, float(median), float(mean), float(scale))
              for name, median, mean, scale in schema["numeric"]]
    params.extend(("eq", name, value) for name, values in schema["vocab"].items() for value in values)
    records = [("handheld-forest-v1", TARGET), ("features", len(params)), *params,
               ("trees", 64), *nodes]
    path = ROOT.parent / "backend/src/main/resources/valuation/handheld-v1.tsv"
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(("".join("\t".join(map(str, r)) + "\n" for r in records)).encode())
    keys = [k for k in train[0] if k != TARGET]
    with (ROOT / "prepared/parity.tsv").open("w", encoding="utf-8", newline="") as stream:
        stream.write("\t".join(keys + ["expected"]) + "\n")
        for row, expected in zip(cases, predictions):
            stream.write("\t".join([row[k] for k in keys] + [str(float(expected))]) + "\n")


if __name__ == "__main__":
    export()
