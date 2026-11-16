# Pale Mirror repository context engine

Status: accepted architecture decision and locally accepted implementation;
the retained result is recorded by `PM-CTX001-REPOSITORY-CONTEXT-ENGINE-01`.

## Problem

Pale Mirror has authoritative product and architecture documents, but an agent
still has to reconstruct the code ownership path with repeated text searches.
That is especially expensive for a cross-layer defect whose story passes from a
canonical process through scheduling, HOT/COLD custody, a Minecraft body,
physical projection, observation, recovery and a native evidence carrier.

A generated call graph alone does not know the product contract. A handwritten
system map alone becomes stale and cannot answer symbol/reference questions.
The project therefore needs both, joined at one bounded development-only
boundary.

## Decision

Use a two-layer local context engine:

1. The existing `AGENTS.md`, `CONTINUITY.md`, `architecture.yml`, active work
   order and named contract documents remain the semantic authority. A compact
   machine-readable cross-link index maps governed paths to architecture
   components, critical flows, canonical documents and verification families.
2. A pinned local `DeusData/codebase-memory-mcp` supplies the disposable
   structural graph: symbols, references, call paths, architecture clusters and
   impact hints for the current implementation checkout.

A small Pale Mirror context facade joins those layers and returns a bounded
task/path/change context. It never promotes graph output to product truth and
never becomes a runtime dependency.

The implementation may reuse the design lessons from the read-only local
`/home/rd/proj/stream_miner` checkout, particularly its Context MCP, Change
Graph and attested Codebase Memory bridge. Pale Mirror must not import that
repository, depend on its files or duplicate its unrelated memory and runtime
diagnostic surfaces.

## Vendor choice

The initial structural engine is the MIT-licensed
[`DeusData/codebase-memory-mcp`](https://github.com/DeusData/codebase-memory-mcp),
pinned to a reviewed release identity. It is local, persistent, supports Java
and Gradle-aware cross-file analysis, and exposes graph/search/trace operations
without another LLM or API key. The local v0.12.1 executable is pinned by archive/executable digest,
source commit and MCP handshake. It replaces the earlier v0.8.1-labelled
installation after observed Java extraction failures and the upstream Java
registry/performance repair and later resolver, incremental-update and
resource-accounting fixes; the Pale Mirror integration may not depend on Stream Miner's
installation directory or mutable configuration.

Alternatives remain deliberately uninstalled:

- GitNexus has a strong process/cluster graph and Codex integration, but its
  current PolyForm Noncommercial license and broad automatic setup are a poor
  default for the project; its Java control-flow graph is also not yet the full
  implementation offered for TypeScript/JavaScript.
- Sourcegraph MCP and Augment Context Engine add managed-service, account,
  pricing or deployment dependencies that are unnecessary for this local
  repository.

Serena is installed and integrated as the active Java LSP companion to Codebase
Memory, not an uninstalled alternative. Use it for precise declarations,
references, implementations and symbol edits; the persistent graph supplies
broader process/impact and semantic discovery. See `docs/agent-assist-toolchain.md`
and the implementation's `tools/engineering/context/README.md`.

Do not run a comparative benchmark campaign. Replace the selected engine only
after one concrete unsupported requirement or reliability failure.

## Required context surface

The facade must make these bounded questions cheap:

- Given a task or path, which component owns it, which canonical documents and
  active order apply, and which critical flows can be affected?
- Given a symbol, process or symptom, where are its definitions, callers,
  callees and cross-module dependencies?
- Given a prospective changed path set, what is the union of affected owners,
  contracts, critical flows and verification families?
- Which source snapshot and scope does the graph describe, and is its answer
  current, stale, partial, busy or unavailable? Can similar implementations be
  discovered through semantic/similarity relations?

The initial cross-link coverage must include every declared top-level component
and the complete active F0.6R3 chain: canonical work/assignment/schedule,
HOT/COLD driver, actor lease and inactive carrier, Minecraft adoption and
reconciliation, graybox projection, causal diagnostics, persistence/restart and
the native carrier/oracle. Missing governed coverage is visible; it is never
silently classified as unrelated.

## Authority and safety

- The engine reads canonical governance from the governance checkout and code
  from one explicitly selected implementation checkout. It reports both
  identities with every task context; a stale checkout-local copy of governance
  is never substituted.
- Index and caches are private bounded user state outside Git worktrees. No
  generated graph, vendor setup block, memory, hook output or binary is committed
  automatically.
- Source, paths, queries and graph data stay local. The ordinary query path has
  no API key and no source upload. Vendor update/setup/wiki/ADR/publication
  operations are outside the surface.
- Expose only the operations required for readiness, bounded search,
  architecture, code snippets, call tracing and impact. Arbitrary graph writes,
  project deletion and repository/config mutation are absent or disabled.
- Repository roots are fixed at process activation or selected from the
  declared current work context. Tool calls cannot browse an arbitrary host
  path. External paths and ambiguous project identities fail closed.
- Output, recursion depth, result count, input size, call duration, cache size
  and concurrent indexing are bounded. Partial results say that they are
  partial.
- The canonical `CONTINUITY.md` selects the active checkout through its single
  `Implementation: /absolute/path` declaration, resolved on each request.
  Content freshness is scoped to that implementation directory, independent of
  HEAD/staging changes or files outside the scope. Governance is read live.
- Keep the native persistent graph between sessions. Explicit `index` requests
  use the vendor's incremental pipeline when an existing compatible graph is
  available; do not delete its database to force a full rebuild. Use `moderate`
  mode, including `SIMILAR_TO` and `SEMANTICALLY_RELATED` edges and semantic search.
- Ordinary queries never synchronously trigger indexing. Static path/change
  context remains available without a graph. Stale graph results are labelled
  navigation hints; verify changed dependencies in current source. Refresh
  after relevant coherent edits when updated graph facts are needed, not per
  keystroke, before every test or as a task-completion gate. Missing/busy/failed
  indexing must not stop development. No always-on watcher is required.
- Index writers use one nonblocking OS lock. Source changes during indexing
  cannot stamp newer bytes as indexed; a concurrent query/edit reports stale
  hints rather than claiming current source facts. Limits and failed refreshes
  remain visible. Do not disable semantic edges without a separate evidenced
  decision and explicit disclosure.
- MCP tools are read-only from the repository's perspective and must not create
  interactive approval churn. Codex configuration uses a tool allowlist and the
  documented non-prompting policy for those tools.

## Agent workflow

For an unfamiliar or cross-layer task, request one bounded path/change or
matching task context. Read the returned canonical documents and exact source
anchors, then use graph trace or
impact queries only for the unresolved ownership path. Before an expensive
native run, confirm that the proposed evidence carrier spans the affected
critical flow. Check changed dependencies in source; refresh the graph only
when the conclusion needs updated indexed facts, without blocking the native
run merely because an unrelated graph portion is stale.

This is a navigation discipline, not a mandatory query count. Trivial local
work does not need the engine. A graph result is a hypothesis to verify in
source; it cannot override architecture, the active order, observed runtime
facts or a user product contradiction.

## Lifecycle

The CLI and the named `pale-mirror-context` MCP server expose the same bounded
operations, pin, selected roots, cache identity and freshness rules. The local
Codex connection points at the ledger-selected implementation adapter. Reload
the MCP connection after updating its launch configuration or running adapter;
verify actual reported scope and pin rather than assuming a reconnect worked.
A whole Codex session restart is not an indexing requirement.

The context engine is accepted only after it answers representative F0.6R3
ownership and caller-path questions against the current dirty worktree, detects
one deliberate stale/change condition, restarts cleanly from its persistent
cache and leaves no owned background process. This is a focused tooling smoke,
not another product proof campaign.
