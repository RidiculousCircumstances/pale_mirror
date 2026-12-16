# Final current-owner regression restoration

The scoped read-only review found a real cleanup error in the first
`final-family-closure.tsv`: T2174 had been described as a global-worker adapter.
It does not require a global actor. Its `TurnoverPreparation` cursor is used by
current owned guard search/patrol through `GuardSearchSelection` and
`GuardPostSelection`. Inline turnover checks are not a substitute for its
one-work-unit yield and changed-unfinished-query refusal.

T2174 is restored as REBASE, using the existing declared depot egress fixture
(seed41, same setup as `ServicePointGeometryCacheTest.remoteChangeReusesServiceGeometryButLocalObstructionRemovesAnExit`).
An empty kitchen waiting area no longer prevents the intended assertion.
It retains the one-unit slice, pending-query refusal, eventual same-query
completion, positive exact service egress and negative remote surface.
The current method name refers to service egress; `method-transfers.tsv`
keeps the original stable identity.

T2176's immutable-declaration and foreign-access refusal is also restored as
REBASE. It supplies current explicit independent `ActorActuationFacts` to
`fromOwned`, rather than dereferencing an absent aggregate actor. The earlier
clearance must stay immutable when a real new storage declaration appears;
foreign declaration lookup must still fail. No production API or validator was
changed. Both restoration results are recorded by the final focused component.

One additional confirmed obsolete hive-only method, T2360, is DELETE:
`fullHistory` requires `seedNests().getFirst()` and constructs
HIVE_EXPAND_INFECTION/SPREAD_INFECTION_CELL. That lifecycle was explicitly retired,
not temporarily broken. Its private fixture is removed with it. The existing
`unchangedOwnerDoesNotScanQueueAndMissingUnrelatedSubjectsAreNotRepaired`
remains enabled; current kernel transaction/replay checks remain.

The complete main command runs snapshot2987504c1. These two restored checks and
the remaining strategic negative are verified separately after it. Existing
main method bodies and production dependencies are unchanged by this final
patch. Final result tables distinguish the full-command snapshot, focused
source snapshot and current source projection. A removed method's old FAIL is
never converted to PASS.

`methods.tsv` is the current source disposition. Earlier per-method maps are
historical evidence; superseded rows are explicitly marked. The reviewer
confirmed existence of replacement classes and absence of deleted fixture
references, not equivalence of every assertion. No blanket preservation or
full green claim follows from that review.
