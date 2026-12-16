"""Read retained observation only; write small derived evidence beside this script."""
import csv
import gzip
import json
import sys
from pathlib import Path

RAW = Path(sys.argv[1])
OUT = Path(__file__).resolve().parent
WORLD = "0203ae44-2db0-4025-bb6e-ed3ca6dfe92a"


def unique(name, key):
    rows = {}
    with gzip.open(RAW / name, "rt") as stream:
        for line in stream:
            row = json.loads(line)
            assert row["world"] == WORLD
            rows.setdefault(row[key], row)
    return sorted(rows.values(), key=lambda row: (row["tick"], str(row[key])))


def write_csv(name, rows):
    with (OUT / name).open("w") as stream:
        writer = csv.DictWriter(stream, fieldnames=list(rows[0]), lineterminator="\n")
        writer.writeheader()
        writer.writerows(rows)


samples = unique("samples.jsonl.gz", "revision")
flows = unique("flows.jsonl.gz", "id")
rows = []
for sample in samples:
    if sample["tick"] < 59000:
        continue
    body = json.loads(sample["body"])
    for town in ["settlement:10", "settlement:8", "settlement:7"]:
        settlement = next(row for row in body["settlements"] if row["id"] == town)
        stocks = {row["item"]: row for row in body["stocks"] if row["town"] == town}
        jobs = [row for row in body["jobs"] if row["town"] == town and row["kind"] == "PRODUCTION"]
        rows.append(dict(tick=sample["tick"], town=town, settlementAsOfTick=settlement["asOfTick"],
                         plan=settlement["productionPlanSequence"],
                         wheatTotal=stocks.get("minecraft:wheat", {}).get("total", 0),
                         wheatFreeWarehouse=stocks.get("minecraft:wheat", {}).get("unclaimedWarehouse", 0),
                         planksFreeWarehouse=stocks.get("minecraft:oak_planks", {}).get("unclaimedWarehouse", 0),
                         breadTotal=stocks.get("minecraft:bread", {}).get("total", 0),
                         jobs=json.dumps(jobs, ensure_ascii=False)))
write_csv("timeline.csv", rows)
cuts = []
for day in ["day-2", "day-3"]:
    for line in (RAW / "cuts" / day / "economic.jsonl").read_text().splitlines():
        row = json.loads(line)
        if row["town"] not in ["settlement:10", "settlement:8", "settlement:7"]:
            continue
        diagnostic = row["diagnostic"]
        keys = ["worldTick", "productionPlanSequence", "productionPreparation", "acceptedExecution",
                "sourceRequests", "productionRequests", "productionWorkplaces", "stockExecution"]
        cuts.append(dict(day=day, town=row["town"], kind=row["kind"],
                         diagnostic={key: diagnostic[key] for key in keys if key in diagnostic}))
(OUT / "economic-cuts.json").write_text(json.dumps(cuts, ensure_ascii=False, indent=2) + "\n")
outputs = [row for row in flows if row["town"] == "settlement:10" and row["item"] == "minecraft:bread"]
(OUT / "bread-flows.json").write_text(json.dumps(outputs, indent=2) + "\n")
iron_trace = []
for line in next((RAW / "traces/settlement-8-final").glob("*.events.jsonl")).open():
    if "structure-8-workshop-bakery-east-70" in line:
        event = json.loads(line)
        if event["tick"] >= 0 and event["component"] in ["station-operation", "production-continuation", "resource"]:
            assert event["settlement"] == "settlement:8"
            iron_trace.append(event)
(OUT / "ironmeadow-transition.json").write_text(json.dumps(iron_trace, indent=2) + "\n")
moss = [row for row in rows if row["town"] == "settlement:10" and row["tick"] >= 62090]
assert max(row["tick"] for row in moss) == 83480
assert {row["plan"] for row in moss} == {278}
assert min(row["wheatFreeWarehouse"] for row in moss) == 24
assert {row["planksFreeWarehouse"] for row in moss} == {40}
assert max(row["tick"] for row in outputs if row["category"] == "PRODUCTION_OUTPUT") == 62041
assert sum(row["quantity"] for row in outputs if row["category"] == "PRODUCTION_OUTPUT") == 3
assert all(not json.loads(row["jobs"]) for row in moss if row["tick"] >= 62201)
summary = dict(uniqueSnapshots=len(samples), uniqueFlows=len(flows),
               mossPostOutputSamples=len(moss), fullWindowSamples=sum(row["tick"] <= 80021 for row in moss),
               partialTailSamples=sum(row["tick"] > 80021 for row in moss),
               maxPostOutputGap=max(b["tick"] - a["tick"] for a, b in zip(moss, moss[1:])),
               lastSample=moss[-1], breadFlows=outputs)
(OUT / "checks.json").write_text(json.dumps(summary, indent=2) + "\n")
print(json.dumps({key: value for key, value in summary.items() if key not in ["breadFlows", "lastSample"]}))
