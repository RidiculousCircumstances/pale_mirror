# Pale Mirror repository context

`repository_context.py` joins live canonical governance to a pinned local
Codebase Memory graph for the active implementation. Graph output is advisory;
read the relevant current source before relying on a returned relationship.
The sole checkout selector is `Implementation: /absolute/path` in canonical
`CONTINUITY.md`, reread on every CLI/MCP request. Status reports that scope, its
containing Git root/HEAD, indexed content identity and freshness. Content
fingerprints cover non-ignored Git-listed files inside the declared scope;
commits, staging and outer-checkout edits do not invalidate identical content.

Use `python3 tools/engineering/context/repository_context.py status`, `index`,
`task "..."`, `path <repository-path>`, `change <repository-path...>`,
`trace <qualified-symbol>`, `impact <repository-path...>`, or `search "..."`.
`mcp` serves the same confined operations through `pale-mirror-context`.
`task` identifies its historical F0.6R3 routing template explicitly and names
current canonical continuity as authority; use `path`/`change` for other scopes.
`search` returns lexical symbols, semantic candidates and code matches.
`trace` returns independently bounded one-hop outgoing calls (`graph`) and
incoming calls (`direct_callers`), plus one-hop similarity/semantic neighbors.
Each native result keeps its own completeness/truncation metadata. The
`moderate` index includes `SIMILAR_TO` / `SEMANTICALLY_RELATED` edges and
per-file/cross-file type resolution. Semantic matches are leads, not proof of
shared behavior or ownership.

Queries never trigger indexing. Path/change governance routing works without
an index. A stale graph is returned only as explicitly labelled navigation
hints: verify changed paths and dependencies in current source. Missing or
failed indexing does not block source work, tests or task completion.

Run `index` after a relevant coherent edit batch when updated graph facts are
needed. The native vendor preserves its SQLite graph in the private cache and
selects its own incremental pipeline on subsequent requests; the facade never
removes that database. `persistence: false` disables a team-shared artifact in
the source checkout, not the local persistent graph. One nonblocking OS lock
serializes refreshes. Races cannot certify unindexed newer source content.
The initial cold index and subsequent incremental cost must be measured
separately. No per-keystroke rebuild, watcher or task-end refresh is required.

The v0.12.1 vendor pin and private bounded cache live outside Git worktrees.
The daemon rendezvous is private, short enough for Unix sockets and isolated
from other applications. Its UI is disabled. An index has a 1200 CPU-second /
660 wall-second bound and a 16 GiB address-space ceiling; address space is not
resident RAM. The native memory budget is 10 GiB with two native workers;
one facade index writer is admitted. Ordinary requests retain a 90-second wall
deadline. All
frontends use the same inherited CPU ceiling so a daemon first started by a
read cannot pass an inadequate process limit to a subsequent index worker.
Parser coverage gaps are exposed separately from content freshness and do not
request
a pointless repeat of an unchanged partial parse. Requests
cannot choose arbitrary roots, upload source, modify source or expose vendor
setup/update/wiki/ADR operations. Index CPU/wall and memory limits remain
finite; failures are explicit and do not silently turn off semantic indexing.

Keep at least two workers for this Java checkout. In v0.12.1, the sequential
cross-file path does not initialize the shared Java registry; the parallel
path does. The single-worker workaround for an older memory bug selected that
expensive path. The retained native comparison is under the owning ignored
`build/context-indexer-20261113/`: the two-worker full index, including semantic
edges, completed in about 35 seconds; the single-worker cross-file pass was
still running after several minutes. This is a configuration workaround, not
a vendor source patch or permission to remove semantic analysis.

## Serena Java navigation

`python3 tools/engineering/context/serena_launcher.py --check` resolves the
same canonical implementation as this graph adapter and prints its pinned
Serena 1.7.0 launch. Without `--check` it replaces itself with the native
Serena MCP CLI, using `--project` to activate that checkout automatically.
It does not start a second routing server or perform onboarding.

For Codex, run the native shared HTTP transport, not one stdio instance per
connection. Multiple stdio clients otherwise start multiple JDT JVMs against
the same Eclipse workspace. Install the supplied `pale-mirror-serena.service`
in `~/.config/systemd/user/`, run `systemctl --user daemon-reload`, then
`systemctl --user enable --now pale-mirror-serena.service`. The unit binds only
127.0.0.1:18767, limits its process group to 8 GiB (6 GiB soft) and two CPUs,
and stops its language-server children together. Its launcher rechecks the
canonical checkout and installed version metadata on each service start.

The Codex MCP section must always contain a transport, even while disabled:

```toml
[mcp_servers.pale-mirror-serena]
url = "http://127.0.0.1:18767/mcp"
startup_timeout_sec = 30
tool_timeout_sec = 120
```

Use the symbol/search/edit/diagnostic tool allowlist. `safe_delete_symbol` passed
the registered Gradle multi-module controls, including overloads, method references
and a caller added after an empty lookup. Use it on fully imported source with
independently checked scope/references and review the resulting diff; filtered
or unregistered source can hide real callers. Omit `activate_project`
from shared clients: changing the active root would affect other sessions.
After changing the canonical checkout, configure that project's local Java
settings/trust, restart the user service, and verify its launch root and a real
cross-module reference. Reload Codex MCP connections after a transport change;
parsing TOML alone does not validate its required MCP transport fields.

The Java project needs `gradle_wrapper_enabled: true` in its local Serena
Java settings and a matching JDK. Serena defaults to its bundled Gradle,
while this project pins its own wrapper. Project-specific LS settings apply
only when that exact project is trusted in the user's Serena configuration.
Keep these overrides in `.serena/project.local.yml`; preserve other settings.
The supplied `serena-java.local.example.yml` records this host's working
settings. Adjust its JDK paths on another host. Native `initializationOptions`
replaces the default settings map, so the template keeps the wrapper, JDK and
annotation processing explicit. Gradle import arguments and JVM arguments
are strings. Import alone disables parallel/configuration-cache work and caps
workers at two: JDT's annotation-processor discovery otherwise fails on this
Gradle 9 multi-project build. This does not change game build properties.
JDT autobuild is disabled; ordinary project verification still uses the build.

Do not accept `ready` alone as successful Java integration. Check import errors
and a real cross-module reference. JDT's native diagnostics tool falls back to
published diagnostics after its unsupported pull request; the retained positive
type-error control verifies that fallback. Empty diagnostics are supplementary,
not a substitute for compilation. Dependency/JDK declarations outside the
project are filtered by the pinned native backend; use dependency sources for
those. Unregistered standalone files can yield incomplete reference results.

Use Codebase Memory to discover the relevant paths and related implementations,
then use Serena on concrete files/symbols for declarations, references and
refactorings. Broad symbol scans can traverse thousands of source files; a
precise file-scoped query is preferable once its path is known. Graph traces
include the native resolver evidence so heuristic links can be distinguished
from language-resolved links. Neither provider's empty result establishes
absence without checking scope, completeness and current source.
Codebase Memory's `lsp` strategy is its own resolver label, not evidence that
JDT proved the link. This checkout's quality casebook is in
`serena-codebase-memory-quality.md`; use its limitations when choosing tools.
