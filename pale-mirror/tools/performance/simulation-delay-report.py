#!/usr/bin/env python3
"""One read-only JFR -> causal graph, exclusive wall report and local timeline entry point."""
import argparse
import hashlib
from itertools import chain
import json
import os
from pathlib import Path
import subprocess
from simulation_delay.model import Trace
from simulation_delay.report import build,perfetto
from simulation_delay.storage import METADATA_RESERVE_BYTES, REPORT_BYTES, writable_bytes


def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("recording",type=Path)
    parser.add_argument("--output",type=Path,required=True)
    parser.add_argument("--java",default=str(Path(os.environ["JAVA_HOME"])/"bin/java") if "JAVA_HOME" in os.environ else "java")
    parser.add_argument("--normalized",action="store_true",help="consume normalized fixture/receipt instead of JFR")
    parser.add_argument("--max-output-mib", type=int, default=REPORT_BYTES >> 20,
                        help="combined output budget in MiB, at most 512")
    parser.add_argument("--summary-only", action="store_true",
                        help="retain the status summary without normalized data or timelines")
    args=parser.parse_args()
    if not 1 <= args.max_output_mib <= REPORT_BYTES >> 20:
        parser.error("output budget must be between 1 and 512 MiB")
    if args.output.exists() and any(args.output.iterdir()):
        parser.error("output must be empty/new; preserve earlier evidence and avoid stale success artifacts")
    args.output.mkdir(parents=True,exist_ok=True)
    limit = args.max_output_mib << 20
    # A small reserved receipt records explicit failure even when the export is too large.
    receipt_budget = min(METADATA_RESERVE_BYTES, limit // 8)
    if writable_bytes(args.output) < limit:
        parser.error("the report budget would reduce filesystem headroom below 64 GiB")
    status = args.output / "status.json"
    with status.open("x") as receipt:
        receipt.write('{"status":"building"}\n')
    generated = []

    def room():
        used = sum(path.stat().st_size for path in generated if path.exists())
        return min(limit - used, writable_bytes(args.output)) - receipt_budget

    def write(name, parts):
        available = room()
        path = args.output / name
        with path.open("xb") as out:
            generated.append(path)
            for part in parts:
                encoded = part.encode("utf-8")
                available -= len(encoded)
                if available < 0:
                    raise ValueError("combined report budget exceeded; shorten capture or request summary-only")
                out.write(encoded)

    encoder = json.JSONEncoder(ensure_ascii=True, separators=(",", ":"))
    try:
        source=args.recording
        if not args.normalized:
            source=args.output/"trace.ndjson"
            budget = room()
            generated.append(source)
            subprocess.run([args.java,str(Path(__file__).with_name("SimulationTraceExport.java")),str(args.recording),str(source),str(budget)],check=True)
        if source.stat().st_size > REPORT_BYTES:
            raise ValueError("normalized trace exceeds 512 MiB; no partial success")
        with source.open() as f: trace=Trace(json.loads(line) for line in f if line.strip())
        result=build(trace)
        with args.recording.open("rb") as f: digest=hashlib.file_digest(f,"sha256").hexdigest()
        result["input"]={"path":str(args.recording.resolve()),"sha256":digest}
        base=Path(__file__).parent
        sources=[base/"simulation-delay-report.py",base/"SimulationTraceExport.java",*sorted((base/"simulation_delay").glob("*.py")),base/"simulation_delay/timeline.html"]
        result["analyzer"]={"schema":2,"sourceSha256":{str(p.relative_to(base)):hashlib.sha256(p.read_bytes()).hexdigest() for p in sources}}
        capture=args.recording.parent/"capture.json"
        if capture.exists():
            evidence=json.loads(capture.read_text())
            if evidence.get("recordingSha256")==digest:result["capture"]=evidence
        if args.summary_only:
            if not args.normalized:
                source.unlink()
                generated.remove(source)
        else:
            write("report.json", encoder.iterencode(result))
            write("timeline.perfetto.json", encoder.iterencode(perfetto(result)))
            template = (base / "simulation_delay/timeline.html").read_text()
            head, tail = template.split("/*TRACE_DATA*/null", 1)
            write("timeline.html", chain((head,), (part.replace("<", "\\u003c") for part in encoder.iterencode(result)), (tail,)))
        summary={"status":"reported","quality":result["quality"],"worlds":[{k:v for k,v in w.items() if k!="partition"} for w in result["worlds"]]}
        receipt = json.dumps(summary, indent=2) + "\n"
        if len(receipt.encode("utf-8")) > receipt_budget:
            raise ValueError("receipt exceeds report budget")
        status.write_text(receipt)
        display={**summary,"worlds":[{**{k:v for k,v in w.items() if k!="blockingTasksNs"},
                    "topBlockingTasksNs":dict(sorted(w.get("blockingTasksNs",{}).items(),key=lambda e:-e[1])[:10])} for w in summary["worlds"]]}
        print(json.dumps(display,indent=2))
        if not args.summary_only:
            print("Timeline:",args.output/"timeline.html")
    except Exception as error:
        for path in generated:
            path.unlink(missing_ok=True)
        status.write_text(json.dumps({"status":"failed","error":str(error)[:2048]})+"\n")
        raise

if __name__=="__main__":main()
