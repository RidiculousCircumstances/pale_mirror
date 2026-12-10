# Updating inputs of accepted production

Assignment: explain and correct delayed fuel replenishment, source8acc77da6.
Proof root: implementation `build/fuel-continuation-20261210/`; prior natural
Sunreach episode in `build/local-renewal-acceptance-20261210/`.

## Mapped chain and confirmed boundary

HouseholdFuelDemand computes grain-backed heat shortfall. Manufacturing's finite
choice selects sources/recipes and quantities. SettlementProductionPlanning
builds physical steps/allocations and raw shortfalls. Resource owner admits the
plan. Forestry reads only admitted rawRequirements, then selects workers/tools,
travels, extracts and delivers. Logistics/woodworking/oven effects retain their
independent authorities. A diagnostic heat deficit is not itself a forestry order.

Source counterexample: an accepted oven order loses heat/material backing. The
existing completionDependencies path computes the missing finite inputs. However,
resumeCurrent returned before projection without an idle unpromised station,
and returned after projection when no new station order was charged. Thus the
resource owner could retain an obsolete input plan until another production
order happened to be admitted. Fresh local renewal had the same idle-station
trigger and new-order-only adoption constraint.

Native: SunreachPlan1701 has rawRequirements{}; NO_TIMBER_DEMAND persists in WORK
at2520004..2521543. New localPlan1702 at2521564 introduces2oaklogs. Forestry admits
at2521867; workers reach TO_TREE2522804/2523308. This establishes the actual handoff
from a new economic publication to extraction, not a conclusion that all delay
was navigation or that the forest/tools were exhausted.

## Correction and scope

Current-stock projection may update inputs of retained work without opening a
new machine. It preserves the old recipe/source scope and remaining ceilings;
only a changed Plan reaches ordinary owner admission. Execution basis and
sameSupplyDecision dedup bound unchanged publications. The latter ignores only
burn-clock fields, retaining raw requirements, grants, step transitions and urgent
coverage floors; otherwise an unrelated stock update could republish heat drift.
Resource-admitted orders count before their station publication too.

A different source/fuel branch still requires a fresh captured local baseline.
Its trigger includes an existing physically unbacked order. Fresh adoption
projects completion obligations even if physical publications have not changed;
without new recipe charges it must add a positive raw requirement or increase
an assigned material/fuel quantity. Clock-only changes, identical advice and
reduced grants do not supersede the optional trade search. No new queues/pools.
Accepted supply-only continuations have an explicit counter and trace event.

Focused check: occupied only oven, real grain but lost fuel, positive old recipe
allowance. Projection exposes finite missing coal with no new recipe charges or
expanded ceiling. Initial CP plan already requested coal, so projection is a
changed current-supply plan, not new economic source work. A fully backed occupied
oven is not a renewal trigger; repeated/decreasing supply does not replace search.

Source12eff36b3 +6e894a4c4; focused checks PASS57s. Final packaged JAR verification PASS26s. Installed through pack scripts, exact checksum/process/world verified. This slice does not establish sustainable
forestry capacity, adequate regional production or completed trade.


## Native result and boundary of the claim

Installed6e894a4c4 SHA256387eb141707b70aed378ad30e45ed78cf81a4955f1b8106a4e2f9b8a774aa04f;
process9488963a-4b7e-4ce9-b8c3-8395e83ef7dc, same330resident world/DB.155s60TPS
functional probe, restored20TPS, capture closed, no stock/worker/order
injections. Retained proof `native-summary.json`, `supply-events.json`, rawtrace,
probe-timeline and graph/town snapshots in the proof root.

32 production-supply OWNER_ADMITTED events captured for Sunreach. Plan1715 at
2550831 and1716 at2551055 retain generation2,17bread and1coal-extraction process
allowance while publishing4coal raw need. These events count accepted input
refreshes without new recipe charges; they are not CP wishes or extra batches.
All12towns exercised supply continuations. The trace has2producer errors and is
marked incomplete (no sequence gaps/JFR data loss). Positive32admitted receipts
are direct evidence; absence of bread/coal output was independently checked in
observatory2550382→2559695:2cobblestone+1dirt extraction,1log consumed/4planks
produced,0bread/coal output. Error component/cause is not attributed. This proves the newly connected common
path, not a controlled latency gain or regional production balance.

Actual extraction made3 prerequisite cuts (dirt/cobblestone). No coal delivery or
bread output in this bounded window. First raw-fuel change in captured supply
receipts was coal4→oak_log1 at2558290/generation6. WORK ended2556000. Late mining
reviews show ordinaryWork=false; MiningWorkReview drains intentionally. Do not
attribute these returns to the fuel-plan change or report prerequisite stone as
coal delivered to the oven.

RO source check: mineralCapacity retains tools reserved by its own extraction
owner and tools carried by capable workers; ordinary reservation does not zero
capacity. Capacity credits confirmed cleared cuts, but does not read active
MiningJob.Work.progress or the worker's current position. An unfinished cut is
priced with full work/travel again; nativePending is a separate temporary filter.
followingCut can retain a same-output cargo, while dirt→coal needs unloading/tool
change. Forecast charges travel per cut, an approximate compensation rather than
an exact tool-return itinerary. These are forecast limitations, not proof of the
cause of generation6's choice. For that causal claim retain the choice capture's
coal process, first release/capacity and tool states before changing the model.

Scope closed: the two deterministic input-refresh/adoption blocks and a related
burn-clock publication loop are corrected, tested and deployed. Full timely fuel
supply through ore preparation and sustained baking remain unproved. No further
native wait, new source policy or resource injection was used to manufacture a
success. No new broad goal/push or unrelated service changes.
