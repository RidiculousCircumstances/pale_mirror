# Navigation history and remaining native case — 12 December 2026

Question: did the current delay arise from a recent navigation change, rather
than an old limitation exposed by different terrain or resource locations?

## Source comparison

- `ad7d68d9c` (6 October), the original HierarchicalPedestrianSearch, first
  searches connected region/components to the destination, rewinds that whole
  connection, then refines cells. This dependency predates current actor and
  geography advice changes.
- The parent of `a3a035915` already returns SEGMENT_READY while refining a
  complete discovered itinerary. The 27 November change connects bounded
  activity/body continuation; it does not make initial connection discovery a
  rolling-horizon search. A 64-surface output therefore does not imply a small
  discovery footprint.
- `e74210c51` (5 December) introduces the separate local-place network. Its
  candidate whole corridor can produce a physically checked prefix before the
  rest is validated. This remains true in current PlaceSearch. Do not assume all
  backends grant the same strength of ultimate-connection evidence merely
  because their result is SEGMENT_READY.
- Before `54d3ca1ae` (5 December), local-place exhaustion was returned by the
  enclosing hierarchy. That change retains the same request and escalates to
  exact physical search. A quick former FORECAST_EXHAUSTED was not a completed
  route or proof that the old economy successfully used the same resource.
- `9631a2235` and `fefbd0c6a` (11 December) correct scoped/capped local failures
  which could otherwise be mistaken for a global failure/wait. They make some
  requests continue to exact search instead. In the current native image,
  place preparation itself consumed 2,011,822 work before exact refinement.
- `f5206bcb1` through `ee660f9f8` add optional geographic ordering, not a new
  physical traversability requirement. Existing matched ee75/current replay
  already failed to finish the saved native request at 12M work. These changes
  have not established a native completion improvement.

## Actual native result

Same geographic world natural-joint-food-seed140-20261208, namespace
7248c987-6f98-4b2e-9dd4-b6070124a6ed, Southgate (9). On deployed ee660 query
766941394, origin (1777,80,3140), 1761 target contacts, regional advice READY
with186 preferred tiles; exact search still8,863,161work and no meeting.
This was not an unconsumed callback: preparation ran and widened its window.
The complete activity capture9b7e9f97-52f5-459d-b316-d345410d8774 records tool
pickup/return cycles with no placed forestry output in its window.

The single older selected goal(1769,67,2783) and the 1725-contact query417492
must not be presented as the identical query/actor. Retained replay geometry is
forFrontier/VILLAGER, not an exact live facility permission snapshot.

Checkpoint5546125 bounded exact local probes: forward32768nodes/989108work,
reverse32768/2753037; no route, no shared reached node, neither closed. The actual
417492 target set likewise has no route within32768nodes/883454work. These
refute an easy small local witness, not global reachability. A prior equivalent
forward probe already existed; repeating it supplied no new causal explanation.
Do not keep repeating larger bounds in place of a discriminator.

## Remaining mechanism question

Native GeographicTravel.estimate(movement=false) joins dry128-cell centres
without checking the intervening footprint. Navigation currently consumes this
full polyline as advice. Diagnostics show passages=0/detours=0. A READY hint is
therefore not even evidence of an uninterrupted dry coarse path. This is a
source-proven quality limitation, not yet proof that this exact hint fails on
water. Before changing its producer, retain the actual chosen points and check
one real arc using the existing passage checker.

Do not blindly return a speculative movement prefix through the general
admission API. The body can preserve the ultimate goal and physical custody,
but this alone neither proves destination access nor prevents revisiting a
blocked approach. If the actual corridor can be connected leg by leg, reuse
those checks to construct its connection; if a particular leg fails, diagnose
that leg rather than move the resident to the failure and claim progress.

Raw evidence: implementation build/route-guidance-root-20261212. Diagnostic-only
037619753 retains at most32 actual advice points, without rereading geometry or
rerunning its producer during inspection. Same-world compatible deployment
receipts are under that proof directory/inspection.

## Observed bad advice and implementation

Diagnostic037619753 nativequery1295294966 at5570559, same Southgate start,
retains the exact full polyline:
(1777.5,81,3140.5)→(1856.5,72,3008.5)→(1856.5,68,2880.5)→(1769.5,68,2783.5).
Existing footprint checker on captured checkpoint5568883 finds191 known-wet
columns/0unknown on the final connector; the middle centre arc is clear. The
first connector has1known-wet column. This is actual selected bad advice, not
merely a hypothetical dry-centre graph counterexample. See inspection/
selected-advice9.json, selected-corridor9.tsv, selected-arcs.log and input hashes.

cfb37fa04 changes native navigation advice to retain its proposed corridor and
check one link per grant via the existing shared passage/detour producer. Pending
retains the proposal/index and exposes the existing readiness future. Ready legs
are accumulated; a rejected connector is recorded query-locally, while rejected
centre arcs use existing coarse exclusions/field reconsideration. Reset discards
all old prefix points. Connector roles are two primitive flags retained during
polyline construction; ordinary trade quotes do not allocate extra per-edge
objects. Hint.continuing distinguishes runnable progress from an external wait
and terminal unavailable advice. Retained cursor memory is charged.

33 selected checks passed (18 guidance/knowledge,5 native cursor/field/orientation,
10architecture), package verified. This establishes connected producer plumbing,
wait/reconsideration and no old-prefix splice, not native forestry completion.
The existing passage checker uses generator columns, not captured native block
facts. Its refusal/repair of the observed river connector must be observed live;
READY cannot be described as excluding all native features/modified water.
Same-world compatible delivery and next observation are in proof/refined.

First cfb37 native observation5579729..5582558 is NOT a test of regional advice:
ordinary window was FREE, no new forest production was admitted. The captured
selected393916629 had a local (regionalStage NOT_REQUESTED) hint; its unchanged
snapshot is not an active stall. Resident9-11/forest537 was draining retained
work;9-10/538 returned its tool with0timber. Trace is complete1301events and
includes15wheat/1bread transfers, which are unrelated existing logistics outcomes.
Do not attribute them to this fix. Next morning is reached with chronological
COLD tick acceleration, followed by ordinary20TPS observation.

## Native refinement cost and final correction

The cfb37 morning trace5592626..5595902 is complete3596events. Noel Reed9-11/job537
resumed retained work, actually extracted4oak logs and delivered them: extraction
5592787..5592879,TO_STORE5592888,DEPOSIT5594606,delivered5594615. This is a different
retained reachable tree, NOT resolution of the original wide north-bank request.
The same trace contains new539/9-10 pickup→TO_TREE and wide searches.

Native coarse validation DID reject river crossings (NAVIGATION_ADVICE_EXHAUSTED)
but revealed a bad critical-path design in cfb37:218fieldbuilds/473passages/
416exhausted detours/41excludedarcs by5594259, and one advice stage took about a
minute before physical discovery continued. Queries321302354/641810314 then
reached forecast exhaustion; another461234538 grew to12.14Mphysicalwork. This is
not evidence of an improved complete route and must not be presented that way.

Finalc9178da01 fixes that shared protocol. Optional regional preparation never
becomes physical preparationReadiness; while its future waits, primary physical
search advances. Only one selected forecast corridor is checked per advice;
refused/externally obsolete advice terminates as optionalNO_HINT, preserving
exact fallback. Late preference rescans deferred candidates under the existing
budget and leaves already queued ordinary nodes valid (not an immediate full
priority reorder). Closing retains shared producers; no private callback can
resurrect a terminal query. Tests prove physical progress during an unready
producer and real path completion after late advice/both frontiers progressed.
37selected checks passed, package verified, deployedsameworld; receipts in
proof/nonblocking. Full native wide-route improvement stillunproved.

Latest user expands allowed movement to swimming up to64continuousblocks
(final correction replaces32). That changes the strictly-dry problem, not an
A* optimization. See water-crossing-20261212.md for the mapped production boundaries.
