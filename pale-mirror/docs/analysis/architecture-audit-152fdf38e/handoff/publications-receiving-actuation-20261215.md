# PUB-01 / LOG-01 / ACT-01 · 15 December 2026

Base626369a8dc51120681ad02a8edb68d7865f94d3c.
Result e72b3120d54c0198c30205a2d8d70574504cb404, verified and deployed.
Original matrix/queue152fdf38e remain unchanged.

## PUB-01 · S402,H12

The same Directory actor now has two named private static handlers. The actor
passes its existing finance/owner-map/bindings/ready references; there is no new
owner, dispatcher, mutable state, event family or general publication framework.
Finance and trade policies remain separate. Finance reads before, applies the
publication, checks that it was adopted, then wakes distinct payer/payee economy
and trade consumers for previously unaccepted receipts. First publication does
not replay historical receipts. Trade applies the publication, wakes old/new
group-consumption economies in that order, handles old/new native participants,
then wakes trade and ready. TransportPublished/notifiedMissions are unchanged.

Both extracted bodies match their original event lambda bodies modulo whitespace,
projection parameter name and returning the existing actor behavior. Receipt:
implementation build/architecture-audit/pub-source-equivalence.json. No callback
or predicate moved across publication; no new volatile or early business read.

Three permanent tests invoke real handlers with real publication handles and
observe existing queues and ready callbacks. Reflection is only the test entry,
not private-field inspection. Cases cover first/repeat/stale finance publication,
new hold+settlement receipts with distinct parties, economy-before-trade within
each party, trade first/repeat/stale, old/new group consumer, and opening/closing
a retained courier with native wake of its actor. Ready sees the applied state.
Queue counts alone cannot prove attempted-enqueue multiplicity because queues
coalesce; exact source equivalence supplies that part of the proof. No claim of
concurrent atomic publication of different owners is introduced.

## LOG-01 · H07

FrontierV3ReceivingCapacity owns only the pure receiver admission choice. The
caller retains the current stock/source snapshot and lazy COLD measurement and
station-fuel decision. No state/cache/new receiver owner. Onward approach/wake
and application only after REACHABLE during TAKE of Materials stay unchanged.

| Fact | Readiness / receiving reason | Further reads |
| --- | --- | --- |
| Missing source | UNAVAILABLE / READY | None |
| CONFLICT | UNAVAILABLE / READY | None |
| HOT | REACHABLE / READY | No COLD or fuel read |
| COLD not permitted/loading/leased | WAITING / SOURCE_PUBLICATION | No capture |
| COLD capture unavailable | WAITING / SOURCE_PUBLICATION | Capture once; no fuel decision |
| Confirmed sufficient room | REACHABLE / READY | Capture once; no fuel decision |
| Insufficient room, confirmed station WAIT_FOR_CAPACITY | WAITING / CAPACITY | Capture then station/fuel decision |
| Insufficient room, no such wait | UNAVAILABLE / READY | Capture then applicable station decision |

Three permanent tests cover these branches, exact occupied slots and laziness.
Existing receiving continuation and CargoReceivingRules tests retain recovery,
local wake versus far forecast, full receiver and withdrawn wait obligations.
Missing source in onward remains different: known installed source without a
publication may wait there; it was deliberately not folded into this decision.

## ACT-01 · H11,D071,D079: retain existing adapters

Research is complete; no new helper or altered reads are justified. Current
shared pure assembly is already ActorActuationFacts.owned. It does not make two
independent publications atomic. A second wrapper would not solve that problem.

| ID | Current source and guards | Decision |
| --- | --- | --- |
| H11 | ResidentEconomy.facts:338 reads lookup→failed→authorityView→bodyView; ResidentHandle.actuationFacts:88 reads bodyView→authorityView→failed. Both assemble via owned. | Keep distinct read sites; delegation changes volatile order. Unknown actor/missing publication stays empty. |
| D071 | OwnedCargo.sourceActorCurrent:237 and ResidentEconomy:442 both short-circuit exact body-state equality→exact authority.current grant equality→BodyVacancy.read. | Keep thin COLD adapters. Eager helper arguments would read authority/vacancy on rejected predecessors. |
| D079 | OwnedLogistics.actuation:1040 and OwnedTrade:412 both inspect captured binding/execution/admission, construct ID from person, look up native entity, then use ActorActuation.current. | Existing shared physical validation already owns epoch/declaration/envelope checks; do not wrap ID construction and lookup merely to move lines. |

D071 checks the exact source loan grant and saved COLD vacancy, not a HOT actuator.
ResourceStockColdChange.Actor rejects transit. Vacancy checks native absence,
open operation and exact saved epoch/residence. D079/H11 downstream validation
ActorActuationFacts.require and ActorBodyAuthority.requireRunningBody fence stale
activity, pending handoff, dead/nonrunning BODY and wrong physical epoch; native
adapter validates carrier declaration and envelope. Movement between captures is
not made authoritative by a new cached fact. No new cache/read or authorization
policy change. Research uses current sources, not a new game experiment/test of
unchanged logic. Read-only independent review supports all three dispositions.

## Verification and delivery

64 distinct selected cases PASS across batches: initial46 included45PASS and one
new fixture-construction failure; final3 publication tests pass and17 frontier
checks pass (GroupJourney1,StationSupplyOrder6,architecture10). The earlier
publication repeat case overlaps; union is64, not65. Initial surviving checks
cover receiving capacity, receiving continuation, CargoReceivingRules, economy
graph and deferred crew. Evidence pub-log-act-neoforge.log,
pub-log-act-corrected.log,pub-log-act-corrected-results.json and
pub-log-act-verification.json in implementation ignored build/architecture-audit/.
New fixture setup errors were corrected: reservation: prefix, dispatcher must be
source/destination settlement, actual provision orders must match forecast load.
These were invalid setup, not weakened production invariants or hidden failures.
No fresh run of unchanged ACT logic was needed for the read-only conclusion.

Five Java files271added/46deleted,net+225: production net+26,tests+199. One new
narrow decision class/two test classes; no file deletion. This slice separates
responsibilities and preserves one authority, not a source-line reduction claim.
Main owns all changes/checks/delivery. Read-only reviewer found no regression;
noted queue coalescing proof limit above. Codebase graph is stale/partial; root
binding correct, hints only, current source and exact symbols authoritative.

No full-suite/performance/native physical-gameplay/product acceptance claim.
Existing GEO-02 projection mismatch and broad guardrail size failures remain.
Native kernel unchanged/reused, not rebuilt; fresh Rust unavailable. Exactlive
server stopped normally before solver checks; --max-workers=1.165GiBdiskfree,
21GiBhostavailable during checks. No SSH/push/config/schema/world reset.
JAR/verifyPackagedJar PASS from clean identified source;preflight183-file pack
index,publication and pinned install PASS. Visuals unchanged.
InstalledSHA25669785330322d88f2b710ee3fdadd8b700d5610807f6913871301d78635d14ae7.
SHA512b897a3db370da4d18b4c63e37da5218b16bd3137666f8251833aa94b324f3fb94f2d01524b91a8c5d53604b3339b8022998d4c14a3dca2a73f07e6e051bdbaba.
Cleancompatible resume from old7c51ed29...;noreset/rollback.
Freshdeploy verify PASS notBefore1797349194,port25565,
far-frontier-v3-live.service MainPID2058072,actualJava2058105.
Processb0dad952-a16c-4b7d-aaa3-fb270b90467e,
worldInstance3b6f6706-4880-47a0-be14-44ab30f5b3d1.
At56879REGISTERED,recovered330/failed0/conflicted0,security12recovered/failed0.
Runtime/home/rd/far-frontier-server,worldnatural-causal-handoff-seed140-20261214,
DBpm_main_causal_handoff_20261214. Receipts pub-log-act-{preflight,publish,install,
deployment-verify}.log,*-live-status.json,*-final-receipt.json. An initial verify
call preceded port binding and was refused;retained*-verify-early.log,thenfresh
readiness check succeeded after native startup. Not a startup/application failure.
No task-owned test/client/capture remains. Source/packtracked clean;governance
protocol/material-flow WIP/original untracked audit and .f0v-baseline preserved.
