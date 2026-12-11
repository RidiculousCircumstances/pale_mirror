# Short water crossings — accepted scope and dependency map

User correction on12December: **up to64blocks of continuous swimming**, replacing
an intermediate32block answer. This is a common resident movement capability,
not a forestry-only permission. Implementation has not started; no swimming is
present in deployedc9178da01.

## Intended behavior

A route may combine walking, entering water, swimming and returning to land.
Confirm the whole bounded water section and a usable dry exit before departure.
Charge the actual water trajectory length; dividing movement into prefixes or
HOT/COLD transitions must not reset the64block limit. Swimming costs time in
route selection and economic travel estimates. A water crossing grants no
workstation/service arrival until the real dry destination is reached.

Do not relabel wet cells as dry pedestrian supports. SurfaceAnchor currently
means a semantic supporting surface, and the selected movement path is proved
under that contract. Water/lava/hazards are currently combined in NavigationCell.dry;
water must be identified explicitly rather than interpreting every non-dry cell
as swimmable. A missing water observation remains unknown, not permission.

## Current dependency map

1. Physical profile: TraversalCapability hasPEDESTRIAN/GROUND_BIOFORM/RAIL;
   UnitNavigationProfile.VILLAGER ispedestrian. Add resident swimming policy at
   the actual profile/producer boundary; do not make unrelated actors amphibious.
2. Observation: FrontierV3NavigationShapes captures fluid-influenced dryness and
   optional NavigationBlockState; NavigationCell carries no explicit fluid level/type.
   Establish sufficient immutable water surface/body/exit facts before designing
   a certificate. Include palette/checkpoint/native-export/Rust parity if changed.
3. Discovery: geographic advice only chooses a direction. Bounded water crossing
   needs a certified transition between real shore contacts, with its own mode,
   length and cost. It is not merely a dry-column filter change.
4. Route consumers: KnownPedestrianNavigation/RouteResult and prepared departures
   currently expose adjacent support paths. A mixed transition must reach common
   movement execution without laundering swimming into a dry PathProof.
5. Body owner: BodyJourney is sealed to TimedKnownRoute/GeographicJourney. Several
   ActorBodyOwnerState/ActorBodyOwnerCodec branches cast the non-walking case to
   GeographicJourney. Map each before introducing mixed/continuous transit.
6. COLD/HOT: OwnedBodyTravel, RouteNavigation and ControlledMobMotion assume walking
   supports. Native materialization/release must preserve an in-water position and
   remaining crossing, rather than moving to a convenient shore. Existing continuous
   pose machinery is useful, but geographic forecast landing is not a swimming proof.
7. Economics: the same time/cost must be visible to worker selection, logistics,
   resource access and trade. Common mechanism belongs to navigation/body layers;
   business owners keep their goals and custody.
8. Persistence/recovery: retain crossing identity/progress/limit across native unload,
   reload and restart. No backwards-compatibility work for disposable saves; choose
   a fresh joint baseline if physical profile/schema changes require it.

## Decisive acceptance questions

Real geography: enter water, traverse an allowed crossing, leave on a verified
bank, reach the original work contact and deliver output. HOT observation must
show actual movement in water. Repeated HOT→COLD→HOT must show the same process.
Boundary cases: over64, no usable far bank, missing water facts, lava/non-water
hazard, obstructed exit and exit becoming invalid in transit. Do not assume the
current Southgate river fits64; measure the selected shortest feasible crossing.
