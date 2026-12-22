"""Human, JSON and CSV views of one immutable analysis result."""
import csv
import json
from pathlib import Path
from .archive import MAX_BYTES, EvidenceError

SECTIONS = {"summary", "settlement", "resident", "compare", "blockers", "productivity", "planning", "movement_recovery", "reliability"}


def view(report, section, subjects=()):
    if section == "settlement" or section == "compare":
        return [x for x in report["settlements"] if not subjects or x["settlement"] in subjects]
    if section == "resident":
        return dict(residents=[x for x in report["residents"] if not subjects or x["resident"] in subjects],
                    timeline=[x for x in report["timeline"] if not subjects or x["resident"] in subjects])
    if section == "reliability":
        rows = [x for x in report["reliability"] if not subjects or x["settlement"] in subjects or x.get("resident") in subjects]
        return dict(incidents=rows, complete=report["complete"])
    if section in ("blockers", "decision_evidence", "productivity", "planning", "correlations", "movement_recovery", "reliability"):
        return [x for x in report[section] if not subjects or x["settlement"] in subjects]
    return dict(identity=report["identity"], window=report["window"], complete=report["complete"],
                settlements=report["settlements"], productivity=report["productivity"],
                accuracy=report["accuracy"], integrity=report["integrity"], knowledge_limits=report["knowledge_limits"])


def text(value):
    if isinstance(value, dict) and "incidents" in value:
        rows = value["incidents"]
        counts = {}
        for row in rows:
            counts[row["status"]] = counts.get(row["status"], 0) + 1
        return "\n".join([f"Reliability observations (complete source: {value['complete']})",
                          *[f"{status}: {count}" for status, count in sorted(counts.items())],
                          "", "Settlement | Resident | Type | First / last | Status",
                          *[f"{row['settlement']} | {row.get('resident') or '-'} | {row['kind']} | "
                            f"{row['first_tick']:g} / {row['last_tick']:g} | {row['status']}" for row in rows]])
    if not isinstance(value, dict) or "settlements" not in value:
        return json.dumps(value, indent=2, ensure_ascii=False)
    output = ["Labour Observatory v1", f"Window: {value['window']}; complete source: {value['complete']}"]
    for home in value["settlements"]:
        total = home["calendar_ticks"]
        no_work = home["domains"].get("NO_CURRENT_GRANT", 0)
        unknown = home["domains"].get("UNKNOWN", 0)
        output.append(f"{home['settlement']}: {home['residents']} residents, {total:g} person-ticks, "
                      f"no assignment {100*no_work/total:.2f}%, unknown {100*unknown/total:.2f}%, "
                      f"mean economic concurrency {home['average_economic_concurrency']:.2f}")
    output.extend(value.get("knowledge_limits", []))
    return "\n".join(output)


def export(report, path: Path):
    if path.exists():
        raise EvidenceError("report destination exists")
    payload = (json.dumps(report, indent=2, ensure_ascii=False) + "\n").encode()
    if len(payload) > MAX_BYTES:
        raise EvidenceError("report output limit; raw archive retained")
    path.mkdir(parents=True)
    (path / "report.json").write_bytes(payload)
    (path / "summary.txt").write_text(text(view(report, "summary")) + "\n", encoding="utf-8")
    for name in ("residents", "settlements", "timeline", "domain_phases", "blockers", "decision_evidence", "productivity", "planning", "correlations", "movement_recovery", "reliability"):
        rows = report[name]
        if not rows:
            (path / (name + ".csv")).write_text("", encoding="utf-8")
            continue
        columns = sorted({key for row in rows for key in row})
        with (path / (name + ".csv")).open("w", encoding="utf-8", newline="") as stream:
            writer = csv.DictWriter(stream, columns, lineterminator="\n")
            writer.writeheader()
            writer.writerows({k: json.dumps(v, ensure_ascii=False) if isinstance(v, (dict, list)) else v
                              for k, v in row.items()} for row in rows)
