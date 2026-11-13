#!/usr/bin/env python3
"""Start the pinned Serena CLI on the canonical implementation checkout."""
from __future__ import annotations

import argparse
import json
import os
import repository_context as context


VERSION = "1.7.0"
WHEEL_SHA256 = "6dbf1459670d96fb0595f84932adef34260a6fe14ba5135b901fdb3c8c76e891"


def launch_configuration(http: bool = False) -> dict:
    context.activate_workspace()
    directory = context.DATA_ROOT / f"serena-{VERSION}"
    metadata = json.loads((directory / "pale-mirror-install.json").read_text())
    if metadata.get("version") != VERSION or metadata.get("wheel_sha256") != WHEEL_SHA256:
        raise context.ContextError("Serena installation metadata does not match the pin")
    executable = directory / "venv/bin/serena"
    if not executable.is_file() or not os.access(executable, os.X_OK):
        raise context.ContextError("pinned Serena executable is unavailable")
    root = context.IMPLEMENTATION
    arguments = [str(executable),
            "start-mcp-server", "--project", str(root), "--context=codex",
            "--enable-web-dashboard=false", "--open-web-dashboard=false", "--tool-timeout=90"]
    if http:
        arguments.extend(["--transport=streamable-http", "--host=127.0.0.1", "--port=18767"])
    return {"root": str(root), "version": VERSION, "arguments": arguments}


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true", help="Print the resolved launch without starting Serena")
    parser.add_argument("--http", action="store_true", help="Serve the shared local MCP endpoint")
    args = parser.parse_args()
    try:
        selected = launch_configuration(args.http)
        if args.check:
            print(json.dumps(selected, sort_keys=True))
            return 0
        os.chdir(selected["root"])
        os.execv(selected["arguments"][0], selected["arguments"])
    except (OSError, ValueError, context.ContextError) as error:
        print(json.dumps({"state": "unavailable", "reason": str(error)}))
        return 2
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
