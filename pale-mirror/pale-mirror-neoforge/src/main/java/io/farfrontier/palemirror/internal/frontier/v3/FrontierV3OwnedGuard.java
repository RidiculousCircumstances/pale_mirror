package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.security.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.*;
import org.apache.pekko.actor.typed.ActorSystem;
import org.apache.pekko.actor.typed.javadsl.AskPattern;

/** Native port for one appointed guard. Pure preparation uses the existing fair CPU scheduler;
 * current authority, journal admission and physical mutations use the common native executors.
 */
final class FrontierV3OwnedGuard {
    private final FrontierBootstrap bootstrap;
    private final FrontierV3SecurityOwners.Handle home;
    private final FrontierV3SecurityOwners.CombatHandle combat;
    private final FrontierV3SecurityOwners.Bindings bindings;
    private final Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents;
    private final ActorSystem<?> system;
    private final Runnable ready;
    private final Map<SubjectId, FrontierV3OwnedEquipmentExecutor> transfers = new LinkedHashMap<>();
    private final Map<SubjectId,FrontierV3OwnedEquipmentActorDrop> returnDisposals=new LinkedHashMap<>();
    private final Map<SubjectId, FrontierV3OwnedMeleeExecutor> strikes = new LinkedHashMap<>();
    private final Map<CanonicalOwnerId, FrontierV3OwnedResourceExecutor> stockTransfers = new LinkedHashMap<>();
    private FrontierV3OwnedRangedExecutor ranged;
    private FrontierV3OwnedRangedExecutor.Step rangedStep = FrontierV3OwnedRangedExecutor.Step.IDLE;
    private CompletableFuture<Optional<List<MaterialSourceSelection.Slice>>> supplyPreparation;
    private RangedSupply preparingSupply;
    private ActorActuationId preparingSupplyBody;
    private FrontierV3OwnedResourceExecutor.Step stockStep = FrontierV3OwnedResourceExecutor.Step.IDLE;
    private CompletableFuture<?> command;
    private CompletableFuture<List<FrontierV3OwnedGuardPlanning.Result>> plan;
    private KnownPedestrianRouteKnowledge knowledge;
    private CompletableFuture<List<KnownPedestrianRouteKnowledge>> initialKnowledge;
    private final FrontierV3OwnedGuardStations stations = new FrontierV3OwnedGuardStations();
    private long nextSight;
    private long nativeTick;
    private String gate = "RECOVERING";
    private Throwable failure;
    private final Map<CombatTarget, Long> ending = new HashMap<>();
    private ActorActuationId perceptionIncarnation;
    private GuardRecruitmentState.Retirement exitExpected;
    private record ExitCandidates(KnownPedestrianRouteKnowledge knowledge, Set<SurfaceAnchor> stations) { }
    private CompletableFuture<ExitCandidates> exitPortion;
    private FrontierWorldState exitGeometry;
    private boolean exitUnavailable;
    private String navigationGate = "NONE";
    private FrontierV3GoalNavigation.Status navigationStatus = FrontierV3GoalNavigation.Status.IN_PROGRESS;
    private String exitWaitGate = "NONE";
    private MovementOrder navigationOrder;
    private Optional<FrontierV3GoalNavigation.BlockReason> navigationBlockReason = Optional.empty();
    private final FrontierV3OwnedGuardPatrol patrol;
    private final FrontierV3OwnedGuardSearch investigation;
    private final FrontierV3OwnedMeleeFootwork footwork;
    private final FrontierV3OwnedGuardSupply supplySearch;
    private final FrontierV3OwnedGuardRangedPlanning rangedPlanning;
    private RangedStance rangedSight;
    /** The weapon pickup and return every other trade uses when no player is near. */
    private final FrontierV3OwnedEquipmentTransactions unseenHandovers;
    FrontierV3OwnedGuard(FrontierBootstrap bootstrap, FrontierV3SecurityOwners.Handle home, FrontierV3SecurityOwners.CombatHandle combat,
            FrontierV3SecurityOwners.Bindings bindings, Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents, ActorSystem<?> system, Runnable ready) {
        this.bootstrap = bootstrap; this.home = home; this.combat = combat; this.bindings = bindings; this.residents = residents; this.system = system; this.ready = ready;
        patrol = new FrontierV3OwnedGuardPatrol(ready); investigation = new FrontierV3OwnedGuardSearch(ready); footwork = new FrontierV3OwnedMeleeFootwork(ready);
        supplySearch = new FrontierV3OwnedGuardSupply(ready); rangedPlanning = new FrontierV3OwnedGuardRangedPlanning(ready);
        unseenHandovers = new FrontierV3OwnedEquipmentTransactions(bindings, system, ready, actor -> Optional.ofNullable(facts(actor)));
    }
    private Optional<ExactEquipmentChange> unseenHandover(ServerLevel level, GuardRecruitmentState.Appointment appointment, ExactEquipmentState item,
            ResidentAuthorityState authority, ActorBodyOwnerState body) {
        var duty = appointment.duty(); var resources = bindings.resources().get(duty.home());
        var direction = GuardRecruitmentState.awaitingHandover(appointment);
        if (direction.isEmpty() || resources == null || resources.failed() || resources.state().isEmpty()
                || !authority.permitsActuation(duty.execution())) return Optional.empty();
        var claim = item.reservation().filter(value -> value.operation().equals(appointment.reservation())).orElse(null);
        var vacancy = FrontierV3BodyVacancy.read(level, body);
        if (claim == null || vacancy.isEmpty()) return Optional.empty();
        return FrontierV3OwnedEquipmentTransactions.prepare(level, bindings, resources, item, claim, authority.current().orElseThrow(), duty.source(), direction.orElseThrow() == ActorContainerItemOrder.Direction.TAKE,
                ServiceAccessDemand.Kind.GUARD_EQUIPMENT, Optional.empty(), body, vacancy);
    }
    String diagnostic() { return gate + (failure == null ? "" : ":" + failure.getClass().getSimpleName()) + ":stock=" + stockStep + ":ranged=" + rangedStep; }
    String patrolDiagnostic(GuardDuty duty) { return patrol.diagnostic(duty) + investigation.diagnostic(); }
    void traceMovement(com.google.gson.JsonObject row, GuardDuty duty, long responseAt) {
        var order = goal();
        if (order == null || !order.equals(navigationOrder) || duty.mission().flatMap(GuardMission::response).isEmpty()) return;
        var move = new com.google.gson.JsonObject(); move.addProperty("provider", "GUARD_MISSION"); move.addProperty("owner", order.ownerId().value());
        move.addProperty("revision", order.goalRevision()); move.addProperty("issuedAt", responseAt); move.addProperty("issuedAtSource", "SECURITY_RESPONSE");
        move.addProperty("clock", "WORLD"); move.addProperty("coldTravel", false); row.add("canonicalMovement", move);
        row.addProperty("approachStatus", navigationStatus == FrontierV3GoalNavigation.Status.BLOCKED ? "BLOCKED" : "RESERVED");
    }
    private GuardRecruitmentState home() { return home.view().orElseThrow().state(); }
    private GuardRecruitmentState.Appointment appointment() { return home().appointments().get(combat.owner.subject()); }
    private FrontierV3SecurityOwners.EquipmentHandle equipment(SubjectId item) { return bindings.equipment().get(item); }
    private ActorActuationFacts facts(SubjectId actor) {
        var person = residents.get(actor); return person == null ? null : person.actuationFacts().orElse(null);
    }
    private Optional<FrontierV3ActorActuation.Read> read() {
        var appointment = appointment(); if (appointment == null) return Optional.empty();
        var actor = facts(appointment.duty().execution().actorId()); if (actor == null) return Optional.empty();
        return Optional.of(new FrontierV3ActorActuation.Read(actor, new Navigation()));
    }
    private MovementOrder goal() {
        var appointment = appointment(); if (appointment == null) return null;
        var duty = appointment.duty();
        var retirement = appointment.retirement().orElse(null);
        if (retirement != null && retirement.phase() == GuardRecruitmentState.RetirementPhase.CLEARING_SERVICE)
            return retirement.exit().map(GuardRecruitmentState.ServiceExit::order).orElse(null);
        if (duty.phase() == GuardDuty.Phase.ON_DUTY && home().security().response(duty.id()).isEmpty() && home().routePatrols().controls(duty.execution()))
            return home().routePatrols().movement(duty).orElse(null);
        return duty.phase() == GuardDuty.Phase.ON_DUTY ? duty.mission().map(ignored -> duty.missionOrder()).orElse(null) : duty.order();
    }
    private Optional<CombatOrder> permission(ServerLevel level) {
        var appointment = appointment(); if (appointment == null) return Optional.empty();
        var duty = appointment.duty(); var facts = facts(duty.execution().actorId());
        var profile = residents.get(duty.execution().actorId()).authorityView().flatMap(value -> value.state().profile());
        if (facts == null || profile.isEmpty()) return Optional.empty();
        var entity = level.getEntity(ActorBodyId.entityId(bootstrap.worldId(), duty.execution().actorId()));
        if (!(entity instanceof Mob fighter)) return Optional.empty();
        return FrontierV3OwnedGuardPlanning.order(bootstrap.ruleset(), duty, home(), profile.orElseThrow(), facts,
                FrontierV3SurfaceObservation.observedBody(fighter).supportingSurface(), level.getGameTime());
    }
    void advance(ServerLevel level, FrontierV3ResidentEnvironment environment) {
        if (failure != null || home.failed() || combat.failed() || home.view().isEmpty()) return;
        try { advanceCurrent(level, environment); }
        catch (RuntimeException conflict) {
            footwork.clear(); investigation.clear(); rangedPlanning.clear(); failure = conflict; gate = "CONFLICT";
            io.farfrontier.palemirror.PaleMirrorMod.LOGGER.error("PMV3_OWNED_GUARD_CONFLICT duty={}", combat.owner.subject(), conflict);
        }
    }
    private void advanceCurrent(ServerLevel level, FrontierV3ResidentEnvironment environment) {
        nativeTick = level.getGameTime();
        // Outstanding effects continue even after appointment or body revocation.
        installRangedExecutor(level);
        rangedStep = ranged.advance(level);
        var returning=appointment();
        if(returning!=null)returning.returnDisposal().ifPresent(disposal->{
            var resource=equipment(disposal.request().target().subject());
            if(resource!=null)returnDisposals.computeIfAbsent(resource.owner.subject(),ignored->new FrontierV3OwnedEquipmentActorDrop(resource,system,ready,
                    request->returnDisposalPermitted(level,request)));
        });
        for(var executor:returnDisposals.values())executor.advance(level);
        for (var executor : transfers.values()) executor.advance(level);
        for (var executor : strikes.values()) executor.advance(level);
        for (var executor : stockTransfers.values()) {
            var next = executor.advance(level);
            if (next == FrontierV3OwnedResourceExecutor.Step.CONFLICT && stockStep != next)
                io.farfrontier.palemirror.PaleMirrorMod.LOGGER.warn("PMV3_OWNED_GUARD_STOCK_CONFLICT duty={}", combat.owner.subject());
            stockStep = next;
        }
        if (command != null) {
            if (!command.isDone()) { gate = "WAITING_OWNER"; return; }
            Object reply;
            try { reply = command.join(); }
            catch (CompletionException unavailable) {
                // An unavailable reply is not a domain refusal or a permanent actor failure.
                // Re-read owner publications; retained canonical intentions still own their continuation.
                command = null; gate = "PEER_UNAVAILABLE"; return;
            }
            command = null;
            if (reply instanceof PersistentSettlementSecurity.Receipt receipt) home.published(new PersistentSettlementSecurity.Projection(receipt.state().revision(), receipt.state()));
            else if (reply instanceof PersistentCombat.Receipt receipt) combat.published(new PersistentCombat.Projection(receipt.state().revision(), receipt.state()));
        }
        var appointment = appointment(); var combatState = combat.state().orElse(null);
        if (appointment == null || combatState == null) { releaseExitPreparation(); patrol.clear(); investigation.clear(); footwork.clear(); supplySearch.clear(); rangedPlanning.clear(); gate = "NO_APPOINTMENT_OR_RECOVERING"; return; }
        var duty = appointment.duty(); var person = residents.get(duty.execution().actorId());
        appointment.stock().ifPresent(stock -> installStockExecutor(stock.access().target()));
        var resource = equipment(duty.weapon()); var item = resource == null ? null : resource.state().orElse(null);
        var body = facts(duty.execution().actorId()); var authority = person == null ? null : person.authorityView().map(PersistentResidentAuthority.Projection::state).orElse(null);
        if (item == null || resource.failed() || body == null || authority == null) { gate = "WAITING_PEER_FACTS"; return; }
        if(item.retired()){gate="WEAPON_RETIRED";return;}
        if(appointment.returnDisposal().isPresent()){gate="RETURN_DISPOSAL_IN_PROGRESS";return;}
        unseenHandovers.advance(level, resource.owner, unseenHandover(level, appointment, item, authority, person.bodyView().orElseThrow().state()));
        footwork.retain(item.meleeUse().pending().map(value -> value.request().strike()));
        installExecutors(level, environment, resource);
        boolean clearing = appointment.retirement().filter(value -> value.phase() == GuardRecruitmentState.RetirementPhase.CLEARING_SERVICE).isPresent();
        if (!clearing) releaseExitPreparation();
        if (clearing || duty.phase() != GuardDuty.Phase.ON_DUTY || appointment.storedRecall().isPresent() || appointment.storedDeath().isPresent()) {
            patrol.clear(); investigation.clear(); supplySearch.clear();
        }
        if (duty.phase() != GuardDuty.Phase.RESUPPLYING || appointment.retirement().isPresent() || appointment.storedRecall().isPresent() || appointment.storedDeath().isPresent()) {
            if (supplyPreparation != null) supplyPreparation.cancel(false);
            supplyPreparation = null; preparingSupply = null; preparingSupplyBody = null;
        }
        if (appointment.retirement().isPresent() && !clearing || appointment.storedRecall().isPresent() || appointment.storedDeath().isPresent()) {
            gate = "OWNER_RELEASE_IN_PROGRESS"; return;
        }
        if (clearing && appointment.retirement().orElseThrow().exit().isEmpty()) {
            clearService(level, environment, null, null, body, appointment, resource);
            return;
        }
        if (clearing) {
            var physical = person.bodyView().orElseThrow().state();
            var vacancy = FrontierV3BodyVacancy.read(level, physical);
            var expected = appointment.retirement().orElseThrow();
            if (vacancy.isPresent() && physical.travel().isEmpty() && expected.exit().orElseThrow().order().arrivedAt(body.location().supportingSurface())) {
                var event = new GuardRecruitmentEvent.ServiceExitCleared(duty.id(), expected, duty.execution(), body.location().supportingSurface());
                command = AskPattern.<PersistentSettlementSecurity.Command, PersistentSettlementSecurity.Receipt>ask(home.actor(),
                        reply -> new PersistentSettlementSecurity.ServiceExitColdObserved(event, physical, vacancy.orElseThrow(), authority, reply),
                        Duration.ofSeconds(3), system.scheduler()).toCompletableFuture();
                wake(command); gate = "PUBLISHING_COLD_SERVICE_EXIT"; return;
            }
            if (vacancy.isPresent()) { prepareServiceExit(environment, body, appointment, resource); return; }
        }
        var entity = level.getEntity(ActorBodyId.entityId(bootstrap.worldId(), duty.execution().actorId()));
        if (!(entity instanceof Mob fighter) || !fighter.isAlive()) {
            var physical = person.bodyView().orElseThrow().state();
            if (!clearing && body.executionAdmitted() && body.execution().equals(Optional.of(duty.execution()))
                    && item.item().custody().equals(new InventoryCustody.Actor(duty.execution().actorId()))
                    && FrontierV3BodyVacancy.read(level, physical).isPresent()) {
                boolean arrived = physical.travel().isEmpty() && duty.mission()
                        .filter(ignored -> duty.missionOrder().arrivedAt(body.location().supportingSurface())).isPresent();
                if (needsInvestigation(duty, combatState, level.getGameTime())) advanceInvestigation(environment, body, duty, arrived, level.getGameTime());
                else if (peaceful(duty, combatState, level.getGameTime()) && home().routePatrols().controls(duty.execution())) gate = "GROUP_ROUTE_COLD";
                else if (peaceful(duty, combatState, level.getGameTime())) advancePatrol(environment, body, duty, arrived, false, level.getGameTime());
                else if (duty.phase() == GuardDuty.Phase.ON_DUTY && !combatState.busy()) {
                    patrol.clear();
                    var result = investigation.advanceResponse(environment, home(), duty, body, level.getGameTime());
                    result.knowledge().ifPresent(value -> knowledge = value); gate = result.gate();
                    var vacancy = FrontierV3BodyVacancy.read(level, physical).orElseThrow();
                    result.mission().ifPresent(mission -> {
                        var event = new GuardRecruitmentEvent.MissionChanged(duty.id(), duty.revision(), mission, result.response(), level.getGameTime());
                        command = AskPattern.<PersistentSettlementSecurity.Command, PersistentSettlementSecurity.Receipt>ask(home.actor(),
                                reply -> new PersistentSettlementSecurity.SelectColdResponse(event, physical, vacancy, authority, item, result.observationRevision(),
                                        result.sighting().orElseThrow(), bootstrap.ruleset().security(), result.approachTravelTicks(), reply), Duration.ofSeconds(3), system.scheduler()).toCompletableFuture();
                        wake(command);
                    });
                } else gate = "WAITING_BODY";
            } else gate = "WAITING_BODY";
            return;
        }
        // Insertion precedes the body's durable admission receipt. The entity
        // may already be indexed while its own owner still publishes PREPARED.
        // Do not turn this ordinary wait into a permanent controller conflict.
        if (body.body().filter(binding -> binding.phase() == FencedRecoveryPhase.RUNNING).isEmpty()) {
            gate = "WAITING_BODY_ADMISSION"; return;
        }
        if (!body.execution().equals(Optional.of(duty.execution())) || !body.executionAdmitted()) { gate = "ACTIVITY_REVOKED"; return; }
        var actuation = FrontierV3ActorActuation.capture(read().orElseThrow(), fighter, duty.execution(), this::read);
        if (!prepareKnowledge(environment, body, duty, clearing)) return;
        if (clearing) { clearService(level, environment, fighter, actuation, body, appointment, resource); return; }
        if (duty.phase() == GuardDuty.Phase.RESUPPLYING) {
            supplySearch.clear();
            advanceSupply(level, environment, fighter, actuation, appointment);
            return;
        }
        if (duty.phase() == GuardDuty.Phase.RETURNING && appointment.equipmentTransfer().isEmpty() && item.transfer().isEmpty() && !item.combatPending()) {
            var selection=returnDestination(level,duty,item.item());
            if(selection.destination().isEmpty()) {
                if(selection.unknown()){gate="WAITING_DECLARED_RETURN_STORAGE_OBSERVATION";return;}
                if(appointment.stock().filter(stock->!stock.closed()).isPresent()){gate="WAITING_STOCK_RELEASE_BEFORE_DISPOSAL";return;}
                var request=prepareReturnDisposal(level,fighter,actuation,appointment,item);
                if(request==null){gate="RETURN_DISPOSAL_NOT_CURRENT";return;}
                command=AskPattern.<PersistentSettlementSecurity.Command,PersistentSettlementSecurity.Receipt>ask(home.actor(),
                        reply->new PersistentSettlementSecurity.PrepareReturnDisposal(duty.id(),duty.revision(),request,reply),Duration.ofSeconds(3),system.scheduler()).toCompletableFuture();
                wake(command);gate="RETAINING_RETURN_DISPOSAL";return;
            }
            var destination=selection.destination().orElseThrow();
            var storage=destination.storage();var endpoint=storage.container().storage().orElseThrow().endpoint();
            var visit=new GuardEquipmentVisit(home.owner(),duty.id(),duty.revision(),PhysicalIntentKind.EQUIPMENT_RETURN,resource.owner,item.item(),item.revision(),
                    appointment.reservation(),actuation.id(),endpoint,new InventoryCustody.ContainerSlot(storage.container().id(),destination.slot()),storage.custody(),
                    new FixedPosition(FixedScalar.whole(body.location().body().x()),FixedScalar.whole(body.location().body().y()),FixedScalar.whole(body.location().body().z())),level.getGameTime());
            command=AskPattern.<PersistentSettlementSecurity.Command,PersistentSettlementSecurity.Receipt>ask(home.actor(),
                    reply->new PersistentSettlementSecurity.PrepareEquipment(visit,reply),Duration.ofSeconds(3),system.scheduler()).toCompletableFuture();
            wake(command);gate="SELECTING_RETURN_STORAGE";return;
        }
        if (duty.phase() != GuardDuty.Phase.ON_DUTY) {
            var order = duty.order();
            if (!navigate(level, fighter, actuation, order)) { gate = "EQUIPMENT_APPROACH:" + navigationGate; return; }
            if (appointment.equipmentTransfer().isEmpty() && item.transfer().isEmpty() && !item.combatPending()) {
                var source=resource.warehouse().orElse(null);if(source==null){gate="EQUIPMENT_SOURCE_NOT_CURRENT_WAREHOUSE";return;}
                var endpoint=source.container().storage().orElseThrow().endpoint().withStation(order.legalStations().getFirst());
                var slot=(InventoryCustody.ContainerSlot)item.item().custody();
                var visit = new GuardEquipmentVisit(home.owner(), duty.id(), duty.revision(), duty.phase() == GuardDuty.Phase.EQUIPPING
                        ? PhysicalIntentKind.EQUIPMENT_ISSUE : PhysicalIntentKind.EQUIPMENT_RETURN, resource.owner, item.item(), item.revision(), appointment.reservation(),
                        actuation.id(), endpoint, slot, source.custody(), new FixedPosition(FixedScalar.whole(body.location().body().x()),
                            FixedScalar.whole(body.location().body().y()), FixedScalar.whole(body.location().body().z())), level.getGameTime());
                command = AskPattern.<PersistentSettlementSecurity.Command, PersistentSettlementSecurity.Receipt>ask(home.actor(),
                        reply -> new PersistentSettlementSecurity.PrepareEquipment(visit, reply), Duration.ofSeconds(3), system.scheduler()).toCompletableFuture();
                wake(command);
            }
            gate = "EQUIPMENT_TRANSFER"; return;
        }
        if (!item.item().custody().equals(new InventoryCustody.Actor(duty.execution().actorId()))
                || !FrontierV3ExactItemPresentation.exactMatch(fighter.getMainHandItem(), item.item())) { gate = "WEAPON_UNAVAILABLE"; return; }
        if (duty.method() == CombatMethod.CROSSBOW && !combatState.busy()) {
            if (selectSupply(level, environment, body, appointment)) {
                // Keep this body's preparation origin stable while selecting an
                // available supply. Empty warehouses never enter this hold.
                FrontierV3GoalNavigation.stop(fighter, actuation); return;
            }
        }
        if (perceive(level, fighter, actuation, duty)) {
            if (!combatState.busy()) follow(level, fighter, actuation);
            return;
        }
        if (peaceful(duty, combatState, level.getGameTime()) && home().routePatrols().controls(duty.execution())) {
            patrol.clear(); investigation.clear();
            if (goal() == null) FrontierV3GoalNavigation.stop(fighter, actuation); else follow(level, fighter, actuation);
            gate = "GROUP_ROUTE:" + home().routePatrols().patrol().map(value -> value.mode().name()).orElse("PREPARING_ASSEMBLY"); return;
        }
        if (peaceful(duty, combatState, level.getGameTime())) {
            investigation.clear(); rangedPlanning.clear();
            if (plan != null) { plan.cancel(false); plan = null; }
            var observed = FrontierV3SurfaceObservation.observedBody(fighter).supportingSurface();
            boolean arrived = duty.mission().filter(ignored -> duty.missionOrder().arrivedAt(observed)
                    && observed.equals(body.location().supportingSurface())).isPresent();
            advancePatrol(environment, body, duty, arrived,
                    blockedPatrolGoal(), level.getGameTime());
            if (command == null) follow(level, fighter, actuation);
            return;
        }
        var encounter = bindings.encounters().get(duty.home());
        if (encounter == null || encounter.failed() || encounter.view().isEmpty()) { gate = "WAITING_COORDINATION_OWNER"; follow(level, fighter, actuation); return; }
        var order = permission(level);
        var contact = order.map(value -> home().security().contact(duty.home(), value.target()))
                .or(() -> duty.mission().flatMap(GuardMission::response).map(value -> home().security().contact(duty.home(), value)))
                .orElseGet(() -> home().security().contactsIn(duty.home()).stream().findFirst().orElse(null));
        var opponent = contact == null ? null : level.getEntity(contact.target().entity());
        boolean validTarget = opponent instanceof LivingEntity living && living.isAlive()
                && !(living instanceof ServerPlayer player && (player.isCreative() || player.isSpectator()));
        boolean hasSight = validTarget && fighter.hasLineOfSight(opponent);
        boolean visible = hasSight
                && fighter.distanceToSqr(opponent) <= Math.pow(bootstrap.ruleset().security().observationRadius(), 2);
        if (needsInvestigation(duty, combatState, level.getGameTime())) {
            rangedPlanning.clear();
            if (plan != null) { plan.cancel(false); plan = null; }
            var observed = FrontierV3SurfaceObservation.observedBody(fighter).supportingSurface();
            advanceInvestigation(environment, body, duty, duty.missionArrivedAt(observed)
                    && observed.equals(body.location().supportingSurface()), level.getGameTime());
            if (command == null) follow(level, fighter, actuation);
            return;
        }
        if (duty.method() == CombatMethod.CROSSBOW) {
            if (plan != null) { plan.cancel(false); plan = null; }
            if (contact != null) rangedSight = observeRanged(level, fighter, actuation, contact, validTarget ? (LivingEntity) opponent : null);
            if (combatState.busy()) { rangedPlanning.clear(); gate = "RANGED_" + rangedStep; return; }
        }
        if (plan != null) {
            if (!plan.isDone()) { gate = "WAITING_PREPARATION"; follow(level, fighter, actuation); return; }
            var result = plan.join().getFirst(); plan = null; knowledge = result.knowledge();
            if (result.input().appointment().duty().revision() == duty.revision() && result.input().actuation().equals(actuation.id())) {
                gate = result.gate();
                if (validTarget) FrontierV3CombatTrace.ownedDecision(level, fighter, (LivingEntity) opponent, result);
                result.observation().ifPresent(value -> encounter.actor.tell(new PersistentEncounter.Observe(value, home())));
                if (result.purpose() == FrontierV3OwnedGuardPlanning.Purpose.COVERAGE) {
                    var observed = FrontierV3SurfaceObservation.observedBody(fighter).supportingSurface();
                    advancePatrol(environment, body, duty, duty.mission().filter(ignored -> duty.missionOrder().arrivedAt(observed)
                            && observed.equals(body.location().supportingSurface())).isPresent(),
                            blockedPatrolGoal(), level.getGameTime());
                    if (command == null) follow(level, fighter, actuation);
                    return;
                }
                if (result.purpose() == FrontierV3OwnedGuardPlanning.Purpose.INVESTIGATION) {
                    var observed = FrontierV3SurfaceObservation.observedBody(fighter).supportingSurface();
                    advanceInvestigation(environment, body, duty, duty.missionOrder().arrivedAt(observed)
                            && observed.equals(body.location().supportingSurface()), level.getGameTime());
                    if (command == null) follow(level, fighter, actuation);
                    return;
                }
                investigation.clear();
                patrol.clear();
                if (result.mission().isPresent()) {
                    var selected = result.mission().orElseThrow();
                    command = AskPattern.<PersistentSettlementSecurity.Command, PersistentSettlementSecurity.Receipt>ask(home.actor(),
                            reply -> new PersistentSettlementSecurity.SelectMission(selected,
                                    selected.mission().response().map(targetKey -> result.input().home().security().contact(duty.home(), targetKey)),
                                    result.input().home().security().response(duty.id()), bootstrap.ruleset().security(), level.getGameTime(), reply), Duration.ofSeconds(3), system.scheduler()).toCompletableFuture(); wake(command); return;
                }
                if (result.strike().isPresent() && result.input().combat().revision() == combatState.revision() && result.input().equipment().revision() == item.revision()) {
                    var strike = result.strike().orElseThrow();
                    command = AskPattern.<PersistentCombat.Command, PersistentCombat.Receipt>ask(combat.actor,
                            reply -> new PersistentCombat.Prepare(strike.request(), combatState.revision(),
                                new OwnedCombatRules.Permission(duty, authority, item, strike.permission(), strike.request().strike().preparedAt()), reply),
                            Duration.ofSeconds(3), system.scheduler()).toCompletableFuture(); wake(command); return;
                }
            }
        }
        var origin = FrontierV3SurfaceObservation.observedBody(fighter).supportingSurface();
        var profile = FrontierV3WeaponProfiles.read(fighter.getMainHandItem(), duty.method() == CombatMethod.CROSSBOW ? CombatSkillId.CROSSBOW : CombatSkillId.SWORD);
        var target = validTarget ? (LivingEntity) opponent : null;
        double distance = target == null ? Double.MAX_VALUE : Math.sqrt(target.getBoundingBox().distanceToSqr(fighter.getEyePosition()));
        var motion = target == null ? new FrontierV3CombatExecutor.ObservedMotion(0, 0, 0, 0) : FrontierV3CombatExecutor.observedMotion(fighter, target, actuation.id(), visible, bootstrap.ruleset().melee().sensingInterval());
        var blockage = navigationStatus == FrontierV3GoalNavigation.Status.BLOCKED && Objects.equals(navigationOrder, goal())
                ? navigationBlockReason : Optional.<FrontierV3GoalNavigation.BlockReason>empty();
        var failedStations = order.map(value -> stations.observe(actuation.id(), value, origin, validTarget && !hasSight,
                blockage, level.getGameTime(), bootstrap.ruleset().melee())).orElseGet(() -> { stations.clear(); return Set.of(); });
        var input = new FrontierV3OwnedGuardPlanning.Input(environment.geometry(), home(), appointment, combatState, item, authority, body, actuation.id(), origin, profile,
                FrontierV3OperationEntityParticipant.current(fighter, actuation.id().body().physicalEpoch()).identity().incarnation(),
                target == null ? 0 : FrontierV3CombatExecutor.targetPort(target).identity().incarnation(), distance, motion.separating(), motion.lateral(), visible,
                target == null ? CombatThreatObservation.none() : FrontierV3CombatObservation.observe(fighter, target, actuation.id(), visible,
                    visible && FrontierV3CombatExecutor.threateningSwing(fighter, target, bootstrap.ruleset().melee()), level.getGameTime(), 1),
                target == null || !visible ? Optional.empty() : CombatFacing.observed(target.getLookAngle().x, target.getLookAngle().z), failedStations,
                encounter.view().orElseThrow().state(), encounter.view().orElseThrow().observed().values().stream().map(EncounterParticipant::order).toList(), level.getGameTime());
        if (duty.method() == CombatMethod.CROSSBOW) {
            advanceRanged(level, environment, fighter, actuation, input); return;
        }
        rangedPlanning.clear();
        environment.<FrontierV3OwnedGuardPlanning.Result>prepareRealtimeBatch(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.COMBAT, duty.home()), List.of(input::calculate))
                .ifPresent(future -> { plan = future; wake(future); });
        if (!combatState.busy()) follow(level, fighter, actuation);
    }
    private RangedStance observeRanged(ServerLevel level, Mob fighter, FrontierV3ActorActuation actuation, SecurityState.Contact contact, LivingEntity target) {
        var rules = bootstrap.ruleset().ranged(); long tick = level.getGameTime();
        boolean visible = target != null && fighter.hasLineOfSight(target);
        boolean clear = visible && FrontierV3RangedCombatExecutor.clearShot(level, fighter, target, rules);
        var motion = target == null ? new FrontierV3CombatExecutor.ObservedMotion(0,0,0,0)
                : FrontierV3CombatExecutor.observedMotion(fighter, target, actuation.id(), visible, rules.sensingTicks());
        boolean same = rangedSight != null && rangedSight.observer().equals(actuation.id()) && rangedSight.target().equals(contact.target())
                && tick >= rangedSight.atTick() && tick - rangedSight.atTick() <= 2L * rules.sensingTicks();
        boolean attacking = visible && target.swinging; long opening = same ? rangedSight.openingAt() : -1;
        if (same && visible && (!rangedSight.visible() || rangedSight.attacking() && !attacking)) opening = tick;
        return new RangedStance(actuation.id(), contact.target(), new SurfaceAnchor(contact.position()), visible, clear,
                target != null && FrontierV3RangedCombatExecutor.inRange(fighter, target, rules), visible && motion.separating() < -0.08,
                visible && Math.hypot(motion.x(), motion.z()) > 0.06, attacking, opening, tick);
    }
    private void advanceRanged(ServerLevel level, FrontierV3ResidentEnvironment environment,
            Mob fighter, FrontierV3ActorActuation actuation, FrontierV3OwnedGuardPlanning.Input input) {
        var appointment = input.appointment(); var duty = appointment.duty();
        var stock = appointment.stock().orElse(null);
        var handle = stock == null ? null : bindings.resources().get(stock.access().target().subject());
        var read = handle == null || handle.failed() ? null : handle.read().orElse(null);
        if (read == null || rangedSight == null) { gate = "RANGED_WAITING_INPUTS"; return; }
        boolean stationary = !fighter.getNavigation().isInProgress() && fighter.getDeltaMovement().horizontalDistanceSqr() < 0.0025;
        var result = rangedPlanning.advance(environment, new FrontierV3OwnedGuardRangedPlanning.Input(input, read.state(),
                read.actors().getOrDefault(duty.execution().actorId(), List.of()), stock.access(), rangedSight, stationary));
        if (result.isEmpty()) { gate = "RANGED_PREPARING_POSITION"; follow(level, fighter, actuation); return; }
        var prepared = result.orElseThrow(); knowledge = prepared.knowledge(); gate = prepared.gate();
        if (prepared.purpose() == FrontierV3OwnedGuardPlanning.Purpose.COVERAGE) {
            advancePatrol(environment, input.body(), duty, duty.mission().filter(ignored -> duty.missionOrder().arrivedAt(input.origin())
                    && input.origin().equals(input.body().location().supportingSurface())).isPresent(), blockedPatrolGoal(), level.getGameTime());
        } else if (prepared.purpose() == FrontierV3OwnedGuardPlanning.Purpose.INVESTIGATION) {
            advanceInvestigation(environment, input.body(), duty, duty.mission().isPresent() && duty.missionOrder().arrivedAt(input.origin())
                    && input.origin().equals(input.body().location().supportingSurface()), level.getGameTime());
        } else if (prepared.mission().isPresent()) {
            var selected = prepared.mission().orElseThrow();
            command = AskPattern.<PersistentSettlementSecurity.Command, PersistentSettlementSecurity.Receipt>ask(home.actor(),
                    reply -> new PersistentSettlementSecurity.SelectMission(selected,
                        selected.mission().response().map(target -> prepared.input().common().home().security().contact(duty.home(), target)),
                        prepared.input().common().home().security().response(duty.id()), bootstrap.ruleset().security(), level.getGameTime(), reply),
                    Duration.ofSeconds(3), system.scheduler()).toCompletableFuture(); wake(command); return;
        } else if (prepared.shot().isPresent()) {
            var captured = prepared.input(); var common = captured.common(); var request = prepared.shot().orElseThrow();
            if (common.appointment().duty().revision() == duty.revision() && common.actuation().equals(actuation.id())
                    && common.combat().revision() == input.combat().revision() && common.equipment().revision() == input.equipment().revision()) {
                command = AskPattern.<PersistentCombat.Command, PersistentCombat.Receipt>ask(combat.actor,
                        reply -> new PersistentCombat.PrepareRanged(request, common.combat().revision(), new OwnedCombatRules.RangedPermission(
                            common.appointment().duty(), common.resident(), common.equipment(), captured.stock(), prepared.permission().orElseThrow(), captured.sight(), common.tick()), reply),
                        Duration.ofSeconds(3), system.scheduler()).toCompletableFuture(); wake(command); return;
            }
        }
        if (command == null) follow(level, fighter, actuation);
    }
    private boolean perceive(ServerLevel level, Mob observer, FrontierV3ActorActuation actuation, GuardDuty duty) {
        if (!Objects.equals(perceptionIncarnation, actuation.id())) { ending.clear(); nextSight = 0; perceptionIncarnation = actuation.id(); }
        long tick = level.getGameTime(); if (tick < nextSight) return false;
        var policy = bootstrap.ruleset().security(); nextSight = Math.addExact(tick, policy.observationInterval());
        var knowledge = home().security();
        ending.entrySet().removeIf(entry -> Optional.ofNullable(knowledge.contact(duty.home(), entry.getKey()))
                .filter(contact -> contact.revision() == entry.getValue()).isEmpty());
        for (var contact : knowledge.contactsIn(duty.home())) {
            if (Objects.equals(ending.get(contact.target()), contact.revision()) || !FrontierV3SecurityPerception.terminal(level, observer, contact, policy)) continue;
            FrontierV3ConfirmedNativeEvent.capture(level, duty.home(), new SecurityEvent.ContactEnded(actuation.id(), duty.home(), contact.target(), contact.revision()));
            ending.put(contact.target(), contact.revision());
        }
        var facts = new ArrayList<GuardRecruitmentEvent.Sighted>(); int remaining = SecurityState.MAX_CONTACTS_PER_HOME - knowledge.contactsIn(duty.home()).size();
        for (var target : FrontierV3SecurityPerception.visible(level, observer, duty.home(), knowledge, policy)) {
            var identity = FrontierV3SecurityPerception.target(level, target); var position = position(target);
            if (knowledge.contact(duty.home(), identity) == null) { if (remaining == 0) continue; remaining--; }
            if (FrontierV3SecurityPerception.refresh(knowledge, duty.home(), duty.execution().actorId(), identity, position, tick, policy))
                facts.add(new GuardRecruitmentEvent.Sighted(actuation.id(), identity, position, position(observer), tick));
        }
        if (facts.isEmpty()) return false;
        command = AskPattern.<PersistentSettlementSecurity.Command, PersistentSettlementSecurity.Receipt>ask(home.actor(),
                reply -> new PersistentSettlementSecurity.Sightings(facts, reply), Duration.ofSeconds(3), system.scheduler()).toCompletableFuture();
        wake(command); return true;
    }
    private CombatState groupMechanics(CombatOrder order) {
        var mechanics = combat.state().orElseThrow().mechanics(); var coordinator = bindings.encounters().get(home.owner().subject());
        var plan = coordinator == null ? null : coordinator.view().map(value -> value.state().plans().get(CombatEngagement.Key.of(order))).orElse(null);
        return plan == null ? mechanics : mechanics.withEngagement(plan);
    }
    private boolean blockedPatrolGoal() {
        // Traffic, unloaded chunks and unfinished searches retain their goal.
        // Only a completed negative route proof asks coverage for another post.
        return Objects.equals(goal(), navigationOrder)
                && navigationBlockReason.filter(value -> value == FrontierV3GoalNavigation.BlockReason.KNOWN_NO_PATH).isPresent();
    }
    private boolean peaceful(GuardDuty duty, OwnedCombatState combatState, long tick) {
        return duty.phase() == GuardDuty.Phase.ON_DUTY && duty.mission().flatMap(GuardMission::response).isEmpty()
                && !combatState.busy() && home().security().response(duty.id()).isEmpty()
                && home().security().contactsIn(duty.home()).stream().noneMatch(contact -> contact.current(tick, bootstrap.ruleset().security().contactLifetime()));
    }
    private boolean needsInvestigation(GuardDuty duty, OwnedCombatState state, long tick) {
        return duty.phase() == GuardDuty.Phase.ON_DUTY && (duty.mission().flatMap(GuardMission::response).isPresent() || home().security().response(duty.id()).isPresent())
                && !state.busy() && home().security().contactsIn(duty.home()).stream()
                    .noneMatch(contact -> contact.current(tick, bootstrap.ruleset().security().contactLifetime()));
    }
    private void advanceInvestigation(FrontierV3ResidentEnvironment environment,
            ActorActuationFacts body, GuardDuty duty, boolean arrived, long tick) {
        patrol.clear();
        var result = investigation.advance(environment, home(), duty, body, arrived, tick);
        result.knowledge().ifPresent(value -> knowledge = value); gate = result.gate();
        result.mission().ifPresent(mission -> {
            var response = mission.response().isPresent() ? result.response() : Optional.<SecurityState.Response>empty();
            var selected = new GuardRecruitmentEvent.MissionChanged(duty.id(), duty.revision(), mission, response, tick);
            command = AskPattern.<PersistentSettlementSecurity.Command, PersistentSettlementSecurity.Receipt>ask(home.actor(),
                    reply -> new PersistentSettlementSecurity.SelectInvestigation(selected, body, arrived, result.observationRevision(), result.sighting(),
                            bootstrap.ruleset().security(), result.exhausted(), result.approachTravelTicks(), reply), Duration.ofSeconds(3), system.scheduler()).toCompletableFuture();
            wake(command);
        });
    }
    private void advancePatrol(FrontierV3ResidentEnvironment environment, ActorActuationFacts body,
            GuardDuty duty, boolean arrived, boolean blocked, long tick) {
        var services=bindings.equipmentStorages().values().stream().filter(value->value.container().ownerId().equals(duty.home()))
                .map(value->StorageInteractionStations.boundary(value.surface().position())).distinct().toList();
        var result = patrol.advance(environment, home(), duty, body, arrived, blocked, services, tick);
        result.knowledge().ifPresent(value -> knowledge = value); gate = result.gate();
        result.mission().ifPresent(mission -> {
            var selected = new GuardRecruitmentEvent.MissionChanged(duty.id(), duty.revision(), mission, Optional.empty(), tick);
            command = AskPattern.<PersistentSettlementSecurity.Command, PersistentSettlementSecurity.Receipt>ask(home.actor(),
                    reply -> new PersistentSettlementSecurity.SelectPatrol(selected, body, arrived, blocked, result.target(),
                            bootstrap.ruleset().security().watchTicks(), reply), Duration.ofSeconds(3), system.scheduler()).toCompletableFuture();
            wake(command);
        });
    }
    private record ReturnDestination(EquipmentContainerMove.Storage storage,int slot) { }
    private record ReturnStorage(Optional<ReturnDestination> destination,boolean unknown) { }
    private ReturnStorage returnDestination(ServerLevel level,GuardDuty duty,ExactItemStack item) {
        boolean unknown=false;
        var service=FrontierV3PersistentHosts.exactMenuMove(level);
        for(var storage:bindings.equipmentStorages().values().stream().filter(value->value.container().ownerId().equals(duty.home()))
                .sorted(Comparator.comparing((EquipmentContainerMove.Storage value)->!value.container().id().equals(duty.source().containerId()))
                    .thenComparing(value->value.container().id())).toList()) {
            if(!ResourceStorageSelection.permits(storage.container(),item.economicOwnerId(),item.itemKind(),Set.of(ResourceStorageRole.WAREHOUSE)))continue;
            var at=storage.surface().position();var position=new net.minecraft.core.BlockPos(at.x(),at.y(),at.z());
            if(!FrontierV3LoadedWorld.ready(level,position) || service!=null && service.disrupting(storage.container().id())){unknown=true;continue;}
            var physical=FrontierV3FixedContainerProviders.inspect(level,new net.minecraft.core.BlockPos(at.x(),at.y(),at.z()),storage.container())
                    .filter(FrontierV3PhysicalContainer::declared).orElse(null);if(physical==null)continue;
            for(int slot=0;slot<physical.inventory().getContainerSize();slot++) {
                if(!physical.inventory().getItem(slot).isEmpty())continue;
                var address=new InventoryCustody.ContainerSlot(storage.container().id(),slot);
                boolean occupied=bindings.equipment().values().stream().filter(owner->owner.seed.item().economicOwnerId().equals(duty.home()))
                        .map(FrontierV3SecurityOwners.EquipmentHandle::state).flatMap(Optional::stream)
                        .anyMatch(state->state.currentItem().filter(current->current.custody().equals(address)).isPresent()
                            || state.transfer().filter(pending->pending.request().slot().equals(address)).isPresent()
                            || state.containerMove().pending().map(EquipmentContainerMove.Pending::request).filter(request->request.successor().custody().equals(address)).isPresent());
                if(!occupied)return new ReturnStorage(Optional.of(new ReturnDestination(storage,slot)),false);
            }
        }
        return new ReturnStorage(Optional.empty(),unknown);
    }
    private EquipmentActorDrop.Prepared prepareReturnDisposal(ServerLevel level,Mob fighter,FrontierV3ActorActuation actuation,
            GuardRecruitmentState.Appointment appointment,ExactEquipmentState item) {
        if(home().lastOperationSequence()>Long.MAX_VALUE-3 || !item.item().custody().equals(new InventoryCustody.Actor(appointment.duty().execution().actorId()))
                || !FrontierV3ExactItemPresentation.exactMatch(fighter.getMainHandItem(),item.item()))return null;
        var source=FrontierV3OperationEntityParticipant.current(fighter,actuation.id().body().physicalEpoch());
        long sequence=home().lastOperationSequence()+1;
        var carrier=UUID.nameUUIDFromBytes((home.owner().world().value()+"/return-disposal/"+home.owner().subject().value()+"/"+sequence).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        if(level.getEntity(carrier)!=null)return null;
        var drop=new net.minecraft.world.entity.item.ItemEntity(level,fighter.getX(),fighter.getY()+.25,fighter.getZ(),fighter.getMainHandItem().copy());drop.setUUID(carrier);
        var destination=FrontierV3OperationEntityParticipant.birth(drop);
        var request=new EquipmentActorDrop.Prepared(item.owner(),new OwnerOperationId(home.owner(),OwnerOperationId.Kind.EQUIPMENT_ACTOR_DROP_PREPARE,sequence),
                item.revision(),item.item(),appointment.reservation(),actuation.id(),source.identity().incarnation(),carrier,destination.identity().incarnation(),
                FrontierV3BodyObservation.position(fighter));
        return request.matches(item)?request:null;
    }
    private boolean returnDisposalPermitted(ServerLevel level,EquipmentActorDrop.Prepared request) {
        var appointment=home().appointments().get(request.actuation().execution().activityOwnerId());
        if(appointment==null || appointment.returnDisposal().filter(value->value.request().equals(request)).isEmpty())return false;
        var current=facts(request.actuation().body().actorId());if(current==null)return false;
        var entity=level.getEntity(ActorBodyId.entityId(request.target().world(),request.actuation().body().actorId()));
        if(!(entity instanceof Mob actor) || !FrontierV3ActorActuation.current(current,request.actuation(),actor))return false;
        var storage=returnDestination(level,appointment.duty(),request.expectedItem());
        return !storage.unknown() && storage.destination().isEmpty();
    }
    private void installExecutors(ServerLevel level, FrontierV3ResidentEnvironment environment, FrontierV3SecurityOwners.EquipmentHandle resource) {
        transfers.computeIfAbsent(resource.owner.subject(), ignored -> new FrontierV3OwnedEquipmentExecutor(resource.owner, resource.actor, system,
                FrontierV3OwnedEquipmentSources.source(bindings, resource, actor -> Optional.ofNullable(facts(actor))), ready, Duration.ofSeconds(3)));
        strikes.computeIfAbsent(resource.owner.subject(), ignored -> new FrontierV3OwnedMeleeExecutor(resource.owner, resource.actor, system, new FrontierV3OwnedMeleeExecutor.Source() {
            public Optional<ExactEquipmentState> equipmentState(){return resource.state();}
            public Optional<FrontierV3OwnedMeleeExecutor.Access> current() {
                return resource.state().flatMap(state -> {
                    var pending = state.meleeUse().pending().map(MeleeEquipmentUse.Pending::request).orElse(null);
                    if (pending == null) return Optional.empty();
                    var actor = facts(pending.strike().attacker().body().actorId()); if (actor == null) return Optional.empty();
                    return Optional.of(new FrontierV3OwnedMeleeExecutor.Access(state, actor, permission(level),
                            home().security().contactsIn(home.owner().subject()).stream().map(SecurityState.Contact::target).collect(java.util.stream.Collectors.toSet()),
                            bootstrap.ruleset().melee(), level.getGameTime()));
                });
            }
            public void published(PersistentExactEquipment.Receipt receipt) {
                resource.published(new PersistentExactEquipment.Projection(receipt.state().revision(), receipt.state()));
                combat.actor.tell(new PersistentCombat.EquipmentChanged(new PersistentExactEquipment.Projection(receipt.state().revision(), receipt.state()), level.getGameTime()));
            }
            public void guidance(Mob fighter, LivingEntity target, MeleeStrike strike) {
                var current = read().orElse(null); var order = permission(level).orElse(null); var parent = goal();
                if (current == null || order == null || parent == null || !order.target().equals(strike.target())) return;
                var actuation = FrontierV3ActorActuation.capture(current, fighter, strike.attacker().execution(), FrontierV3OwnedGuard.this::read);
                var rules = bootstrap.ruleset().melee();
                boolean visible = fighter.hasLineOfSight(target);
                if (visible) FrontierV3CombatFacing.face(fighter, target.getEyePosition());
                var access = new FrontierV3MeleeGuidance.Access(rules, bootstrap.bounds(), parent, actuation, order,
                        request -> footwork.select(environment, request, home(), groupMechanics(request.order())),
                        () -> parent.equals(goal()) && permission(level).filter(currentPermission -> currentPermission.target().equals(strike.target())
                                && currentPermission.execution().equals(strike.attacker().execution())).isPresent()
                            && resource.state().flatMap(state -> state.meleeUse().pending()).filter(value -> value.request().strike().equals(strike)).isPresent(), ready);
                FrontierV3MeleeGuidance.observe(level, access, fighter, target, strike,
                        visible && FrontierV3CombatPresentation.track(level, fighter, strike, rules, target), level.getGameTime());
                follow(level, fighter, actuation);
            }
            public void targetEnded(CombatTarget target) {
                var contact = home().security().contact(home.owner().subject(), target);
                var pending = resource.state().orElseThrow().meleeUse().pending().orElseThrow().request();
                if (contact != null) FrontierV3ConfirmedNativeEvent.capture(level, home.owner().subject(),
                        new SecurityEvent.ContactEnded(pending.strike().attacker(), home.owner().subject(), target, contact.revision()));
            }
        }, ready, Duration.ofSeconds(3)));
    }
    private void installStockExecutor(CanonicalOwnerId owner) {
        var handle = bindings.resources().get(owner.subject());
        if (handle == null || !handle.owner.equals(owner)) throw new IllegalStateException("guard stock owner was not declared");
        stockTransfers.computeIfAbsent(owner, ignored -> new FrontierV3OwnedResourceExecutor(owner, combat.owner, handle.actor, system,
                new FrontierV3OwnedResourceExecutor.Source() {
                    public Optional<FrontierV3OwnedResourceExecutor.Access> current() {
                        if (handle.failed()) return Optional.empty();
                        return handle.read().map(index -> {
                            var pending = index.state().pending().get(combat.owner);
                            var request = pending != null && pending.request() instanceof ResourceStockChange.Transfer transfer ? transfer : null;
                            var source = request != null && request.order() instanceof ActorContainerItemOrder container
                                    ? handle.sources.get(container.containerEndpoint().containerId()) : null;
                            var actor = request == null ? null : facts(request.actuation().body().actorId());
                            var current = appointment();
                            boolean admitted = current != null && current.duty().phase() == GuardDuty.Phase.RESUPPLYING
                                    && current.retirement().isEmpty() && current.storedRecall().isEmpty() && current.storedDeath().isEmpty()
                                    && current.stock().filter(stock -> stock.phase() == GuardStockService.Phase.ACTIVE
                                        && stock.access().equals(request == null ? null : request.access()) && stock.transfer().equals(Optional.ofNullable(request))).isPresent();
                            var nativeAccess = source == null || actor == null ? Optional.<FrontierV3OwnedResourceExecutor.NativeAccess>empty()
                                    : Optional.of(new FrontierV3OwnedResourceExecutor.NativeAccess(actor, source, admitted));
                            return new FrontierV3OwnedResourceExecutor.Access(index, nativeAccess);
                        });
                    }
                    public boolean exactItem(InventoryCustody.ContainerSlot slot, net.minecraft.world.item.ItemStack actual) {
                        var id = FrontierV3ExactItemPresentation.itemId(actual).orElse(null);
                        var item = id == null ? null : bindings.equipment().get(id);
                        var state = item == null || item.failed() ? null : item.state().orElse(null);
                        return state != null && !state.retired() && state.item().custody().equals(slot) && FrontierV3ExactItemPresentation.exactMatch(actual, state.item());
                    }
                }, ready, Duration.ofSeconds(3)));
    }
    private void installRangedExecutor(ServerLevel level) {
        if (ranged != null) return;
        ranged = new FrontierV3OwnedRangedExecutor(combat.owner, combat.actor, system, new FrontierV3OwnedRangedExecutor.Source() {
            public Optional<FrontierV3OwnedRangedExecutor.Access> current() {
                var state = combat.state().orElse(null); if (state == null) return Optional.empty();
                var request = state.ranged().pending().map(OwnedRangedCombat.Pending::request)
                        .or(() -> state.ranged().lastClosed().map(value -> value.observed().request())).orElse(null);
                var item = request == null ? null : bindings.equipment().get(request.target().subject());
                var stock = request == null ? null : bindings.resources().get(request.ammunition().target().subject());
                var actor = request == null ? null : facts(request.shot().attacker().body().actorId());
                var entity = request == null ? null : level.getEntity(ActorBodyId.entityId(bootstrap.worldId(), request.shot().attacker().body().actorId()));
                boolean stationary = entity instanceof Mob mob && !mob.getNavigation().isInProgress() && mob.getDeltaMovement().horizontalDistanceSqr() < 0.0025;
                return Optional.of(new FrontierV3OwnedRangedExecutor.Access(state,
                        item == null || item.failed() ? Optional.empty() : item.state(), stock == null || stock.failed() ? Optional.empty() : stock.state(),
                        Optional.ofNullable(actor), permission(level), stationary, bootstrap.ruleset().ranged(), level.getGameTime()));
            }
            public void published(PersistentCombat.Receipt receipt) {
                combat.published(new PersistentCombat.Projection(receipt.state().revision(), receipt.state()));
            }
        }, ready);
    }
    private boolean selectSupply(ServerLevel level, FrontierV3ResidentEnvironment environment,
            ActorActuationFacts body, GuardRecruitmentState.Appointment appointment) {
        var stock = appointment.stock().orElseThrow(); var duty = appointment.duty();
        var handle = bindings.resources().get(stock.access().target().subject());
        var index = handle == null || handle.failed() ? null : handle.read().orElse(null);
        if (index == null || stock.phase() != GuardStockService.Phase.ACTIVE
                || !stock.access().equals(index.state().access().get(combat.owner))) { gate = "WAITING_STOCK_ACCESS"; return true; }
        if (index.state().pending().containsKey(combat.owner)) { gate = "WAITING_STOCK_EFFECT"; return true; }
        boolean supplied = index.actors().getOrDefault(body.actorId(), List.of()).stream().anyMatch(account ->
                index.state().resources().unclaimedQuantity(account.id(), duty.home(), GuardAmmunition.ARROW) > 0);
        if (supplied) { supplySearch.clear(); return false; }
        boolean available = index.supply().accounts().values().stream().anyMatch(value ->
                !index.supply().busy().contains(value.account().id())
                    && index.state().resources().unclaimedQuantity(value.account().id(), duty.home(), GuardAmmunition.ARROW) > 0);
        if (!available) { supplySearch.clear(); gate = "AWAITING_AMMUNITION_PRODUCTION"; return false; }
        var result = supplySearch.advance(environment, new FrontierV3OwnedGuardSupply.Input(environment.geometry(), duty, body,
                index, handle.sources, bootstrap.ruleset().ranged().loadSize()), level.getGameTime());
        gate = result.gate();
        result.selected().ifPresent(event -> {
            command = AskPattern.<PersistentSettlementSecurity.Command,PersistentSettlementSecurity.Receipt>ask(home.actor(),
                    reply -> new PersistentSettlementSecurity.SelectSupply(event, body, reply), Duration.ofSeconds(3), system.scheduler()).toCompletableFuture();
            wake(command);
        });
        return !result.gate().equals("NO_REACHABLE_STOCK_SOURCE") && !result.gate().equals("NO_STOCK_POCKET")
                && !result.gate().equals("WAITING_STOCK_SOURCE_CHANGE");
    }
    private void advanceSupply(ServerLevel level, FrontierV3ResidentEnvironment environment,
            Mob fighter, FrontierV3ActorActuation actuation, GuardRecruitmentState.Appointment appointment) {
        var duty = appointment.duty(); var stock = appointment.stock().orElseThrow(); var supply = stock.supply().orElseThrow();
        if (stock.phase() != GuardStockService.Phase.ACTIVE) { gate = "WAITING_STOCK_ACCESS"; return; }
        if (stock.transfer().isPresent()) { gate = "STOCK_TRANSFER"; return; }
        if (!navigate(level, fighter, actuation, duty.order())) { gate = "STOCK_APPROACH:" + navigationGate; return; }
        var handle = bindings.resources().get(stock.access().target().subject());
        var index = handle == null || handle.failed() ? null : handle.read().orElse(null);
        if (index == null || !stock.access().equals(index.state().access().get(combat.owner)) || index.state().pending().containsKey(combat.owner)) {
            gate = "WAITING_STOCK_OWNER"; return;
        }
        var portion = (ActorContainerItemOrder.Portion.Fungible) supply.order().portion();
        var sourceLayout = index.layouts().get(portion.sourceAccountId());
        // Arrival may precede the shared physical observer's positive source
        // layout. Missing evidence is a continuation, never a failed supply.
        if (sourceLayout == null) { gate = "WAITING_STOCK_SOURCE_LAYOUT"; return; }
        if (!FrontierV3ActorResourceSlots.get(fighter, supply.order().actorSlot()).isEmpty()) {
            if (supplyPreparation != null) supplyPreparation.cancel(false);
            supplyPreparation = null; gate = "STOCK_DESTINATION_CONFLICT"; return;
        }
        if (!supply.equals(preparingSupply) || !actuation.id().equals(preparingSupplyBody)) {
            if (supplyPreparation != null) supplyPreparation.cancel(false);
            supplyPreparation = null; preparingSupply = supply; preparingSupplyBody = actuation.id();
        }
        if (supplyPreparation == null) {
            var resources = index.state().resources();
            environment.<Optional<List<MaterialSourceSelection.Slice>>>prepareAssignedSlices(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, duty.home()),
                    FrontierV3ResidentEnvironment.actionCommand("stock-portions", duty.execution()), io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionUrgency.ORDINARY, () -> {
                        try { return Optional.of(Optional.of(MaterialSourceSelection.select(resources, supply.order()))); }
                        catch (IllegalArgumentException unavailable) { return Optional.of(Optional.empty()); }
                    }).ifPresent(future -> { supplyPreparation = future; wake(future); });
            gate = "PREPARING_STOCK_TAKE"; return;
        }
        if (!supplyPreparation.isDone()) { gate = "PREPARING_STOCK_TAKE"; return; }
        var selected = supplyPreparation.join(); supplyPreparation = null;
        if (selected.isEmpty()) {
            var event = new GuardRecruitmentEvent.SupplyCancelled(duty.id(), duty.revision(), supply);
            command = AskPattern.<PersistentSettlementSecurity.Command,PersistentSettlementSecurity.Receipt>ask(home.actor(),
                    reply -> new PersistentSettlementSecurity.CancelSupply(event, reply), Duration.ofSeconds(3), system.scheduler()).toCompletableFuture();
            wake(command); gate = "STOCK_SOURCE_UNAVAILABLE"; return;
        }
        var scope = residents.get(duty.execution().actorId()).bodyView().orElseThrow().sequence();
        var step = new ActorItemTransferStep(new ActorHotObservation(actuation.id(), scope), selected.orElseThrow(), actuation.id().body().physicalEpoch());
        command = AskPattern.<PersistentSettlementSecurity.Command,PersistentSettlementSecurity.Receipt>ask(home.actor(),
                reply -> new PersistentSettlementSecurity.PrepareSupply(home.owner(), duty.id(), duty.revision(), stock.access(), step, reply),
                Duration.ofSeconds(3), system.scheduler()).toCompletableFuture();
        wake(command); gate = "PREPARING_DURABLE_STOCK_TAKE";
    }
    private boolean prepareKnowledge(FrontierV3ResidentEnvironment environment, ActorActuationFacts body, GuardDuty duty, boolean ordinary) {
        if (knowledge == null) {
            if (initialKnowledge == null) {
                var world = environment.geometry();
                var owner = new ScheduledExecutionOwner(ordinary ? ScheduledExecutionOwner.Kind.SETTLEMENT : ScheduledExecutionOwner.Kind.COMBAT, duty.home());
                environment.<List<KnownPedestrianRouteKnowledge>>prepareOwnerSlices(owner, ordinary
                                ? io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionUrgency.ORDINARY
                                : io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionUrgency.COMBAT,
                        () -> Optional.of(List.of(KnownPedestrianRouteKnowledge.forPublicJourney(world, duty.home(), List.of()).forProfile(body.location().navigationProfile()))))
                        .ifPresent(future -> { initialKnowledge = future; wake(future); });
            }
            if (initialKnowledge == null || !initialKnowledge.isDone()) { gate = "WAITING_GEOMETRY"; return false; }
            knowledge = initialKnowledge.join().getFirst(); initialKnowledge = null;
        }
        return true;
    }
    private boolean navigate(ServerLevel level, Mob fighter, FrontierV3ActorActuation actuation, MovementOrder order) {
        var goal = FrontierV3GoalNavigation.Goal.routed(order, List.of(), bootstrap.bounds());
        var appointment = appointment();
        if (appointment != null && home().routePatrols().controls(appointment.duty().execution())
                && home().routePatrols().movement(appointment.duty()).filter(order::equals).isPresent()) {
            var inspection = home().routePatrols(); var actor = appointment.duty().execution().actorId();
            var start = inspection.selection().filter(value -> value.member(appointment.duty().execution())).map(value -> value.origins().get(actor))
                    .orElseGet(() -> inspection.patrol().orElseThrow().bodies().get(actor));
            boolean rejoining = inspection.patrol().filter(value -> value.mode() == GuardRoutePatrol.Mode.REJOINING).isPresent();
            if (!rejoining && FrontierV3LoadedWorld.ready(level, new net.minecraft.core.BlockPos(order.legalStations().getFirst().x(),
                    order.legalStations().getFirst().y(), order.legalStations().getFirst().z()))
                    && FrontierV3OwnedRoutePatrol.obstruction(level, order.legalStations().getFirst(),
                        facts(appointment.duty().execution().actorId()).location().navigationProfile()).orElse(false)) {
                FrontierV3GoalNavigation.stop(fighter, actuation); navigationOrder = order;
                navigationStatus = FrontierV3GoalNavigation.Status.BLOCKED; navigationBlockReason = Optional.of(FrontierV3GoalNavigation.BlockReason.KNOWN_NO_PATH);
                navigationGate = "RETAINED_ROUTE_CELL_OBSTRUCTED"; return false;
            }
            if (!rejoining) goal = new FrontierV3GoalNavigation.Goal(order.legalStations(), order.capability(),
                    new FrontierV3NavigationScope.Restricted(LocalNavigationEnvelope.around(start, order.legalStations().getFirst().standingBody())),
                    Optional.of(order), List.of(start.supportingSurface(), order.legalStations().getFirst()).stream().distinct().toList());
        }
        var result = FrontierV3GoalNavigation.pursue(level, fighter, goal, actuation);
        navigationOrder = order; navigationBlockReason = result.blockReason(); navigationStatus = result.status(); navigationGate = result.status() + ":" + result.reason();
        if (result.status() == FrontierV3GoalNavigation.Status.BLOCKED) {
            gate = "ROUTE_BLOCKED:" + result.reason();
        }
        return result.status() == FrontierV3GoalNavigation.Status.ARRIVED;
    }
    private void clearService(ServerLevel level, FrontierV3ResidentEnvironment environment, Mob fighter,
            FrontierV3ActorActuation actuation, ActorActuationFacts body, GuardRecruitmentState.Appointment appointment, FrontierV3SecurityOwners.EquipmentHandle resource) {
        var expected = appointment.retirement().orElseThrow(); var duty = appointment.duty();
        if (expected.exit().isPresent()) {
            var exit = expected.exit().orElseThrow();
            if (!navigate(level, fighter, actuation, exit.order())) {
                if (navigationStatus == FrontierV3GoalNavigation.Status.BLOCKED || exitExpected != null) prepareServiceExit(environment, body, appointment, resource);
                else gate = "CLEARING_SERVICE:" + navigationGate;
                return;
            }
            releaseExitPreparation();
            var observed = FrontierV3SurfaceObservation.observedBody(fighter).supportingSurface();
            if (!body.location().supportingSurface().equals(observed)) { gate = "WAITING_SERVICE_EXIT_BODY_OBSERVATION"; return; }
            var event = new GuardRecruitmentEvent.ServiceExitCleared(duty.id(), expected, actuation.id().execution(), observed);
            command = AskPattern.<PersistentSettlementSecurity.Command, PersistentSettlementSecurity.Receipt>ask(home.actor(),
                    reply -> new PersistentSettlementSecurity.ServiceExitObserved(event, actuation.id(), body, reply), Duration.ofSeconds(3), system.scheduler()).toCompletableFuture();
            wake(command); gate = "PUBLISHING_SERVICE_EXIT"; return;
        }
        prepareServiceExit(environment, body, appointment, resource);
    }
    private void prepareServiceExit(FrontierV3ResidentEnvironment environment, ActorActuationFacts body,
            GuardRecruitmentState.Appointment appointment, FrontierV3SecurityOwners.EquipmentHandle resource) {
        var expected = appointment.retirement().orElseThrow(); var duty = appointment.duty();
        var geometry = environment.geometry();
        if (exitUnavailable && exitGeometry != null && !KnownPedestrianRouteKnowledge.sameGeometryInputs(exitGeometry, geometry)) {
            releaseExitPreparation(); gate = "REFRESHING_SERVICE_EXIT_GEOMETRY"; return;
        }
        if (exitExpected != null && !expected.equals(exitExpected)) releaseExitPreparation();
        if (exitPortion != null && !exitPortion.isDone()) { gate = "PREPARING_SERVICE_EXIT"; return; }
        if (exitUnavailable && expected.equals(exitExpected)) { gate = exitWaitGate; return; }
        if (!expected.equals(exitExpected)) { exitExpected = expected; exitGeometry = geometry; }
        if (exitPortion != null) {
            var result = exitPortion.join(); exitPortion = null; knowledge = result.knowledge();
            var origin = body.location().supportingSurface();
            var stations = result.stations().stream().sorted(Comparator.comparingLong((SurfaceAnchor value) -> value.manhattanDistance(origin))
                    .thenComparingInt(SurfaceAnchor::x).thenComparingInt(SurfaceAnchor::y).thenComparingInt(SurfaceAnchor::z))
                    .limit(MovementOrder.MAX_LEGAL_STATIONS).toList();
            if (stations.isEmpty()) { exitWaitGate = "NO_KNOWN_SERVICE_EXIT"; exitUnavailable = true; gate = exitWaitGate; return; }
            var previous = expected.exit().orElse(null);
            if (previous != null && Set.copyOf(previous.order().legalStations()).equals(Set.copyOf(stations))) {
                exitWaitGate = "SERVICE_EXIT_GOAL_UNCHANGED"; exitUnavailable = true; gate = exitWaitGate; return;
            }
            if (previous != null && previous.order().goalRevision() == Long.MAX_VALUE) {
                exitWaitGate = "SERVICE_EXIT_REVISION_EXHAUSTED"; exitUnavailable = true; gate = exitWaitGate; return;
            }
            long revision = previous == null ? expected.activity().operation().sequence() : previous.order().goalRevision() + 1;
            var order = new MovementOrder(duty.id(), duty.execution().actorId(), 1, revision, stations,
                    TraversalCapability.PEDESTRIAN, MovementOrder.ArrivalPolicy.ANY_DECLARED_STATION);
            var event = new GuardRecruitmentEvent.ServiceExitPlanned(duty.id(), expected,
                    new GuardRecruitmentState.ServiceExit(StorageInteractionStations.boundary(bindings.equipmentStorages().get(duty.source().containerId()).surface().position()), order));
            command = AskPattern.<PersistentSettlementSecurity.Command, PersistentSettlementSecurity.Receipt>ask(home.actor(),
                    reply -> new PersistentSettlementSecurity.PlanServiceExit(event, reply), Duration.ofSeconds(3), system.scheduler()).toCompletableFuture();
            releaseExitPreparation(); wake(command); gate = "PUBLISHING_SERVICE_EXIT_GOAL"; return;
        }
        var captured = exitGeometry; var profile = body.location().navigationProfile();
        var boundary = StorageInteractionStations.boundary(bindings.equipmentStorages().get(duty.source().containerId()).surface().position());
        environment.<ExitCandidates>prepareOwnerSlices(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, duty.home()),
                io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionUrgency.ORDINARY, new java.util.function.Supplier<Optional<ExitCandidates>>() {
                    private KnownPedestrianRouteKnowledge currentKnowledge;
                    private ServiceClearanceTargets.EgressSearch search;
                    public Optional<ExitCandidates> get() {
                        if (search == null) {
                            currentKnowledge = KnownPedestrianRouteKnowledge.forPublicJourney(captured, duty.home(), List.of()).forProfile(profile);
                            search = new ServiceClearanceTargets.EgressSearch(boundary, currentKnowledge); return Optional.empty();
                        }
                        return search.advance(io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget.bounded(256))
                                .map(stations -> new ExitCandidates(currentKnowledge, stations));
                    }
                }).ifPresent(future -> { exitPortion = future; wake(future); });
        gate = exitPortion == null ? "WAITING_SERVICE_EXIT_WORKER" : "PREPARING_SERVICE_EXIT";
    }
    /** Detached slices own their old cursor until completion. Cancellation stops
     * rescheduling; it never interrupts native effects or mutates that old cursor. */
    private void releaseExitPreparation() {
        if (exitPortion != null && !exitPortion.isDone()) exitPortion.cancel(false);
        exitPortion = null; exitExpected = null; exitGeometry = null; exitUnavailable = false; exitWaitGate = "NONE";
    }
    private void follow(ServerLevel level, Mob fighter, FrontierV3ActorActuation actuation) {
        if (FrontierV3LocalGoalCorrection.pursueActivity(level, fighter, actuation)) return;
        var permission = permission(level).orElse(null);
        var target = permission == null ? null : level.getEntity(permission.target().entity());
        if (permission != null && permission.method() == CombatMethod.MELEE
                && target instanceof LivingEntity living && living.isAlive() && fighter.hasLineOfSight(living)) {
            var weapon = FrontierV3WeaponProfiles.read(fighter.getMainHandItem(), CombatSkillId.SWORD);
            if (Math.sqrt(living.getBoundingBox().distanceToSqr(fighter.getEyePosition())) <= weapon.reach()
                    && FrontierV3MeleeReach.clearContact(fighter, living)) {
                FrontierV3GoalNavigation.stop(fighter, actuation); return; // Keep contact under the same captured movement authority.
            }
        }
        var order = goal(); if (order != null) navigate(level, fighter, actuation, order);
    }
    private void wake(CompletableFuture<?> future) { future.whenComplete((ignored, error) -> ready.run()); }
    private static BlockPosition position(Entity entity) {
        return new BlockPosition(net.minecraft.util.Mth.floor(entity.getX()), net.minecraft.util.Mth.floor(entity.getY()) - 1, net.minecraft.util.Mth.floor(entity.getZ()));
    }
    private final class Navigation implements FrontierV3ActuationNavigation {
        public Optional<SubjectId> assignedSettlement() { return Optional.ofNullable(appointment()).map(value -> value.duty().home()); }
        public boolean permitsMovement(MovementOrder order) { return false; }
        public boolean permitsActivityGoal(MovementOrder order) { return order.equals(goal()); }
        public PedestrianTraversalPolicy traversal() { return KnownPedestrianPreferences.of(bootstrap); }
        public Optional<TravelPace> pace() {
            var appointment = appointment(); if (appointment == null) return Optional.empty();
            var duty = appointment.duty(); var body = facts(duty.execution().actorId());
            return residents.get(duty.execution().actorId()).authorityView().flatMap(value -> value.state().profile()).map(profile -> {
                var order = body == null ? Optional.<CombatOrder>empty() : FrontierV3OwnedGuardPlanning.order(bootstrap.ruleset(), duty, home(), profile,
                        body, body.location().supportingSurface(), nativeTick);
                var intent = order.map(value -> CombatLocomotion.plan(groupMechanics(value), duty.execution(), CombatEngagement.Key.of(value),
                        body.location().supportingSurface(), bootstrap.ruleset().melee(), value.style())).orElse(new CombatLocomotion.Intent(LocomotionMode.WALK, 1000));
                var base = ResidentWalkingPace.read(bootstrap.ruleset(), profile, intent.mode());
                return new TravelPace(base.blocksPerTick() * intent.multiplierPermille() / 1000.0);
            });
        }
        public boolean permitsCourtesy() { return true; }
        public void requireWaiting(FrontierV3ServiceApproachNavigation.WaitingDirective waiting, ActorActuationId captured) { throw new IllegalArgumentException("guard has no service courtesy claim"); }
        public KnownPedestrianRouteKnowledge waitingKnowledge(FrontierV3ServiceApproachNavigation.WaitingDirective waiting, SurfaceAnchor origin) { throw new IllegalArgumentException("guard has no service courtesy claim"); }
        public Optional<KnownPedestrianRouteKnowledge> movementKnowledge(MovementOrder order) { return Optional.empty(); }
        public Optional<KnownPedestrianRouteKnowledge> activityKnowledge(MovementOrder order) { return permitsActivityGoal(order) ? Optional.ofNullable(knowledge) : Optional.empty(); }
    }
}
