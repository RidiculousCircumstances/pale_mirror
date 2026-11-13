#!/usr/bin/env python3
"""Read-only, repository-confined context and Codebase Memory facade for Pale Mirror.

The graph is advisory navigation only.  Canonical governance is read from the
separate governance checkout on every request; code is read only from the one
explicit implementation checkout below.  No operation accepts an arbitrary
repository root, writes source, starts a watcher, or contacts a network service.
"""
from __future__ import annotations

import argparse
import fcntl
import hashlib
import json
import os
import select
import shutil
import stat
import subprocess
import sys
import time
from pathlib import Path
from typing import Any

import yaml

IMPLEMENTATION = Path(__file__).resolve().parents[3]
GOVERNANCE = Path("/home/rd/proj/pm-governance/pale-mirror").resolve()
DATA_ROOT = Path(os.environ.get("XDG_DATA_HOME", str(Path.home() / ".local/share"))) / "pale-mirror-tools"
STATE_ROOT = Path(os.environ.get("XDG_STATE_HOME", str(Path.home() / ".local/state"))) / "pale-mirror" / "repository-context"
RELEASE = "v0.12.1"
BINARY_SHA256 = "77745491f0a9c346d6da23eed4d92b5feaa31a27a883c9faa4fa9f47c8183705"
ASSET_SHA256 = "8c3d0341064301e78ecc84cf7348d4e2c6562a0f57448243ea560aaa34de36c1"
SOURCE_COMMIT = "a7158ac2f48ca646b4527341b76f930f2aeff87e"
VENDOR = "DeusData/codebase-memory-mcp"
PROTOCOL = "2024-11-05"
SERVER_NAME = "codebase-memory-mcp"
SERVER_VERSION = "0.12.1"
MAX_OUTPUT_BYTES = 180_000
MAX_VENDOR_MESSAGE_BYTES = 1_000_000
MAX_QUERY_CHARS = 512
MAX_RESULTS = 24
TIMEOUT_SECONDS = 90
INDEX_CPU_SECONDS = 1200
INDEX_TIMEOUT_SECONDS = 660
INDEX_MODE = "moderate"  # Includes SIMILAR_TO / SEMANTICALLY_RELATED and semantic search.
READ_ONLY_TOOLS = ("pm_context_status", "pm_context_index", "pm_context_task", "pm_context_path", "pm_context_change", "pm_context_trace", "pm_context_impact", "pm_context_search")
CROSS_LINKS = Path(__file__).with_name("cross_links.yml")


class ContextError(RuntimeError):
    pass


def activate_workspace() -> None:
    """Only canonical governance selects the workspace; MCP arguments cannot change it."""
    global IMPLEMENTATION, CROSS_LINKS
    ledger = GOVERNANCE / "CONTINUITY.md"
    roots = [line.removeprefix("Implementation: ").strip() for line in ledger.read_text(encoding="utf-8").splitlines()
             if line.startswith("Implementation: ")]
    if len(roots) != 1:
        raise ContextError("CONTINUITY.md must declare exactly one Implementation: absolute path")
    candidate = Path(roots[0])
    if not candidate.is_absolute() or candidate.is_symlink() or not candidate.is_dir():
        raise ContextError("active implementation declaration is unsafe or unavailable")
    candidate = candidate.resolve()
    git_root(candidate)
    links = candidate / "tools/engineering/context/cross_links.yml"
    if not links.is_file() or links.is_symlink():
        raise ContextError("active implementation has no safe context cross-link index")
    IMPLEMENTATION = candidate
    CROSS_LINKS = links


def digest(path: Path) -> str:
    value = hashlib.sha256()
    with path.open("rb") as source:
        for block in iter(lambda: source.read(1_048_576), b""):
            value.update(block)
    return value.hexdigest()


def private_directory(path: Path) -> None:
    path.mkdir(parents=True, exist_ok=True, mode=0o700)
    metadata = path.lstat()
    if path.is_symlink() or not stat.S_ISDIR(metadata.st_mode) or metadata.st_uid != os.geteuid():
        raise ContextError("private context state is unsafe")
    os.chmod(path, 0o700)


def vendor_directory() -> Path:
    return DATA_ROOT / f"codebase-memory-mcp-{RELEASE}"


def binary() -> Path:
    return vendor_directory() / "codebase-memory-mcp"


def manifest() -> Path:
    return vendor_directory() / "vendor-manifest.json"


def expected_manifest() -> dict[str, Any]:
    return {"schema_version": 1, "vendor": VENDOR, "source_repository": "https://github.com/DeusData/codebase-memory-mcp.git",
            "source_commit": SOURCE_COMMIT, "release_tag": RELEASE, "binary_version": RELEASE.removeprefix("v"),
            "asset": "codebase-memory-mcp-linux-amd64-portable.tar.gz", "asset_sha256": ASSET_SHA256,
            "binary_sha256": BINARY_SHA256}


def validate_installation() -> None:
    directory = vendor_directory()
    if directory.is_symlink() or binary().is_symlink() or manifest().is_symlink() or not binary().is_file() or not os.access(binary(), os.X_OK):
        raise ContextError("pinned Codebase Memory installation is unavailable")
    try:
        installed = json.loads(manifest().read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        raise ContextError("pinned Codebase Memory manifest is invalid") from exc
    if installed != expected_manifest() or digest(binary()) != BINARY_SHA256:
        raise ContextError("pinned Codebase Memory installation failed attestation")


def project_id() -> str:
    raw = str(IMPLEMENTATION).replace("\\", "/")
    compact = "".join(char if char.isascii() and (char.isalnum() or char in "._-") else "-" for char in raw)
    while "--" in compact:
        compact = compact.replace("--", "-")
    return compact.strip("-.") or "root"


def cache_directory() -> Path:
    return STATE_ROOT / f"vendor-{RELEASE}-{BINARY_SHA256[:12]}" / project_id()


def git(arguments: list[str], root: Path) -> str:
    result = subprocess.run(["git", *arguments], cwd=root, check=True, text=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
    return result.stdout


def git_root(root: Path | None = None) -> Path:
    """Return the actual Git root containing one fixed declared code scope.

    Git status paths are relative to this root, not necessarily to the declared
    implementation directory.  Keeping that distinction explicit prevents a
    nested implementation scope from silently resolving top-level Git paths
    against the wrong directory.
    """
    declared = IMPLEMENTATION if root is None else Path(root)
    if declared.is_symlink() or not declared.is_dir():
        raise ContextError("declared implementation root is unsafe")
    try:
        candidate = Path(git(["rev-parse", "--show-toplevel"], declared).strip())
    except (OSError, ValueError) as exc:
        raise ContextError("declared implementation root has no Git top level") from exc
    if not candidate.is_absolute() or candidate.is_symlink() or not candidate.is_dir():
        raise ContextError("Git top level is unsafe")
    actual = candidate.resolve()
    try:
        declared.resolve().relative_to(actual)
    except ValueError as exc:
        raise ContextError("Git top level does not contain declared implementation root") from exc
    return actual


def identity(root: Path) -> dict[str, str]:
    repository = git_root(root)
    return {"root": str(repository), "head": git(["rev-parse", "HEAD"], repository).strip(),
            "tree": git(["rev-parse", "HEAD^{tree}"], repository).strip()}


def implementation_scope() -> dict[str, str]:
    repository = git_root()
    return {"declared_root": str(IMPLEMENTATION), "git_root": str(repository),
            "relative_to_git_root": IMPLEMENTATION.relative_to(repository).as_posix() or "."}


def safe_repository_path(repository: Path, relative: str) -> Path:
    candidate = Path(relative)
    if candidate.is_absolute() or not relative or ".." in candidate.parts:
        raise ContextError("worktree fingerprint found an unsafe Git path")
    target = repository / candidate
    try:
        target.relative_to(repository)
    except ValueError as exc:
        raise ContextError("worktree fingerprint path escapes Git root") from exc
    probe = repository
    for component in candidate.parts:
        probe /= component
        if probe.is_symlink():
            raise ContextError("worktree fingerprint rejects symbolic links")
    return target


def worktree_fingerprint() -> str:
    """Content identity of the declared scope, independent of commits/staging/outer files.

    Native Codebase Memory decides which files need incremental extraction. This
    conservative scope digest only labels our answers; it never triggers indexing.
    """
    repository = git_root()
    scope = IMPLEMENTATION.relative_to(repository).as_posix()
    paths = git(["ls-files", "--cached", "--others", "--exclude-standard", "-z", "--", scope], repository).split("\0")
    result = hashlib.sha256(str(IMPLEMENTATION).encode())
    for relative in sorted({path for path in paths if path}):
        path = safe_repository_path(repository, relative)
        if not path.exists(): continue
        result.update(relative.encode() + b"\0")
        if path.is_file(): result.update(digest(path).encode())
        else: raise ContextError("worktree fingerprint found an unsupported entry")
    return result.hexdigest()


def index_state_path() -> Path:
    return cache_directory() / "pale-mirror-index-state.json"


def cache_usage(path: Path) -> dict[str, int | bool]:
    if not path.exists():
        return {"exists": False, "entries": 0, "bytes": 0}
    total = entries = 0
    for item in path.rglob("*"):
        if item.is_symlink():
            raise ContextError("context cache must not contain symlinks")
        entries += 1
        if entries > 512:
            raise ContextError("context cache entry limit exceeded")
        if item.is_file():
            total += item.stat().st_size
            if total > 1_073_741_824:
                raise ContextError("context cache byte limit exceeded")
    return {"exists": True, "entries": entries, "bytes": total}


def state() -> dict[str, Any]:
    current = worktree_fingerprint()
    path = index_state_path()
    recorded: dict[str, Any] | None = None
    if path.exists():
        try:
            recorded = json.loads(path.read_text(encoding="utf-8"))
        except (OSError, json.JSONDecodeError):
            return {"state": "partial", "reason": "invalid_index_receipt", "current_fingerprint": current,
                    "implementation": implementation_scope(), "repository": identity(IMPLEMENTATION), "governance": identity(GOVERNANCE)}
    try:
        validate_installation()
        vendor_error = None
    except ContextError as error:
        vendor_error = str(error)
    readiness = "unavailable" if vendor_error else "ready" if recorded and recorded.get("worktree_fingerprint") == current else "stale" if recorded else "unavailable"
    result = {"state": readiness, "implementation": implementation_scope(), "repository": identity(IMPLEMENTATION), "governance": identity(GOVERNANCE),
            "index_mode": recorded.get("index_mode") if recorded else None,
            "requested_index_mode": INDEX_MODE, "indexed_at": recorded.get("indexed_at") if recorded else None,
            "worktree_fingerprint": current, "indexed_fingerprint": recorded.get("worktree_fingerprint") if recorded else None,
            "cache": {"path": str(cache_directory()), **cache_usage(cache_directory())},
            "vendor": {"release": RELEASE, "binary_sha256": BINARY_SHA256, "protocol": PROTOCOL,
                       "server": f"{SERVER_NAME} {SERVER_VERSION}"}}
    if recorded and recorded.get("index_mode") != INDEX_MODE and not vendor_error:
        result.update(state="stale", reason="semantic_index_refresh_required")
    coverage = recorded.get("vendor_status", {}) if recorded else {}
    result["coverage"] = {key: coverage.get(key, {}) for key in ("skipped", "parse_partial", "parse_unusable", "not_indexed")}
    if result["state"] == "ready" and any(result["coverage"][key].get("count", 0) for key in ("skipped", "parse_partial", "parse_unusable")):
        result.update(state="partial", reason="vendor_coverage_incomplete")
    if recorded and recorded.get("refresh_valid") is False and not vendor_error:
        result.update(state="partial", reason="index_refresh_incomplete")
    result["graph_available"] = bool(recorded and recorded.get("worktree_fingerprint") and not vendor_error)
    if vendor_error:
        result["reason"] = vendor_error
    result["content_current"] = bool(recorded and recorded.get("worktree_fingerprint") == current)
    result["refresh_required"] = bool(vendor_error or not result["content_current"] or
                                      not recorded or recorded.get("index_mode") != INDEX_MODE or recorded.get("refresh_valid") is False)
    return result


class VendorSession:
    def __init__(self, *, indexing: bool = False) -> None:
        self._initialize_sent = False
        self.indexing = indexing

    def __enter__(self) -> "VendorSession":
        validate_installation(); private_directory(cache_directory())
        env = {key: os.environ[key] for key in ("HOME", "PATH", "LANG", "LC_ALL") if key in os.environ}
        # The vendor uses a Unix socket below CBM_RUNTIME_DIR. Keep it short and
        # private, and isolate this checkout from other applications' CBM daemons.
        runtime = STATE_ROOT / "r" / hashlib.sha256(str(cache_directory()).encode()).hexdigest()[:10]
        private_directory(runtime)
        config = cache_directory() / "config.json"
        if not config.exists():
            config.write_text(json.dumps({"ui_enabled": False, "ui_port": 9749}), encoding="utf-8")
            os.chmod(config, 0o600)
        env.update({"CBM_CACHE_DIR": str(cache_directory()), "CBM_RUNTIME_DIR": str(runtime),
                    "CBM_ALLOWED_ROOT": str(IMPLEMENTATION), "CBM_WORKERS": "2", "CBM_MEM_BUDGET_MB": "10240",
                    "CBM_SQLITE_MMAP_SIZE": str(64 * 1024 * 1024)})
        # Address space includes reserved allocator arenas and is not resident RAM.
        # 8 GiB caused allocation failures in the Java pass. The native supervisor
        # also budgets worker memory; keep one facade writer and a finite AS ceiling.
        # A daemon may serve a later index after a read session: give all frontends
        # the same inherited CPU ceiling, while reads keep a short request deadline.
        self.process = subprocess.Popen(["/usr/bin/prlimit", "--as=17179869184", f"--cpu={INDEX_CPU_SECONDS}", str(binary())], cwd=IMPLEMENTATION,
                                        stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True, env=env)
        try:
            initialized = self.initialize_once()
            result = initialized.get("result", {})
            if result.get("protocolVersion") != PROTOCOL or result.get("serverInfo") != {"name": SERVER_NAME, "version": SERVER_VERSION}:
                raise ContextError("Codebase Memory MCP handshake does not match pin")
            self.notify({"jsonrpc": "2.0", "method": "notifications/initialized", "params": {}})
            tools = self.request({"jsonrpc": "2.0", "id": 2, "method": "tools/list", "params": {}}).get("result", {}).get("tools", [])
            self.tools = {item.get("name") for item in tools if isinstance(item, dict)}
            if not {"index_repository", "index_status", "search_graph", "search_code", "trace_path"}.issubset(self.tools):
                raise ContextError("Codebase Memory MCP tool surface is incomplete")
        except Exception:
            self.__exit__()
            raise
        self.next_id = 3
        return self

    def initialize_once(self) -> dict[str, Any]:
        if self._initialize_sent:
            raise ContextError("Codebase Memory MCP initialize was already sent")
        self._initialize_sent = True
        return self.request({"jsonrpc": "2.0", "id": 1, "method": "initialize", "params": {"protocolVersion": PROTOCOL, "capabilities": {}, "clientInfo": {"name": "pale-mirror-context", "version": "1.0.0"}}})

    def request(self, request: dict[str, Any]) -> dict[str, Any]:
        encoded = json.dumps(request, separators=(",", ":"))
        if len(encoded) > 20_000:
            raise ContextError("context request exceeds bound")
        assert self.process.stdin and self.process.stdout
        self.process.stdin.write(encoded + "\n"); self.process.stdin.flush()
        deadline = time.monotonic() + (INDEX_TIMEOUT_SECONDS if self.indexing else TIMEOUT_SECONDS)
        while True:
            remaining = deadline - time.monotonic()
            if remaining <= 0 or not select.select([self.process.stdout], [], [], remaining)[0]:
                raise ContextError("Codebase Memory MCP timed out")
            line = self.process.stdout.readline(MAX_VENDOR_MESSAGE_BYTES + 1)
            if not line:
                code = self.process.poll()
                if code is None:
                    try: code = self.process.wait(timeout=1)
                    except subprocess.TimeoutExpired: pass
                detail = self.process.stderr.read(3000) if code is not None and self.process.stderr else ""
                raise ContextError(f"Codebase Memory MCP exited ({code}): {detail.strip()}")
            if len(line.encode()) > MAX_VENDOR_MESSAGE_BYTES:
                raise ContextError("Codebase Memory MCP response exceeds bound")
            # The pinned binary currently emits one bounded startup log line on stdout before
            # its JSON-RPC initialize reply.  Ignore only non-JSON diagnostics; every actual
            # response still has to correlate to this exact request id.
            try:
                payload = json.loads(line)
            except json.JSONDecodeError:
                continue
            if payload.get("id") != request.get("id") or "error" in payload:
                raise ContextError("Codebase Memory MCP rejected graph request")
            return payload

    def notify(self, request: dict[str, Any]) -> None:
        assert self.process.stdin
        self.process.stdin.write(json.dumps(request, separators=(",", ":")) + "\n"); self.process.stdin.flush()

    def call(self, name: str, arguments: dict[str, Any]) -> Any:
        if name not in {"index_repository", "index_status", "search_graph", "search_code", "trace_path"}:
            raise ContextError("graph operation is not in Pale Mirror read-only allowlist")
        if name in {"search_graph", "trace_path", "index_status"}:
            arguments = {**arguments, "format": "json"}
        response = self.request({"jsonrpc": "2.0", "id": self.next_id, "method": "tools/call", "params": {"name": name, "arguments": arguments}})
        self.next_id += 1
        content = response.get("result", {}).get("content", [])
        if not isinstance(content, list) or len(content) != 1 or not isinstance(content[0], dict) or not isinstance(content[0].get("text"), str):
            raise ContextError("Codebase Memory MCP graph payload is malformed")
        text = content[0]["text"]
        if len(text.encode()) > MAX_OUTPUT_BYTES:
            raise ContextError("graph response exceeds bound")
        try:
            return json.loads(text)
        except json.JSONDecodeError:
            return {"text": text[:20_000], "partial": len(text) > 20_000}

    def __exit__(self, *_unused: object) -> None:
        if self.process.poll() is None:
            self.process.terminate()
            try: self.process.wait(timeout=5)
            except subprocess.TimeoutExpired:
                self.process.kill(); self.process.wait()


def index() -> dict[str, Any]:
    private_directory(cache_directory())
    lock_path = cache_directory() / "index.lock"
    with lock_path.open("a") as lock:
        os.chmod(lock_path, 0o600)
        try:
            fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError:
            return {**state(), "state": "busy", "reason": "index_refresh_in_progress"}
        before = worktree_fingerprint()
        target = index_state_path()
        if target.exists():
            try:
                previous = json.loads(target.read_text(encoding="utf-8"))
            except json.JSONDecodeError:
                previous = {}
            previous["refresh_valid"] = False
            target.write_text(json.dumps(previous, sort_keys=True), encoding="utf-8")
        with VendorSession(indexing=True) as vendor:
            result = vendor.call("index_repository", {"repo_path": str(IMPLEMENTATION), "mode": INDEX_MODE, "persistence": False})
            status = vendor.call("index_status", {"project": project_id()})
        after = worktree_fingerprint()
        if before != after:
            return {**state(), "state": "stale", "reason": "worktree_changed_during_index", "index": result}
        if result.get("status") != "indexed" or status.get("status") != "ready" or status.get("project") != project_id():
            return {**state(), "state": "partial", "reason": "vendor_index_not_ready", "index": result, "vendor_status": status}
        receipt = {"worktree_fingerprint": before, "indexed_at": int(time.time()), "index_mode": INDEX_MODE, "vendor_result": result, "vendor_status": status}
        target = index_state_path(); temporary = target.with_suffix(".tmp")
        temporary.write_text(json.dumps(receipt, sort_keys=True), encoding="utf-8")
        os.chmod(temporary, 0o600); os.replace(temporary, target)
        return {"index": result, "vendor_status": status, **state()}


def architecture() -> dict[str, Any]:
    return yaml.safe_load((GOVERNANCE / "architecture.yml").read_text(encoding="utf-8"))


def cross_links() -> dict[str, Any]:
    try:
        index = yaml.safe_load(CROSS_LINKS.read_text(encoding="utf-8"))
    except (OSError, yaml.YAMLError) as exc:
        raise ContextError("cross-link index is unavailable") from exc
    if not isinstance(index, dict) or index.get("schema_version") != 1 or not isinstance(index.get("contracts"), list) or not isinstance(index.get("active_tasks"), dict):
        raise ContextError("cross-link index has an invalid shape")
    component_names = {component.get("name") for component in architecture().get("components", [])}
    covered = set()
    for contract in index["contracts"]:
        required = {"id", "owner", "paths", "canonical_refs", "critical_flows", "verification_families"}
        if not isinstance(contract, dict) or set(contract) != required or contract["owner"] not in component_names:
            raise ContextError("cross-link contract is invalid")
        if not all(isinstance(contract[field], list) and contract[field] for field in ("paths", "canonical_refs", "verification_families")) or not isinstance(contract["critical_flows"], list):
            raise ContextError("cross-link contract has incomplete routing")
        if not all(isinstance(item, str) and item for field in ("paths", "canonical_refs", "critical_flows", "verification_families") for item in contract[field]):
            raise ContextError("cross-link contract has invalid routing values")
        for path in contract["paths"]:
            if not isinstance(path, str) or Path(path).is_absolute() or ".." in Path(path).parts:
                raise ContextError("cross-link path is unsafe")
        for reference in contract["canonical_refs"]:
            if not isinstance(reference, str) or not (GOVERNANCE / reference).is_file():
                raise ContextError("cross-link canonical reference is unavailable")
        if str(contract["id"]).startswith("component-"): covered.add(contract["owner"])
    if covered != component_names:
        raise ContextError("cross-link index does not cover every architecture component")
    for task in index["active_tasks"].values():
        if not isinstance(task, dict) or set(task) != {"order", "canonical_refs", "contract_ids"}:
            raise ContextError("cross-link active task is invalid")
        if not isinstance(task["order"], str) or not (GOVERNANCE / task["order"]).is_file():
            raise ContextError("cross-link active task order is unavailable")
        if not all(isinstance(reference, str) and (GOVERNANCE / reference).is_file() for reference in task["canonical_refs"]):
            raise ContextError("cross-link active task reference is unavailable")
        if not all(isinstance(contract_id, str) for contract_id in task["contract_ids"]):
            raise ContextError("cross-link active task contract is invalid")
    return index


def checked_path(value: str) -> str:
    candidate = Path(value)
    if candidate.is_absolute() or ".." in candidate.parts or not value or len(value) > 512:
        raise ContextError("path is outside the selected implementation checkout")
    normalized = candidate.as_posix()
    if not (IMPLEMENTATION / normalized).exists():
        raise ContextError("path is not present in the selected implementation checkout")
    return normalized


def unique(values: list[str]) -> list[str]:
    return list(dict.fromkeys(values))


def contracts_for_path(path: str, index: dict[str, Any]) -> list[dict[str, Any]]:
    def matches(prefix: str) -> bool:
        normalized = prefix.rstrip("/")
        return path == normalized or path.startswith(normalized + "/")
    return [contract for contract in index["contracts"] if any(matches(prefix) for prefix in contract["paths"])]


def context_for_path(value: str, *, runtime: dict[str, Any] | None = None) -> dict[str, Any]:
    path = checked_path(value); index = cross_links(); matched = contracts_for_path(path, index)
    runtime = state() if runtime is None else runtime
    if not matched:
        return {"state": "unmapped", "path": path, "graph_state": runtime["state"], "reason": "no_governed_owner_or_flow_mapping"}
    owners = unique([contract["owner"] for contract in matched])
    return {"state": runtime["state"] if runtime["state"] != "ready" else "ready", "path": path, "owners": owners,
            "contract_ids": [contract["id"] for contract in matched],
            "canonical_refs": unique([reference for contract in matched for reference in contract["canonical_refs"]]),
            "critical_flows": unique([flow for contract in matched for flow in contract["critical_flows"]]),
            "verification_families": unique([family for contract in matched for family in contract["verification_families"]]),
            "graph_state": runtime["state"], "partial": runtime["state"] != "ready"}


def context_for_change(values: list[str]) -> dict[str, Any]:
    if not isinstance(values, list) or not values or len(values) > MAX_RESULTS:
        raise ContextError("change context requires 1..24 repository paths")
    runtime = state()
    paths = [context_for_path(value, runtime=runtime) for value in values]
    unmapped = [path["path"] for path in paths if path["state"] == "unmapped"]
    fields = ("owners", "contract_ids", "canonical_refs", "critical_flows", "verification_families")
    summary = {field: unique([item for path in paths if path["state"] != "unmapped" for item in path[field]]) for field in fields}
    graph_states = unique([path["graph_state"] for path in paths])
    return {"state": "unmapped" if len(unmapped) == len(paths) else "partial" if unmapped or graph_states != ["ready"] else "ready",
            "paths": paths, "unmapped_paths": unmapped, "graph_states": graph_states, **summary}


def task_context(query: str) -> dict[str, Any]:
    if not query or len(query) > MAX_QUERY_CHARS:
        raise ContextError("task query is invalid")
    index = cross_links(); task = index["active_tasks"].get("f06r3")
    if not isinstance(task, dict) or not isinstance(task.get("contract_ids"), list):
        raise ContextError("active F0.6R3 cross-link task is unavailable")
    contracts = {contract["id"]: contract for contract in index["contracts"]}
    selected = [contracts.get(contract_id) for contract_id in task["contract_ids"]]
    if any(contract is None for contract in selected): raise ContextError("active F0.6R3 cross-link task references an unknown contract")
    anchors = unique([path for contract in selected for path in contract["paths"]])
    governed = context_for_change(anchors)
    if governed["state"] == "unmapped": raise ContextError("active F0.6R3 task has an unmapped anchor")
    flow_ids = unique([flow for contract in selected for flow in contract["critical_flows"]])
    flows = [flow for flow in architecture().get("critical_flows", []) if flow.get("id") in flow_ids]
    return {"state": governed["state"], "query": query, "active_context": str(GOVERNANCE / "CONTINUITY.md"),
            "routing_template": "f06r3", "template_order": str(GOVERNANCE / task["order"]),
            "contracts": [str(GOVERNANCE / path) for path in task["canonical_refs"]], "critical_flows": flows,
            "anchors": governed["paths"], "all_components": [component["name"] for component in architecture().get("components", [])],
            "governed": governed,
            "advisory": "Verify graph suggestions in these source anchors and canonical documents."}


def bounded_graph(operation: str, value: str | list[str]) -> dict[str, Any]:
    current = state()
    governed = context_for_change(value) if operation == "impact" and isinstance(value, list) else None
    if not current.get("graph_available"):
        return {"state": current["state"], "reason": "graph_index_unavailable_use_current_source", "context": current,
                **({"governed": governed, "graph": {"state": current["state"], "partial": True}} if governed else {})}
    with VendorSession() as vendor:
        if operation == "trace":
            if not isinstance(value, str) or not value or len(value) > MAX_QUERY_CHARS: raise ContextError("trace symbol is invalid")
            # Bound each direction independently: callee fan-out must not consume
            # the whole page and hide every caller. Keep native truncation metadata.
            graph = vendor.call("trace_path", {"project": project_id(), "function_name": value, "direction": "outbound", "depth": 1, "limit": MAX_RESULTS, "mode": "calls", "include_tests": True, "include_evidence": True})
            direct_callers = vendor.call("trace_path", {"project": project_id(), "function_name": value, "direction": "inbound", "depth": 1, "limit": MAX_RESULTS, "mode": "calls", "include_tests": True, "include_evidence": True})
            related = (vendor.call("trace_path", {"project": project_id(), "function_name": value, "direction": "both", "depth": 1, "limit": MAX_RESULTS,
                       "mode": "calls", "edge_types": ["SIMILAR_TO", "SEMANTICALLY_RELATED"], "include_tests": True})
                       if current.get("index_mode") == INDEX_MODE else {"state": "unavailable", "reason": "semantic_index_refresh_required"})
        elif operation == "impact":
            assert isinstance(value, list)
            paths = [checked_path(path) for path in value[:MAX_RESULTS]]
            # Vendor search treats a pipe literally unless its unexposed regex switch is set.
            # Query each bounded declared path separately instead of silently returning an
            # empty synthetic union; consumers can see which member was partial/no-match.
            graph = {path: vendor.call("search_code", {"project": project_id(), "pattern": Path(path).stem,
                                                        "mode": "files", "limit": MAX_RESULTS}) for path in paths}
            graph = {"results": graph,
                "partial_paths": [path for path, result in graph.items() if result.get("total_results", 0) == 0]}
        else:
            assert isinstance(value, str)
            symbols = vendor.call("search_graph", {"project": project_id(), "query": value[:MAX_QUERY_CHARS], "limit": MAX_RESULTS})
            semantic = (vendor.call("search_graph", {"project": project_id(), "semantic_query": value[:MAX_QUERY_CHARS].split()[:32], "semantic_limit": MAX_RESULTS, "limit": MAX_RESULTS})
                        if current.get("index_mode") == INDEX_MODE else {"state": "unavailable", "reason": "semantic_index_refresh_required"})
            if isinstance(semantic, dict) and "semantic" in semantic:
                semantic = semantic["semantic"]
            graph = vendor.call("search_code", {"project": project_id(), "pattern": value[:MAX_QUERY_CHARS], "mode": "compact", "limit": MAX_RESULTS, "context": 2})
    after = state()
    changed = after["worktree_fingerprint"] != current["worktree_fingerprint"] or after.get("indexed_fingerprint") != current.get("indexed_fingerprint")
    freshness = "stale" if changed else after["state"]
    return {"state": freshness, "operation": operation, "graph": graph, "context": after,
            "advisory": "Navigation hints only; verify changed paths and dependencies in current source.",
            **({"reason": "worktree_or_index_changed_during_query"} if changed else {}),
            **({"symbols": symbols, "semantic": semantic} if operation == "search" else {}),
            **({"direct_callers": direct_callers} if operation == "trace" else {}),
            **({"related": {"edge_types": ["SIMILAR_TO", "SEMANTICALLY_RELATED"], "graph": related,
                 "advisory": "Similarity hints, not call or ownership relationships."}} if operation == "trace" else {}),
            **({"governed": governed} if governed else {})}


def mcp_response(message: dict[str, Any]) -> dict[str, Any] | None:
    method = message.get("method"); request_id = message.get("id")
    if method == "notifications/initialized": return None
    if method == "initialize": return {"jsonrpc": "2.0", "id": request_id, "result": {"protocolVersion": PROTOCOL, "serverInfo": {"name": "pale-mirror-context", "version": "1.0.0"}, "capabilities": {"tools": {}}}}
    if method == "tools/list":
        descriptions = {"pm_context_status": "Current pinned graph and dirty-worktree freshness.", "pm_context_index": "Index only the fixed Pale Mirror implementation checkout.", "pm_context_task": "Current continuity plus bounded F0.6R3 template anchors; use path/change for other components.", "pm_context_path": "Governed owner/contract/flow routing for one fixed-repository path.", "pm_context_change": "Governed union routing for fixed-repository changed paths.", "pm_context_trace": "Bounded call trace and one-hop similarity/semantic neighbors.", "pm_context_impact": "Bounded graph hints joined to governed changed-path consequences.", "pm_context_search": "Bounded lexical, semantic and code search; labels stale graph hints without reindexing."}
        return {"jsonrpc": "2.0", "id": request_id, "result": {"tools": [{"name": name, "description": descriptions[name], "inputSchema": {"type": "object", "additionalProperties": False, "properties": ({"query": {"type": "string", "maxLength": MAX_QUERY_CHARS}} if name in {"pm_context_task", "pm_context_search"} else {"path": {"type": "string", "maxLength": 512}} if name == "pm_context_path" else {"symbol": {"type": "string", "maxLength": MAX_QUERY_CHARS}} if name == "pm_context_trace" else {"paths": {"type": "array", "maxItems": MAX_RESULTS, "items": {"type": "string", "maxLength": 512}}} if name in {"pm_context_change", "pm_context_impact"} else {})}} for name in READ_ONLY_TOOLS]}}
    if method != "tools/call" or not isinstance(message.get("params"), dict): raise ContextError("unsupported MCP operation")
    name = message["params"].get("name"); arguments = message["params"].get("arguments", {})
    if not isinstance(arguments, dict) or name not in READ_ONLY_TOOLS: raise ContextError("MCP operation is not in Pale Mirror read-only allowlist")
    activate_workspace()
    if name == "pm_context_status": result = state()
    elif name == "pm_context_index": result = index()
    elif name == "pm_context_task": result = task_context(str(arguments.get("query", "")))
    elif name == "pm_context_path": result = context_for_path(str(arguments.get("path", "")))
    elif name == "pm_context_change": result = context_for_change(arguments.get("paths", []))
    elif name == "pm_context_trace": result = bounded_graph("trace", str(arguments.get("symbol", "")))
    elif name == "pm_context_impact": result = bounded_graph("impact", arguments.get("paths", []))
    else: result = bounded_graph("search", str(arguments.get("query", "")))
    return {"jsonrpc": "2.0", "id": request_id, "result": {"content": [{"type": "text", "text": json.dumps(result, ensure_ascii=False) }]}}


def serve() -> int:
    for line in sys.stdin:
        request_id = None
        try:
            if len(line.encode()) > 25_000: raise ContextError("MCP request exceeds bound")
            message = json.loads(line)
            request_id = message.get("id")
            response = mcp_response(message)
            if response is not None: print(json.dumps(response, ensure_ascii=False), flush=True)
        except (ContextError, json.JSONDecodeError) as error:
            print(json.dumps({"jsonrpc": "2.0", "id": request_id, "error": {"code": -32602, "message": str(error)}}), flush=True)
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description="Pale Mirror local repository context")
    parser.add_argument("command", choices=("status", "index", "task", "path", "change", "trace", "impact", "search", "mcp"))
    parser.add_argument("values", nargs="*")
    args = parser.parse_args()
    try:
        activate_workspace()
        if args.command == "status": result = state()
        elif args.command == "index": result = index()
        elif args.command == "task": result = task_context(" ".join(args.values))
        elif args.command == "path": result = context_for_path(" ".join(args.values))
        elif args.command == "change": result = context_for_change(args.values)
        elif args.command == "trace": result = bounded_graph("trace", " ".join(args.values))
        elif args.command == "impact": result = bounded_graph("impact", args.values)
        elif args.command == "search": result = bounded_graph("search", " ".join(args.values))
        else: return serve()
        print(json.dumps(result, ensure_ascii=False, sort_keys=True)); return 0
    except (ContextError, subprocess.CalledProcessError) as error:
        print(json.dumps({"state": "unavailable", "reason": str(error)}), file=sys.stderr); return 2


if __name__ == "__main__": raise SystemExit(main())
