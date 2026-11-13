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
`trace` adds one-hop similarity/semantic neighbors to the ordinary call trace. The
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
