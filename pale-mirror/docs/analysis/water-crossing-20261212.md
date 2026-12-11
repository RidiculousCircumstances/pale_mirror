# Resident water crossings — accepted scope and connected boundaries

User accepted up to **64 horizontal blocks of one continuous water section**,
replacing the intermediate32. This is shared resident navigation, not forestry
policy. Source e5d1fdf316e8 enables it in VILLAGER. Fresh geographic deployment is
in progress; live geographic execution is not yet verified.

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

Still open: fresh geographic native/COLD/native/restart continuity with original
work/output continuation and changed-exit physical recovery. Use the existing
native pilot/hot_region/activity trace and accelerated COLD when faithful. Do
not claim the old forestry operation fixed from a different resident/tree/delivery.
