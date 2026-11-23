# Engineering technical contracts

Task-specific technical reference, not a workflow checklist or historical stage
gate. Read the affected sections and linked contract when the boundary changes.
`architecture.yml` owns component boundaries; current source establishes which
implementation is active. Historical class names/orders do not require restoring
retired machinery or crash guarantees.

## Authority and ownership

- Every long-lived mutable fact has one owner, explicit identity and cleanup/
  retention policy. Cross-owner discovery occurs at admission; continuation uses
  retained exact typed relations with one canonical owner. Relation indexes and
  projections are read-only. See [domain relations](frontier-v3-domain-relations.md).
- Shared execution, navigation, custody and recovery owners consume typed domain
  capabilities; they do not inspect a consumer's job/recipe/cursor to decide its
  business outcome. Composition registers implementations. Moving those branches
  into a neighboring helper does not establish a neutral boundary.
- Authority-bearing owner, kind, role/schema, capability and epoch are declared by
  their producer at the first admissible boundary. Do not discover missing types
  from ID prefixes, coordinates, runtime classes, payload shape or collection
  membership, including deterministic single-candidate defaults. Validation of
  an already declared relationship is permitted. A closed registry validates the
  exact declared tuple; missing, duplicate, mismatched or unsupported declarations
  fail visibly before dispatch/mutation. Read-only labels cannot become authority.
- Durable tags are explicit, stable and non-reused; never persist enum ordinals.
  Reject incompatible schemas at the version boundary rather than inventing a
  migration or heuristic repair. Cover substantive wrong/stale/duplicate authority
  and recovery cases through the affected composition, reusing valid tests.
- Domain state owns semantic history; Minecraft observations establish actual
  physical facts under exclusive custody. Projection is not permission to
  overwrite an unclassified player change. Recognized disruption has an owner
  and continuation/abandonment path; isolate ambiguous drift as a reconciliation
  conflict. Quarantine the whole instance only for canonical invariant or
  persistence corruption, not an ordinary blocked task.

## Module and extension boundaries

- `pale-mirror-domain` is pure Java: no Minecraft, NeoForge, adapter, persistence,
  wall-clock or random API imports. NeoForge integration belongs to
  `pale-mirror-neoforge`; experimental adapter APIs do not expose internals.
- Register one declared owner for a new executable process/capability; do not
  add competing manual dispatch/tick paths. Change owned state through its
  update boundary, not by reconstructing the whole world outside bootstrap/
  hydration. Keep test fixtures/profile selectors out of production artifacts.
- Tunable cadence, gains, radii and costs belong to the persisted hashed
  `FrontierRuleset`; code constants are for algorithmic invariants/safety maxima.
  Do not silently alter recovered-world rules through a binary update.
- [Architecture audit](frontier-v3-architecture-audit.md) and the implementation's
  architecture debt checks describe actual findings/ceilings. Do not raise a
  baseline just to hide a failing gate; resolve its applicability or make an
  explicit architecture change with rationale and affected verification.

## Physical execution and movement

Apply [execution semantics](frontier-v3-execution-semantics.md) and
[goal navigation](frontier-v3-goal-navigation.md) to the changed lifecycle.
One live physical custodian excludes competing COLD mutation. Unknown geometry
is not exact knowledge. Preserve subject/authority checks across interruption,
release, unload, HOT/COLD handoff and recovery; a save intent is not proof of a
jointly saved Minecraft/database effect. Use the active checkpoint architecture,
not retired per-operation WAL machinery.

All target-directed HOT pedestrian callers use the shared goal navigator, with
typed semantic targets, known geometry and true hard bounds. They do not drive
parallel actuators, cancel someone else's path or infer entrances from fixed Y,
compass direction or center offsets. Advisory corridors are not hard bounds.
Station gestures/gravity do not own routes; intermediate arrival is not task
completion. Same-goal refresh retains progress rather than cancelling its parent.

For retained topology families, COLD advances the edge/cursor and HOT confirms
that cursor from observation. Goal-migrated families retain the semantic goal;
the registered provider owns local movement, not another strategic goal or hidden
canonical per-block cursor. No teleporting/skipping work. Pedestrian and rail
capability graphs remain distinct without duplicating cargo/movement authority.
Changed terrain-sensitive behavior needs evidence on non-flat and obstructed
geometry; choose existing or focused fixtures according to the actual change.

## Materialization and evidence

[Materialization completeness](frontier-v3-materialization-completeness.md)
distinguishes canonical state (M0), physical endpoints (M1), continuous HOT
execution (M2) and player comprehension (M3). Claim only the demonstrated level.
Loaded duration-bearing work visibly uses its exact worker/team/machine/frontier;
ambient motion, a board or final stock alone does not prove M2. One-turn physical
execution is appropriate only for a truly atomic interaction with exact subjects,
inputs and target present, not as a shortcut for a duration-bearing process.

For applicable player-visible lifecycle acceptance, use
[runtime verification](frontier-v3-runtime-verification.md): correlate the exact
subject's progress/terminal outcome and preserve evidence of unexplained stalls,
divergence or missing observation. Read-only verification must not repair or
advance its subject. Exploratory inspection has no formal promotion prerequisite.
See the [diagnostic contract](frontier-v3-diagnostic-plane.md) for diagnostic claims.
Native fixture positions/writes must fit the actual decoded template envelope;
far offsets can interfere with neighboring GameTests. Visual frame barriers use
the existing pilot capture/settling protocol; ordinary player actions do not
substitute for an acknowledged fresh image.

A raised scene/active-mob limit needs reproducible same-seed cost/memory evidence
and valid lease/actor/cargo ownership, not TPS alone. Ordinary bounded fixes do
not inherit a limit-raising campaign. Use relevant JFR evidence for attribution.
