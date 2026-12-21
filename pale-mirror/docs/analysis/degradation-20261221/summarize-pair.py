"""Summarize matching daily output, population need and endpoint census."""
import argparse
import collections
import csv
from pathlib import Path
import sys


def load(path, version, days):
    by_town = collections.defaultdict(list)
    for row in csv.DictReader(path.open()):
        if row["version"] == version and int(row["day"]) <= days:
            by_town[row["town"]].append(row)
    assert len(by_town) == 13 and all(len(rows) == days for rows in by_town.values())
    return by_town


def summarize(rows):
    rows = sorted(rows, key=lambda row: int(row["day"]))
    sums = [sum(int(row[key]) for row in rows) for key in ("wheat", "baked", "eaten", "newHoes")]
    need = sum(float(row["need"]) for row in rows)
    wear = [int(rows[0]["wearStart"]), int(rows[-1]["wearEnd"])]
    endpoint = [int(rows[-1][key]) for key in ("zero", "low", "fed")]
    return sums + [round(need, 3), round(100 * sums[2] / need, 2)] + wear + endpoint


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("base", type=Path)
    parser.add_argument("base_version")
    parser.add_argument("candidate", type=Path)
    parser.add_argument("candidate_version")
    parser.add_argument("days", type=int)
    args = parser.parse_args()
    base = load(args.base, args.base_version, args.days)
    candidate = load(args.candidate, args.candidate_version, args.days)
    fields = ["wheat", "baked", "eaten", "new_hoes", "need", "need_pct", "wear_start", "wear_end", "zero", "low", "fed"]
    out = csv.writer(sys.stdout, lineterminator="\n")
    out.writerow(["town", "days"] + [f"{field}_{version}" for version in (args.base_version, args.candidate_version) for field in fields] + ["delta_" + field for field in fields])
    for town in ["all"] + [f"settlement:{i}" for i in range(1, 13)]:
        before, after = summarize(base[town]), summarize(candidate[town])
        assert before[4] == after[4], "different metabolic requirement"
        out.writerow([town, args.days] + before + after + [round(b - a, 3) for a, b in zip(before, after)])


if __name__ == "__main__":
    main()
