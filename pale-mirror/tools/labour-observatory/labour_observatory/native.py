"""Explicit operator capture controls using the existing RCON adapter. No daemon or PG polling."""
from __future__ import annotations
import hashlib
import json
from pathlib import Path
import re
import shutil
import subprocess
import time
from .archive import EvidenceError, MAX_BYTES, read_json
from .trace import import_trace


class NativeClient:
    def __init__(self, runtime):
        self.runtime = Path(runtime).resolve()
        self.adapter = Path(__file__).resolve().parents[2] / "frontier-v3-test-pilot/src/live-server-rcon.mjs"

    def command(self, command):
        result = subprocess.run(["node", str(self.adapter), str(self.runtime/"server.properties"),
                                 "pale_mirror v3 activity_trace " + command], capture_output=True, text=True, timeout=25)
        if result.returncode:
            raise EvidenceError("native diagnostic unavailable: " + result.stderr.strip())
        return result.stdout

    @staticmethod
    def parse(reply):
        values = [json.loads(line.split("PM_LABOUR_CAPTURE ",1)[1]) for line in reply.splitlines() if "PM_LABOUR_CAPTURE " in line]
        if len({json.dumps(v, sort_keys=True) for v in values}) != 1:
            raise EvidenceError("missing/ambiguous Labour Observatory control response; no command was retried")
        return values[0]

    def info(self):
        return self.parse(self.command("info"))


class Capture:
    def __init__(self, path, client=None):
        self.path = Path(path)
        self.control = read_json(self.path/"capture.json")
        self.client = client or NativeClient(self.control["runtime"])

    @classmethod
    def start(cls, runtime, output, settlement, seconds, mib, events, subjects, client=None, choice=False):
        if not (1 <= seconds <= 3600 and 1 <= mib <= 64 and 2 <= events <= 90000 and 1 <= subjects <= 8192):
            raise EvidenceError("invalid finite capture limits")
        selected = "pale_mirror:all_settlements" if settlement == "all" else settlement
        if not re.fullmatch(r"[a-z0-9_.-]+:[a-z0-9_/.-]+", selected):
            raise EvidenceError("invalid settlement identity")
        if choice and settlement == "all":
            raise EvidenceError("choice capture requires one exact settlement")
        output = Path(output)
        if output.exists():
            raise EvidenceError("capture destination already exists")
        client = client or NativeClient(runtime)
        prior = client.info()
        if prior.get("state") != "NONE" and not prior.get("state","").startswith(("SAVED", "FAILED")):
            raise EvidenceError("another trace/export is active; it will not be replaced")
        output.mkdir(parents=True)
        control = dict(runtime=str(Path(runtime).resolve()), requested_seconds=seconds, selector=selected,
                       state="START_UNCONFIRMED", created_at=time.time())
        (output/"capture.json").write_text(json.dumps(control, indent=2)+"\n")
        mode = "bounded_choice" if choice else "bounded"
        info = client.parse(client.command(f"{mode} {selected} {seconds} {mib} {events} {subjects}"))
        if info.get("state") == "REJECTED":
            control.update(info)
            (output/"capture.json").write_text(json.dumps(control,indent=2)+"\n")
            raise EvidenceError(info["reason"])
        control.update(controller=info["controller"], incarnation=info["incarnation"], world=info["world"], state=info["state"])
        jar = Path(runtime)/"mods/pale_mirror-hosted.jar"
        control["installed_jar_sha256"] = hashlib.sha256(jar.read_bytes()).hexdigest() if jar.exists() else None
        (output/"capture.json").write_text(json.dumps(control,indent=2)+"\n")
        return dict(control, note="Native wall/event/byte limits stop capture without this CLI remaining alive.")

    def owned_info(self):
        info = self.client.info()
        if info.get("controller") != self.control.get("controller") or not info.get("bounded"):
            raise EvidenceError("capture owner changed/unavailable; foreign trace will not be stopped")
        if info["incarnation"] != self.control["incarnation"] or info["world"] != self.control["world"]:
            raise EvidenceError("capture identity changed")
        return info

    def status(self):
        if self.control.get("state") == "SAVED_INCOMPLETE":
            return self.control
        if (self.path/"archive/manifest.json").exists():
            return dict(state="SAVED", archive=str(self.path/"archive"), manifest=read_json(self.path/"archive/manifest.json"))
        info = self.owned_info()
        if info["state"].startswith("SAVED"):
            return self.collect(info)
        return info

    def stop(self):
        if self.control.get("state") == "SAVED_INCOMPLETE":
            return self.control
        if (self.path/"archive/manifest.json").exists():
            return self.status()
        info = self.owned_info()
        if not info["state"].startswith("SAVED"):
            self.client.command("stop_owned " + self.control["controller"])
            deadline = time.monotonic() + 45
            while time.monotonic() < deadline:
                info = self.owned_info()
                if info["state"].startswith(("SAVED", "FAILED")):
                    break
                time.sleep(.2)
            else:
                raise EvidenceError("diagnostic stop/export timed out; raw capture retained, server will not be restarted")
        if info["state"].startswith("FAILED"):
            raise EvidenceError("native diagnostic export failed; inspect capture status")
        return self.collect(info)

    def collect(self, info):
        runtime = Path(self.control["runtime"]).resolve()
        file = Path(info["session"]["file"])
        file = (file if file.is_absolute() else runtime/file).resolve()
        if not file.is_relative_to(runtime/"debug/pale-mirror/activities") or file.suffix != ".jfr":
            raise EvidenceError("capture export is outside the selected runtime diagnostic directory")
        events = Path(str(file)+".events.jsonl")
        source = self.path/"source"
        source.mkdir(exist_ok=True)
        retained = 0
        for original in [file,events,Path(str(file)+".summary.json")]:
            if original.exists() and original.stat().st_size + retained <= 2*MAX_BYTES:
                shutil.copy2(original,source/original.name)
                retained += original.stat().st_size
        choice = info.get("choice")
        if choice:
            directory = Path(choice["directory"])
            directory = directory if directory.is_absolute() else runtime/directory
            base = (runtime/"debug/pale-mirror/activities").resolve()
            if directory.is_symlink() or directory.resolve().parent != base or not re.fullmatch(r"choice-[0-9a-f-]{36}", directory.name):
                raise EvidenceError("invalid choice evidence directory")
            destination = source/directory.name
            destination.mkdir(exist_ok=True)
            files = list(directory.iterdir())
            if len(files) > 260:
                raise EvidenceError("choice evidence file limit exceeded")
            choice_bytes = 0
            for original in sorted(files):
                if original.is_symlink() or not original.is_file() or not re.fullmatch(r"[a-z0-9-]+\.json(?:\.partial)?", original.name):
                    raise EvidenceError("invalid choice evidence file")
                choice_bytes += original.stat().st_size
                if choice_bytes > 65*1024*1024:
                    raise EvidenceError("choice evidence byte limit exceeded")
                shutil.copy2(original, destination/original.name)
            self.control["choice_packet"] = str(destination)
            self.control["choice_retained_bytes"] = choice_bytes
            packet_manifest = destination/"manifest.json"
            self.control["choice_complete"] = bool(read_json(packet_manifest).get("complete")) if packet_manifest.exists() else False
        self.control.update(source_retained_bytes=retained, native_info=info)
        try:
            # Analyze the retained copy; a native rotation can no longer remove our evidence.
            archive = import_trace(source/events.name, self.path/"archive", info)
        except (EvidenceError, OSError, ValueError, KeyError) as failure:
            self.control.update(state="SAVED_INCOMPLETE", reason=str(failure), source=str(source))
            (self.path/"capture.json").write_text(json.dumps(self.control,indent=2)+"\n")
            return self.control
        manifest = read_json(archive/"manifest.json")
        manifest["identity"]["installed_jar_sha256"] = self.control.get("installed_jar_sha256")
        manifest["accuracy"]["artifact_identity"] = "installed JAR at capture request; not proof of loaded process version"
        (archive/"manifest.json").write_text(json.dumps(manifest,indent=2)+"\n")
        self.control.update(state="SAVED",archive=str(archive))
        (self.path/"capture.json").write_text(json.dumps(self.control,indent=2)+"\n")
        return dict(state="SAVED",archive=str(archive),manifest=read_json(archive/"manifest.json"),
                    choice_packet=self.control.get("choice_packet"),choice_complete=self.control.get("choice_complete"))
