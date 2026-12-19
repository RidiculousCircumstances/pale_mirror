"""Small versioned evidence archive; no connection to a running world."""
from __future__ import annotations
import hashlib
import json
import math
from pathlib import Path

SCHEMA = 1
MAX_EVENTS = 100_000
MAX_BYTES = 64 * 1024 * 1024
MAX_LINE = 65_536

class EvidenceError(ValueError):
    pass


def read_json(path: Path):
    if path.stat().st_size > 4*1024*1024:
        raise EvidenceError("metadata exceeds4MiB")
    return json.loads(path.read_text(encoding="utf-8"))


def lines(path: Path, max_bytes=MAX_BYTES, max_events=MAX_EVENTS, max_line=MAX_LINE):
    size = 0
    with path.open("rb") as source:
        for number in range(1, max_events + 2):
            line = source.readline(max_line + 1)
            if not line:
                return
            size += len(line)
            if number > max_events or size > max_bytes or len(line) > max_line:
                raise EvidenceError("evidence read limit reached; raw input retained, analysis incomplete")
            if line.strip():
                yield json.loads(line)


def validate_manifest(manifest):
    if manifest.get("schema") != SCHEMA:
        raise EvidenceError("unsupported Labour Observatory schema")
    identity = manifest.get("identity", {})
    if any(not identity.get(key) for key in ("world", "incarnation", "process", "capture")):
        raise EvidenceError("world, incarnation, process and capture identity are required")
    window = manifest.get("window", {})
    if not (isinstance(window.get("start"), (int, float)) and isinstance(window.get("end"), (int, float)) and math.isfinite(window["start"]) and math.isfinite(window["end"]) and window["end"] > window["start"]):
        raise EvidenceError("a positive game-tick window is required")
    members = manifest.get("members", [])
    if not members or len(members) > 8192 or len({x["resident"] for x in members}) != len(members):
        raise EvidenceError("a bounded, unique resident roster is required")
    for member in members:
        schedule = member.get("schedule")
        if schedule is None:
            continue
        day = schedule["day_ticks"]
        last = 0
        for lo, hi in schedule["work"]:
            if not (day > 0 and last <= lo < hi <= day):
                raise EvidenceError("invalid or overlapping schedule")
            last = hi
    return manifest


def load(path: Path):
    manifest = validate_manifest(read_json(path / "manifest.json"))
    source = path / "events.jsonl"
    if source.stat().st_size > MAX_BYTES:
        raise EvidenceError("archive exceeds64MiB; raw evidence retained")
    digest = hashlib.sha256()
    with source.open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(block)
    expected = manifest.get("events_sha256")
    if expected and expected != digest.hexdigest():
        raise EvidenceError("events checksum differs from the saved capture")
    unique = {}
    issues = list(manifest.get("issues", []))
    duplicates = 0
    capture = manifest["identity"]["capture"]
    for event in lines(source):
        if event.get("capture", capture) != capture:
            raise EvidenceError("unrelated captures cannot share one time denominator")
        if event.get("process", manifest["identity"]["process"]) != manifest["identity"]["process"]:
            raise EvidenceError("mixed process/rollback branches")
        if not isinstance(event.get("tick"), (int, float)) or not math.isfinite(event["tick"]) or not event.get("id"):
            raise EvidenceError("event identity and game tick are required")
        if "quantity" in event and (not isinstance(event["quantity"], (int, float)) or not math.isfinite(event["quantity"]) or event["quantity"] < 0):
            raise EvidenceError("invalid observed quantity")
        previous = unique.get(event["id"])
        if previous is not None:
            if previous == event:
                duplicates += 1
                continue
            raise EvidenceError("conflicting duplicate event: " + event["id"])
        unique[event["id"]] = event
    events = sorted(unique.values(), key=lambda e: (e["tick"], e.get("sequence", 0), e["id"]))
    known = {m["resident"] for m in manifest["members"]}
    if any(e["kind"] in ("authority", "phase", "availability") and e.get("resident") and e["resident"] not in known for e in events):
        issues.append("events outside the declared roster; excluded from the denominator")
    return manifest, events, {"duplicate_events": duplicates, "issues": issues,
                              "events_sha256": digest.hexdigest()}


def save(path: Path, manifest, events):
    if path.exists():
        raise EvidenceError("output already exists; retained evidence will not be overwritten")
    validate_manifest(manifest)
    path.mkdir(parents=True)
    digest = hashlib.sha256()
    count = size = 0
    try:
        with (path / "events.jsonl").open("wb") as output:
            for event in events:
                line = (json.dumps(event, sort_keys=True, separators=(",", ":")) + "\n").encode()
                if count + 1 > MAX_EVENTS or size + len(line) > MAX_BYTES or len(line) > MAX_LINE:
                    manifest.setdefault("issues", []).append("archive write limit")
                    manifest["complete"] = False
                    manifest["intervals_unknown"] = True
                    break
                output.write(line)
                count += 1
                size += len(line)
                digest.update(line)
    except Exception:
        manifest["complete"] = False
        manifest.setdefault("issues", []).append("capture/import interrupted")
        raise
    finally:
        manifest["events_sha256"] = digest.hexdigest()
        manifest["retained_events"] = min(count, MAX_EVENTS)
        (path / "manifest.json").write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    return path
