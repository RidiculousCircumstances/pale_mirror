"""Read the retained journals. Require adjacent revisions for a start and observed paid progress."""
import glob
import json
import sys

last = {}
started = {}
finished = {}
for path in sorted(glob.glob(sys.argv[1] + "/after-179*/production-station-decoded.jsonl")):
    with open(path) as stream:
        for line in stream:
            if "bakery" not in line:
                continue
            entry = json.loads(line)
            machine = entry["value"]["machine"]
            name = machine["stationId"]["value"]
            seq = entry["seq"]
            operation = machine["operation"]
            prior = last.get(name)
            last[name] = (seq, bool(operation))
            if not operation or operation["recipeId"]["value"] != "pale_mirror:bread":
                continue
            key = operation["id"]["value"]["value"]
            # Conservative margin for timestamp approximation around the two boundaries.
            tick = 2667200 + round((float(entry["time"]) - 1797833544.107) * 20)
            if prior == (seq-1, False) and 2676500 < tick < 2687500:
                started[key] = tick
            progress = operation["progress"]
            if key in started and progress and operation["transformed"] and 2676000 <= progress["evaluatedAtTick"] < 2688000:
                finished[key] = (started[key], progress["evaluatedAtTick"], operation["outputQuantity"])
print(len(finished), sum(record[2] for record in finished.values()))
for key in sorted(finished):
    print(key, *finished[key])
