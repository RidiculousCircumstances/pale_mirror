# Resident behaviour, safety and group transport migration

Accepted user scope: restore previous v3's working group transport/expeditions,
non-work behaviour and civilian evasion in the independent-owner checkpoint
runtime. Source baseline72fab71ec; Minecraft1.21.1/NeoForge21.1.248 unchanged.
Current ordinary MAIN remains the accepted trade release until verified adoption.
No companies, housing construction, automatic structural repair, hive or scheduler
replacement. Settlements remain the economic participants. Fresh worlds only.

## Dependency map before changes

| Existing behaviour | Keep/adapt boundary | Missing current connection |
| --- | --- | --- |
| ResidentRoutines / ResidentRoutine.Kind | Keep STROLL/LOOK_AROUND/GREET/STRETCH/SIT, hashed cadence/cooldown, authored REST seats, bounded target selection and visible gestures | Old row/admission accesses aggregate assignment, inventory, seats and movement; current household owns food/production and common body has no LEISURE capability |
| EvasionProcess / EvasionDestinations | Keep dated threat knowledge, move away/seek protection, quiet interval, suspend/release and resume former work | Current security records harm but no independent SAFETY activity owns the civilian's reaction |
| UnitGroupProcess / GroupFormation | Keep exact members, rendezvous, group route, formation/participant arrival and terminal cleanup | No GROUP_MEMBER/TRANSIT common body capability or independent group publication |
| TransportMissionProcess / ExpeditionSupplyProcess | Keep funded economic dispatch, actual pickup/cargo, supplies, travel/arrival/return; pack participants where previously supported | Current independent trade holds one pedestrian job/one stack; aggregate mission/company machinery cannot be reactivated |

Shared dependencies: ResidentAuthorityChange and PersistentResidentAuthority own
exclusive grants/suspension/checkpoints; body owner owns actual physical history;
OwnedBodyTravel/OwnedActivityNavigation/GoalNavigation own HOT/COLD motion; exact
and fungible stock owners own items; finance owns settlement money. New consumers
register declared capabilities and explicit controller permissions, never borrow
another business owner's job or infer ownership from an ID/collection.

Implement personal behaviour first because routine interruption and civilian
safety share the same per-person grant lifecycle needed by group participants.
Use one independent behaviour owner per settlement, with addressed per-person
optional routine/safety jobs and exclusive REST-seat reservations. Retain each
purpose and exact predecessor; shared mechanisms remain outside the domain. Native/perception ingress
supplies confirmed dated threat facts; it does not select a destination. Shared
physical navigation remains the only actuator. Food/work/clinical requests end
optional routines at safe checkpoints; safety retains permitted interrupted work
and relinquishes it after the observed threat/quiet boundary.

Then connect group transport to actual settlement procurement, preserving the
existing single-courier choice when it is the economical admissible alternative.
Group formation and provisioning are transport-owned, not a second trade ledger,
route planner or inventory model. The old company contract substrate is removed
from this path, not preserved as a compatibility mode.

## Verification questions

- Can optional behaviour be interrupted by food/work/danger without retaining a
  seat, actuator or execution? Can an old grant/result affect its successor?
- Does confirmed harm wake the exact civilian, choose a reachable safer point,
  survive blocked candidates and return authority after quiet? No omniscient
  attacker tracking and no fake successful route.
- Does the actual economically admitted group assemble, load existing goods and
  supplies, travel with the exact members, receive and return? A blocked member,
  death, shortage or unload must retain/retire the correct obligations.
- Reuse unchanged stock, finance and native traversal evidence. Add meaningful
  state/codec/interruption negatives and one connected fresh geographic native
  observation with existing tools. No tests per class or native run per helper.
- Completion requires verified ordinary fresh MAIN adoption, trace cleanup and
  explicit remaining limitations; implementation presence is not runtime proof.

Status: dependency map recorded; implementation in progress, no new runtime
result or completed migration claimed.

Implementation checkpoint03:33UTC: personal owner/state/codec, dated threat ingress,
authority subscriptions, bounded destination cursor and common body/navigation
capabilities are connected; first compile passed. Seat unload, pending handoff
and local COLD exit are being completed before runtime checks. One narrow body
seat-exit receipt, not synthetic walking or native observation, owns offscreen
standing. An optional rest ends after saved unload; reconstruction waits for
that supported exit and reservation settlement. No early release of an occupied
seat, carrier rebinding across body epochs or per-effect legacy WAL is introduced.
Group transport/expedition work remains unimplemented; MAIN is unchanged.

The first focused lifecycle checks pass (three connected interruption/recovery
cases). Economic staffing now treats explicitly optional activities as candidates
for an offer; it does not preempt or manufacture a job. The personal owner sees
that real allocation and performs the ordinary release. Native body publications
address pending personal continuations directly, avoiding a full review-period
wait after seat/arrival evidence. Work remains unverified in Minecraft.

Private connected candidate before native observation: build/behaviour-native-candidate-20261118.log
passes compilation/pilot compilation, focused personal/body checks, architecture
and contract checks, style, isolated-runtime verification and packaged JAR.
An earlier broader selection exposed unchanged aggregate-fixture debt:
SettlementStaffingPolicyTest constructs the old family registry (missing adopted
families), and five FrontierV3ActorActuationTest cases expect residents inside
the deliberately empty legacy aggregate. Their original failures remain in
build/behaviour-connected-candidate-20261118.log; old tests are not rewritten.
No all-tests-green claim. Existing independent-body and architecture checks pass.

Static lifecycle audit also prevents new body PREPARED from replacing the local
seat-exit receipt before its owner settles the reservation. Safety retains an
explicit quiet-until deadline; a stale last-seen position cannot extend it, and
only fresh dangerous sight or a new harm refreshes it. This matches prior Evasion
quiet semantics. A blocked route remains a named wait while danger is current.

R91 exploratory native probe (c46fa1fd9) generated fresh geographic seed140 and
registered59 independent residents, then rejected an invalid upper-case command
identity from the new destination cursor before behaviour acceptance. Exact
stack: build/behaviour-r91-20261118/runtime/logs/latest.log, Planning constructor.
Correction uses the purpose's stable wire tag in that private request identity.
R91 supplies no behaviour proof. Native saved all dimensions/pending0 and exited;
all8 compiled roots unchanged (build/behaviour-r91-20261118/exit-roots.json).
