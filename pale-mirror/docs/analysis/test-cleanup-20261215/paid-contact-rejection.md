# Current road-purchase contact rejection — 5ff30f1fb

A real V3 defect found while reviewing historical paid-replenishment negatives
T0780/T0781. Their six-method class is still present and not disposition complete;
its other unique obligations require review before whole-class retirement.

## Cause and ownership

FrontierV3TransportPurchases prepares a real buyer-owned food purchase, with
finance hold, seller consent and source/destination cargo reservations. In TAKE,
TransportPurchaseReview only tried TransportReview.borrow. That helper requires
arrival, so an initially unreachable supplier usually never admitted a Borrow.
The native adapter already had exact rejectedContact evidence, but used it only
for other transport paths such as PROVISIONING replacement. It calculated
Inventory.unavailable inside accepted Borrow/effect preparation and therefore
could not report the initial unreachable contact to procurement. TAKE waited
indefinitely with commercial obligations retained. Accepted Borrow followed by
displacement could instead repeatedly release access and wait.

## Correction

Native adapter separately checks active purchase TAKE, its exact actor and
movement order, current rejection witness and absence of arrival. It forwards
unavailability while preserving other Inventory fields. Existing rejection
validation fences stale order/grant/origin/geometry. NO_PATH or an exhausted
current forecast may refuse this proposal; this is not a claim that the whole
world is physically impassable. PLANNING/unknown geometry/traffic wait/absent
publication are not refusal and remain waiting.

Purchase owner cancels unperformed TAKE under that fact, before arrival. The guard
stays after TransportReview's first resource-continuation branch. Outstanding
Borrow, native/COLD effect and receipt must drain first. Existing cancellation
releases source/destination reservations, seller consent and only the road hold;
already taken/exported cargo continues export/import/payment instead of disappearing.
No timeout, poll retry, extra owner or parallel state store was added.

## Evidence

- New regression RED: expected CANCELLED, actual TAKE, after a real admitted
  purchase with exact holds/claims; not a preparation failure.
- Three current owner cases cover unknown→refusal without Borrow, already accepted
  Borrow release, and applied take before caller acknowledgement with exact
  buyer−8/seller+8 and primary deal preserved. All owners snapshot between messages.
- 34 PASS/0SKIP current trade/road/group cases,33s. Separately 21 PASS/0SKIP stock
  recovery/native recovery/architecture. Build, pilot compilation, packaging,
  architecture contract and source isolation PASS,29s.
- Read-only canonical adviser independently confirmed missing route-to-owner path,
  arrival admission and resource-first sequencing. Adapter witness binding is
  source-proven; boolean fixture alone does not prove native route discovery.
- Paired artifacts at5ff30f1fb/sourceTree02dbc35ef2e9edbfb071ed98e06234f620e1c48c;
  23 recursive JARs, zero of852 actual deleted historical types, unchanged verified
  native library. MainSHA256865380081c8ef5b1a33d47f7b2b4f20c3aadc117ba023154d4453a5ef438a83a.
- Pack preflight initially stopped BEFORE install on stale index for the earlier
  clean-resume guard. Ordinary packwiz refresh synchronized index/pack,183files
  verified, pack commit6e03932. No bypass, remote edit or push.
- Published/installed normally, start1797378210. Actual Java988616/Temurin22/CWD
  verified, process76d9b488-f7ce-4549-b215-141e39e9bdd2, same namespace/world/DB;
  REGISTERED330/330residents12/12security,0failed/conflicted; inspectedtick5459.
  Native RCON stop saved all dimensions; checkpointtick5658/surveys3/overlays0,
  quiescedpending0; unitinactive/PID0, clean stop receipt binds new artifact.
  No real HOT blocked caravan experiment; no prior93106-state continuity claim.

Raw XML/log/artifact/process/status/stop proof is under ignored
build/test-cleanup-20261215/t6-paid-contact-*. Source clean. Full suite and remaining
T1–T10 work are still open.
