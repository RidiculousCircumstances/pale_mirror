# Full independent-owner migration

Active implementation cut, 2026-11-11; source baseline 602dfba28. This is the
migration inventory and exit criteria, not a completion receipt. The accepted
ownership contract remains [Pekko ownership](frontier-v3-pekko-ownership.md).
The worker/writer CPU policy and its remaining scale gates are recorded in
[cooperative scheduling](frontier-v3-cooperative-scheduling.md).

## Required boundary

A retained due action is still canonical work. Its producer declares an exact
execution owner; the closed process composition must validate that declaration.
The owner actor retains calculation progress and yields bounded CPU turns.
No unfinished preparation may retain a whole-world publication predecessor.
A result is conditional on its full read set, including absent subjects,
capacity/consent, current geometry and its owning logical time. A world revision
alone is not a read dependency. Validation must precede resource reservations
and native permissions; it is not permission to replay a possibly applied effect.

The single canonical writer, ordered WAL and required durable-before-effect
acknowledgment remain. They serialize the short publication protocol. They must
not serialize expensive preparation. Native block/entity reads and writes stay
on the Minecraft thread; pure preparation consumes immutable evidence only.

Current implementation has one global exact `PendingCalculation` in the kernel,
a global critical worker lane, and host gates which treat that preparation as a
canonical predecessor. A checked owner `Ready` publication can now displace pure
unpublished exact preparation while retaining its original canonical action;
this does not admit new calculations through that legacy barrier. All three
remaining boundaries are migration targets. Removing only the
worker lane or replacing the field with a map which invalidates on every world
revision does not discharge this task.

## Coverage at the active working tree

There are 67 registered scheduled kinds. Eighteen now have complete conditional
producer paths in this working tree; the remainder include partial advice and
legacy exact paths. `Conditional deadline` means the
producer now declares local immutable inputs and preserves its original domain
deadline through a checked Ready publication. Focused verification is tracked
separately in the continuity ledger. `Partial advice` includes exact fallback
branches; it is not migrated. `Open` requires source audit and explicit owner,
read/time and wait capabilities. No category is inferred at runtime from this
table, payload shape or collection membership.

| Registered kind or source constant | Independent preparation status |
| --- | --- |
| `ResidentRoutineProcess.PROGRESS` | Conditional decision/current-clock publication; native receipt wait |
| `EvasionProcess.REVIEW` | Partial advice; exact fallback remains |
| `io.farfrontier.palemirror.frontier.v3.model.security.SecurityReview.KIND` | Conditional current-clock allocation; complete local knowledge and defender inputs |
| `io.farfrontier.palemirror.frontier.v3.model.clinical.ClinicalContinuation.REVIEW` | Open |
| `io.farfrontier.palemirror.frontier.v3.model.clinical.ClinicalContinuation.PROGRESS` | Open |
| `GuardContinuation.REVIEW` | Partial advice: roster/coverage and stored-weapon absence use local proofs; supported worker/weapon choices retain candidate, family and route cursors and publish one appointment, then retain the same due review. Earlier admission, food, higher-work and exhausted weapon-route refusals are validated; complete candidate refusal publishes the ordinary next review. Bakery witnesses and sufficient task-backed refusal are supported; other production/agriculture and logistics/extraction opportunities retain explicit exact fallback |
| `GuardContinuation.PROGRESS` | Partial advice: melee patrol/post/search/response/checkpoint/windup and supplied ranged patrol/position choices use local current-clock choices and retained CPU/route cursors; equipment replacement source/receiver choices use shared CPU cursors and addressed route waits; stationary equipment issue/return/clearance and terminal death/withdrawn-unarmed-duty cleanup use local current-clock choices; equipment staffing-release interruption and common maneuver lifecycle use current checkpoints; retained ammunition approach, native-receipt wait, COLD load and cancellation use local supply/custody proofs; pending ranged effects use a local addressed wait and ammunition-source discovery uses shared CPU/route cursors, with actual no-stock patrol fallback; initial staffing remains exact |
| `CultivationProcessModule.REVIEW` | Partial advice; exact fallback remains |
| `ProductionStationProcessModule.REVIEW` | Conditional station admission/clock publication; exact operation and receipt/fuel/input waits |
| `ResourceHaulingPolicy.REVIEW` | Open |
| `ForestryContinuation.REVIEW` | Open |
| `ForestryContinuation.PROGRESS` | Open |
| `ExtractionContinuation.REVIEW` | Partial advice; exact fallback remains |
| `ExtractionContinuation.PROGRESS` | Open |
| `HivePresenceProcess.INITIALIZE` | Conditional cohort/current-clock publication |
| `frontier.hive.infection.task` | Conditional deadline |
| `frontier.settlement.production.task.start` | Open |
| `frontier.settlement.production.task.complete` | Open |
| `frontier.hive.growth.task.start` | Conditional deadline |
| `frontier.hive.growth.task.complete` | Conditional deadline |
| `frontier.hive.nutrient.transfer.progress` | Conditional deadline; retired transit cancels |
| `frontier.hive.mobilization.assembly_progress` | Open |
| `frontier.hive.mobilization.return_progress` | Conditional retained deadline; exact member custody, execution and next-edge checks |
| `frontier.population.birth.review` | Conditional current-clock choice; local family/housing/food and negative stock/custody/claim proofs |
| `frontier.population.birth.complete` | Conditional permit; current housing wait |
| `frontier.population.migration.review` | Open |
| `frontier.population.migration.progress` | Conditional retained deadline; exact traveller/approach inputs, physical and route waits |
| `DefenderEquipmentProcess.REVIEW_ACTION` | Open |
| `DefenderEquipmentReturnProcess.REVIEW_ACTION` | Open |
| `ResidentNeedProcess.REVIEW` | Conditional deadline |
| `ResidentActivityProcess.REVIEW` | Worker admission and waits; choice fallbacks remain exact |
| `ResidentMealProcess.PROGRESS` | Open |
| `GoodsTradeReceiptProcess.REVIEW` | Open |
| `InternalShipmentReceipts.RECEIVE` | Conditional receipt; owner constructs current wake |
| `GoodsParticipantProcess.REVIEW` | Partial advice; exact fallback remains |
| `GoodsParticipantWakeup.OPPORTUNITY` | Partial advice; exact fallback remains |
| `ShipmentProcess.PROGRESS` | Open |
| `UnitGroupProcess.PROGRESS` | Open |
| `TransportMissionProcess.PROGRESS` | Open |
| `ActorMovementProcess.PROGRESS` | Partial advice; guard equipment/mission and standalone/resource service-exit COLD legs use explicit producer owners and local route/authority proofs; COLD combat-maneuver departure bookkeeping uses its declared combat capability; other families remain exact |
| `frontier.market.clear` | Open |
| `frontier.resource_site.growth` | Conditional deadline |
| `frontier.resource_site.prepare` | Conditional deadline |
| `frontier.resource_site.harvest` | Open |
| `frontier.resource_site.harvest.cold_progress` | Partial advice; exact fallback remains |
| `frontier.objective.resource_harvest` | Open |
| `frontier.structural_repair.scan` | Open |
| `frontier.route_construction.scan` | Open |
| `frontier.route_construction.start` | Open |
| `frontier.route_construction.assembly_progress` | Open |
| `frontier.route_construction.progress` | Open |
| `frontier.route_construction.return_progress` | Open |
| `frontier.route_maintenance.scan` | Open |
| `frontier.route_maintenance.assembly_progress` | Open |
| `frontier.route_maintenance.progress` | Open |
| `frontier.route_maintenance.return_progress` | Open |
| `frontier.route_patrol.start` | Conditional current-clock admission; exact local roster, release eligibility, task/authority and declared route inputs |
| `frontier.route_patrol.progress` | Conditional retained deadline; exact crew/authority/geometry and route-obstruction reads, physical and planning waits |
| `frontier.hive.scout.patrol` | Partial advice; exact fallback remains |
| `frontier.decontamination.scan` | Open |
| `frontier.objective.review` | Open |
| `frontier.objective.stock_reconsider` | Open |
| `frontier.objective.reconsider` | Open |
| `frontier.objective.assault` | Open |
| `frontier.settlement_assault.start` | Open |
| `frontier.settlement_assault.progress` | Open |
| `frontier.settlement_assault.combat` | Open |

The common worker selector exposes ordered lazy eligibility for sequential
consumers. Guard appointment and ordinary offer discovery stop before probing
unused later workers after capacity is filled or the chosen candidate awaits a
route. Callers which rank an entire roster still explicitly materialize it.
The iterator itself is neither a CPU continuation nor an admission certificate.
Guard review owns a separate candidate cursor under the shared slice budget.
It retains local authorization/ranking facts, refusals for earlier unavailable
workers, complete ordinary-work and higher-opportunity proofs, and the selected
actor/equipment facts. Publication checks those facts without repeating ranking,
food selection or equipment discovery. Releasing an earlier worker or changing
its priority invalidates a later choice. Complete supported candidate refusal
also produces Ready advice; the ordinary future review policy is unchanged.
Equipment route exhaustion keeps each earlier worker's body, admission,
preference, vacancy methods and completed source/route refusals before trying the
next worker. Exhausting all workers publishes the ordinary next review. Negative
stock validation compares an unordered local item/endpoint set, without sorting
or choosing store representatives again on the writer.

The selector's shared preference calculation retains its current family and the
family's own calculation. The family acquires the existing slice budget; nested
dispatch does not consume a second step before the family can advance. An
unfinished calculation is distinct from a complete unsupported proof and a
complete business refusal. The production composition wires this capability to
bakery preparation: it retains the task cursor and selected order across yields,
then prepares its access receipt separately. Individual recipe/input discovery
steps remain atomic; this is not a claim of a hard duration bound for them.

Ordinary-work admission composes the food owner's complete positive/negative
meal eligibility inputs for hungry residents. These cover personal presentation,
owned unclaimed food, declared local pantries, physical custody, unordered seat
availability, shared-service availability inputs and retained clearance evidence.
Publication neither allocates portions nor sorts a service queue or starts a
route. The existing per-account binding index replaces a world-binding scan.
Food account, title, binding and seat changes supply addressed wake keys; semantic
nutrition and timetable expiry is explicit. Clinical task/wound changes also
publish their local settlement wake, rather than relying on a task-ID subject.

MEDICAL, FORESTRY and GUARD supply current family opportunity proofs. Production
can additionally prove refusal when no declared recipe has even its necessary
raw ingredients under public or local WORKS ownership, including station ports;
this deliberately conservative check runs no recipe-allocation solver. Production
has task-backed bakery witnesses retaining the exact chosen inputs, station,
output capacity, rights, access receipt and unified economic-demand expiry.
Bakery facility/no-task/satisfied-demand refusal needs no discovery. Other
production refusal and equipment/stock opportunities remain partial, agriculture
still lacks complete task-backed proofs, and logistics/extraction retain explicit fallback. Thus
Guard REVIEW and the full migration remain open, with 18/67 kinds complete.

Guard review coverage now retains its field-centre and forest-watch-point
cursors across the shared CPU slice budget. Concurrent calculations own their
unfinished cursors; only complete immutable target lists enter the memo. The
publication proof names the runtime, settlement, local field/mine declarations,
held forest areas, locally known source declarations and operating permissions.
It includes absence of local sources and rejects changed rights or a new runtime,
while foreign body movement or foreign title does not invalidate it. Publication
does not repeat the coordinate search. This completes the coverage boundary for
the existing roster branches, not actual worker selection or initial staffing.

Read-only higher-priority opportunity probes retain their unresolved negative
route reads separately from completed route memory. Completion of a relevant
alternative can invalidate a prepared choice without a canonical world change.
Only negative probes retain these operational reads; successful probes discard
unused unresolved alternatives. Geometry and family inputs still require their
own nominal proofs. Raw diagnostic and routing-cache peeks keep their existing
behavior.

An accepted continuation carries this evidence across CPU slices and external
route waits. Its wake index watches relevant changes without acquiring those
alternative searches, protecting their results or installing them as completed
route evidence. Readiness predating registration is acknowledged, and retirement
releases the watches. Stale exact work retains the original due action instead
of publishing its old business effects; independent advice rejects the stale
certificate through normal reconsideration. A delivered change irreversibly
invalidates the waiting choice, including across a rebased due generation:
discarding or evicting the alternative cannot make its former absence current
again. Detached completions also check the owning wait's delivered certificate.
A certificate holds at most 4096
distinct requests. Overflow is explicit `ROUTE_INSPECTION_CAPACITY` backpressure
and retains the action; producers exceeding that bound still require batching.
This closes an operational freshness boundary, not the remaining seven-family
business proofs, food admission, actual staffing or the full scale acceptance.

The deadline input image is built on the declared worker. Current revalidation
still owns its exact input comparison; foreign snapshots are not predecessor
requirements. These producers declare worker admission so missing capabilities
cannot silently fall through to inline business policy.

Guard equipment and mission movement providers explicitly address their existing
settlement and combat owners. Common COLD mechanics prepare a closed mechanical
decision with completed route reads, exact goal/execution/body and physical
availability, local geometry, service arbitration and departure boundaries.
Publication validates these facts without discovering another route. A new
departure uses the current publication clock; a retained arrival keeps its
original deadline and an early wait expires at that boundary. Unfinished route
work parks the same due generation through the existing planning continuation.
Recovery rebuilds disposable advice from the retained movement and route clock.
This is a partial common-movement port; other providers and guard selection,
interruption and equipment effects still require their remaining family work.

Birth review selects its household, exact food portion and declared birth slot
on the settlement owner. Positive and negative results compare local family
membership, living/hungry predicates, housing and the food reserve requirement,
plus eligible food warehouses, exact stacks, linked lots/claims/bindings and
custody/pending-effect fences. Neither ordinary local/foreign motion nor a
world revision invalidates that choice. Publication creates the new permit,
birth date and review/completion wakes at the current time, without selecting
another source or compiling a slot on the writer. Recovery rebuilds disposable
selection from canonical inputs; the committed ration still has one durable
permit and no physical consumption effect. This is a source boundary; aggregate
costs and native population acceptance remain separate obligations.

Birth completion keeps the already-consumed ration and exact permit when local
housing disappears. It waits for its current housing inputs, then completes the
original resident once; restart rebuilds that wait from the permit/schedule.
Nutrient transit validates the owning colony/task, source and destination store
custody/capacity, exact cargo item or all cargo accounts/lots/claims/bindings.
An independently blocked, completed or endpoint-owned transfer retires its old
transit wake without transferring cargo. Preparation of a field reads only its
declared lifecycle/layout; preparing another field preserves useful work.

Route-patrol progress retains its exact task, authority, crew bodies/executions,
collective physical availability and patrol scene. Geometry uses each member's
actual navigation profile, including partial stair contacts and swept edges.
Retained formation reads use their bounded regional footprint; unfinished
approaches also retain their complete search and refined-origin inputs. Negative
obstruction reads cover every segment reachable in the existing bounded batch
and its inspection reach; foreign resident motion and terrain outside that
footprint are not inputs. A physical handoff or pending route
calculation parks the same due action. Recovery rebuilds disposable preparation
from its retained patrol; canonical movement still validates every formation
predecessor and current participant before updating only those bodies.
HOT and COLD share the patrol's bounded inspection selection. Replay requires
the exact reported road loss within a current member's physical interaction
envelope, so the patrol can confirm a nearby hole before entering its unsafe
approach but cannot award itself inspection of a distant reported loss.
Patrol admission prepares positive and negative choices on the declared home
owner. Street indexing, each BFS and predecessor reconstruction, and actual
immutable formation simulation retain bounded cursors within each pair trial.
Only completed immutable street graphs are shared through an exact-input,
16-entry memo; unfinished searches and selections remain private to their owner.
Current publication compares candidate capability/release eligibility, the body
positions actually read by tried pairs, selected execution generations, task,
authority and declared route facts, without rerunning ingress search. Motion of
an untried local resident does not invalidate a completed pair. It dates the new
first movement from publication, while progress keeps its retained deadline.
Atomic immutable corridor/result construction and aggregate preparation costs
still require profile/load acceptance; the conditional-producer count does not
claim that performance obligation complete.

Routine continuation uses one shared typed decision path for synchronous domain
planning and owner preparation. Its current proof compares the exact local
routine/execution/movement/body/seat and sufficient furniture, exit, interruption
and time predicates. It constructs fresh wakes and the movement owner's current
checkpoint at publication. It performs no route discovery on acceptance; local
seat validation is bounded to five exits. Pending native inventory/seat effects
retain a receipt wait instead of a WAL retry. Timed rests keep durable deadlines;
a world revision staying unchanged cannot extend an expired rest.

Hive presence initialization computes its cohort and vacant execution generations
on the hive actor, then constructs current-time presence events. Existing authority
and formerly ineligible/dormant cohort entries are part of the checked read image;
foreign resident motion is not. These two ports do not remove remaining exact
production, activity choice or global host predecessor gates.

Guard tactical preparation now includes a completed negative choice and an
addressed route wait. It retains the actual completed route-query fences, local
candidate geometry/service restrictions, active spatial claims, current order,
weapon and tactical inputs. Publication compares those facts and constructs the
current failure/next sensing clock without invoking position selection again.
Pending searches retain the same scheduled generation through the existing
planning subscription; readiness resumes that generation, including a result
which completed before subscription activation. Contact expiry is owned by the
retained security review, whose changed response wakes the guard. The real
kernel regression rejects an exact-worker fallback and verifies this wake path.
Equipment, patrol/search and other GuardProgress branches remain explicitly
partial; this is not whole-family migration or native latency acceptance.

The shared pedestrian scheduler isolates `REGIONAL_ESTIMATE` work from concrete
movement. Nearby endpoints may still require an expensive regional detour;
coordinate distance alone therefore cannot place an estimate in the protected
local movement queue. The existing eight retained slots and bounded workers are
unchanged: clearance/local/distant/estimate retain quotas2/3/2/1, weighted
rotation and work-conserving borrowing. Borrowed searches yield only at slice
boundaries; estimates keep their age, saved search and guaranteed progress.

This follows the first guard-chain native diagnostic: a short guard continuation
was parked while77 requests shared LOCAL, including regional estimates. The
whole moving-player scenario failed its two-second client stall check, despite
11 exact-actor damage replies and the looser complete-capture three-second
review passing (maximum outside-contact stop2868ms). These are distinct gates;
this source change still needs native revalidation. The detour regression uses
nearby goals separated by a long wall. With identical two-turn work grants,
prior scheduling leaves concrete movement PLANNING; current scheduling returns
a validated two-edge path and subsequently finishes every retained estimate.
The first flat-ground probe completed under both versions and was replaced;
it was not accepted as regression coverage.

Pending ranged effects now park the exact guard continuation on their declared
operation owner, before vitality or release checks. A refused shot may change no
inventory; pending-shot/supply deltas therefore signal this owner explicitly.
Death and restart preserve settlement of a possibly applied effect. Ammunition
discovery retains a per-store cursor, exact local accounts/lot identities,
claims/bindings/custody and the common route cursor. Publication never repeats
source ranking or routing. Its storage contacts remain the stations admitted by
the existing load owner. Exhausted CPU yields; unfinished routing waits; a true
empty-source result continues the normal patrol with the negative stock proof.
New stock or a changed pocket invalidates that result. Foreign consumption from
another account of the same lot does not change a local source's quantity.
An ON_DUTY guard's missing weapon and withdrawn staffing now enter the same
source/return selection capability as the other equipment phases. These ports
leave initial staffing and common higher-opportunity selection open.

Guard coverage demand, the permission pool and simultaneous appointment capacity
are distinct. The r41 native fixture exposed territorial demand14–15 and seven
permitted candidates with a configured hard limit of six living guards. Permission
rows can retain a resident busy in another family. `GuardEquipment.target` now
bounds raw coverage demand by that configured limit; vacancies, ranged composition,
admission and equipment quantities use this same appointment target. A larger
permission pool cannot create a seventh appointment or its equipment demand.
The full-limit review proof needs the exact local roster and living predicates,
without surveying protection sites or other work. Raw territorial demand remains
available separately to the coverage/security owner and diagnostics.

## Admission and calculation waits

Resident activity now declares admission in its settlement preparation. The host
classifier retains short input-proof checks and technical route waits; it no
longer invokes this family's work/food/route business admission before dispatch.
The worker may return a `ScheduledWait` with its exact action, complete refusal
proof and disposable subscription activation. The kernel validates the action
and proof before activation and parking, without a retry WAL transaction.
Retired missing residents require an explicit checked Ready disposition.

Route subscription activation preserves the same canonical generation and read
memory. The accepted continuation is marked parked before acknowledging data,
including data which completed before registration. Otherwise the route index
could silently mark work runnable while the kernel stayed held. Readiness must
deliver the addressed wake. Closed epochs and repeated activation reject.

This does not finish resident activity migration: ordinary policy still has
explicit exact-preparation fallbacks. Existing local refusal proofs are reused;
refusal kinds without one temporarily require the same weak snapshot predecessor.
Those conservative proofs must be replaced by complete family-local inputs before
full completion. They are not a new accepted global-revision dependency.
The admission cache's broad roots and main-thread proof cost also remain subject
to the final performance/retention audit. Recovery restores schedules and obtains
fresh decisions/subscriptions; it never serializes mailbox results or activations.

## Read-only admission

Station production and extraction previously built an interruption successor
world while merely asking whether their retained movement could yield. They now
use the same owner checkpoint's read-only availability. Actual interruption
still constructs and validates the transition only on the admitted path.
This removes redundant state construction from classification, not the remaining
exact completion or allocation preparation. The family migration status above
therefore stays open.

Production follow-up reviews now come from the registered module of the actual
accepted transition. The production owner observes station reservation release;
the goods owner observes economic input changes. The closed catalog validates
coalescible review declarations. COLD planning no longer applies the work step
to a throwaway successor merely to discover a release wake; HOT and COLD use the
same post-transition boundary. This does not remove other exact completion,
command validation or source/storage/movement discovery paths.

## Active station preparation

Active installed machines now prepare fuel preference on their declared settlement
actor. The producer checks station-local compartment accounts/lots/claims/bindings,
exact equipment/output absence, machine revision, custody and pending-effect facts.
Fuel valuation compares owner-published price/capability inputs without running the
cost optimizer at acceptance; changed combustion/attendance/work windows reject.
Current publication creates the fuel preimage and clock events at the current
station time. The selected fuel is checked for exact admissibility before consumption,
not re-ranked by the reducer. Economic ranking remains with the preparation.

HOT fuel is nominated by the same registered station review and durably prepared
before native execution. The physical executor only applies the retained fuel
preimage and confirms its existing operation protocol; it no longer performs fuel
policy discovery in the native tick.

Idle automatic admission is now prepared on the same owner. Publication compares
current installation/demand facts and the complete station-local image. The event
retains the exact selected operation, all input allocations and its physical epoch;
the reducer validates current mandate, port, recipe, title, available materials and
custody instead of running demand/batch selection again. The operation and claim
wire grammar is shared with snapshots. Schema357 rejects older disposable saves.

Empty input, unavailable fuel and pending physical receipts return retained owner
waits. Recovery rebuilds them from the same operations and schedules. A fuel receipt
wakes its active machine; fuel at an idle machine does not invalidate an unrelated
input wait. Existing periodic review of other negative policy choices remains;
main-thread fact-read costs and aggregate performance still require final profiling.

## Response allocation

The registered security review always prepares on its declared settlement owner
with responsive service, including empty and negative choices. Its read image
contains local dated contacts, personal sights, harms, prior responses, exact
appointments/executions, projected positions, equipment/staffing eligibility and
protected areas. Foreign security observation revisions are not a predecessor.
Coverage clustering and both individual and reinforcement selection run once
with preparation, rather than again in canonical acceptance.

The allocation event persists those complete immutable inputs. Its private
selection is derived at preparation or decode; callers cannot supply an arbitrary
response map. Application compares current local facts and all contact, sight
and harm validity windows, then dates new assignments at publication. Retained
assignments keep their original history. Changed equipment, execution, capacity,
positions, knowledge or an elapsed observation lifetime require a fresh decision.
Schema358 rejects older disposable worlds. Ordinary guard progression, native
ingress and the remaining exact kernel predecessor still require migration;
this is not a combat-latency or population-scale acceptance claim.

## Retained resident transit

Migration progression prepares on the admitted journey's explicit origin owner.
Its proof compares the exact traveller, journey/cursor, execution, destination
household, custody, current blocker and, for a detached approach, the complete
query geometry revision. No canonical world revision is a predecessor. The
original corridor deadline remains authoritative; ready publication does not
reconstruct a route. Missing journeys receive a checked cancellation.

Physical ownership and actual pending route dependencies retain the original
action as an addressed wait. The registered route bridge acquires the exact
calculation only after proof acceptance and reconstructs overdue dependencies
on recovery. Ordinary migration review and capacity selection are still open.
Canonical migration/birth body updates now change one persistent-map entry;
route passability builds its operation envelope once per read instead of once
for each observed loss. Remaining path-proof/fact-read costs require profiling.

## Financial publication cost

Economic ledger mutations now update persistent account/hold/budget entries.
Successful validation retains one computing-thread image of those immutable
registries. It rechecks changed declarations, unchanged holds referring to a
changed counterparty or budget, nominal ID collisions and affected payer totals.
First-entry and explicit full audits still check all records; a rejected branch
installs no successful image. Zero-valued budgets retain their owner references.
Available-funds sums use unordered participant groups, with no global key ranking.
These are validation projections, never reservation or execution authority.

A bounded local comparison against source30712c3a5 used the same Java21/768MiB
heap,1000 financial accounts and5000 partial payments after warmup (three runs).
Median current-thread CPU was1239ms→55.7ms; allocation2843MB→53.1MB. Every run
produced the same complete financial checksum and passed a full final audit.
Sources, runner, input hashes and results are retained under
`build/economic-ledger-cost-20261111/`. This isolates ledger cost; it establishes
neither server tick latency nor population-scale capacity. Two service-access
failures in GoodsTradeTest reproduce unchanged with the old financial class;
they remain open for shipment migration rather than being hidden by this change.

## Exit evidence

- Every registered kind has exactly one producer-owned execution declaration;
  missing, duplicate, foreign owner and obsolete generation fail before dispatch.
- Every expensive path, including negative choices and recovery preparation,
  advances without the global exact predecessor or an unbounded host handler.
- A deliberately stalled settlement cannot stop another settlement, the hive,
  native movement or ready combat publication. A stalled ordinary job cannot
  consume the responsive reserve. Owner batches see preceding accepted choices.
- Unrelated publications preserve useful work. Changed local and negative inputs,
  expired evaluation windows, foreign body/epoch and geometry changes reject the
  affected result. No generic event retimestamping or blanket trust in reducers.
- Capacity and route waits retain exact continuations and wake conditions;
  restart reconstructs them from schedules/operations/receipts, without duplicate
  chair, resource, cargo, payment, damage or native transfer authority.
- Relevant ordinary, negative and recovery tests pass; remaining baseline failures
  are explicitly reproduced and classified. Registered native scenarios establish
  terminal meal/work/shipment and combat under concurrent HOT/COLD and hive work.
- A verified clean source ref is deployed to the current main server with fresh
  startup, checksum and no-new-quarantine evidence. Profiles report preparation,
  acceptance, ready age, canonical debt, combat latency, CPU/GC and memory.

Population-scale capacity and universal latency need separate measurements;
packaging Pekko and passing isolated executor tests establish neither.

## Fresh-world artifact identity

Changed deployments create a new disposable world. Generation provenance hashes
the actual running mod artifacts; the former optional old-JAR substitution and
its reviewed-neutral class allowlist are retired. Their private allowlist tests
are removed with that sole production path rather than extended for each owner
port. This does not relax normal generation-input fingerprint checks or promise
compatibility with existing worlds.

## Equipment discovery cursor

Guard equipment replacement declares a settlement owner. Source and receiver
searches share one cursor over explicitly declared storage ports. Each CPU slice
charges finite candidate attempts; a yielded search keeps its current candidate.
An unfinished route returns an addressed external wait and resumes that same
candidate after delivery. It does not consume an exact publication predecessor.
The new receiver capability waits at its first unfinished eligible receiver,
rather than speculatively asking every lower-ranked warehouse for a route.
Synchronous legacy selectors retain their existing policy until their owners
are migrated.

A positive choice validates its selected exact item/receiver, current capacity,
custody and walking path. A negative choice additionally validates the complete
eligible local candidate set, surveyed contact geometry and each completed query
under the port that actually issued it. Publication creates the selection and
wake at the current logical clock; it grants neither item custody nor arrival.
Native transfers, initial staffing and remaining guard branches are still open.

Stationary guard EQUIPPING/RETURNING execution now prepares finite choices,
including COLD custody changes, native request creation, approach, cleanup and
post-receipt clearance. Supported clearance stations are chosen on the worker;
the shared ResourceAccessClearance preparation retains a clock-free semantic
goal and local body/execution/declaration/regional geometry facts. Publication
constructs its MovementOrder and issue clock from the accepted current instant.
The exact native request is also constructed at publication; its prepared event
grants no item custody before the existing durable native receipt protocol.
Equipment discovery and execution compose the same ActorPreparationInputs for
nominal actor identity, body, execution, ambient lease and physical incarnation;
family resource, policy, geometry and clock checks remain explicit.

Equipment waits for a native receipt, service access or live-container release
retain their canonical action with exact actor/duty/home/container/item wake
addresses. Advancing the clock alone neither starts an exact worker nor writes
a periodic retry. Receipt/custody/access changes recheck the same local owner
proof; normal native durability and possibly-applied-effect fences remain.

Delegated equipment/retained resource-clearance movement no longer needs an
exact worker merely to cancel the guard's own redundant continuation. An
unavailable equipment goal uses current-clock withdrawal against the current
movement/body projection. Its local proof retains the exact duty, execution and
movement and rechecks source permission/native/combat prefixes; unrelated body
observations alone do not retire this bookkeeping. A restored source rejects
old withdrawal. Staffing-release interruption now uses the same movement owner checkpoint,
constructed from the current body and clock. Restored permission rejects the
prepared withdrawal. A mandatory clearance refusal retains its existing explicit
retry deadline; no passive wake subscription is guessed for a time-dependent
checkpoint.

The live moving-player pursuit check on the equipment increment exposed a
separate combat-policy stop: after an OVERHEAD miss resolved, the guard kept
waiting through weapon recovery even with the player 6–8 blocks away. The duel
policy now permits ordinary APPROACH during that recovery, and position holding
requires current physical contact instead of the weapon cooldown alone.
Unsettled native strikes and busy maneuvers still gate new actions; the retained
next-attack clock continues to reject another strike. This repairs a policy
coupling, not a claim of completed owner migration or measured CPU improvement.

The next native run exposed another, independent stop: Robin stood at
3499.463,67,2799.539 on a closed waterlogged top iron trapdoor. The complete
trace retained repeated APPROACH decisions, no pending weapon cooldown and no
native motion. The saved chunk proves the exact support and dry air above it;
physical body inspection rejected contact solely because the supporting block
contained water. Navigation also replaced waterlogged solids with blocked cubes.

NavigationCell now retains separate medium and support-contact safety. Real
waterlogged collision tops can support feet above the excluded fluid cell;
clearance and swept-body checks still reject entry into its medium. Unsafe
contact surfaces remain forbidden. Native body capture observes the same dry
upper contact without moving the body or granting arrival. Snapshot schema359
and the authored collision certificates encode both facts explicitly; older
worlds are rejected. Certificates are regenerated by the existing native
building-authoring gate, preserving non-fluid shapes. This is a geometry repair
needed by the live guard chain, not a new scheduling mechanism.

The following native pursuit stopped Noel at 3513.925000011921,67,2791.5,
on full cobblestone beside a north/south fence in the same feet cell. The
canonical integer cell lost the body's east-side transit component; selecting
an arbitrary clear side would permit crossing the fence. Schema360 now retains
an explicit `ActorDeparturePose` bound to the observed physical incarnation.
Actor-bound geometry permits only the supported, swept first outward edge;
centred service goals and reentry still use ordinary geometry. Body inspection,
unload, save witnesses and reconstruction carry the same contact, with exact
predecessor checks and current native support/occupancy/owner validation.
Changing the canonical body cell consumes this evidence. This repairs a shared
HOT/COLD geometry boundary; it does not close the remaining owner ports or the
main-thread preparation and publication barriers.

Open combat maneuvers now use the common finite lifecycle choice for launch,
travel deadline, checkpoint wait and closure. Guard advice supplies the explicit
owner and exact appointment proof; the maneuver and movement remain exact local
dependencies. Publication reads the current checkpoint and constructs its clock,
without retaining a post-interruption world. A delayed launch is rejected when
the deadline or body custody changes. HOT motion continues through the native
executor; COLD departure bookkeeping uses the registered combat capability and
common movement advice, granting no physical maneuver to an absent body. The
owner continuation closes that maneuver and releases its exact movement.

Equipment source and return discovery now require the nominal actor identity;
origin, envelope and witnessed departure come from that actor's declaration.
This shared path is used by guards, field workers, extraction and forestry.
The retained storage-route cursor validates its actor/body/custody inputs before
both positive and negative publication, and its wake addresses include the
actor. A same-cell contact change cannot inherit an older route wait. Tool-route
admission uses the same actor lens. Anonymous profile geometry remains available
for explicitly projected future port-to-port legs; it cannot replace an actual
worker declaration. This common boundary is connected, while initial guard
staffing and its higher-priority executable-opportunity proofs remain open.

Retaining a tactical position now checks the same reach, combat-space and
shared-service permission as its first admission. A later body, destination or
service-exit claim retires a guard's firing approach through its movement-owner
checkpoint; renewing the old position cannot bypass that claim. Holding and
replacement use the common predicate for both combat methods. The reducer keeps
its strict claim check, and a refused renewal publishes no positive station.
This closes an observed legacy ranged renewal failure. Supplied ranged guards
now prepare patrol and response positions through the same conditional owner
path as melee guards. Their three-ring search retains its bearing and route
cursors across CPU slices. Completed negative choices retain the actual queried
columns, spatial/service claims, rejected positions, peers, route facts and
current relocation condition, including its time-only expiry. Publication checks
those facts or the exact positive destination; it does not repeat candidate
search. A completed route wait is reconsidered on delivered reads, while a CPU
yield keeps the unfinished cursor. Ammunition exhaustion rejects old patrol
advice and returns control to resupply. Initial staffing and common
higher-opportunity choice remain migration work. These are source boundaries,
not native combat or full migration acceptance.
