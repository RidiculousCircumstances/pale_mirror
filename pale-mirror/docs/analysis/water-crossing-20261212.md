# Resident water crossings — accepted scope and connected boundaries

User accepted up to **64 horizontal blocks of one continuous water section**,
replacing the intermediate32. This is shared resident navigation, not forestry
policy. Source e0bb5953f is deployed with VILLAGER swimming enabled. A real
57block geographic crossing now completes through persistent HOT/COLD handoffs
and continuation to the original goal beyond the bank.

## Physical contract

- Walking prefix → real supported entry → typed water trajectory → real dry exit
  → original task. No water SurfaceAnchor or invented service/work arrival.
- Confirm the complete bounded section and exit before departure. The64bound
  includes actual shore intersections; splitting legs, restarting or changing
  HOT/COLD cannot reset it. Full crossing and original order remain retained.
- Capture explicit minecraft:water level0 plus surrounding flow facts, clearance
  and directed ledge joins. Source level0 alone does not prove zero flow. Unknown,
  lava, waterlogged solid and flowing water grant no crossing.
- Shore availability/exclusion are SUPPORT permissions; they do not turn AIR or
  water into solid volumes. Raw collision boxes and native occupied-volume policy
  control the interior. No bulk policy seam means no swimming grant.
- Cost includes actual3D trajectory and swimming multiplier2. Native speed comes
  from the same trajectory.workPerTick/2; real collision/traffic can delay it.

## Owners, admission and continuation

1. `WaterCrossingSearch`: sliced JGraphT lazy multi-source discovery; stable
   gathering/search/reconstruction cursors and bounded retained nodes/poses.
   `WaterRegionConnections` attaches typed links to actual ground components.
   Upper dry negative proofs cannot close a component with unexamined water links.
2. `PedestrianRouteResult.waterCrossing` follows a pure ground prefix and retains
   the original destination; calculation-memory packing preserves this metadata.
   Resident COLD preparation and HOT route lookahead consume the same typed result.
3. Existing body owner retains `ActorBodyTravel` (formerly ActorColdTravel), whose
   WaterJourney survives native admission. Positive native absence enables its
   virtual clock; physical residence pauses that clock and supplies actual progress.
   No second swimming business owner or concurrent COLD/native actuator exists.
4. `ActorDeparturePose` distinguishes supported contact from exact unsupported XYZ.
   ActorLocation carries either actual native pose, confirmed cold contact or
   explicit cold transit point. Native save/return, birth and observation preserve
   that point instead of rounding to a floor or relocating to a convenient bank.
5. OwnedBodyTravel validates the remaining corridor, including the actual-pose
   connector after a native impulse. Changed exits can trigger a separately
   validated return to original entry. If neither egress is currently valid,
   retain the body/trajectory and observable refusal, never fabricate landfall.
6. Shared assigned-action preparation charges the settlement and yields with its
   cursor. Native entity boundary grants swimming exclusive steering and retires
   prior dry provider/preparations. Activity navigation waits for this body
   transition; native inventory observation and existing custody effects remain
   available. Work/service/stock interaction keep their own supported-contact gates.
7. Shore arrival ends only the physical transition. The original activity owner
   then selects/continues its ordinary next movement/work/delivery step.
8. Codecs/schema370 retain exact crossing/progress/target over restart. Fresh
   disposable world/database required; no save migration or legacy fallback.

## Verified and still open

Source e5d1fdf316e8:48focused frontier checks and28connected NeoForge checks pass;
packaged JAR check passes. Meaningful cases include64/65bound, denied bank,
volume policy, lava/unknown/flow, blocked native connector, return-to-entry,
no simultaneous native/COLD clock and exact XYZ through model snapshot/custody.

Native full-block bank GameTest passes: same body enters6blockwater, traverses,
leaves on actual dry support after retiring an old navigation provider. Failed
predecessor exposed early raised-waypoint acceptance plus retained gravity at
bank; exact reached-point advancement and consumed ascent gravity fix it.
This proves native actuator physics, not live persistent ownership integration.

Saved native checkpoint5603338, Southgate1777,80,3140→1769,67,2783:
SEGMENT_READY1,686,960work/116regions/8,434ms,407support walking prefix and53block
crossing1746,62,2883→1744,62,2831. Full25portal itinerary retains original target.
Offline proof only: no live latency/performance/economy claim. Initial0waterlinks
was a real support-exclusion-as-volume adapter defect, corrected in59c400235.

One historical hierarchy strict work assertion fails baseline and current equally
824690/824690; not a new regression. Evidence under owning
`build/water-crossing-20261212/`.

## Geographic execution and discovered boundary defects

Actual resident:9-20, same worldnamespace93227ec2-7f82-4c3f-84bc-bba5537ef238,
schema370 natural seed140. Operator selected a goal; existing personal/authority,
shared movement planner, body owner and native physics performed the movement.
No route, arrival, food or resource result was supplied. The operator walk is a
finite persisted purpose of the existing behaviour owner, admitted only for a
free/PRESENCE actor without actual food/meal/production/threat. It does not use
the optional leisure admission gate or race a second destination planner.

First outward trip reached the north-bank goal1769,67,2783 after recovery. Its
57block crossing1775,62,2868→1774,62,2815 exposed two concrete integration defects:

- Variable crossing/shore hashes were placed in CommandId's namespace. A slash
  and excessive namespace length threw during geometry revalidation and quarantined
  the body adapter. b0b17688d uses the existing central command factory with a fixed
  namespace and variable path; extreme keys retain distinct body/revision identity.
- Native NBT contained an exact unsupported pose, but StoredBodyImage decoded only
  supported contacts and lost that pose. Saved entity and unload receipt therefore
  differed, blocking positive vacancy. e0bb5953f decodes the spatial pose, retaining
  exact XYZ and identity without inventing floor/work arrival. Both the actual
  saved NBT before/after and a storage regression demonstrate the correction.

Reverse crossing retained the same57block section and target1778,68,2896:

| Tick | Actual transition |
| --- | --- |
|22696|Restart recovered the paused in-water pose1774.5,62.088889,2818.8 and original order|
|22770–22843|Native incarnation2 admitted at that pose and moved horizontally in water|
|22931–22958|Saved departure confirmed; COLD resumed at2820.4 and advanced to2821.75|
|23004–23076|Native incarnation3 admitted on the same crossing and moved in water|
|24104|Actual supported dry exit1775.5,63,2868.5; water journey ended|
|24529|Original target beyond the bank reached at body1778,69,2896|
|25347|Personal job released; body RETIRED, travel NONE, no native entity|

The final observed lifecycle took94.54seconds at ordinary20TPS, including both
native admissions, saved unload/COLD movement, final water leg and dry continuation.
This is a functional observation, not a navigation performance comparison.
Both successful activity traces closed without errors. Final hot_region STOPPED,
heldTickets0/remainingBodies0;20TPS retained, no observer/client/capture running.
Evidence owningbuild/water-crossing-20261212/verified-water-lifecycle.json,
prepared-water-lifecycle.jsonl, saved-water-pose*.log and trace exports.

Still unverified physically: changed-exit retreat, carried cargo and the original
autonomously chosen forestry operation/output. Model/storage checks cover their
affected invariants, but this operator scenario does not establish autonomous
economic selection or restored regional production/trade.
