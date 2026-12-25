from __future__ import annotations
import argparse
import json
from pathlib import Path
import sys
from .archive import EvidenceError
from .analysis import analyze
from .report import SECTIONS, view, text, export


def parser():
    root = argparse.ArgumentParser(description="On-demand Labour Observatory: bounded captures and offline evidence reports.")
    commands = root.add_subparsers(dest="command", required=True)
    capture = commands.add_parser("capture")
    actions = capture.add_subparsers(dest="action", required=True)
    start = actions.add_parser("start")
    start.add_argument("--runtime", type=Path, required=True)
    start.add_argument("--out", type=Path, required=True)
    start.add_argument("--settlement", default="all")
    start.add_argument("--seconds", type=int, default=300)
    start.add_argument("--mib", type=int, default=64)
    start.add_argument("--events", type=int, default=90000)
    start.add_argument("--subjects", type=int, default=512)
    start.add_argument("--choice", action="store_true", help="capture one eligible LOCAL_RENEWAL full input and owner outcome")
    for name in ("status", "stop"):
        action = actions.add_parser(name)
        action.add_argument("capture", type=Path)
    imports = commands.add_parser("import")
    kinds = imports.add_subparsers(dest="kind", required=True)
    legacy = kinds.add_parser("legacy")
    legacy.add_argument("--baseline", type=Path, required=True)
    legacy.add_argument("--delta", type=Path, required=True)
    legacy.add_argument("--out", type=Path, required=True)
    legacy.add_argument("--pack-root", type=Path)
    legacy.add_argument("--schedule", help="Retained global schedule as DAY:WORK; omitted means unknown")
    trace = kinds.add_parser("trace")
    trace.add_argument("--events", type=Path, required=True)
    trace.add_argument("--out", type=Path, required=True)
    for name in ("report", *sorted(SECTIONS)):
        command = commands.add_parser(name)
        command.add_argument("archive", type=Path)
        command.add_argument("subjects", nargs="*")
        command.add_argument("--json", action="store_true")
        command.add_argument("--out", type=Path)
    return root


def main(argv=None):
    args = parser().parse_args(argv)
    try:
        if args.command == "capture":
            from .native import Capture
            if args.action == "start":
                result = Capture.start(args.runtime, args.out, args.settlement, args.seconds, args.mib, args.events, args.subjects, choice=args.choice)
            else:
                capture = Capture(args.capture)
                result = capture.stop() if args.action == "stop" else capture.status()
            print(json.dumps(result, indent=2))
        elif args.command == "import":
            if args.kind == "legacy":
                from .legacy import import_legacy
                schedule = None
                if args.schedule:
                    day, work = map(int, args.schedule.split(":"))
                    if not 0 < work < day:
                        raise EvidenceError("schedule requires 0 < WORK < DAY")
                    schedule = dict(day_ticks=day, work=[[0, work]])
                output = import_legacy(args.baseline, args.delta, args.out, args.pack_root, schedule)
            else:
                from .trace import import_trace
                output = import_trace(args.events, args.out)
            print(output)
        else:
            report = analyze(args.archive)
            if args.out:
                export(report, args.out)
            selected = view(report, "summary" if args.command == "report" else args.command, args.subjects)
            print(json.dumps(selected, indent=2) if args.json else text(selected))
        return 0
    except (EvidenceError, OSError, ValueError, KeyError, MemoryError) as error:
        print("Labour Observatory: " + str(error), file=sys.stderr)
        return 2

if __name__ == "__main__":
    raise SystemExit(main())
