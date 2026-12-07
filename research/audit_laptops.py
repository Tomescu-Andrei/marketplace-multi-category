"""Usage: python research/audit_laptops.py path/to/laptops.csv"""
import argparse
import csv
import hashlib
import io
import json
import math
from collections import Counter
from pathlib import Path
from statistics import median

FEATURES = ("Brand", "Model", "CPU", "RAM", "Storage", "Storage type", "GPU", "Screen", "Touch")


def audit(path):
    data = path.read_bytes()
    reader = csv.DictReader(io.StringIO(data.decode("utf-8-sig"), newline=""))
    required = {*FEATURES, "Final Price", "Status"}
    missing = required.difference(reader.fieldnames or [])
    if missing:
        raise ValueError(f"Missing columns: {sorted(missing)}")
    statuses, configurations, blanks = Counter(), Counter(), Counter()
    prices = []
    rejected = 0
    for row in reader:
        status = row["Status"].strip().casefold()
        statuses[status] += 1
        if status != "refurbished":
            continue
        try:
            price = float(row["Final Price"])
        except (ValueError, TypeError):
            price = math.nan
        if not math.isfinite(price) or price <= 0:
            rejected += 1
            continue
        prices.append(price)
        key = tuple(row[f].strip().casefold() for f in FEATURES)
        configurations[key] += 1
        blanks.update(f for f, value in zip(FEATURES, key) if not value)
    return dict(sha256=hashlib.sha256(data).hexdigest(), status_counts=dict(statuses),
                refurbished_valid_rows=len(prices), invalid_refurbished_prices=rejected,
                unique_configurations=len(configurations), missing_features=dict(blanks),
                median_listed_price=median(prices) if prices else None)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("csv", type=Path)
    print(json.dumps(audit(parser.parse_args().csv), indent=2))
