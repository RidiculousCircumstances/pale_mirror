# Serena + Codebase Memory: acceptance and limits

Measured locally on 2026-11-13, canonical implementation
`/home/rd/proj/pm-f06r3-facility-lane-recovery/pale-mirror`.
Tooling checkpoint: `7fed043a7`. Game migration remained paused throughout.
Retained raw results, source controls and logs are in the owning ignored
`build/serena-cbm-quality-20261113/`; these are tooling checks, not game acceptance.

## Configuration actually exercised

- Pinned Serena 1.7.0, native LSP backend, bundled Eclipse JDT LS 1.58 snapshot.
- One native HTTP service on loopback; five simultaneous clients shared one
  JDT process. Canonical root is resolved at service start, not selected by a
  shared client's `activate_project` call. A checkout handoff requires restart.
- Project wrapper Gradle 9.2.1 and JDK 21. Gradle annotation processing retained.
  Import uses string arguments/JVM arguments disabling parallelism and the
  configuration cache, two workers, Gradle heap 2 GiB and JDT heap 3 GiB.
  The systemd process group has a 6/8 GiB soft/hard limit and CPU quota 200%.
- Project build properties and game sources were not changed. JDT autobuild is
  disabled. No game compilation, simulation, server/world or deployment change.
- Codebase Memory 0.12.1, moderate mode and semantic edges retained. Native
  resolver evidence is exposed; semantic result count uses `semantic_limit`.

An initial five-stdio-process configuration wasted memory and shared the same
Eclipse workspace. Native shared HTTP removed that duplication. An intermediate
disabled Codex section lacked a transport and was invalid; the corrected
section retains its URL even while disabled, and real MCP reload/calls passed.

The Gradle importer initially failed despite reporting `ready`. Its bundled
annotation-processor model tried resolving another project's configuration
without its exclusive lock. This matches the upstream
[JDT issue](https://github.com/eclipse-jdtls/eclipse.jdt.ls/issues/3807).
The import-only workaround uses native configuration, without a vendor patch
or disabling annotation processing. The supported argument types are strings in
the [official Java extension configuration](https://github.com/redhat-developer/vscode-java/blob/main/package.json).

## Source-derived navigation cases

Expected callers/implementations were read from current source, including
unqualified internal calls; regex search alone was not the reference oracle.
Numbers below are this small casebook, not repository-wide precision estimates.
Serena positions/snippet line numbers are zero-based; source readers commonly
display one-based numbers. Duplicate callsites are distinct from caller methods.

| Question | Expected from source | Serena observed |
| --- | --- | --- |
| Callers of `MeleePositions.rank` | 8 callsites in 5 methods | All 8, including internal `rankApproach` |
| Callers of `MeleePositions.rankApproach` | 2 methods, one in NeoForge | Both, including `FrontierV3OwnedGuardPlanning.Input.calculate` |
| Implementations of `DomainCommandExecutor` | `DomainCommandProcessor`, `DomainTransaction` | Both, across domain and NeoForge modules |
| `CombatEngagementPlanner.reconcile` overloads | World-state wrapper and explicit-facts method | Distinct signatures and `[0]`/`[1]` paths |
| Callers of each overload | Wrapper: 1; explicit facts: 2 | Correctly separated 1/2 |
| Exact missing symbol in a known file | No declaration | Empty result |
| Declaration in another project module | `CombatEngagementPlanner` from `EncounterPlanning` | Correct current file/type |
| External `PersistenceId` and JDK `MessageDigest` declarations | Dependency/JDK sources | Not returned; native backend filters locations outside repository |

Warm real-source queries took roughly 1–3 seconds; the first reference query
after the initial shared-server startup took 62 seconds. Clean import with the
workaround took about 47 seconds including baseline file polling. Five concurrent
clients completed symbol requests in 1.438–2.216 seconds with one owned JDT.
That sample's service memory was 2.75 GB, peak 3.42 GB (decimal). These are
observations, not bounds on all query latency or all future project sizes.

## Editing, freshness and negative controls

An isolated registered Eclipse Java project exercised native MCP tools:

- Rename one overloaded `value(int)` method across two files. `value(String)`
  and a string literal containing `value` stayed unchanged. `javac` passed.
- Replace only the renamed method body; verify actual resulting bytes.
- Add an external on-disk caller; the next reference query found both callers.
- Introduce a String-to-int return error. Both `javac` and Serena detected it;
  repair it and verify both become clean. This validates JDT's published
  diagnostic fallback, despite its unsupported pull-diagnostic request.

The first unmanaged-source controls yielded incomplete reference results even
when renaming found a caller. `safe_delete_symbol` then deleted a referenced
method. Unregistered/filtered source scope is a real limitation: an empty
reference set cannot establish safe deletion. The initial Codex exclusion was
lifted after the registered Gradle follow-up below; the scope limitation remains.
The registered-project controls above passed; they do not prove all unmanaged,
generated, excluded or dynamically dispatched sources are covered. A stale
fixture restart also produced an explicit out-of-sync rename error; it was
retained, not reclassified as a successful edit.

### Follow-up: native safe deletion in Gradle (07:47 UTC)

The initial blanket exclusion was broader than the evidence supported. A fresh
two-module Gradle 9.2.1 project used the same wrapper/JDK/import configuration as
Pale Mirror, with smaller heaps. The library declared `value(int)` and
`value(String)`; its dependent application called both, including an
`IntUnaryOperator` method reference to the integer overload. Native MCP checks:

- Refused deleting `value(int)` while direct and method-reference callers existed.
- After removing the direct caller on disk, still refused for `Target::value`.
- After removing the last caller, reference lookup returned empty. A new source
  file was then added in the dependent module; deletion detected that new caller
  and refused, without trusting the earlier empty result.
- After removing that new call, deleted only the unused integer overload.
  The String overload and its caller remained; deleting it was correctly refused.
- Each refusal preserved every Java source byte. Independent `javac` controls
  passed before/after the transitions, including after the successful deletion.

All controls passed; native deletion requests took 0.025–0.166 seconds after
import. The whole helper ran 17.430 seconds with 834.6 MiB peak accounting from
the transient user unit and exited. Raw requests, source snapshots, compiler
results and JDT logs are retained in `build/serena-safe-delete-20261113/`.
No main-project Java or game state was modified. This proves the configured
Gradle scenario; it does not establish reference completeness for excluded,
unregistered or reflective/dynamic callers. The tool is enabled again, with
source scope and resulting diffs checked as for other semantic refactorings.

## Codebase Memory comparison

Native one-hop inbound queries found all 5 distinct `rank` callers and both
`rankApproach` callers. The old facade's depth-four, combined-direction page
returned no caller rows for `rank`, because outgoing expansion consumed the
page. The facade now queries incoming/outgoing directions independently at
depth one, preserving each native completeness flag and resolver evidence.

The graph does not distinguish the two `reconcile` overloads. Its inbound union
included the two real external callers and the unrelated `CombatTransitions.apply`:
that method calls `CombatPositioning.require(...).reconcile(...)`, not the static
planner. It cannot represent the wrapper-to-overload call as a distinct overload
identity. Treat this as an ambiguity/false edge, not a proven direct dependency.

Outgoing `rank` examples also demonstrate false edges: stream `filter` was linked
to `FrontierV3StorageCommands.filter`, and stream `sorted` to
`FungibleResourceReadIndex.sorted`. Even `strategy: lsp, confidence: 0.95` is
Codebase Memory's own resolver label, not a JDT compiler proof.

Three preselected English concept queries gave these semantic file ranks in
the native candidate list before the final 24-result bound:

| Query concepts | Source-derived relevant file(s) | First file rank |
| --- | --- | --- |
| combat encounter participants readiness attack wave assembly | `CombatEngagementPlanner`, `EncounterPlanning` | 30; second absent |
| persistence identity owner world subject hash | `OwnerPersistenceIds` | 7 |
| resident meal seat reservation dining furniture | `ResidentMealProcess`, `SeatProcessModule` | 13; second absent |

None of the three had an expected file in the first five. Two had a relevant
file within 24 candidates. These are three task probes, not a statistical
benchmark or evidence that all semantic/similarity edges are useless. Keep
semantic search enabled, inspect lexical/path results too, and verify candidates.
The existing `impact` facade still supplies filename/code hints plus governance
routing; it is not a complete transitive change-impact calculation.

## Working practice

Use Codebase Memory for ownership/context discovery, analogous code and bounded
graph/semantic candidates. Use Serena on the located files for exact Java
declarations, overloads, references, implementations and targeted edits. Read the
actual source and review resulting diffs; use the applicable build for correctness.
Do not scan thousands of Java files for a known symbol path. Do not infer absence
from empty, partial, stale, filtered or truncated output from either tool.

No new Java game tests were added. The existing focused context Python suite
was rerun; substantive new acceptance came from real providers, source-derived
reference sets, concurrent clients and isolated edit/error controls.
