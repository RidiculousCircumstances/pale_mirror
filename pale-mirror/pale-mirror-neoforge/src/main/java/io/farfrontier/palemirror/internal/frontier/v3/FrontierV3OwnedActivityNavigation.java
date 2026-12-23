package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;

/** HOT adapter of the same owned goal used by COLD travel. All physical motion stays in GoalNavigation. */
final class FrontierV3OwnedActivityNavigation {
    private final FrontierV3ResidentOwners.ResidentHandle resident;
    private final CanonicalOwnerId controller;
    private final FrontierV3OwnedBodyTravel.Source source;
    private final Runnable ready;
    private FrontierV3ResidentEnvironment environment;
    private FrontierV3OwnedBodyTravel.Goal preparedGoal;
    private FrontierV3OwnedBodyTravel.Goal preparingGoal;
    private FrontierWorldState knowledgeGeometry;
    private KnownPedestrianRouteKnowledge knowledge;
    private CompletableFuture<KnownPedestrianRouteKnowledge> preparing;
    private boolean overtakenReported;
    private long advancedAt = -1;
    private String gate = "NOT_VISITED";
    private final FrontierV3GeographicSteering geographicSteering = new FrontierV3GeographicSteering();
    private MovementOrder geographicOrder;
    String diagnostic() {
        return ",\"mealNavigationTick\":" + advancedAt + ",\"mealNavigationGate\":\"" + FrontierV3ServerDiagnostic.quote(gate)
                + "\",\"mealKnowledgePending\":" + (preparing != null) + ",\"mealKnowledgeReady\":" + (preparing != null && preparing.isDone())
                + ",\"mealKnowledgeAdopted\":" + (knowledge != null) + knowledgeDiagnostic();
    }
    /** Read only the adopted journey's endpoints; never request or advance a search for diagnostics. */
    private String knowledgeDiagnostic() {
        if (knowledge == null || preparedGoal == null || knowledgeGeometry == null) return "";
        var endpoints = new LinkedHashSet<SurfaceAnchor>();
        resident.bodyView().ifPresent(value -> endpoints.add(value.state().body().location().supportingSurface()));
        endpoints.addAll(preparedGoal.order().legalStations());
        var out = new StringJoiner(",", ",\"navigationKnowledgeGeometry\":" + knowledgeGeometry.navigationGeometry().revision()
                + ",\"navigationKnowledgeEndpoints\":[", "]");
        for (var endpoint : endpoints.stream().limit(8).toList()) {
            var support = endpoint.support(); var geometry = knowledge.geometry();
            var missing = new StringJoiner(",", "[", "]");
            for (var position : geometry.missingGeometry(endpoint).stream().sorted(Comparator.comparingInt(BlockPosition::x)
                    .thenComparingInt(BlockPosition::y).thenComparingInt(BlockPosition::z)).limit(16).toList()) {
                var evidence = knowledgeGeometry.navigationGeometry().cells().get(position);
                missing.add("{\"x\":" + position.x() + ",\"y\":" + position.y() + ",\"z\":" + position.z()
                        + ",\"evidence\":\"" + (evidence == null ? "NO_NATIVE_SAMPLE" : evidence.kind()) + "\"}");
            }
            out.add("{\"x\":" + support.x() + ",\"y\":" + support.y() + ",\"z\":" + support.z()
                    + ",\"supportKnown\":" + geometry.knowsSupport(endpoint) + ",\"clearanceKnown\":" + geometry.clearanceKnown(endpoint)
                    + ",\"excluded\":" + geometry.supportExcluded(endpoint) + ",\"missing\":" + missing + "}");
        }
        return out.toString();
    }
    FrontierV3OwnedActivityNavigation(FrontierV3ResidentOwners.ResidentHandle resident, CanonicalOwnerId controller, FrontierV3OwnedBodyTravel.Source source, Runnable ready) {
        this.resident = resident; this.controller = java.util.Objects.requireNonNull(controller); this.source = source; this.ready = ready;
    }
    private Optional<FrontierV3OwnedBodyTravel.Goal> goal() {
        return environment == null ? Optional.empty() : goal(environment.geometry());
    }
    private Optional<FrontierV3OwnedBodyTravel.Goal> goal(FrontierWorldState geometry) {
        if (resident.failed()) return Optional.empty();
        return resident.authorityView().flatMap(authority -> resident.bodyView().flatMap(body -> source.goal(authority.state(), body.state().body(), geometry)
                .filter(value -> value.grant().controller().equals(controller))));
    }
    Optional<FrontierV3ActorActuation.Read> read() {
        return resident.actuationFacts().map(facts -> new FrontierV3ActorActuation.Read(facts, new Navigation()));
    }
    /** A current negative result, never a route wait, traffic or stale origin. */
    boolean goalRejected() {
        return movementFailure().filter(status -> status == PedestrianRouteResult.Status.NO_PATH).isPresent();
    }

    boolean goalRejected(MovementOrder expected, FrontierWorldState geometry) {
        return goal(geometry).filter(current -> current.order().equals(expected))
                .flatMap(current -> resident.movementFailure(current.grant(), expected, geometry, Optional.of(current.knowledge())))
                .filter(status -> status == PedestrianRouteResult.Status.NO_PATH).isPresent();
    }

    Optional<PedestrianRouteResult.Status> movementFailure() {
        return environment == null ? Optional.empty() : movementFailure(environment.geometry());
    }
    Optional<PedestrianRouteResult.Status> movementFailure(FrontierWorldState geometry) {
        return routeRefusal(geometry).map(ActivityRouteRefusal::failure);
    }
    Optional<ActivityRouteRefusal> routeRefusal(FrontierWorldState geometry) {
        return goal(geometry).flatMap(current -> resident.routeRefusal(current.grant(), current.order(), geometry, Optional.of(current.knowledge())));
    }

    void advance(ServerLevel level, FrontierV3ResidentEnvironment environment) {
        try (var ignored = FrontierV3PerformanceMetrics.routePhase(level, resident.declaration().settlementId())) {
            advanceOwned(level, environment);
        } finally {
            var scope = FrontierV3ActivityTrace.scope(level, resident.declaration().settlementId());
            if (scope != null) resident.actuationFacts().filter(value -> value.execution().isPresent()).ifPresent(bodyFacts -> {
                var execution = bodyFacts.execution().orElseThrow(); var facts = new HashMap<String, Object>();
                facts.put("knowledgePending", preparing != null); facts.put("knowledgeReady", preparing != null && preparing.isDone()); facts.put("knowledgeAdopted", knowledge != null);
                if (preparedGoal != null) bodyFacts.body().ifPresent(body -> facts.put("routeWait", FrontierV3ResidentNavigation.diagnostic(
                        FrontierV3ResidentNavigation.movementKey(bodyFacts.world(), new ActorActuationId(new ActorBodyId(bodyFacts.actorId(), body.authorityEpoch()), execution), preparedGoal.order()))));
                    ActivityTrace.record(scope, execution, "navigation-gate", ActivityTrace.Kind.STATE, gate, "", "owned-navigation", advancedAt, -1, "",
                            facts);
            });
        }
    }
    private void advanceOwned(ServerLevel level, FrontierV3ResidentEnvironment environment) {
        this.environment = environment; advancedAt = level.getGameTime(); gate = "ACTUATION_UNAVAILABLE";
        if(resident.bodyView().flatMap(value->value.state().travel())
                .filter(value->value.journey() instanceof io.farfrontier.palemirror.frontier.v3.model.navigation.WaterJourney).isPresent()){
            clear();gate="WAITING_BODY_TRANSITION";return;
        }
        var facts = resident.actuationFacts().orElse(null);
        if (facts == null || !facts.executionAdmitted() || resident.authorityView().flatMap(value -> value.state().current()).filter(value -> value.controller().equals(controller)).isEmpty()) {
            clear(); return;
        }
        gate = "BODY_UNAVAILABLE";
        var entity = level.getEntity(ActorBodyId.entityId(facts.world(), facts.actorId()));
        if (!(entity instanceof Mob actor) || facts.body().filter(value -> value.phase() == FencedRecoveryPhase.RUNNING).isEmpty()) return;
        var execution = facts.execution().orElseThrow();
        var actuation = FrontierV3ActorActuation.capture(read().orElseThrow(), actor, execution, this::read);
        var current = goal().orElse(null);
        if (current == null) { gate = "NO_OWNED_GOAL"; clear(); FrontierV3GoalNavigation.stop(actor, actuation); return; }
        if (preparedGoal == null || !preparedGoal.order().equals(current.order()) || !preparedGoal.grant().equals(current.grant())) {
            clear(); preparedGoal = current;
        }
        var at = facts.location().supportingSurface();
        if (current.checkpoint().filter(policy -> policy.test(at)).isPresent()
                && FrontierV3SemanticMovement.arrived(level, actor, at)) {
            // Keep the witnessed public contact stable while the activity owner
            // adopts it. Resuming the old route could invalidate that handoff.
            FrontierV3GoalNavigation.stop(actor, actuation);
            gate = "WAITING_ACTIVITY_CLEARANCE"; return;
        }
        if (current.localEnvelope().isPresent()) {
            var scope = new FrontierV3NavigationScope.Restricted(current.localEnvelope().orElseThrow());
            var order = current.order();
            var goal = new FrontierV3GoalNavigation.Goal(order.legalStations(), order.capability(), scope, Optional.of(order), current.routeHint(), current.departure());
            var result = FrontierV3GoalNavigation.pursue(level, actor, goal, actuation, current.pace());
            gate = result.status() + ":" + result.reason();
            return;
        }
        if (current.corridor().isPresent()) {
            boolean reached = geographicOrder != null && geographicOrder.legalStations().stream().anyMatch(target -> FrontierV3SemanticMovement.arrived(level, actor, target));
            var point = new io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor.Point(actor.getX(), actor.getY(), actor.getZ());
            var next = geographicSteering.next(environment, current, at, point, resident.declaration().settlementId(), facts.location().navigationProfile(), level.getGameTime(), reached, geographicOrder, ready);
            if (next.isEmpty()) { gate = "WAITING_GEOGRAPHIC_LOCAL_TARGET:" + geographicSteering.status(); return; }
            geographicOrder = next.orElseThrow();
            var result = FrontierV3GoalNavigation.pursue(level, actor, FrontierV3GoalNavigation.Goal.routed(geographicOrder, geographicSteering.route(), current.geometry().bootstrap().bounds()), actuation, current.pace());
            gate = "GEOGRAPHIC_LOCAL_" + result.status() + ":" + result.reason();
            if (result.blockReason().equals(Optional.of(FrontierV3GoalNavigation.BlockReason.KNOWN_NO_PATH))) {
                var target = geographicOrder.legalStations().getFirst();
                int minX = Math.min(at.x(), target.x()) - 4, minZ = Math.min(at.z(), target.z()) - 4;
                int width = Math.max(at.x(), target.x()) - minX + 5, depth = Math.max(at.z(), target.z()) - minZ + 5;
                if (width <= 128 && depth <= 128) geographicSteering.rejected(environment, new io.farfrontier.palemirror.frontier.v3.model.navigation.travel.PassageRefinementArea(
                        current.corridor().orElseThrow().geography(), new WorldBounds(minX, minZ, width, depth), facts.location().navigationProfile(), at, target, level.getGameTime()));
                geographicOrder = null;
            }
            return;
        }
        boolean overtaken = false; long preparedRevision = -1;
        // A changed observation outside this journey cannot discard completed work.
        // Adopt first; at most one newer snapshot is prepared while native collision
        // checks and the exact activity/body permission continue guarding motion.
        if (preparing != null && preparing.isDone()) {
            overtaken = !KnownPedestrianRouteKnowledge.sameGeometryInputs(preparingGoal.geometry(), current.geometry());
            preparedRevision = preparingGoal.geometry().navigationGeometry().revision();
            knowledge = preparing.join(); knowledgeGeometry = preparingGoal.geometry(); preparing = null; preparingGoal = null;
        }
        if (preparing == null && (knowledgeGeometry == null || !KnownPedestrianRouteKnowledge.sameGeometryInputs(knowledgeGeometry, current.geometry())))
            environment.<KnownPedestrianRouteKnowledge>prepareAssignedSlices(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, resident.declaration().settlementId()),
                FrontierV3ResidentEnvironment.actionCommand("hot-knowledge", current.grant().execution()), current.urgency(),
                    () -> Optional.of(current.knowledge().get())).ifPresent(value -> { preparing = value; preparingGoal = current; value.whenComplete((ignored, error) -> ready.run()); });
        if (knowledge == null) { gate = preparing == null ? "KNOWLEDGE_ADMISSION" : "KNOWLEDGE_WAIT"; return; }
        gate = "LOCAL_CORRECTION";
        if (!FrontierV3LocalGoalCorrection.pursueActivity(level, actor, actuation)) {
            boolean report = overtaken && !overtakenReported;
            boolean localArrival = report && FrontierV3MinecraftGoalNavigation.observation(actor).targets().stream().anyMatch(station -> FrontierV3SemanticMovement.arrived(level, actor, station));
            var goal = new FrontierV3GoalNavigation.Goal(current.order().legalStations(), current.order().capability(),
                    new FrontierV3NavigationScope.ObservedWorld(current.geometry().bootstrap().bounds()), Optional.of(current.order()),
                    current.routeHint(), current.departure());
            var result = FrontierV3GoalNavigation.pursue(level, actor, goal, actuation);
            gate = result.status() + ":" + result.reason();
            var failure = result.blockReason().flatMap(reason -> switch (reason) {
                case KNOWN_NO_PATH -> Optional.of(PedestrianRouteResult.Status.NO_PATH);
                case SEARCH_BUDGET_EXHAUSTED -> Optional.of(PedestrianRouteResult.Status.SAFETY_LIMIT);
                case FORECAST_EXHAUSTED -> Optional.of(PedestrianRouteResult.Status.FORECAST_EXHAUSTED);
                default -> Optional.empty();
            });
            failure.ifPresent(status -> FrontierV3SupportedBodyCapture.observe(level, actor)
                    .filter(observed -> observed.supportingSurface().equals(facts.location().supportingSurface()))
                    .ifPresent(observed -> {
                        if (resident.rejectedRoute(new FrontierV3OwnedRouteRejection(current.grant(), current.order(),
                                observed.supportingSurface(), facts.location().navigationProfile(), knowledgeGeometry, status, Optional.empty()), level.getGameTime())) {
                            var scope = FrontierV3ActivityTrace.scope(level, resident.declaration().settlementId());
                            ActivityTrace.record(scope, current.grant().execution(), "movement-refusal", ActivityTrace.Kind.DECISION,
                                    status.name(), result.reason(), current.order().ownerId().value(), level.getGameTime(), -1, "HOT", resident.routeRefusalDiagnostic());
                        }
                    }));
            if (report) {
                overtakenReported = true;
                io.farfrontier.palemirror.PaleMirrorMod.LOGGER.info("PMV3_ACTIVITY_KNOWLEDGE_ADOPTED actor={} preparedGeometry={} currentGeometry={} localArrived={} navigation={}:{}",
                        facts.actorId(), preparedRevision, current.geometry().navigationGeometry().revision(), localArrival, result.status(), result.reason());
            }
        }
    }
    private void clear() {
        if (preparing != null) preparing.cancel(false);
        geographicSteering.clear(); geographicOrder = null;
        preparing = null; preparingGoal = null; preparedGoal = null; knowledge = null; knowledgeGeometry = null; overtakenReported = false;
    }
    private final class Navigation implements FrontierV3ActuationNavigation {
        public Optional<SubjectId> assignedSettlement() { return Optional.of(resident.declaration().settlementId()); }
        public boolean permitsMovement(MovementOrder order) { return false; }
        public boolean permitsActivityGoal(MovementOrder order) { return goal().filter(value -> value.order().equals(order) || geographicOrder != null && geographicOrder.equals(order)
                    && ActorMovement.sameGoalIdentity(value.order(), order)).isPresent(); }
        public PedestrianTraversalPolicy traversal() { return KnownPedestrianPreferences.of(environment.geometry().bootstrap()); }
        public Optional<TravelPace> pace() {
            return goal().map(goal -> goal.pace().orElseGet(() -> resident.authorityView().flatMap(value -> value.state().profile())
                    .map(profile -> ResidentWalkingPace.read(environment.geometry().bootstrap().ruleset(), profile, goal.locomotion()))
                    .orElseGet(() -> new TravelPace(1.0 / goal.ticksPerEdge()))));
        }
        public boolean permitsCourtesy() { return true; }
        public void movementChanged() { ready.run(); }
        public void requireWaiting(FrontierV3ServiceApproachNavigation.WaitingDirective waiting, ActorActuationId captured) { throw new IllegalArgumentException("activity has no addressed service courtesy claim"); }
        public KnownPedestrianRouteKnowledge waitingKnowledge(FrontierV3ServiceApproachNavigation.WaitingDirective waiting, SurfaceAnchor origin) { throw new IllegalArgumentException("activity has no addressed service courtesy claim"); }
        public Optional<KnownPedestrianRouteKnowledge> movementKnowledge(MovementOrder order) { return Optional.empty(); }
        public Optional<KnownPedestrianRouteKnowledge> activityKnowledge(MovementOrder order) {
            if (geographicOrder != null && geographicOrder.equals(order) && permitsActivityGoal(order)) return geographicSteering.knowledge();
            return preparedGoal != null && (preparedGoal.order().equals(order) || geographicOrder != null && geographicOrder.equals(order))
                    && permitsActivityGoal(order) ? Optional.ofNullable(knowledge) : Optional.empty();
        }
    }
}
