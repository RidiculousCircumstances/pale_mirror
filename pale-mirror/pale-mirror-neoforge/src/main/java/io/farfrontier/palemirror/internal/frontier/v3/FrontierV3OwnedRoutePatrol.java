package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import org.apache.pekko.actor.typed.ActorSystem;
import org.apache.pekko.actor.typed.javadsl.AskPattern;

/** Budgeted adapter for security's own route operation. It observes existing
 * demand and bodies, never creates a guard, repairs a road or moves a body. */
final class FrontierV3OwnedRoutePatrol {
    private final FrontierBootstrap bootstrap;
    private final FrontierV3SecurityOwners.Bindings bindings;
    private final Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents;
    private final ActorSystem<?> system;
    private final Runnable ready;
    private final List<Home> homes;
    private int cursor;
    FrontierV3OwnedRoutePatrol(FrontierBootstrap bootstrap, FrontierV3SecurityOwners.Bindings bindings,
            Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents, ActorSystem<?> system, Runnable ready) {
        this.bootstrap = bootstrap; this.bindings = bindings; this.residents = residents; this.system = system; this.ready = ready;
        homes = bindings.homes().values().stream().sorted(Comparator.comparing(value -> value.owner().subject())).map(Home::new).toList();
    }
    void advance(ServerLevel level, FrontierV3ResidentEnvironment environment, FrontierV3PhysicalTransitionBudget budget) {
        if (homes.isEmpty() || !budget.tryStart()) return;
        cursor = Math.floorMod(cursor, homes.size()); homes.get(cursor++).advance(level, environment, budget);
    }
    com.google.gson.JsonObject diagnostic(SubjectId home) {
        var result = new com.google.gson.JsonObject();
        var slot = homes.stream().filter(value -> value.owner.owner().subject().equals(home)).findFirst().orElse(null);
        if (slot == null || slot.owner.view().isEmpty()) return result;
        var state = slot.owner.view().orElseThrow().state().routePatrols();
        var group = state.patrol(); var selection = state.selection();
        result.addProperty("homeRoutePatrolGate", slot.gate);
        result.addProperty("homeRoutePatrolPhase", selection.filter(GuardPatrolSelection::active).isPresent() ? "PREPARING"
                : group.map(value -> value.patrol().status().name()).orElseGet(() -> selection.isPresent() ? "PREPARATION_BLOCKED" : "NONE"));
        result.addProperty("homeRoutePatrolMode", group.map(value -> value.mode().name()).orElse("NONE"));
        result.addProperty("homeRoutePatrolId", group.map(value -> value.patrol().taskId().value()).orElseGet(() -> selection.map(value -> value.cause().id().value()).orElse("NONE")));
        result.addProperty("homeRoutePatrolRevision", group.map(GuardRoutePatrol::revision).orElse(0L));
        result.addProperty("homeRoutePatrolCursor", group.map(value -> value.patrol().routeIndex()).orElse(-1));
        result.addProperty("homeRoutePatrolLosses", state.losses().size());
        var members = group.map(value -> value.patrol().memberIds()).orElseGet(() -> selection.map(value -> value.unit().memberIds()).orElse(List.of()));
        result.addProperty("homeRoutePatrolMemberCount", members.size());
        result.addProperty("homeRoutePatrolReleased", group.filter(value -> value.patrol().active()).isEmpty() && selection.filter(GuardPatrolSelection::active).isEmpty());
        result.addProperty("homeRoutePatrolBlockReason", selection.flatMap(GuardPatrolSelection::blocked)
                .or(() -> group.flatMap(value -> value.patrol().blockReason())).map(Enum::name).orElse("NONE"));
        var cause = selection.map(GuardPatrolSelection::cause).or(() -> group.map(GuardRoutePatrol::cause));
        cause.ifPresent(value -> result.add("homeRoutePatrolCause", com.google.gson.JsonParser.parseString(FrontierV3ServerDiagnostic.position(value.surface()))));
        var roster = new com.google.gson.JsonArray(); members.forEach(value -> roster.add(value.value())); result.add("homeRoutePatrolMembers", roster);
        if (!slot.surfaces.isEmpty()) {
            result.add("homeRoutePatrolEntry", com.google.gson.JsonParser.parseString(FrontierV3ServerDiagnostic.position(slot.surfaces.getFirst().standingBody())));
            result.add("homeRoutePatrolInspectionPoint", com.google.gson.JsonParser.parseString(FrontierV3ServerDiagnostic.position(
                    slot.surfaces.get(Math.min(12, slot.surfaces.size() - 1)).standingBody())));
        }
        return result;
    }
    private record DeclaredRoute(TraversalTopology route, List<SurfaceAnchor> surfaces, List<SurfaceAnchor> observations) { }
    private final class Home {
        final FrontierV3SecurityOwners.Handle owner;
        final UnitNavigationProfile surveyProfile;
        CompletableFuture<PersistentSettlementSecurity.Receipt> update;
        CompletableFuture<DeclaredRoute> routePreparation;
        TraversalTopology route;
        List<SurfaceAnchor> surfaces = List.of(), observations = List.of();
        Preparation assembly;
        int surface;
        String gate = "RECOVERING";
        Home(FrontierV3SecurityOwners.Handle owner) {
            this.owner = owner;
            surveyProfile = UnitNavigationProfile.enclosing(OwnedActorDeclaration.of(bootstrap).values().stream()
                    .filter(value -> value.settlementId().equals(owner.owner().subject()) && value.profile().isPresent())
                    .map(value -> value.initialLocation().navigationProfile()).toList());
        }
        Map<SubjectId, ActorActuationFacts> facts() {
            var current = owner.view().orElseThrow().state(); var result = new LinkedHashMap<SubjectId, ActorActuationFacts>();
            current.appointments().values().forEach(value -> {
                var person = residents.get(value.duty().execution().actorId());
                if (person != null) person.actuationFacts().ifPresent(body -> result.put(body.actorId(), body));
            });
            return Map.copyOf(result);
        }
        void send(GuardRecruitmentEvent.Route event, Map<SubjectId, ActorActuationFacts> bodies) {
            update = AskPattern.<PersistentSettlementSecurity.Command, PersistentSettlementSecurity.Receipt>ask(owner.actor(),
                    reply -> new PersistentSettlementSecurity.RoutePatrolUpdate(event, bodies, reply), Duration.ofSeconds(3), system.scheduler()).toCompletableFuture();
            update.whenComplete((ignored, failure) -> ready.run());
        }
        void advance(ServerLevel level, FrontierV3ResidentEnvironment environment, FrontierV3PhysicalTransitionBudget budget) {
            if (owner.failed() || owner.view().isEmpty()) return;
            if (update != null) {
                if (!update.isDone()) { gate = "WAITING_SECURITY_OWNER"; return; }
                try {
                    var receipt = update.join(); owner.published(new PersistentSettlementSecurity.Projection(receipt.state().revision(), receipt.state()));
                } catch (CompletionException unavailable) { gate = "SECURITY_REPLY_UNAVAILABLE"; }
                update = null;
            }
            var state = owner.view().orElseThrow().state(); var bodies = facts(); long tick = level.getGameTime();
            if (route == null) {
                if (routePreparation == null) {
                    var geometry = environment.geometry();
                    environment.<DeclaredRoute>prepareOwnerSlices(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, owner.owner().subject()),
                            io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionUrgency.ORDINARY,
                            () -> {
                                var topology = geometry.routeTopology().settlementTraversalTopology(bootstrap, owner.owner().subject());
                                var points = topology.linearCorridorSurfaces();
                                var observed = FrontierRouteNetwork.physicalSurfaceCells(points.stream().map(SurfaceAnchor::support).toList()).stream().map(SurfaceAnchor::new).toList();
                                return Optional.of(new DeclaredRoute(topology, points, observed));
                            })
                            .ifPresent(value -> { routePreparation = value; value.whenComplete((ignored, error) -> ready.run()); });
                    gate = "PREPARING_DECLARED_ROUTE"; return;
                }
                if (!routePreparation.isDone()) return;
                var declared = routePreparation.join(); route = declared.route(); surfaces = declared.surfaces(); observations = declared.observations();
            }
            var selecting = state.routePatrols().selection().filter(GuardPatrolSelection::active);
            if (selecting.isPresent()) { prepare(level, environment, state, selecting.orElseThrow(), bodies); return; }
            var running = state.routePatrols().patrol().filter(value -> value.patrol().active());
            if (running.isPresent()) { progress(level, state, running.orElseThrow(), bodies, budget); return; }
            assembly = null;
            var cause = state.routePatrols().pending();
            if (cause.isPresent()) {
                var available = state.appointments().values().stream().filter(value -> eligible(state, value, bodies)
                            && io.farfrontier.palemirror.frontier.v3.model.security.GuardRelief.onWatch(value.duty(), bootstrap.ruleset().residentLife(), level.getGameTime()))
                        .sorted(Comparator.<GuardRecruitmentState.Appointment>comparingLong(value -> distance(bodies.get(value.duty().execution().actorId()).location().supportingSurface(),
                            cause.orElseThrow().route().linearCorridorSurfaces().getFirst())).thenComparing(value -> value.duty().id())).limit(2).toList();
                if (available.size() < 2) { gate = "WAITING_TWO_ARMED_GUARDS"; return; }
                var executions = new LinkedHashMap<SubjectId, ActorExecutionId>(); var origins = new LinkedHashMap<SubjectId, BodyPosition>();
                available.forEach(value -> { var actor = value.duty().execution().actorId(); executions.put(actor, value.duty().execution()); origins.put(actor, bodies.get(actor).location().body()); });
                var unit = RouteUnitManifest.patrol(cause.orElseThrow().id(), available.getFirst().duty().execution().actorId(),
                        List.of(available.getLast().duty().execution().actorId()));
                if (origins.values().stream().distinct().count() != origins.size()) { gate = "WAITING_DISTINCT_GUARD_ORIGINS"; return; }
                send(new GuardRecruitmentEvent.RouteSelecting(new GuardPatrolSelection(cause.orElseThrow(), unit, executions, origins, Optional.empty())), bodies);
                gate = "RESERVING_INSPECTION_COHORT"; return;
            }
            // Scan a bounded portion of already requested route cells. No chunk ticket.
            for (int i = 0; i < 16 && budget.tryStart(); i++) {
                surface = Math.floorMod(surface, observations.size()); var point = observations.get(surface++);
                if (!FrontierV3SceneDemand.observe(level, point.support()).active()) continue;
                var observed = obstruction(level, point, surveyProfile);
                if (observed.isEmpty()) continue;
                boolean lost = observed.orElseThrow();
                if (lost != state.routePatrols().losses().containsKey(point.support())) {
                    send(new GuardRecruitmentEvent.RouteObserved(route, point.support(), lost, tick), bodies); gate = "OBSERVING_ROUTE_CHANGE"; return;
                }
            }
            gate = "NO_UNINSPECTED_ROUTE_LOSS";
        }
        void prepare(ServerLevel level, FrontierV3ResidentEnvironment environment, GuardRecruitmentState state,
                GuardPatrolSelection selection, Map<SubjectId, ActorActuationFacts> bodies) {
            if (selection.members().values().stream().anyMatch(execution -> {
                var appointment = state.appointments().get(execution.activityOwnerId());
                return !eligible(state, appointment, bodies) || !appointment.duty().execution().equals(execution);
            })) {
                if (assembly != null) { if (assembly.future != null) assembly.future.cancel(false); FrontierV3ResidentNavigation.releaseNative(assembly.key); }
                assembly = null; send(new GuardRecruitmentEvent.RouteSelectionFailed(selection, RoutePatrolBlockReason.CHANGED_OWNED_BODY), bodies); return;
            }
            if (selection.origins().entrySet().stream().anyMatch(entry -> !bodies.get(entry.getKey()).location().body().equals(entry.getValue()))) {
                gate = "WAITING_SELECTED_ORIGINS"; return;
            }
            if (assembly == null || !assembly.selection.equals(selection)) assembly = new Preparation(selection, bodies, environment.geometry());
            var work = assembly;
            var geometry = environment.geometry();
            if (work.future == null) {
                if (work.waiting && !KnownPedestrianRouteKnowledge.sameGeometryInputs(work.geometry, geometry, work.endpoints))
                    work.waiting = false;
                work.latest = geometry;
            }
            if (work.waiting) {
                if (!FrontierV3ResidentNavigation.nativeReady(work.key)) { gate = "WAITING_ASSEMBLY_GEOMETRY"; return; }
                work.waiting = false;
            }
            if (work.future == null) {
                var view = PedestrianRoutePlanning.readView(); var reads = FrontierV3ResidentNavigation.nativeReads(work.key);
                environment.<PedestrianRoutePlanning.Prepared<Optional<PatrolAssemblyPreparation.Outcome>>>prepareOwnerSlices(work.key.owner(), ScheduledExecutionUrgency.ORDINARY, () -> {
                    var result = PedestrianRoutePlanning.prepare(view, reads, () -> FrontierWorldState.duringUnpublishedTransition(() -> ImmutablePlanningScope.within(work::advance)));
                    return PedestrianRoutePlanning.completedStep(result);
                }).ifPresent(value -> { work.future = value; value.whenComplete((ignored, failure) -> ready.run()); });
                gate = "PREPARING_EXACT_ASSEMBLY"; return;
            }
            if (!work.future.isDone()) return;
            var step = work.future.join(); work.future = null;
            if (step.observation().result().isEmpty()) {
                work.waiting = FrontierV3ResidentNavigation.awaitNative(work.key, step, ready); gate = "WAITING_ASSEMBLY_GEOMETRY"; return;
            }
            var outcome = step.observation().result().orElseThrow();
            if (!work.routesCurrent(geometry)) {
                work.latest = geometry; ready.run(); gate = "ASSEMBLY_GEOMETRY_CHANGED"; return;
            }
            assembly = null; FrontierV3ResidentNavigation.releaseNative(work.key);
            if (outcome.selected().isEmpty()) { send(new GuardRecruitmentEvent.RouteSelectionFailed(selection, work.blockReason), bodies); return; }
            var selected = RoutePatrol.selected(work.task, work.home, outcome.selected().orElseThrow(), selection.cause().route());
            send(new GuardRecruitmentEvent.RouteStarted(new GuardRoutePatrol(selection.cause(), selected, selection.members(), 1, GuardRoutePatrol.Mode.ACTIVE)), bodies);
            gate = "ADMITTING_EXACT_FORMATION";
        }
        void progress(ServerLevel level, GuardRecruitmentState state, GuardRoutePatrol group, Map<SubjectId, ActorActuationFacts> bodies, FrontierV3PhysicalTransitionBudget budget) {
            boolean lost = group.members().values().stream().anyMatch(execution -> {
                var appointed = state.appointments().get(execution.activityOwnerId()); var body = bodies.get(execution.actorId());
                return appointed == null || appointed.duty().phase() == GuardDuty.Phase.RETURNING || appointed.retirement().isPresent()
                        || appointed.storedDeath().isPresent() || appointed.storedRecall().isPresent() || body != null && body.location().condition().status() == ActorLifeStatus.DEAD;
            });
            var id = group.patrol().taskId(); long predecessor = group.revision();
            if (lost) { send(new GuardRecruitmentEvent.RouteEnded(id, predecessor, Optional.empty(), Optional.of(RoutePatrolBlockReason.MISSING_OWNED_BODY)), bodies); return; }
            boolean quiet = group.members().values().stream().allMatch(execution -> eligible(state, state.appointments().get(execution.activityOwnerId()), bodies));
            boolean displaced = group.members().keySet().stream().anyMatch(actor -> bodies.containsKey(actor) && group.displaced(actor, bodies.get(actor).location().body()));
            if (!quiet || displaced && group.mode() == GuardRoutePatrol.Mode.ACTIVE) {
                if (group.mode() != GuardRoutePatrol.Mode.PAUSED) send(new GuardRecruitmentEvent.RouteMode(id, predecessor, GuardRoutePatrol.Mode.PAUSED), bodies);
                gate = "PAUSED_FOR_GUARD_ACTIVITY"; return;
            }
            if (group.mode() == GuardRoutePatrol.Mode.PAUSED) {
                send(new GuardRecruitmentEvent.RouteMode(id, predecessor, GuardRoutePatrol.Mode.REJOINING), bodies); return;
            }
            if (group.mode() == GuardRoutePatrol.Mode.REJOINING) {
                if (group.bodies().entrySet().stream().allMatch(entry -> entry.getValue().equals(bodies.get(entry.getKey()).location().body())))
                    send(new GuardRecruitmentEvent.RouteMode(id, predecessor, GuardRoutePatrol.Mode.ACTIVE), bodies);
                gate = "REJOINING_RETAINED_FORMATION"; return;
            }
            // This operation addresses one retained incident. A nearby authored
            // wall cannot confirm another loss or finish a cohort still assembling.
            if (group.patrol().status() == RoutePatrolStatus.EN_ROUTE) {
                var point = new SurfaceAnchor(group.cause().surface());
                for (var actor : group.patrol().memberIds()) {
                    if (!budget.tryStart()) break;
                    var body = bodies.get(actor);
                    if (distance(body.location().supportingSurface(), point) > 9
                            || !FrontierV3SceneDemand.observe(level, point.support()).active()) continue;
                    var entity = level.getEntity(ActorBodyId.entityId(bootstrap.worldId(), actor));
                    var binding = body.body().filter(value -> value.phase() == FencedRecoveryPhase.RUNNING);
                    if (entity instanceof Mob observer && binding.isPresent() && FrontierV3ActorActuation.current(body,
                            new ActorActuationId(new ActorBodyId(actor, binding.orElseThrow().authorityEpoch()), group.members().get(actor)), observer)
                            && obstruction(level, point, body.location().navigationProfile()).orElse(false) && visible(level, observer, point)) {
                        send(new GuardRecruitmentEvent.RouteEnded(id, predecessor, Optional.of(point.support()), Optional.empty()), bodies);
                        gate = "CONFIRMING_OBSERVED_OBSTRUCTION"; return;
                    }
                }
            }
            for (var actor : group.patrol().safeAdvances()) {
                var target = group.goal(state.appointments().get(group.members().get(actor).activityOwnerId()).duty()).orElseThrow().legalStations().getFirst();
                var knownBlock = state.routePatrols().blockedStep(state.appointments().get(group.members().get(actor).activityOwnerId()).duty());
                if (knownBlock.filter(value -> !FrontierV3SceneDemand.observe(level, value).active()).isPresent()) {
                    send(new GuardRecruitmentEvent.RouteEnded(id, predecessor, Optional.empty(), Optional.of(RoutePatrolBlockReason.DAMAGED_SUPPORT)), bodies);
                    gate = "KNOWN_COLD_ROUTE_OBSTRUCTION"; return;
                }
                var body = bodies.get(actor); var entity = level.getEntity(ActorBodyId.entityId(bootstrap.worldId(), actor));
                if (entity instanceof Mob observer && obstruction(level, target, body.location().navigationProfile()).orElse(false) && visible(level, observer, target)) {
                    var binding = body.body().filter(value -> value.phase() == FencedRecoveryPhase.RUNNING);
                    if (binding.isPresent() && FrontierV3ActorActuation.current(body,
                            new ActorActuationId(new ActorBodyId(actor, binding.orElseThrow().authorityEpoch()), group.members().get(actor)), observer)) {
                        boolean inspectedRoute = group.patrol().status() == RoutePatrolStatus.EN_ROUTE
                                && target.support().equals(group.cause().surface());
                        send(new GuardRecruitmentEvent.RouteEnded(id, predecessor,
                                inspectedRoute ? Optional.of(target.support()) : Optional.empty(),
                                inspectedRoute ? Optional.empty() : Optional.of(RoutePatrolBlockReason.PLAYER_OR_WORLD_OBSTRUCTION)), bodies);
                        gate = inspectedRoute ? "CONFIRMING_RETAINED_EDGE_OBSTRUCTION" : "BLOCKED_RETAINED_APPROACH"; return;
                    }
                }
                var physical = residents.get(actor).bodyView().map(value -> value.state());
                boolean nativeReady = entity instanceof Mob mob ? FrontierV3SemanticMovement.arrived(level, mob, target)
                        : entity == null && physical.filter(value -> value.travel().isEmpty() && FrontierV3BodyVacancy.read(level, value).isPresent()).isPresent();
                if (nativeReady && body.location().supportingSurface().equals(target)) {
                    send(new GuardRecruitmentEvent.RouteArrived(id, predecessor, actor, target), bodies); gate = "OBSERVED_FORMATION_CHECKPOINT"; return;
                }
            }
            gate = "FOLLOWING_RETAINED_FORMATION";
        }
    }
    private final class Preparation {
        final GuardPatrolSelection selection;
        final Map<SubjectId, PatrolAssemblyPreparation.Person> people;
        final Settlement home;
        final StrategicTask task;
        FrontierWorldState geometry, latest;
        final Map<SubjectId, ActorActuationFacts> bodies;
        final Set<PedestrianGeometryRevision.Region> endpoints;
        final Set<PedestrianGeometryRevision.Region> routeRegions = new HashSet<>();
        final Map<SubjectId, List<SurfaceAnchor>> approaches = new LinkedHashMap<>();
        final PedestrianPreparationWaitIndex.Key key;
        PatrolAssemblyPreparation.Pair pair;
        CompletableFuture<PedestrianRoutePlanning.Prepared<Optional<PatrolAssemblyPreparation.Outcome>>> future;
        boolean waiting;
        RoutePatrolBlockReason blockReason = RoutePatrolBlockReason.OCCUPIED_NEXT_BODY;
        Preparation(GuardPatrolSelection selection, Map<SubjectId, ActorActuationFacts> bodies, FrontierWorldState geometry) {
            this.selection = selection; this.geometry = this.latest = geometry; this.bodies = Map.copyOf(bodies);
            var contacts = new ArrayList<SurfaceAnchor>();
            selection.origins().values().forEach(origin -> contacts.add(origin.supportingSurface()));
            contacts.addAll(selection.cause().route().linearCorridorSurfaces().subList(0, 2));
            endpoints = KnownPedestrianRouteKnowledge.geometryFootprint(contacts, 4);
            routeRegions.addAll(endpoints);
            key = new PedestrianPreparationWaitIndex.Key(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, selection.cause().owner().subject()),
                    new CommandId("executor:group-route-assembly/" + selection.cause().id().value().replace(':', '/')));
            home = FrontierWorldStateSupport.settlement(bootstrap, selection.cause().owner().subject());
            var captured = new LinkedHashMap<SubjectId, PatrolAssemblyPreparation.Person>();
            for (var actor : selection.members().keySet()) captured.put(actor, new PatrolAssemblyPreparation.Person(
                    residents.get(actor).authorityView().orElseThrow().state().profile().orElseThrow(), bodies.get(actor).location()));
            people = Map.copyOf(captured);
            task = new StrategicTask(selection.cause().id(), new SubjectId("objective:" + selection.cause().id().value().replace(':', '-')),
                    home.id(), StrategicTaskKind.PATROL_OBSTRUCTED_ROUTE, Optional.empty(), List.of(StrategicTaskRequirement.AVAILABLE_GUARD), List.of(), StrategicTaskStatus.PENDING);
        }
        boolean routesCurrent(FrontierWorldState current) {
            if (KnownPedestrianRouteKnowledge.sameGeometryInputs(geometry, current)) return true;
            return routeRegions.size() <= PedestrianGeometryRevision.MAX_REGIONS
                    && KnownPedestrianRouteKnowledge.sameGeometryInputs(geometry, current, routeRegions);
        }
        Optional<PatrolAssemblyPreparation.Outcome> advance() {
            if (!routesCurrent(latest)) {
                approaches.clear();
                routeRegions.clear(); routeRegions.addAll(endpoints);
                pair = null;
                PedestrianRoutePlanning.retireCompletedReadPhase();
            }
            geometry = latest;
            for (var actor : selection.unit().memberIds()) if (!approaches.containsKey(actor)) {
                try {
                    var person = people.get(actor);
                    // The retained route begins at the Hall's declared public
                    // port. Departure permission alone does not admit entry to it.
                    var entrance = home.structures().stream().filter(value -> value.kind() == StructureKind.HALL)
                            .map(value -> new KnownPedestrianRouteKnowledge.SettlementPassage(home.id(),
                                    new KnownPedestrianRouteKnowledge.Passage(value, KnownPedestrianRouteKnowledge.Passage.Reach.PUBLIC_ACCESS))).toList();
                    var knowledge = PedestrianLocalDeparture.forOwnedResident(geometry, person.profile(), bodies.get(actor), entrance);
                    var destination = selection.cause().route().linearCorridorSurfaces().get(actor.equals(selection.unit().leaderId()) ? 1 : 0);
                    var other = selection.origins().entrySet().stream().filter(entry -> !entry.getKey().equals(actor))
                            .map(entry -> entry.getValue().supportingSurface()).filter(value -> !value.equals(destination)).collect(java.util.stream.Collectors.toSet());
                    List<SurfaceAnchor> path;
                    try { path = knowledge.withTaskExclusions(other).plannedBetween(person.location().supportingSurface(), destination); }
                    catch (KnownPedestrianNavigation.RouteUnavailable blocked) {
                        if (blocked.awaitable()) return Optional.empty();
                        path = knowledge.plannedBetween(person.location().supportingSurface(), destination);
                    }
                    approaches.put(actor, path);
                    routeRegions.addAll(KnownPedestrianRouteKnowledge.geometryFootprint(path, person.location().navigationProfile().footprintRadius() + 3));
                    PedestrianRoutePlanning.retireCompletedReadPhase(); return Optional.empty();
                } catch (KnownPedestrianNavigation.RouteUnavailable unavailable) {
                    if (unavailable.awaitable()) return Optional.empty();
                    blockReason = RoutePatrolBlockReason.NO_OPEN_RETAINED_EDGE;
                    return Optional.of(new PatrolAssemblyPreparation.Outcome(Optional.empty()));
                }
            }
            if (pair == null) {
                pair = PatrolAssemblyPreparation.forFormation(bootstrap, selection.cause().id(), home, selection.cause().route(), people,
                        selection.unit(), approaches).pair(selection.unit()); return Optional.empty();
            }
            return pair.advance(256);
        }
    }
    private boolean eligible(GuardRecruitmentState state, GuardRecruitmentState.Appointment appointment, Map<SubjectId, ActorActuationFacts> bodies) {
        if (appointment == null || appointment.duty().phase() != GuardDuty.Phase.ON_DUTY || appointment.retirement().isPresent() || appointment.returnDisposal().isPresent()
                || appointment.equipmentTransfer().isPresent() || appointment.storedDeath().isPresent() || appointment.storedRecall().isPresent()
                || state.security().response(appointment.duty().id()).isPresent()) return false;
        var duty = appointment.duty(); var body = bodies.get(duty.execution().actorId()); var item = bindings.equipment().get(duty.weapon());
        var combat = bindings.combat().get(duty.id());
        return body != null && body.executionAdmitted() && body.execution().equals(Optional.of(duty.execution())) && body.location().condition().status() == ActorLifeStatus.ALIVE
                && item != null && item.state().filter(value -> !value.retired() && value.transfer().isEmpty() && !value.combatPending()
                    && value.item().custody().equals(new InventoryCustody.Actor(duty.execution().actorId()))).isPresent()
                && (combat == null || combat.state().filter(value -> !value.busy()).isPresent());
    }
    /** Uses the same declared body and passage geometry as navigation. A shape
     * beside the footprint is not a wall; unavailable geometry is not a repair. */
    static Optional<Boolean> obstruction(ServerLevel level, SurfaceAnchor point, UnitNavigationProfile profile) {
        Map<BlockPosition, Optional<NavigationCell>> cells = new HashMap<>();
        NavigationCollisionView view = position -> cells.computeIfAbsent(position,
                value -> FrontierV3NavigationShapes.capture(level, value).cell().map(NavigationCell::passageTransit));
        if (!NavigationBodyGeometry.known(view, point, profile)) return Optional.empty();
        return Optional.of(NavigationBodyGeometry.contacts(view, point, profile, .5, .5).isEmpty());
    }
    private static boolean visible(ServerLevel level, Mob observer, SurfaceAnchor point) {
        var position = new BlockPos(point.x(), point.y(), point.z());
        if (!level.getBlockState(position).getCollisionShape(level, position).isEmpty()) position = position.above();
        var hit = level.clip(new net.minecraft.world.level.ClipContext(observer.getEyePosition(), net.minecraft.world.phys.Vec3.atCenterOf(position),
                net.minecraft.world.level.ClipContext.Block.COLLIDER, net.minecraft.world.level.ClipContext.Fluid.NONE, observer));
        return hit.getType() == net.minecraft.world.phys.HitResult.Type.MISS || hit.getBlockPos().equals(position);
    }
    private static long distance(SurfaceAnchor first, SurfaceAnchor second) {
        long x = (long) first.x() - second.x(), y = (long) first.y() - second.y(), z = (long) first.z() - second.z(); return x * x + y * y + z * z;
    }
}
