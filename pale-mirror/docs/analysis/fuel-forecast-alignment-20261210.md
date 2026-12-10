# Fuel forecast and actual extraction choice — 2026-12-10

Scope: compare coal and timber on the same accepted production definition, fix
reachable forecast/admission contradictions, and check the installed adapter.
This is not evidence of sustainable regional food balance or completed trade.

## Same-frame evidence

Implementation `6e894a4c4`, Sunreach production model at tick 2575419; trace and
model evidence lives in implementation `build/fuel-forecast-20261210/`.
`initial-model-12.json` contains the actual accepted definition, not an unrelated
counterfactual. Its 96000-tick decision selected two coal extraction batches and
21 bread, requiring 63 wheat and four coal. Immediate trade capture is tick
2575420.

| Source | First source release, ticks | Maximum source batches | Eligible workers | Wear expense per operation |
| --- | ---: | ---: | ---: | ---: |
| Oak, axe 0 | 3902 | 13 | 1 | 36800 |
| Oak, axe 1 | 3942 | 13 | 1 | 36800 |
| Known coal | 1040 | 342 | 24 | 118118 |
| Prospective coal | 75720 | separate exploration project | see original model | see original model |

These releases are source-product availability, not completed fuel delivery to
an oven. The expense column is the model's wear component, not a complete cash
price. Wood still needs processing when the chosen fuel is planks. Known and
prospective coal are distinct alternatives. Calendar, usable exact tool wear,
cleared prerequisites, labour, and receiver distance affect source capacity.
Ordinary reservations preserve owned tools in forecast capacity; they do not
make those tools disappear.

## Mapped boundary and proved defects

1. Manufacturing builds mining source prefixes from whole projects: remaining
   prerequisite cuts, extraction work, home-to-face and face-to-receiver travel,
   work calendar, exact tool wear. Economic owner chooses a finite programme;
   resource owner publishes its current missing raw inputs.
2. Mining worker preparation consumes those missing inputs. Previously it sorted
   source IDs and admitted the first individually serviceable ready cut. Thus a
   cheap, already opened coal face with a later ID lost to a deep clearing.
3. A second counterexample has one usable pick wear: a cheap project needs two
   pick cuts, whereas a distant ready coal needs one. Per-cut serviceability
   admits the cheap opening and strands it. The project is not finishable with
   available tools even though its first cut is.
4. Existing preparation, resident authority, exact tool reservation, navigation,
   extraction effect, stock deposition and logistics remain responsible for
   actual execution. Source release is not inventory and never directly grants
   output.

## Correction

Source `d8fd8c76d`: `fix(mining): align worker project choice with source forecasts`.

- `OwnedMiningWork` shares the complete-project cost comparator, cut work and
  immutable owner-data receiver/travel estimate with manufacturing.
- Shared `ToolBudget` validates the complete remaining project against exact
  owned tools, maintenance reserves, and indivisible per-cut wear. Separate worn
  items cannot combine fragments to pay one cut. Prefix forecasts and admission
  use the same feasibility check.
- A retained `CandidateSelection` cursor evaluates targets under the existing
  owner preparation budget, preserving late cheaper candidates across yields.
  Only complete ordering is published. It then exposes currently ready cuts of
  the cheapest feasible wanted-output project. Occupied sites stay excluded;
  active work is not cancelled just because ranking changes.
- Native preparation supplies captured tools, resource/container facts and keeps
  normal live tool, route, source and authority checks. Trace includes source,
  targetCell, projectWorkTicks and refusal stage. No new pool or coordinator.

The comparator does not promise that a selected project remains optimal after
future effects, resources or routes change. Active cut progress/current worker
position is not yet credited in source-capacity ETA. Native admission still
resolves actual tool pickup/access/retreat routes, and source capacity may include
owned reserved tools that are currently busy. These are limits of timing fidelity,
not demonstrated permission to fabricate output or cancel current work.

## Verification / delivery

22 affected tests pass (14 MiningToolRenewalTest, 8 ExtractionOwnerSourceTest),
including later-ID ready coal, changed choice after depletion, retained ordering
through forced yields, and last-pick-wear project feasibility. Compilation and
packaged-jar verification pass. First test attempt exposed two outdated fixture
catalogs; fixtures now use the native r41 extraction work catalogue, without a
product fallback. Logs: mining-feasibility-tests.log and package-clean.log.

Published/installed through pack scripts, SHA256
`a8d5740256b0842035293158c4508c7fba41fa50385204c02f5f26e12ede0886`.
Same paired geographic world/database resumed; process
`c2814f51-a91d-42c4-94ff-b16fb204d04d` registered all 330 residents at tick 2605575.
No resource, assignment, route or completion injected.

Native 240s/60TPS probe: ticks2606374..2620872; restored20TPS, capture closed.
6774 events, completeCapture=true, producerErrors/sequence gaps/JFRloss all0.
Two OFFERED receipts: mining-work485/source5/target5/cost5010 at2616004;
mining-work486/source4/target5/cost5430 at2616229, both missing4coal. Actual
extraction and deposition produced1cobble+1dirt prerequisite, no coal. One bread
was baked at2607378 on a preexisting log, before these mining admissions; it is
not evidence of new-mining-to-bread completion. `native-summary.json` retains
correlated offers, job phases, resource effects and transfers.

## Additional live continuation defect

First job retained cell2 at2618437 after cutting stone1. At2618528 its review
received ordinaryWork=false and erased next work; the next ordinary review at
2618587 had true. It deposited stone and returned its pick rather than continuing.
Source establishes a deterministic adapter contradiction: `reviewWorker` defaulted
ordinary=false and populated actual household readiness only for !currentOnly.
`resumeCurrent` invokes currentOnly for a prepared cargo destination while DRAIN
still retains the next cut. `MiningWorkReview` correctly interprets false as
revoked permission; its DRAIN branch erases the retained work. Thus the fast path
fabricated a negative fact by skipping its read. The trace did not separately
label currentOnly, so this source-reachable failure is fixed rather than claiming
that no other resident-life condition could cause a false in any trace.

Correction e1ec5c423: both paths now read the same cheap published household gate;
currentOnly continues to restrict discovery, not authority facts. Genuine meals,
missing membership and schedule cancellation still reject. Added optional
mining-completion-review trace records actual ordinaryWork and nextCell on this
precise fast path. Existing MiningClearingTest already checks a real false clears
work and a true continues the same grant/tool; no duplicate helper-only test.
Existing MiningClearingTest and packaged verification pass32s (completion-clean.log).
Installed e1ec5c423, SHA25649681b296356c300241bb594cd10c2fbeadf28936f7710eadb815e6a4224399f;
process951115e6-66f2-4d93-976a-ef9cf24e766c/330 residents registered2625774.
Native continuation probe DONE in `completion/`: ~340s functional60TPS,
2626285..2646416 (exact start/finish in native-summary.json);20TPS restored,
trace closed.11736events,3producererrors/incomplete; no sequence gaps/JFRloss.
Two positive mining-completion-review receipts carry ordinaryWork=true at2642067
and2642701. Both have nextCell=-1: source5's stone4 leads to coal5, a different
cargo output; current followingCut retains only the same carried product.
The native predicate deposit→same-job next-cell therefore did not reach a witness.
Do not label this full native continuation acceptance. Existing MiningClearingTest
covers retained continuation versus real cancellation, and native receipts prove
the adapter now supplies actual work permission on its fast path. No further run
was made to force a positive result. Coal/fuel-to-bread completion is not established
by this capture. Original raw export and native-summary.json retain the limit.

A distinct efficiency limitation remains: after a type-changing byproduct cut,
mining can return a still-usable tool and require new admission even if the next
ore cut could use the same pick. This is source-visible in followingCut's same-
product restriction; not a new navigation timeout or proof the false-gate fix
failed. A connected follow-up would retain the next project cut across intermediate
deposit when the existing tool fits, while keeping cargo lots separate and actual
work/authority checks. Do not replace this with an arbitrary ETA multiplier.



## Actual first-cut itinerary on d8fd (not a full coal ETA)

For mining-work485 the first physical cut was stone1, not coal. The trace shows:

| Transition | World tick | Time to next shown phase |
| --- | ---: | ---: |
| ADMITTING | 2616217 | 12 |
| RESERVING_TOOL | 2616229 | 24 |
| TO_TOOL | 2616253 | 521 |
| TAKE_TOOL | 2616774 | 48 |
| TO_FACE | 2616822 | 1313 |
| WORK | 2618135 | 302 |
| EFFECT/ACKNOWLEDGE/DRAIN(next cell2) | 2618437 | 91 to erased continuation |
| DRAIN(next work erased) | 2618528 | 59 |
| TO_STORE | 2618587 | 186 |
| DEPOSIT | 2618773 | 250 |
| DRAIN | 2619023 | 126 |
| TO_RETURN_TOOL | 2619149 | 1495 |
| RETURN_TOOL | 2620644 | 66 |
| RELEASE_TOOL | 2620710 | 44 |
| CLEARING | 2620754 | 21 |
| RELEASING | 2620775 | next review clears job at2620811 |

OFFERED carries the captured preparation tick2616004; it is not the effect or
motion-start tick. Source travel is a Manhattan estimate from settlement anchor;
actual worker→tool, tool→face and tool-return contacts are different endpoints,
and route/walking and adapter transitions are observable separately. Native work
speed also comes from resident/tool statistics. Shared source ordering corrects
the proved choice mismatch, not all these ETA approximations. The last extra
return itinerary is particularly relevant to the separately corrected false gate.


Follow-up: the byproduct continuation limitation is corrected in bb0e4077a.
See [mining project continuation](mining-project-continuation-20261210.md) for
same-contact mixed-output checks and native same-job coal→stone plus exact fresh
coal lot→oven→5bread receipts. Earlier probe limits above remain historical.
