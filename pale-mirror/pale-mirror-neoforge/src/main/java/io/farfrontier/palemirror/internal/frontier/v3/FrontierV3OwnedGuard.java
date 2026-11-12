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
    private final Map<SubjectId, FrontierV3OwnedMeleeExecutor> strikes = new LinkedHashMap<>();
    private CompletableFuture<?> command;
    private CompletableFuture<List<FrontierV3OwnedGuardPlanning.Result>> plan;
    private KnownPedestrianRouteKnowledge knowledge;
    private CompletableFuture<List<KnownPedestrianRouteKnowledge>> initialKnowledge;
    private final Set<SurfaceAnchor> failedStations = new LinkedHashSet<>();
    private SurfaceAnchor failedForTarget;
    private long nextSight;
    private String gate = "RECOVERING";
    private Throwable failure;
    private CombatTarget ended;
    FrontierV3OwnedGuard(FrontierBootstrap bootstrap, FrontierV3SecurityOwners.Handle home, FrontierV3SecurityOwners.CombatHandle combat,
            FrontierV3SecurityOwners.Bindings bindings, Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents, ActorSystem<?> system, Runnable ready) {
        this.bootstrap = bootstrap; this.home = home; this.combat = combat; this.bindings = bindings; this.residents = residents; this.system = system; this.ready = ready;
    }
    String diagnostic() { return gate + (failure == null ? "" : ":" + failure.getClass().getSimpleName()); }
    private GuardRecruitmentState home() { return home.view().orElseThrow().state(); }
    private GuardRecruitmentState.Appointment appointment() { return home().appointments().get(combat.owner.subject()); }
    private FrontierV3SecurityOwners.EquipmentHandle equipment(SubjectId item) { return bindings.equipment().get(item); }
    private ActorActuationFacts facts(SubjectId actor) {
        var person = residents.get(actor); if (person == null) return null;
        var body = person.bodyView().orElse(null); var authority = person.authorityView().orElse(null);
        if (body == null || authority == null || person.failed()) return null;
        var state = body.state().body();
        return ActorActuationFacts.owned(state.owner(), state.location(), Optional.ofNullable(state.recovery().current().get(ActorBodyId.recoveryBindingId(actor))), authority.state());
    }
    private Optional<FrontierV3ActorActuation.Read> read() {
        var appointment = appointment(); if (appointment == null) return Optional.empty();
        var actor = facts(appointment.duty().execution().actorId()); if (actor == null) return Optional.empty();
        return Optional.of(new FrontierV3ActorActuation.Read(actor, new Navigation()));
    }
    private MovementOrder goal() {
        var appointment = appointment(); if (appointment == null) return null;
        var duty = appointment.duty();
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
    void advance(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, FrontierWorldProjection> runtime) {
        if (failure != null || home.failed() || combat.failed() || home.view().isEmpty()) return;
        try { advanceCurrent(level, runtime); }
        catch (RuntimeException conflict) {
            failure = conflict; gate = "CONFLICT";
            io.farfrontier.palemirror.PaleMirrorMod.LOGGER.error("PMV3_OWNED_GUARD_CONFLICT duty={}", combat.owner.subject(), conflict);
        }
    }
    private void advanceCurrent(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, FrontierWorldProjection> runtime) {
        // Outstanding effects continue even after appointment or body revocation.
        for (var executor : transfers.values()) executor.advance(level);
        for (var executor : strikes.values()) executor.advance(level);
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
        if (appointment == null || combatState == null) { gate = "NO_APPOINTMENT_OR_RECOVERING"; return; }
        var duty = appointment.duty(); var person = residents.get(duty.execution().actorId());
        var resource = equipment(duty.weapon()); var item = resource == null ? null : resource.state().orElse(null);
        var body = facts(duty.execution().actorId()); var authority = person == null ? null : person.authorityView().map(PersistentResidentAuthority.Projection::state).orElse(null);
        if (item == null || resource.failed() || body == null || authority == null) { gate = "WAITING_PEER_FACTS"; return; }
        installExecutors(level, resource);
        var entity = level.getEntity(ActorBodyId.entityId(bootstrap.worldId(), duty.execution().actorId()));
        if (!(entity instanceof Mob fighter) || !fighter.isAlive()) { gate = "WAITING_BODY"; return; }
        // Insertion precedes the body's durable admission receipt. The entity
        // may already be indexed while its own owner still publishes PREPARED.
        // Do not turn this ordinary wait into a permanent controller conflict.
        if (body.body().filter(binding -> binding.phase() == FencedRecoveryPhase.RUNNING).isEmpty()) {
            gate = "WAITING_BODY_ADMISSION"; return;
        }
        if (!body.execution().equals(Optional.of(duty.execution())) || !body.executionAdmitted()) { gate = "ACTIVITY_REVOKED"; return; }
        var actuation = FrontierV3ActorActuation.capture(read().orElseThrow(), fighter, duty.execution(), this::read);
        if (knowledge == null) {
            if (initialKnowledge == null) {
                var world = runtime.decodedState().orElseThrow();
                runtime.<KnownPedestrianRouteKnowledge>prepareRealtimeBatch(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.COMBAT, duty.home()),
                        List.of(() -> KnownPedestrianRouteKnowledge.forPublicJourney(world, duty.home(), List.of()).forProfile(body.location().navigationProfile())))
                        .ifPresent(future -> { initialKnowledge = future; wake(future); });
            }
            if (initialKnowledge == null || !initialKnowledge.isDone()) { gate = "WAITING_GEOMETRY"; return; }
            knowledge = initialKnowledge.join().getFirst(); initialKnowledge = null;
        }
        if (duty.phase() != GuardDuty.Phase.ON_DUTY) {
            var order = duty.order();
            if (!navigate(level, fighter, actuation, order)) { gate = "EQUIPMENT_APPROACH"; return; }
            if (appointment.equipmentTransfer().isEmpty() && item.transfer().isEmpty() && item.meleeUse().pending().isEmpty()) {
                var seed = resource.seed; var endpoint = seed.container().storage().orElseThrow().endpoint().withStation(order.legalStations().getFirst());
                var slot = (InventoryCustody.ContainerSlot) seed.item().custody();
                var visit = new GuardEquipmentVisit(home.owner(), duty.id(), duty.revision(), duty.phase() == GuardDuty.Phase.EQUIPPING
                        ? PhysicalIntentKind.EQUIPMENT_ISSUE : PhysicalIntentKind.EQUIPMENT_RETURN, resource.owner, item.item(), item.revision(), appointment.reservation(),
                        actuation.id(), endpoint, slot, seed.custody(), new FixedPosition(FixedScalar.whole(body.location().body().x()),
                            FixedScalar.whole(body.location().body().y()), FixedScalar.whole(body.location().body().z())), level.getGameTime());
                command = AskPattern.<PersistentSettlementSecurity.Command, PersistentSettlementSecurity.Receipt>ask(home.actor(),
                        reply -> new PersistentSettlementSecurity.PrepareEquipment(visit, reply), Duration.ofSeconds(3), system.scheduler()).toCompletableFuture();
                wake(command);
            }
            gate = "EQUIPMENT_TRANSFER"; return;
        }
        if (!item.item().custody().equals(new InventoryCustody.Actor(duty.execution().actorId()))
                || !FrontierV3ExactItemPresentation.exactMatch(fighter.getMainHandItem(), item.item())) { gate = "WEAPON_UNAVAILABLE"; return; }
        var order = permission(level);
        var contact = order.map(value -> home().security().contact(duty.home(), value.target())).orElseGet(() -> home().security().contactsIn(duty.home()).stream().findFirst().orElse(null));
        var opponent = contact == null ? null : level.getEntity(contact.target().entity());
        boolean validTarget = opponent instanceof LivingEntity living && living.isAlive()
                && !(living instanceof ServerPlayer player && (player.isCreative() || player.isSpectator()));
        if (contact != null && !validTarget && !Objects.equals(ended, contact.target()) && order.isPresent()) {
            ended = contact.target(); FrontierV3ConfirmedNativeEvent.capture(level, duty.home(), new SecurityEvent.ContactEnded(actuation.id(), duty.home(), contact.target(), contact.revision()));
        }
        boolean visible = validTarget && fighter.hasLineOfSight(opponent)
                && fighter.distanceToSqr(opponent) <= Math.pow(bootstrap.ruleset().security().observationRadius(), 2);
        if (visible && level.getGameTime() >= nextSight && (contact.atTick() < level.getGameTime() || !contact.position().equals(position(opponent)))) {
            nextSight = level.getGameTime() + bootstrap.ruleset().security().observationInterval(); ended = null;
            var sight = new GuardRecruitmentEvent.Sighted(actuation.id(), contact.target(), position(opponent), position(fighter), level.getGameTime());
            command = AskPattern.<PersistentSettlementSecurity.Command, PersistentSettlementSecurity.Receipt>ask(home.actor(),
                    reply -> new PersistentSettlementSecurity.Sighting(sight, reply), Duration.ofSeconds(3), system.scheduler()).toCompletableFuture(); wake(command); return;
        }
        if (plan != null) {
            if (!plan.isDone()) { gate = "WAITING_PREPARATION"; follow(level, fighter, actuation); return; }
            var result = plan.join().getFirst(); plan = null; knowledge = result.knowledge();
            if (result.input().appointment().duty().revision() == duty.revision() && result.input().actuation().equals(actuation.id())) {
                gate = result.gate();
                if (result.mission().isPresent()) {
                    var selected = result.mission().orElseThrow();
                    command = AskPattern.<PersistentSettlementSecurity.Command, PersistentSettlementSecurity.Receipt>ask(home.actor(),
                            reply -> new PersistentSettlementSecurity.SelectMission(selected, reply), Duration.ofSeconds(3), system.scheduler()).toCompletableFuture(); wake(command); return;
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
        var profile = FrontierV3WeaponProfiles.read(fighter.getMainHandItem(), CombatSkillId.SWORD);
        var target = validTarget ? (LivingEntity) opponent : null;
        double distance = target == null ? Double.MAX_VALUE : Math.sqrt(target.getBoundingBox().distanceToSqr(fighter.getEyePosition()));
        var motion = target == null ? new FrontierV3CombatExecutor.ObservedMotion(0, 0, 0, 0) : FrontierV3CombatExecutor.observedMotion(fighter, target, actuation.id(), visible, bootstrap.ruleset().melee().sensingInterval());
        var targetPosition = contact == null ? null : new SurfaceAnchor(contact.position());
        if (!Objects.equals(targetPosition, failedForTarget)) { failedStations.clear(); failedForTarget = targetPosition; }
        var input = new FrontierV3OwnedGuardPlanning.Input(runtime.decodedState().orElseThrow(), home(), appointment, combatState, item, authority, body, actuation.id(), origin, profile,
                FrontierV3OperationEntityParticipant.current(fighter, actuation.id().body().physicalEpoch()).identity().incarnation(),
                target == null ? 0 : FrontierV3CombatExecutor.targetPort(target).identity().incarnation(), distance, motion.separating(), motion.lateral(), visible,
                target == null ? CombatThreatObservation.none() : FrontierV3CombatObservation.observe(fighter, target, actuation.id(), visible,
                    visible && FrontierV3CombatExecutor.threateningSwing(fighter, target, bootstrap.ruleset().melee()), level.getGameTime(), 1),
                target == null || !visible ? Optional.empty() : CombatFacing.observed(target.getLookAngle().x, target.getLookAngle().z), failedStations, level.getGameTime());
        runtime.<FrontierV3OwnedGuardPlanning.Result>prepareRealtimeBatch(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.COMBAT, duty.home()), List.of(input::calculate))
                .ifPresent(future -> { plan = future; wake(future); });
        if (combatState.pending().isEmpty()) follow(level, fighter, actuation);
    }
    private void installExecutors(ServerLevel level, FrontierV3SecurityOwners.EquipmentHandle resource) {
        transfers.computeIfAbsent(resource.owner.subject(), ignored -> new FrontierV3OwnedEquipmentExecutor(resource.owner, resource.actor, system, new FrontierV3OwnedEquipmentExecutor.Source() {
            public Optional<FrontierV3OwnedEquipmentExecutor.Access> current() {
                return resource.state().map(state -> {
                    var pending = state.transfer().map(ExactEquipmentState.PendingTransfer::request).orElse(null);
                    var nativeAccess = pending == null ? Optional.<FrontierV3OwnedEquipmentExecutor.NativeAccess>empty() : Optional.ofNullable(facts(pending.actuation().body().actorId()))
                            .map(actor -> new FrontierV3OwnedEquipmentExecutor.NativeAccess(actor, resource.seed.container(), resource.seed.surface(), resource.seed.custody(),
                                pending.intent().equipmentServiceRequest().orElseThrow().identity(), pending.endpoint().station()));
                    return new FrontierV3OwnedEquipmentExecutor.Access(state, nativeAccess);
                });
            }
            public void published(PersistentExactEquipment.Receipt receipt) { resource.published(new PersistentExactEquipment.Projection(receipt.state().revision(), receipt.state())); }
        }, ready, Duration.ofSeconds(3)));
        strikes.computeIfAbsent(resource.owner.subject(), ignored -> new FrontierV3OwnedMeleeExecutor(resource.owner, resource.actor, system, new FrontierV3OwnedMeleeExecutor.Source() {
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
                FrontierV3CombatFacing.face(fighter, target.getEyePosition());
                read().ifPresent(current -> follow(level, fighter, FrontierV3ActorActuation.capture(current, fighter, strike.attacker().execution(), FrontierV3OwnedGuard.this::read)));
            }
            public void targetEnded(CombatTarget target) {
                var contact = home().security().contact(home.owner().subject(), target);
                var pending = resource.state().orElseThrow().meleeUse().pending().orElseThrow().request();
                if (contact != null) FrontierV3ConfirmedNativeEvent.capture(level, home.owner().subject(),
                        new SecurityEvent.ContactEnded(pending.strike().attacker(), home.owner().subject(), target, contact.revision()));
            }
        }, ready, Duration.ofSeconds(3)));
    }
    private boolean navigate(ServerLevel level, Mob fighter, FrontierV3ActorActuation actuation, MovementOrder order) {
        var result = FrontierV3GoalNavigation.pursue(level, fighter, FrontierV3GoalNavigation.Goal.routed(order, List.of(), bootstrap.bounds()), actuation);
        if (result.status() == FrontierV3GoalNavigation.Status.BLOCKED) {
            order.legalStations().forEach(station -> { if (failedStations.size() < 8) failedStations.add(station); }); gate = "ROUTE_BLOCKED:" + result.reason();
        }
        return result.status() == FrontierV3GoalNavigation.Status.ARRIVED;
    }
    private void follow(ServerLevel level, Mob fighter, FrontierV3ActorActuation actuation) {
        var order = goal(); if (order != null) navigate(level, fighter, actuation, order);
    }
    private void wake(CompletableFuture<?> future) { future.whenComplete((ignored, error) -> ready.run()); }
    private static BlockPosition position(Entity entity) {
        return new BlockPosition(net.minecraft.util.Mth.floor(entity.getX()), net.minecraft.util.Mth.floor(entity.getY()) - 1, net.minecraft.util.Mth.floor(entity.getZ()));
    }
    private final class Navigation implements FrontierV3ActuationNavigation {
        public boolean permitsMovement(MovementOrder order) { return false; }
        public boolean permitsActivityGoal(MovementOrder order) { return order.equals(goal()); }
        public PedestrianTraversalPolicy traversal() { return KnownPedestrianPreferences.of(bootstrap); }
        public Optional<TravelPace> pace() {
            var appointment = appointment(); if (appointment == null) return Optional.empty();
            return residents.get(appointment.duty().execution().actorId()).authorityView().flatMap(value -> value.state().profile())
                    .map(profile -> ResidentWalkingPace.read(bootstrap.ruleset(), profile, LocomotionMode.WALK));
        }
        public boolean permitsCourtesy() { return true; }
        public void requireWaiting(FrontierV3ServiceApproachNavigation.WaitingDirective waiting, ActorActuationId captured) { throw new IllegalArgumentException("guard has no service courtesy claim"); }
        public KnownPedestrianRouteKnowledge waitingKnowledge(FrontierV3ServiceApproachNavigation.WaitingDirective waiting, SurfaceAnchor origin) { throw new IllegalArgumentException("guard has no service courtesy claim"); }
        public Optional<KnownPedestrianRouteKnowledge> movementKnowledge(MovementOrder order) { return Optional.empty(); }
        public Optional<KnownPedestrianRouteKnowledge> activityKnowledge(MovementOrder order) { return permitsActivityGoal(order) ? Optional.ofNullable(knowledge) : Optional.empty(); }
    }
}
