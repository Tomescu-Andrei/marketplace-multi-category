"""Assemble the dashboard data from the pinned evaluation reports (stdlib only)."""
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parent


def report(name):
    return json.loads((ROOT / f"{name}.json").read_bytes())


def row(slug, version, algorithm, unit, rows, score, median, p95=None, active=True, importance=None):
    data = dict(slug=slug, version=version, algorithm=algorithm, unit=unit, rows=rows,
                mae=score["mae"], rmse=score["rmse"], r2=score["r2"], medianMae=median["mae"],
                p95Micros=p95, active=active)
    if importance:
        data["importance"] = importance
    return data


def evaluation():
    phones = report("handheld-experiments")
    laptop = report("laptop-experiment")
    # Warm p95 for both services from docs/device-latency.md.
    yield row("handheld", "handheld-v1", "Random Forest", "NORMALIZED", phones["test"],
              phones["held_out"], phones["held_out_median"], 10.0)
    yield row("laptops", "laptop-v1", "Ridge", "SOURCE", laptop["test_rows"],
              laptop["test"], laptop["baseline"], 0.8)
    comparisons = report("pc-parts-comparison")["categories"]
    benchmarks = report("pc-inference-study")["categories"]
    timings = report("pc-expansion-latency")
    baselines = report("pc-parts-experiment")
    new = report("pc-expansion")
    comparisons["hdds"] = new["hdds"]["comparison"]
    baselines["hdds"] = new["hdds"]
    for slug, results in comparisons.items():
        scores = dict(results["test"])
        chosen = "Ridge"
        version = "hdds-v1" if slug == "hdds" else "pc-parts-v1"
        if slug == "ram":
            chosen, version = "XGBoost", "ram-xgb-v1"
        if slug in {"processors", "ssds"}:
            chosen, version = "Ridge + text", f"{slug}-text-v1"
            scores[chosen] = new[slug]["test"]["candidate"]
        for algorithm, score in scores.items():
            active = algorithm == chosen
            java = timings[slug] if active else benchmarks.get(slug, {}).get(algorithm, {}).get("java")
            model = version if active else f"study-{slug}-{algorithm.lower()}"
            data = row(slug, model, algorithm, "USD", results["test_rows"], score,
                       baselines[slug]["baseline"], java["median_of_runs"]["p95_us"] if java else None,
                       active, new[slug]["importance"] if active else None)
            if active and "trained_on" in new[slug]:
                data["trainedOn"] = new[slug]["trained_on"]
            yield data


if __name__ == "__main__":
    dest = ROOT.parent / "backend/src/main/resources/valuation/evaluation.json"
    dest.write_bytes((json.dumps(list(evaluation()), indent=2, allow_nan=False) + "\n").encode())
