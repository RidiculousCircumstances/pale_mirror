"""Compatibility import for retained snapshot/tail + RCON evidence, not report tables."""
from __future__ import annotations
import bisect
import datetime
import json
from pathlib import Path
import subprocess
import tempfile
from .archive import EvidenceError, lines, read_json, save


def import_legacy(baseline, delta, output, pack_root, schedule=None):
    metadata = read_json(delta / "premise.json")
    source_root = Path(__file__).resolve().parents[3]
    (source_root / "build").mkdir(exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="labour-import-", dir=source_root / "build") as temporary:
        raw = Path(temporary) / "owners.jsonl"
        command = [str(source_root / "gradlew"), "--no-daemon", "--max-workers=1",
                   ":pale-mirror-neoforge:labourLegacyImport",
                   "-PlabourBaseline=" + str(baseline.resolve()), "-PlabourDelta=" + str(delta.resolve()),
                   "-PlabourIncarnation=" + metadata["world"], "-PlabourOutput=" + str(raw)]
        if pack_root:
            command.append("-PfrontierV3GrayboxDisabledModsCatalog=" + str(pack_root.resolve() / "config/graybox-disabled-mods.txt"))
        result = subprocess.run(command, cwd=source_root, capture_output=True, text=True, timeout=600)
        if result.returncode:
            raise EvidenceError("production-codec import failed (no world was opened):\n" + (result.stdout + result.stderr)[-5000:])
        samples = list(lines(delta / "samples.jsonl", max_bytes=64*1024*1024, max_line=2*1024*1024))
        anchors = sorted({(s["at"] / 1000, s["tick"]) for s in samples})
        if len(anchors) < 2:
            raise EvidenceError("wall-to-game calibration requires at least two original samples")
        times = [a[0] for a in anchors]
        def calibrated(at):
            when = datetime.datetime.fromisoformat(at.replace(" ", "T")).timestamp()
            index = max(0, min(len(anchors)-2, bisect.bisect_right(times, when)-1))
            a, b = anchors[index:index+2]
            return a[1] + (when-a[0])*(b[1]-a[1])/(b[0]-a[0])
        owners = list(lines(raw))
        members = [e for e in owners if e["kind"] == "member"]
        worlds = {e["world"] for e in members}
        if len(worlds) != 1:
            raise EvidenceError("mixed canonical worlds")
        capture = "legacy:" + metadata["process"]
        manifest = dict(schema=1, identity=dict(world=worlds.pop(), incarnation=metadata["world"],
                        process=metadata["process"], capture=capture, version=metadata.get("source", "unknown")),
                        window=dict(start=metadata["workWindow"][0], end=metadata["workWindow"][1]),
                        members=[dict(resident=m["resident"], settlement=m["settlement"], schedule=schedule) for m in members],
                        complete=True, accuracy=dict(authority="durable transitions; timestamp interpolated to game ticks",
                        phases="nearest original actor samples; terminal edge unknown", availability="not retained in old capture",
                        results="production codecs from original field + stock journal; no prepared result tables",
                        sample_ticks_max=None), issues=[])
        events = []
        for event in owners:
            if event["kind"] == "member":
                continue
            if "tick" not in event:
                event["tick"] = anchors[0][1] if event.get("baseline") else calibrated(event.pop("at"))
            events.append(event)
        by_person = {}
        for sample in samples:
            for actor in sample["actors"]:
                by_person.setdefault(actor["id"], {})[actor["worldTick"]] = actor
        names = {}
        gaps = []
        for actor, observations in by_person.items():
            observations = sorted(observations.items())
            for index, (tick, value) in enumerate(observations):
                names[actor] = value.get("name", actor)
                if index:
                    a = observations[index-1][0]
                    if a < manifest["window"]["end"] and tick > manifest["window"]["start"]:
                        gaps.append(tick-a)
                begin = tick if index == 0 else (observations[index-1][0] + tick)/2
                end = tick if index+1 == len(observations) else (tick+observations[index+1][0])/2
                active = [(domain, value.get(field)) for domain, field in
                          [("FIELD_HARVEST", "farmerPhase"), ("PRODUCTION", "productionPhase"),
                           ("FORESTRY", "foresterPhase"), ("EXTRACTION", "minerPhase"), ("MEAL", "mealPhase")]
                          if value.get(field) not in (None, "NONE")]
                phase = active[0][1] if len(active) == 1 else "MULTIPLE_COMPONENTS" if active else "UNOBSERVED"
                events.append(dict(id=f"sample:{actor}:{tick}", kind="phase", resident=actor, settlement=value["owner"],
                                   tick=begin, valid_until=end, state=phase, source="SAMPLED_COMPONENT_PHASE"))
        for member in manifest["members"]:
            member["name"] = names.get(member["resident"], member["resident"])
        manifest["accuracy"]["sample_ticks_max"] = max(gaps, default=None)
        return save(output, manifest, events)
