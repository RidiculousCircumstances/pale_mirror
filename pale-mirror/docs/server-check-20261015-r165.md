# R165 live server check — 2026-10-15 22:18–22:24 +05

Initial read-only investigation requested by the user: queues, performance, economy,
and unexpectedly small commercial cargoes. No product changes, deployment,
restart, fast-forward or test-client launch. Existing human player `rd` online.

## Subsequent authorized repair (R166)

- Theo6-11 retained contact is the exact fixed chest at (-77,61,2), with
  clear body volume. Captured detailed geometry lists that support, while
  ordinary transit correctly excludes it. `geometryFrom` returned too early
  on `knowsSupport`, skipping its existing retained-origin exception. The
  provider now distinguishes known support from allowed support. Departure
  remains exact and collision-checked; destination permission is not opened.
  Saved live tick128601 now yields legal adjacent departures without changing
  actor state. Regression includes actual fractional chest shape, snapshot
  recovery and rejection of the reverse route onto the chest.
- Northwatch's long queue progressed to one active meal at126601 and three
  at135438. Earlier waiting is real, but a permanent coordinator deadlock is
  not established. No speculative reset or queue rewrite was made.
- Aged nonurgent demand may dispatch a preferred lot or its entire smaller
  remaining need. Old order age alone no longer dispatches each newly
  available unit of a large shortfall. Actual supply deadlines still allow
  small shipments, and compatible small items can share a useful manifest.
- Pure `ProcurementBudget` derives spending envelopes from current purchase
  needs, participant price limits and supply deadlines. Earlier deadlines
  protect money from later needs; optional expedition contingency uses only
  money left after current purchases. `EconomicLedger` remains sole owner
  of real holds/payments. Existing committed voyages are not retroactively
  confiscated; their budgets retire normally. No new currency or debt.
- Economic projections are reused only for the identical immutable state and
  participant declaration, bounded to64 entries. A draft mutation/recovery
  invalidates reuse. Resource validation aggregates compatible stock once per
  account rather than scanning all its lots for every claim; exact custody,
  aggregate/pinned reservations and physical binding checks remain mandatory.
- Focused timing on the same saved tick131801 (857lots/35claims/108accounts):
  full ledger construction mean1.284ms before versus0.568ms after over30
  measured calls following10 warmup calls. This is a narrow local measurement,
  not a measured whole-server speedup or attribution of earlier2s stalls.
- Evidence: implementation build/r166-departure.log; r166-stuck-after.txt;
  r166-economy-tests.log (69/70 then mixed-manifest fixture correction);
  r166-final-focused.log (corrected mixed case, projection/funding/supply,
  guardrails, adapter compilation PASS10s). r166-package-recovery.log PASS1m2s:
  expedition lifecycle/recovery2 plus architecture7 tests, packaged JAR and
  architecture contract. All task builds ended. No full aggregate/native
  campaign; known unrelated full-suite debt is not reclassified.
- User authorized local commit and deployment on2026-10-16. Source commit
  `cbc6137ef65c408f0c74766a2df675c238098bf9`; no push. Release assembled and
  packaged-JAR verified from clean detached worktree
  `/home/rd/proj/pm-release-r166.oP8M9D/source/pale-mirror` (11s).
- R165 had stopped at05:18:48(+05),tick598593: nested expedition supply custody
  identifier exceeded SubjectId length when a buyer-collection trip assigned a
  born resident. Supply claim/account composition now uses existing bounded
  `StableCorrelationIdentity`; relationships remain explicitly retained, not
  inferred from spelling. Maximum-length parents and distinct revision/member/
  slot identities verified, together with two complete expedition/recovery
  cases and guardrails (`build/r166-crash-regression.log`,PASS1m11s).
- Read-only actual snapshot+WAL recovery with new code PASS atrevision1671456,
  tick598593 (`build/r166-live-recovery.log`). This verifies this deployment's
  retained tail, not arbitrary historical replay across funding-policy changes.
- Same world retained: `frontier-v3-navigation-r164-20261015`. Preflight and pack
  validation PASS. Installed SHA512
  `d5203a24ff0e1124f366fc484515717e898347e0416ae4cfd82045fdb9a34ef955ae1704fd35889c419c2af085295bc193e26c397852c5b8eb5ae725b7c616e0`.
  Service start08:16:26(+05), invocation`d476f71d6daf45bea497f118a76b9b1a`;
  Initial readiness was transient: at08:16:55,tick598597,Theo's newly available
  departure failed reducer acceptance. Producer bound the actor navigation
  profile; meal reducer used unprofiled departure geometry, whose default edge
  check misread the detailed raised contact. Fixed exact consumer binding via
  `.forActor(state, meal.residentId())`; no permissive fallback or route bypass.
- Follow-up commit`08990d0fbd454aafea6a2ad4eecac43963ae6b31`. Meal navigation
  regression suite PASS7s; new captured chest/adjacent shape scenario verifies
  accepted route replay with an empty planner. Actual live snapshot+WAL
  recovered atrevision1671537/tick598597 and Theo's plan+reducer PASS offline
  (`build/r166-live-meal-recovery.log`). Detached JAR verification PASS1s.
- Final artifact SHA512
  `62a075212b1198b4b7085d7e4508cef0180a77fff141c15fb51b5c0b2f0ce830049706a3035b673f511930139b42a424231bc193ba202a21f694c63dd160c263`.
  Same-world restart08:21:09(+05),invocation`827a5ac59c56452980cec569e86eb995`.
  Fresh deployment verification PASS;wrapper2321208/Java2321232,port25565.
  At08:23,tick600107 Theo reached food,consumed it and resumed WORK:
  NOURISHED/satiety996,mealNONE. Actual departure changed from(-77,62,2)to
  waiting pocket(-105,64,6)before final depot approach; no reset/teleport.
  No new quarantine/error. One startup2180ms warning; latest64hostturns
  mean11.43ms/max46.38ms,readyLag0,3active/3waiting searches. These bounded
  observations are not a whole-server speedup benchmark. Summary retains
  one awaiting-review historical incident; no whole-world green claim.
  Evidence `build/r166-after-deploy-{1,2,3,final}.jsonl` in implementation checkout.
  Source clean; pack tracked clean,unrelated`.f0v-baseline/`preserved.
  No push,world reset,client update or native visual acceptance claim.

## Identity and evidence

- Source `31d2b1d1`, implementation
  `/home/rd/proj/pm-f06r3-facility-lane-recovery/pale-mirror`, clean.
- Service `far-frontier-v3-live.service`, invocation
  `596f497b7e5846bd8b22d91c4026c674`, wrapper1200512, actual JVM1200536.
- World `frontier-v3-navigation-r164-20261015`; unchanged R165 deployment.
- Evidence in implementation `build/`: `r166-economy-first.log`,
  `r166-economy-last.log`, `r166-live-detail.jsonl`, `r166-live-last.jsonl`,
  `r166-northwatch.jsonl`, `profiles/r166-server-check.jfr` (30s).
- Offline probes decode complete periodic snapshots only, not the live WAL
  tail. Each output names its exact snapshot/tick. They are historical samples,
  not current-write authority. Live RCON corroborates active waits and progress.
- Existing EconomyHealthRead and ignored ServerEconomyCheck read snapshots.
  No permanent tests or runtime instrumentation were added.

## Findings

1. **No global stop or current planner overload.** Live instant112968→117958,
   zero retained required/scene/inventory conflicts and incidents. Three sampled
   planner states had1–2 active local searches, zero deferred/distant backlog,
   oldest1–2 planning turns. Completed searches22747→24668 by116568. Ready
   schedule lag0; approximately1000 scheduled items are mostly future deadlines,
   with44–53 held actions. A green conflict verdict is not a progress verdict.
   Physical journal write queues all zero at116568; acceleration disabled.

2. **Intermittent performance cost remains.** Vanilla/NeoForge at22:21:03 report
   20TPS, ~3ms/tick (vanilla100sample p99=6.5ms). The separate PM instrumented
   through-post windows show ~15.9/20.7/18.5ms mean, recent maxima96/105/43ms;
   lifetime maximum1.788s. These instruments cover different intervals and must
   not be substituted for one another. Four keep-up warnings since restart,
   latest22:13:39 ~2055ms/41ticks behind; no new crash/error found in this window.
   JFR864 Server-thread execution samples: GoodsParticipantProcess.plan193
   (~22.3%, inclusive), GoodsTripPlanning candidate reservation at line53 accounts
   for104, transaction validation95 (~11%). Native traffic/path clearance also
   appears. Source confirms each speculative goods reservation builds/validates
   resource-ledger drafts. These are sampling shares, overlapping, not causal
   attribution of the earlier two-second peaks or a measured speedup. GC pauses
   max56.1ms in this capture; no multi-second GC shown. Navigation worker threads
   have322/279 samples. JFR completed normally; no recording remains.

3. **Tiny trips are real, not a display of one parcel in a large caravan.**
   Snapshot114801 has a one-member, no-animal Redwillow→Southgate mission
   `c1b9460a7c75f2b5494605220330689d` carrying exactly1 cobblestone; multiple
   other one-member missions carry4–9. Redwillow→Clearwater has four separate
   missions of6 cobblestone each. One mixed Stonefield→Southgate mission carries
   13stone+4coal with2 people; Sunreach→Hearthvale carries64wheat. All26 active
   missions at that sample lack a transport animal. Trade does complete:
   retained stone receipts increased23/236items to27/279items by117401. Retained
   history is bounded, not lifetime statistics; receipts1+63 may be one64 trip.

4. **Batch dispatch has an explicit source-level escape hatch.** Actual rules:
   stone preferred lot64/trip128, wheat/bread32/64, coal4/8; maximum wait12000ticks,
   four cargo stacks maximum. TripDispatchPolicy.assess accepts MAXIMUM_WAIT
   before testing volume, for any positive quantity. GoodsTripPlanning derives
   wait from the original buy order expiry minus lifetime. GoodsTradeOrder.commit
   preserves expiry after partial commitment. Thus an aged remaining demand can
   dispatch each fresh small seller surplus without a new accumulation window.
   Single-kind stone has no consumption/production emergency in this content.
   No fixed transport cost is supplied to ProcurementSelection (ZERO); seller
   delivery also carries zero buyer worker-time, so small remote offers are not
   penalized for the seller's real trip overhead. This is not a stack-limit bug.

5. **Liquidity and reserve priorities need attention.** Snapshot117401:
   Dawnbridge balance/free0.852569, Mossbrook0.652324. Redwillow balance152.337556,
   all152.337556 held as expedition budgets/free0; Stonefield holds100 in
   expedition budgets, Northwatch70.657705. Clearwater balance92.841499 but
   contract holds92.144715/free0.696784. Sunreach balance100.969359 but free0.378540
   after40 expedition and60.590819 contract holds. Distinguish spent balance
   from reserved cash. ExpeditionFundingAuthority requests optional contingency
   despite complete round-trip food provisioning; allocation takes available
   money up to the per-trip ceiling without a protected treasury floor. Many
   tiny trips multiply this hold. Public stock policy also targets192stone for
   every town, including non-producers, alongside food inputs. No dedicated
   protected essential-procurement cash budget exists in the inspected path.
   Long-term death spiral is a risk, not established by this short observation.

6. **Confirmed prolonged food-route refusal in Hearthvale.** Theo Wells,
   resident:6-11, body(-77,62,2), meal claim from104542 remains MOVE at116569,
   satiety519→504,138 usable bread. COLD, no movement order; due retries continue.
   Exact retained reason: NO_PATH:retained departure has no bounded known
   continuation. Producer localized to KnownPedestrianRouteKnowledge.localMovementTo;
   exact geometry/contact cause not yet diagnosed. Not global queue congestion.

7. **Northwatch food-service progress failure.** At117958,13 hungry/13 active
   meals,74bread/61usable. Residents1-4,1-26,1-28 are at waiting pockets, MOVE,
   serviceAvailable=false, held due actions113229/114995/114899. No movement order;
   route diagnostic PLANNING_NOT_REQUESTED is not proof of a running search.
   Resident1-4 retained meal started112884, >5000ticks earlier. Exact service
   blocker/release/wake cause still needs investigation. Other towns do feed:
   Ironmeadow8-11 changed to NOURISHED at115276 during the inspection.

Additional observability limit: `inspect process settlement:9` returned
`response_limit`, so full participant evidence required bounded snapshot queries.

## Recommended next scoped work (not implemented by this check)

- Diagnose/fix Northwatch service turnover and Theo's exact departure geometry.
- Separate replenishment-demand age from per-route shipment accumulation;
  aggregate small non-urgent outputs, price trip overhead and retain a deliberate
  finite small-load escape rather than a permanent age bypass.
- Protect essential procurement liquidity and size optional expedition
  contingency against actual itinerary need and treasury policy. Keep single
  money/resource authorities; do not mint money or remove legitimate reservations.
- Reduce speculative goods-draft whole-ledger scans/validation and repeated
  supply projections while retaining publication invariants. Attribute tail stalls
  separately before claiming the profile explains each old keep-up warning.

No broad test campaign, runtime mutation or release claim. Source clean; pack
tracked files unchanged, unrelated `.f0v-baseline/` retained. Governance historical
WIP preserved; this report and a short continuity update are the only task docs.
