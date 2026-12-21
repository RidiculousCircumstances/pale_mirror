"""Compute observed daily meal gaps and endpoint satiety changes for one branch."""
import argparse
import csv
import json
from pathlib import Path
import sys


def category(satiety):
    return 0 if satiety == 0 else 1 if satiety <= 1000 else 2


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("directory", type=Path)
    parser.add_argument("branch")
    parser.add_argument("days", type=int)
    args = parser.parse_args()
    assert args.days >= 1
    censuses = []
    for day in range(args.days + 1):
        rows = [json.loads(line) for line in (args.directory / f"{args.branch}{day}.jsonl").read_text().splitlines()]
        residents = {row["id"]: row for row in rows}
        assert len(rows) == len(residents) == 330
        censuses.append(residents)
    initial = censuses[0]
    assert all(set(census) == set(initial) for census in censuses)
    assert all(row["owner"] == initial[key]["owner"] and row["life"] == initial[key]["life"] == "ALIVE"
               and row["nutritionMetabolismPermille"] == initial[key]["nutritionMetabolismPermille"]
               for census in censuses for key, row in census.items())
    out = csv.writer(sys.stdout, lineterminator="\n")
    out.writerow(["town", "persons", "days", "people_without_any_meal", "max_consecutive_daily_gaps",
                  "person_days_without_meal", "transitions_0_0", "transitions_0_low", "transitions_0_fed",
                  "transitions_low_0", "transitions_low_low", "transitions_low_fed",
                  "transitions_fed_0", "transitions_fed_low", "transitions_fed_fed"])
    for home in ["all"] + sorted({row["owner"] for row in initial.values()}, key=lambda h: int(h.split(":")[-1])):
        people = [key for key, row in initial.items() if home in ("all", row["owner"])]
        all_gaps = max_gap = person_days = 0
        transitions = [0] * 9
        for key in people:
            long_gap = gap = 0
            eaten = False
            for before, after in zip(censuses, censuses[1:]):
                meals = after[key]["mealsConsumed"] - before[key]["mealsConsumed"]
                assert meals >= 0
                eaten |= meals > 0
                gap = 0 if meals else gap + 1
                long_gap = max(gap, long_gap)
                person_days += meals == 0
                current = category(before[key]["nutritionCurrentSatiety"])
                next_category = category(after[key]["nutritionCurrentSatiety"])
                transitions[current * 3 + next_category] += 1
            all_gaps += not eaten
            max_gap = max(max_gap, long_gap)
        out.writerow([home, len(people), args.days, all_gaps, max_gap, person_days, *transitions])


if __name__ == "__main__":
    main()
