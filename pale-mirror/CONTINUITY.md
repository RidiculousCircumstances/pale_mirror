# Pale Mirror continuity

Implementation: /home/rd/proj/pale-mirror-work/checkpoint-resident-fork-20261114/pale-mirror

## Assignment and authority

User authorized the architecture audit implementation, all 59 cards and 471
findings. Current agreed slice REC-01, HOST-01, DEL-02, NBT-01 and PRV-02 is complete. Original matrix stays pinned to 152fdf38e. Results are in
`docs/analysis/architecture-audit-152fdf38e/handoff/progress.tsv`.
Broad economy-development Goal1797168277 remains paused except audit work.
No push. Remote SSH source/config changes require an approved local patch.
Canonical governance controls technical contracts; preserve unrelated WIP.

## Current result

Clean detached implementation a076c809ae8d7c4423a956dd0032f98fec7722d9.
NBT-01 now uses decodeClaim/decodeWorksite/encodeClaim, removing duplicate paths.
Claim addresses require explicit LONG; malformed absent/STRING/INT values no
longer alias or coerce to zero. Format7 and valid records unchanged. All three
tables have zero/wrong-type/duplicate/address tests. PRV-02 removed two unused
private position overloads; registered codecs preserve negative XYZ/raw bytes.
Report handoff/nbt-prv-20261215.md. Earlier REC/HOST commit33baf9a59 follows.

Removed four unused types ClosedProjectionFence, PhysicalService,
FrontierPersistenceIo and StartupExposure, plus two unused stockObservation
accessors. Actual stock observation field, creation and tick advance remain.
Added direct current body-recognition coverage for owner, missing authority,
retirement with/without tombstone, current/stale/future generation and carrier
representation. Actual entity admission uses recovered body authority and
provenance, followed by the controlled-server firewall. Old helper's two
missing-tombstone modes were not a literal replacement for that active path.

HOST-01 traced durable PG owner acknowledgements, once-only native actuation
and complete metadata checkpoint after orderly owner stop. Canonical and
checkout architecture runtime_cost_boundary now describe this actual model.
The old shared bounded append lane was unused. Default actor mailbox is
unbounded; pool/stash/operation limits are distinct. Navigation cache is derived.
Source/body admission gates prevent unverified owned-object exposure.

Report `handoff/rec-host-20261215.md` contains source paths, comparison table,
limits, verification and delivery. Read-only reviewer
/root/eco_independent_review completed the host/dependency review.
All 28 add-on JARs match retained audit hashes, so retained static-reference
checks apply. Removed classes are absent from the packaged JAR.

## Verification and delivery

`build/architecture-audit/rec-host-series.log`: 36 scenarios, 34 pass, 2 fail.
All 15 NeoForge cases pass, including current body declaration, firewall,
stored-body custody, navigation and operation checkpoint. FrontierArchitecture
passes 10; FencedRecoveryState passes 9/11. Two unchanged scenarios fail before
transitions while selecting a resident from empty legacy HumanPopulation.
They remain present and need later test migration. FencedRecoveryState and its
lateLoad implementation were not modified.

`rec-host-guardrails.log`: architecture contract, isolation, portability,
workspace and debt checks pass; overall gate fails existing Java >250-column
lines and >1000-line files outside this slice. First style error is unchanged
PedestrianTransitionKnowledgeTest:104. New test maximum width171. Bounds unchanged.
`rec-host-package.log`: package/verifyPackagedJar PASS. Native kernel unchanged,
previous verified baseline-identical artifact reused with buildNativeNavigation
excluded because cargo is unavailable. No fresh Rust-build claim.

Latest NBT/PRV checks: nbt-prv-series.log39 scenarios,38pass/1fail.
Failure appendingRealAdjacentSourcesRefreshesPointIndexWithoutRenumberingOldPhysicalDeclarations
at WorksiteWitnessTest:180 selects a missing bootstrap deposit before ledger use;
nbt-prv-baseline.log reproduces it with HEAD ledger. New tests pass. Package PASS.
Prior REC/HOST limits above still apply. Fresh native Rust build still unavailable.

Delivery PASS. Installed SHA256
5b3911aafd94e00442b905e0ccf8470d869f7f4cb7b4b772ccd69c90f27561d5.
Service far-frontier-v3-live.service, PID623028 (Java623071), process
4b8a565c-5622-497a-ae6a-416a95dd6b4a. Runtime /home/rd/far-frontier-server,
world natural-causal-handoff-seed140-20261214, DB pm_main_causal_handoff_20261214,
worldInstance3b6f6706-4880-47a0-be14-44ab30f5b3d1. Normal all-dimensions save,
compatible resume without rollback. REGISTERED at143461, residents330 recovered,
failed0/conflicted0. Normal20ticks/s,20GiB cgroup. nbt-prv-deployment-verify.log
and nbt-prv-runtime-status.json hold latest proof. notBefore1797331797. First
verification before TCP bind failed visibly; post-start check passed. No task client, capture, test or
monitor process remains. Test server stays active.

## Earlier completed slices and limits

DEL-01 a2a253c0f removed two private overloads. FIX-01 650d03301 migrated seven
staffing scenarios to independent resident/economy/cultivation owners and
consolidated membership checks; grouped 43/43 passed. ECO-02 2dbf86bd7 aligns
accepted economy/stock publications and checks known charge identity/cap.
ECO-03 de1b33cb0 compares frozen portfolio inputs. Both baseline and bread>=2
choose bread32/grain32 OPTIMAL. Historic plan2173 input is incomplete, which
limits historical attribution only. Fresh settlement1 snapshot plan1007 at
105483 chose wheat254/bread89; old one-loaf symptom was not reproduced. This
historical-data limit does not block current architecture work.
Reports `handoff/fix01-eco03-20261215.md` and `handoff/implementation-20261215.md`.

Pack commits0c414c7/a8b377c introduced explicit compatible checkpoint settings;
11 boundary tests passed. C2ME runtime normalization returned settings to the
original fingerprint1a56965e... from temporary d49639fd... in the previous slice.
No pack/config change in this slice. Source and pack tracked clean, preexisting
pack .f0v-baseline preserved. Governance preexisting protocol/material-flow WIP
and original untracked audit artifacts remain outside scoped commits.

## Continuation

REC-01, HOST-01, DEL-02, NBT-01 and PRV-02 are complete. Select the next
connected cards from queue.tsv with dependencies/file overlaps. Preserve the
two stale recovery tests and one stale quarry bootstrap fixture for later maintenance. Full 59-card/471-finding completion,
re-inventory and final architecture comparison remain open. Previous economic
balance and sustained autonomous production remain unproved; development stays
paused. Last substantive report15December~10:52UTC covers five-card completion,
actual simplification, verification limits and fresh deployment. Next milestone
is a selected connected audit slice; full-program duration cannot be estimated
before remaining ownership/dependency investigations establish scope. No new game experiment is running.
