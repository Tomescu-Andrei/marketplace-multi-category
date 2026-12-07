"""Audit an original Kaggle CSV or its downloaded ZIP: py audit_handheld.py FILE"""

import argparse
import csv
import hashlib
import io
import json
import math
import statistics
import zipfile
from pathlib import Path


def read_csv_bytes(path):
    if not zipfile.is_zipfile(path):
        return path.read_bytes()
    with zipfile.ZipFile(path) as archive:
        files = [name for name in archive.namelist() if name.lower().endswith(".csv")]
        if len(files) != 1:
            raise ValueError(f"Expected one CSV in archive, found {files}")
        return archive.read(files[0])


def audit(data):
    reader = csv.reader(io.StringIO(data.decode("utf-8-sig"), newline=""))
    fields = next(reader, [])
    target = "normalized_used_price"
    if target not in fields or len(fields) != len(set(fields)):
        raise ValueError(f"Unexpected CSV header: {fields}")
    rows = []
    for row in reader:
        if len(row) != len(fields):
            raise ValueError(f"Wrong column count at line {reader.line_num}")
        rows.append(tuple(value.strip() for value in row))
    columns = {}
    for index, field in enumerate(fields):
        values = [row[index] for row in rows if row[index].lower() not in {"", "na", "nan", "null", "n/a"}]
        numbers = []
        for value in values:
            try:
                number = float(value)
            except ValueError:
                continue
            if math.isfinite(number):
                numbers.append(number)
        columns[field] = {
            "missing": len(rows) - len(values),
            "distinct": len(set(values)),
            "finite_numeric": len(numbers),
            "other_nonempty": len(values) - len(numbers),
        }
        if numbers and (field == target or len(numbers) == len(values)):
            columns[field].update(min=min(numbers), median=statistics.median(numbers), max=max(numbers))
    return {
        "csv_sha256": hashlib.sha256(data).hexdigest(),
        "rows": len(rows),
        "duplicate_rows_after_trimming": len(rows) - len(set(rows)),
        "columns": columns,
    }


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("file", type=Path)
    args = parser.parse_args()
    print(json.dumps(audit(read_csv_bytes(args.file)), indent=2))
