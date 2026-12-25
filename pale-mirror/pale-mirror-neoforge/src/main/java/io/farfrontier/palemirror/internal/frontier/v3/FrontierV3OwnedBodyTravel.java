package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import net.minecraft.server.level.ServerLevel;

/** Common COLD trajectory port. The family supplies the exact goal; this owner
 * never selects a job, awards arrival or moves a native entity. */
final class FrontierV3OwnedBodyTravel {
    record Goal(ResidentAuthorityState.Grant grant, MovementOrder order, long ticksPerEdge, io.farfrontier.palemirror.frontier.v3.model.navigation.LocomotionMode locomotion, ScheduledExecutionUrgency urgency,
        FrontierWorldState geometry, Supplier<KnownPedestrianRouteKnowledge> knowledge, List<SurfaceAnchor> routeHint, Optional<TravelPace> pace,
        Optional<java.util.function.Predicate<SurfaceAnchor>> checkpoint, Optional<LocalNavigationEnvelope> localEnvelope,
        Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor> corridor, Optional<FrontierV3PreparedDeparture> departure) {
        Goal(ResidentAuthorityState.Grant grant, MovementOrder order, long ticksPerEdge, LocomotionMode locomotion, ScheduledExecutionUrgency urgency,
                FrontierWorldState geometry, Supplier<KnownPedestrianRouteKnowledge> knowledge) {
            this(grant, order, ticksPerEdge, locomotion, urgency, geometry, knowledge, List.of(), Optional.empty());
        }
        Goal(ResidentAuthorityState.Grant grant, MovementOrder order, long ticksPerEdge, LocomotionMode locomotion, ScheduledExecutionUrgency urgency,
                FrontierWorldState geometry, Supplier<KnownPedestrianRouteKnowledge> knowledge, List<SurfaceAnchor> routeHint) {
            this(grant, order, ticksPerEdge, locomotion, urgency, geometry, knowledge, routeHint, Optional.empty());
        }
        Goal(ResidentAuthorityState.Grant grant, MovementOrder order, long ticksPerEdge, LocomotionMode locomotion, ScheduledExecutionUrgency urgency,
                FrontierWorldState geometry, Supplier<KnownPedestrianRouteKnowledge> knowledge, List<SurfaceAnchor> routeHint, Optional<TravelPace> pace) {
            this(grant, order, ticksPerEdge, locomotion, urgency, geometry, knowledge, routeHint, pace, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
        }
        Goal withCheckpoint(java.util.function.Predicate<SurfaceAnchor> policy) {
            return new Goal(grant, order, ticksPerEdge, locomotion, urgency, geometry, knowledge, routeHint, pace, Optional.of(policy), localEnvelope, corridor, departure);
        }
        Goal within(LocalNavigationEnvelope envelope) {
            return new Goal(grant, order, ticksPerEdge, locomotion, urgency, geometry, knowledge, routeHint, pace, checkpoint, Optional.of(envelope), corridor, departure);
        }
        Goal along(io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor path) {
            return new Goal(grant, order, ticksPerEdge, locomotion, urgency, geometry, knowledge, routeHint, pace, checkpoint, localEnvelope, Optional.of(path), departure);
        }
        Goal withDeparture(FrontierV3PreparedDeparture prepared) {
            return new Goal(grant, order, ticksPerEdge, locomotion, urgency, geometry, knowledge, routeHint, pace, checkpoint, localEnvelope, corridor, Optional.of(prepared));
        }
        Goal {
            Objects.requireNonNull(corridor);
            routeHint = List.copyOf(routeHint); Objects.requireNonNull(pace); Objects.requireNonNull(checkpoint); Objects.requireNonNull(localEnvelope);
            Objects.requireNonNull(grant); Objects.requireNonNull(order); Objects.requireNonNull(urgency); Objects.requireNonNull(locomotion); Objects.requireNonNull(geometry); Objects.requireNonNull(knowledge);
            if (!order.actorId().equals(grant.execution().actorId()) || !order.ownerId().equals(grant.execution().activityOwnerId()) || ticksPerEdge < 1)
                throw new IllegalArgumentException("body goal lacks its exact admitted activity and pace");
        }
    }
    interface Source {
        default Optional<VitalityRecovery> recovery(io.farfrontier.palemirror.frontier.v3.api.SubjectId actor) { return Optional.empty(); }
        default Optional<ActorSeatExit> seatExit(ResidentAuthorityState authority, ActorBodyOwnerState body,
                FrontierWorldState geometry, ActorBodyTravel.Vacancy vacancy) { return Optional.empty(); }
        default boolean localPosePending(ResidentAuthorityState authority) { return false; }
        Optional<Goal> goal(ResidentAuthorityState authority, ActorBodyState body, FrontierWorldState geometry);
    }
    private record Route(Goal goal, List<SurfaceAnchor> path, UnitNavigationProfile profile,
            Optional<PedestrianRouteResult.Status> failure, String reason,
            Optional<ActorBodyOwnerEvent.ColdSettled> settling,
            Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor> corridor,
            Optional<FrontierV3GeographicTravel.Waiting> forecastWait, Optional<PreparedNavigationGeometry.Proof> geometryProof,Optional<WaterCrossing> water) {
        Route(Goal goal, List<SurfaceAnchor> path, UnitNavigationProfile profile) {
            this(goal, path, profile, "");
        }
        Route(Goal goal, List<SurfaceAnchor> path, UnitNavigationProfile profile, String basis) {
            this(goal, PedestrianPathProof.immutableSurfaces(path), profile, Optional.empty(), basis, Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(proof(goal, path, profile)),Optional.empty());
        }
        Route(Goal goal, UnitNavigationProfile profile, PedestrianRouteResult.Status failure, String reason) {
            this(goal, List.of(), profile, Optional.of(failure), reason, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),Optional.empty());
        }
        Route(Goal goal, ActorBodyOwnerEvent.ColdSettled settling, UnitNavigationProfile profile) {
            this(goal, List.of(), profile, Optional.empty(), "", Optional.of(settling), Optional.empty(), Optional.empty(),
                    Optional.of(proof(goal, List.of(settling.from().supportingSurface(), settling.landing()), profile)),Optional.empty());
        }
        private static PreparedNavigationGeometry.Proof proof(Goal goal, List<SurfaceAnchor> path, UnitNavigationProfile profile) {
            return PreparedNavigationGeometry.capture(goal.geometry(), KnownPedestrianRouteKnowledge.geometryFootprint(path, profile.footprintRadius() + 3));
        }
        static Route geographic(Goal goal, io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor corridor, UnitNavigationProfile profile) {
            return new Route(goal, List.of(), profile, Optional.empty(), "", Optional.empty(), Optional.of(corridor), Optional.empty(), Optional.empty(),Optional.empty());
        }
        static Route waiting(Goal goal, UnitNavigationProfile profile, FrontierV3GeographicTravel.Waiting wait) {
            return new Route(goal, List.of(), profile, Optional.empty(), "", Optional.empty(), Optional.empty(), Optional.of(wait), Optional.empty(),Optional.empty());
        }
        static Route water(Goal goal,WaterCrossing crossing,UnitNavigationProfile profile){
            return new Route(goal,List.of(crossing.entry().support()),profile,Optional.empty(),"WATER_CROSSING",Optional.empty(),Optional.empty(),Optional.empty(),
                    Optional.of(PreparedNavigationGeometry.capture(goal.geometry(),crossing.footprintRegions(profile.footprintRadius()+3))),Optional.of(crossing));
        }
    }
    private record Blocked(FrontierV3OwnedRouteRejection rejection, String reason, io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact contact) { }
    private final FrontierV3ResidentOwners.ResidentHandle resident;
    private final FrontierV3OwnedBodyConfirmation confirmation;
    private final Source source;
    private final Runnable ready;
    private final java.util.function.LongConsumer travelDue;
    private PedestrianPreparationWaitIndex.Key key;
    private CompletableFuture<PedestrianRoutePlanning.Prepared<Optional<Route>>> preparation;
    private CompletableFuture<PreparedNavigationGeometry.Image> preparingGeometry;
    private Goal retained;
    private SurfaceAnchor preparationOrigin;
    private io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact preparationContact;
    private MovementOrder travellingGoal;
    private Blocked blocked;
    private boolean waiting;
    private boolean speculative;
    private FrontierV3GeographicTravel.Waiting forecastWait;
    private final ScheduledExecutionOwner calculationOwner;
    private FrontierV3GeographicTravel.Read geographicRead;
    private final FrontierV3GeographicContinuation geographicContinuation;
    private UUID lastContinuationReceipt;
    private long geographicContinuations;
    private boolean projectedChunkLoaded;
    private Map<String, Object> lastGeographicSelection = Map.of();
    private Set<io.farfrontier.palemirror.frontier.v3.model.navigation.travel.PassageRefinementArea> admittedPassages;
    private final FrontierV3GeographicBodyLanding landing = new FrontierV3GeographicBodyLanding();
    private final FrontierV3GeographicApproachRecovery approachRecovery = new FrontierV3GeographicApproachRecovery();
    private String gate = "IDLE";
    private volatile long preparationPasses;
    private volatile String preparationStage = "NONE";
    private volatile Map<String, Object> privateExitTargets = Map.of();
    private long preparationStartedNanos, geometryRejections, goalRejections;
    private record WaterPrepared(WaterCrossing crossing,io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor path,
            io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact target,PreparedNavigationGeometry.Proof proof,WaterCrossingSearch.Status status){}
    private final Map<io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact,WaterPrepared> waterChecks=new HashMap<>();
    private WaterCrossing checkingWater;
    private io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact checkingShore;
    private CompletableFuture<WaterPrepared> waterPreparation;
    private record SpatialContact(ActorLocation location,Optional<io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact> contact,PreparedNavigationGeometry.Proof proof){}
    private CompletableFuture<SpatialContact> spatialPreparation;
    private SpatialContact spatialContact;
    private String lastGeometryChanges = "";
    FrontierV3OwnedBodyTravel(FrontierV3ResidentOwners.ResidentHandle resident, FrontierV3OwnedBodyConfirmation confirmation, Source source, Runnable ready,
            java.util.function.LongConsumer travelDue) {
        this.resident = resident; this.confirmation = confirmation; this.source = source; this.ready = ready;
        this.calculationOwner = new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, resident.declaration().settlementId());
        this.geographicRead = new FrontierV3GeographicTravel.Read(calculationOwner);
        this.geographicContinuation = new FrontierV3GeographicContinuation(calculationOwner, ready);
        this.travelDue = java.util.Objects.requireNonNull(travelDue);
    }
    String diagnostic() { return gate; }
    /** Passive retained evidence only: inspection must not retry or survey terrain. */
    Map<String, Object> routeDiagnostic() {
        var facts = new LinkedHashMap<String, Object>();
        facts.put("preparationPasses", preparationPasses);
        facts.put("geographicContinuations", geographicContinuations);
        facts.put("projectedChunkLoaded", projectedChunkLoaded);
        facts.put("geographicContinuation", geographicContinuation.diagnostic());
        facts.put("preparationStage", preparationStage);
        if (!privateExitTargets.isEmpty()) facts.put("privateExitTargets", privateExitTargets);
        facts.put("geometryRejections", geometryRejections);
        facts.put("goalRejections", goalRejections);
        facts.put("lastGeometryChanges", lastGeometryChanges);
        if (!lastGeographicSelection.isEmpty()) facts.put("geographicSelection", lastGeographicSelection);
        if (!landing.details().isEmpty()) facts.put("landing", landing.details());
        if (landing.unresolved()) facts.put("geographicApproach", approachRecovery.diagnostic());
        if (preparation != null) {
            facts.put("preparationDone", preparation.isDone());
            facts.put("preparationAgeMillis", Math.max(0, System.nanoTime() - preparationStartedNanos) / 1_000_000);
        }
        if (retained != null) facts.put("retainedOrder", retained.order().toString());
        if (blocked != null) {
            var failure = blocked.rejection();
            facts.put("status", failure.failure().name()); facts.put("reason", blocked.reason());
            facts.put("origin", failure.origin().toString()); facts.put("order", failure.order().toString());
        }
        if (key != null) facts.put("wait", FrontierV3ResidentNavigation.diagnostic(key));
        return facts;
    }
    /** True means a COLD intention owns the next transition; physical birth must wait. */
    boolean advance(ServerLevel level, FrontierV3ResidentEnvironment environment) {
        var state = confirmation.current().orElseThrow(); var authority = resident.authorityView().map(value -> value.state()).orElse(null);
        if (authority == null || confirmation.pending() || confirmation.pinned()) return true;
        var body = state.body(); var geometry = environment.geometry();
        var vacancy = FrontierV3BodyVacancy.read(level, state);
        if (state.travel().isPresent()) {
            var travel = state.travel().orElseThrow();
            if(travel.journey() instanceof WaterJourney)return advanceWater(level,environment,state,vacancy);
            if (travel.journey() instanceof GeographicJourney) return advanceGeographic(level, environment, state, authority, vacancy);
            var local = (TimedKnownRoute) travel.journey();
            if (vacancy.isEmpty() || !vacancy.orElseThrow().equals(travel.vacancy())) { clear(); gate = "WAITING_NATIVE_CUSTODY"; return true; }
            var now = level.getGameTime();
            int index = local.indexAt(now);
            int barrier = ActorMovementProjection.firstKnownBarrier(geometry, local);
            if (barrier >= 0) index = Math.min(index, Math.max(0, barrier - 1));
            var goal = source.goal(authority, body, geometry);
            boolean current = authority.permitsActuation(travel.grant().execution()) && goal.filter(value -> value.grant().equals(travel.grant())
                    && ActorMovement.sameGoalIdentity(travel.journey().order(), value.order())
                    && (travellingGoal == null || travellingGoal.equals(value.order()))).isPresent();
            // A coarse COLD visit may already project beyond a short public exit.
            // Check the reached prefix, rather than skipping that valid handoff.
            boolean checkpoint = false;
            if (current && goal.orElseThrow().checkpoint().isPresent()) {
                var policy = goal.orElseThrow().checkpoint().orElseThrow();
                for (int reached = 0; reached <= index; reached++) {
                    if (policy.test(local.route().get(reached))) {
                        index = reached; checkpoint = true; break;
                    }
                }
            }
            var position = local.route().get(index);
            boolean hot = FrontierV3SceneDemand.observe(level, body.location().withBody(position.standingBody())).active();
            if (!current || hot || barrier >= 0 || checkpoint || travel.journey().arrivedBy(now)) {
                travellingGoal = null;
                if (!current || hot || barrier >= 0 || checkpoint) clear();
                confirmation.change(command("cold-checkpoint", state.sequence()), new ActorBodyOwnerEvent.TravelCheckpointed(travel, now, index));
                gate = "CHECKPOINTING_COLD_POSITION"; return true;
            }
            // The same bounded game-time queue used by other adapters wakes
            // this exact body. Stale deadlines only trigger current-state
            // validation above; they cannot checkpoint an obsolete journey.
            var onward = goal.orElseThrow();
            var nextOrigin = local.route().getLast();
            if (onward.corridor().isEmpty() && onward.checkpoint().isEmpty() && !onward.order().arrivedAt(nextOrigin))
                prefetch(environment, state, onward, nextOrigin);
            travelDue.accept(travel.journey().arrivalTick());
            gate = "COLD_TRAVEL"; return true;
        }
        if(body.location().coldTransitPoint().isPresent()||body.location().departurePose().filter(pose->!pose.supported()).isPresent())
            return vacancy.isPresent()&&settleSpatial(environment,state,vacancy.orElseThrow());
        if (vacancy.isPresent()) {
            var contact = source.seatExit(authority, state, geometry, vacancy.orElseThrow());
            if (contact.isPresent()) {
                clear(); confirmation.change(command("cold-seat-exit", state.sequence()), new ActorBodyOwnerEvent.SeatExited(contact.orElseThrow()));
                gate = "CHECKPOINTING_LOCAL_SEAT_EXIT"; return true;
            }
            // Keep the local receipt and positive absence until the seat owner
            // acknowledges it. Preparing a new body here would erase that evidence.
            if (source.localPosePending(authority)) { gate = "WAITING_LOCAL_POSE_ACKNOWLEDGEMENT"; return true; }
        }
        var goal = source.goal(authority, body, geometry);
        if (goal.isEmpty() || vacancy.isEmpty() || !authority.permitsActuation(goal.orElseThrow().grant().execution())
                || FrontierV3SceneDemand.observe(level, body.location()).active()
                || goal.orElseThrow().order().arrivedAt(body.location().supportingSurface())) {
            clear(); blocked = null; gate = vacancy.isEmpty() ? "NO_COLD_CUSTODY" : "IDLE"; return false;
        }
        var selected = goal.orElseThrow();
        if (selected.checkpoint().filter(policy -> policy.test(body.location().supportingSurface())).isPresent()) {
            // The activity must observe this adopted public position before
            // releasing ownership. Do not start the obsolete remainder again.
            clear(); blocked = null; gate = "WAITING_ACTIVITY_CLEARANCE"; return true;
        }
        if (blocked != null && blocked.contact().equals(body.location().contact()) && blocked.rejection().matches(selected.grant(), selected.order(), body.location().supportingSurface(), body.location().navigationProfile(), geometry, Optional.of(selected.knowledge()))) {
            gate = blocked.rejection().failure() == PedestrianRouteResult.Status.NO_PATH ? "KNOWN_ROUTE_UNAVAILABLE"
                    : blocked.rejection().failure() == PedestrianRouteResult.Status.FORECAST_EXHAUSTED ? "FORECAST_UNAVAILABLE" : "WAITING_KNOWN_GEOMETRY"; return false;
        }
        blocked = null;
        var origin = body.location().supportingSurface();
        if (retained != null && (!retained.grant().equals(selected.grant()) || !retained.order().equals(selected.order())
                || retained.urgency() != selected.urgency() || !origin.equals(preparationOrigin)
                || !speculative && !body.location().contact().equals(preparationContact))) { goalRejections++; clear(); }
        routeKey(state);
        if (forecastWait != null) {
            if (forecastWait.dependency.filter(value -> !value.isDone()).isPresent()) { gate = "WAITING_GEOGRAPHIC_FORECAST"; return true; }
            forecastWait = null;
        }
        if (waiting) {
            if (!speculative && !FrontierV3ResidentNavigation.nativeReady(key)
                    && KnownPedestrianRouteKnowledge.sameGeometryInputs(retained.geometry(), selected.geometry())) return true;
            waiting = false;
        }
        if (preparation != null) {
            if (!preparation.isDone()) {
                if (speculative) FrontierV3ResidentNavigation.prioritizePreparation(preparation, selected.urgency());
                return true;
            }
            var step = preparation.join();
            if (step.observation().result().isEmpty()) {
                preparation = null;
                waiting = FrontierV3ResidentNavigation.awaitNative(key, step, ready);
                if (speculative) {
                    // The resident reached the checkpoint during this background read.
                    // Re-declare its existing dependency with movement service now.
                    waiting = false;
                    prepare(environment, selected, body.location(), origin, vacancy);
                }
                gate = "WAITING_KNOWN_ROUTE"; return true;
            }
            var route = step.observation().result().orElseThrow();
            if (route.forecastWait().isPresent()) {
                preparation = null;
                forecastWait = route.forecastWait().orElseThrow();
                forecastWait.dependency.ifPresent(value -> value.whenComplete((ignored, failure) -> ready.run()));
                if (forecastWait.dependency.isEmpty()) ready.run();
                gate = "WAITING_GEOGRAPHIC_FORECAST"; return true;
            }
            if (route.corridor().isPresent()) {
                var corridor = route.corridor().orElseThrow(); var contact = body.location().contact();
                var first = corridor.points().getFirst();
                if (route.goal().geometry().navigationGeometry().passages() != environment.geometry().navigationGeometry().passages()
                        || !route.profile().equals(body.location().navigationProfile()) || first.x() != contact.x() || first.y() != contact.feetY() || first.z() != contact.z()) {
                    clear(); gate = "REVALIDATING_GEOGRAPHIC_DEPARTURE"; return true;
                }
                var trajectory = io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelTrajectory.depart(corridor, level.getGameTime(), 1.0 / selected.ticksPerEdge());
                var journey = new GeographicJourney(selected.order(), trajectory, selected.grant().execution().generation(), false);
                lastGeographicSelection = Map.of("bodySequence", state.sequence(), "tick", level.getGameTime(),
                        "order", selected.order().toString(), "choice", geographicRead.selection());
                confirmation.change(command("geographic-departure", state.sequence()),
                        new ActorBodyOwnerEvent.TravelStarted(new ActorBodyTravel(selected.grant(), journey, vacancy.orElseThrow())));
                clear(); admittedPassages = environment.geometry().navigationGeometry().passages(); gate = "RETAINING_GEOGRAPHIC_TRAJECTORY"; return true;
            }
            var failed = route.failure().map(status -> {
                // A single-target denial can keep the search's actual regional
                // dependencies. With multiple goals, skipped contacts would
                // also need evidence before a negative may survive a rebase.
                var stations = route.goal().order().legalStations();
                var proof = status == PedestrianRouteResult.Status.NO_PATH && stations.size() == 1
                        ? step.reads().completedReads().stream().filter(read -> read.result().status() == status
                                && read.query().start().equals(origin) && read.query().targets().equals(stations)
                                && !read.query().extent().estimateOnly()).findFirst()
                        : Optional.<PedestrianCalculationMemory.Read>empty();
                return new FrontierV3OwnedRouteRejection(route.goal().grant(), route.goal().order(), origin, route.profile(), route.goal().geometry(), status, proof);
            });
            // Retain the completed route while current physical facts prepare.
            // A new crop/job/stock publication is not a failed path. Native
            // adoption only peeks a worker-produced image; no geometry rebuild.
            boolean currentGeometry;
            if (route.geometryProof().isPresent()) {
                var image = PreparedNavigationGeometry.find(geometry, route.geometryProof().orElseThrow().regions());
                if (image.isEmpty()) {
                    if (preparingGeometry != null && preparingGeometry.isDone()) { preparingGeometry.join(); preparingGeometry = null; }
                    if (preparingGeometry == null) environment.<PreparedNavigationGeometry.Image>prepareAssignedSlices(key.owner(), key.command(), selected.urgency(),
                            () -> Optional.of(PreparedNavigationGeometry.prepare(geometry, route.geometryProof().orElseThrow().regions()))).ifPresent(future -> {
                        preparingGeometry = future; future.whenComplete((ignored, failure) -> ready.run());
                    });
                    gate = "WAITING_ROUTE_GEOMETRY_IMAGE"; return true;
                }
                currentGeometry = route.geometryProof().orElseThrow().matches(image.orElseThrow());
            } else currentGeometry = failed.orElseThrow().geometryCurrent(geometry, Optional.of(selected.knowledge()));
            if (!currentGeometry || !route.profile().equals(body.location().navigationProfile())
                    || !route.path().isEmpty() && !route.path().getFirst().equals(body.location().supportingSurface())) {
                geometryRejections++;
                var before = route.goal().geometry();
                var changed = new ArrayList<String>();
                if (before.forest() != geometry.forest()) changed.add("forest");
                if (before.resourceSites() != geometry.resourceSites()) changed.add("resourceSites");
                if (before.extractionSites() != geometry.extractionSites()) changed.add("extractionSites");
                if (before.navigationGeometry() != geometry.navigationGeometry()) changed.add("navigationGeometry");
                if (before.siteUses() != geometry.siteUses()) changed.add("siteUses");
                if (before.physicalDeltas() != geometry.physicalDeltas()) changed.add("physicalDeltas");
                lastGeometryChanges = String.join(",", changed);
                clear(); gate = "REVALIDATING_COLD_ROUTE"; return true;
            }
            if (route.settling().isPresent()) {
                var settling = route.settling().orElseThrow();
                if (!settling.from().equals(body.location().body()) || !settling.vacancy().equals(vacancy.orElseThrow())) {
                    clear(); gate = "REVALIDATING_COLD_CONTACT"; return true;
                }
                confirmation.change(command("cold-settle", state.sequence()), settling);
                clear(); gate = "SETTLING_COLD_CONTACT"; return true;
            }
            if (route.path().isEmpty()) {
                clear(); var rejection = failed.orElseThrow(); var failure = rejection.failure();
                blocked = new Blocked(rejection, route.reason(), body.location().contact());
                if (failure == PedestrianRouteResult.Status.NO_PATH || failure == PedestrianRouteResult.Status.SAFETY_LIMIT || failure == PedestrianRouteResult.Status.FORECAST_EXHAUSTED)
                    {
                        if (resident.rejectedRoute(rejection, level.getGameTime())) {
                            var scope = FrontierV3ActivityTrace.scope(level, resident.declaration().settlementId());
                            io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.record(scope, selected.grant().execution(), "movement-refusal",
                                    io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.Kind.DECISION, failure.name(), route.reason(),
                                    selected.order().ownerId().value(), level.getGameTime(), state.sequence(), "COLD", resident.routeRefusalDiagnostic());
                        }
                    }
                gate = failure == PedestrianRouteResult.Status.NO_PATH ? "KNOWN_ROUTE_UNAVAILABLE"
                        : failure == PedestrianRouteResult.Status.FORECAST_EXHAUSTED ? "FORECAST_UNAVAILABLE" : "WAITING_KNOWN_GEOMETRY"; return false;
            }
            if(route.water().isPresent()) {
                var journey=WaterJourney.depart(selected.order(),route.water().orElseThrow(),level.getGameTime(),1d/selected.ticksPerEdge(),selected.grant().execution().generation());
                var crossing=route.water().orElseThrow();waterChecks.clear();
                waterChecks.put(crossing.exit(),new WaterPrepared(crossing,journey.trajectory().corridor(),crossing.exit(),route.geometryProof().orElseThrow(),WaterCrossingSearch.Status.FOUND));
                confirmation.change(command("water-departure",state.sequence()),new ActorBodyOwnerEvent.TravelStarted(new ActorBodyTravel(selected.grant(),journey,vacancy.orElseThrow())));
                clear();gate="RETAINING_WATER_TRANSITION";return true;
            }
            var journey = new TimedKnownRoute(ActorMovement.segmentOrder(selected.order(), route.path().getLast()), route.path(), level.getGameTime(), selected.ticksPerEdge(), selected.grant().execution().generation());
            travellingGoal = selected.order();
            if (FrontierV3DelayTrace.pointsEnabled()) {
                var order = selected.order();
                try (var scope = FrontierV3DelayTrace.waitingOperation(calculationOwner, key.command().value(), level.getGameTime())) {
                    FrontierV3DelayTrace.task("MOVEMENT_DEPARTURE", state.body().owner().world().value(), calculationOwner)
                            .mark(route.reason().isEmpty() ? "ROUTE" : route.reason(), order.ownerId().value(), route.path().size());
                }
            }
            confirmation.change(command("cold-departure", state.sequence()), new ActorBodyOwnerEvent.TravelStarted(new ActorBodyTravel(selected.grant(), journey, vacancy.orElseThrow())));
            clear(); gate = "RETAINING_COLD_TRAJECTORY"; return true;
        }
        prepare(environment, selected, body.location(), origin, vacancy);
        gate = "PREPARING_KNOWN_ROUTE"; return true;
    }
    private WaterCrossingSearch.Status waterGeometry(FrontierV3ResidentEnvironment environment,WaterCrossing crossing,
            io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor path,
            io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact target,Optional<Goal> goal,boolean exactPose){
        var geometry=environment.geometry();var regions=new HashSet<>(crossing.footprintRegions(crossing.profile().footprintRadius()+3));
        int halo=crossing.profile().footprintRadius()+3;
        for(var point:path.points())for(int x=((int)Math.floor(point.x())-halo)>>4;x<=((int)Math.floor(point.x())+halo)>>4;x++)
            for(int z=((int)Math.floor(point.z())-halo)>>4;z<=((int)Math.floor(point.z())+halo)>>4;z++)regions.add(new PedestrianGeometryRevision.Region(x,z));
        if(waterPreparation!=null&&waterPreparation.isDone()){
            var prepared=waterPreparation.join();waterPreparation=null;checkingWater=null;checkingShore=null;
            waterChecks.put(prepared.target(),prepared);
        }
        waterChecks.entrySet().removeIf(entry->!entry.getValue().crossing().equals(crossing));
        var cached=waterChecks.get(target);
        if(cached!=null&&(!exactPose||cached.path().equals(path))){
            var current=PreparedNavigationGeometry.find(geometry,regions);
            if(current.filter(cached.proof()::matches).isPresent())return cached.status();
        }
        if(waterPreparation!=null&&(!crossing.equals(checkingWater)||!target.equals(checkingShore))){waterPreparation.cancel(false);waterPreparation=null;}
        if(waterPreparation==null){
            checkingWater=crossing;checkingShore=target;
            environment.<WaterPrepared>prepareAssignedSlices(calculationOwner,command("water-geometry-"+crossing.hashCode()+"/"+target.hashCode(),0),ScheduledExecutionUrgency.ORDINARY,
                    new Supplier<Optional<WaterPrepared>>(){
                        private WaterCrossingSearch.PathValidation cursor;
                        @Override public Optional<WaterPrepared> get(){
                            if(cursor==null){
                                var knowledge=goal.map(value->value.knowledge().get()).orElseGet(()->KnownPedestrianRouteKnowledge.forFrontier(geometry).forProfile(crossing.profile()));
                                cursor=WaterCrossingSearch.validatePath(knowledge.geometry(),crossing,path,target);
                            }
                            var budget=PreparationSliceBudget.bounded(64);var result=cursor.advance(64,budget::tryAcquire);
                            if(result.status()==WaterCrossingSearch.Status.PLANNING)return Optional.empty();
                            return Optional.of(new WaterPrepared(crossing,path,target,PreparedNavigationGeometry.capture(geometry,regions),result.status()));
                        }
                    }).ifPresent(future->{waterPreparation=future;future.whenComplete((ignored,error)->ready.run());});
        }
        return null;
    }
    private WaterCrossingSearch.Status waterGeometry(FrontierV3ResidentEnvironment environment,WaterJourney water,boolean exactPose){
        return waterGeometry(environment,water.crossing(),water.remaining(water.departedAtTick()),water.targetShore(),Optional.empty(),exactPose);
    }
    private boolean retreatWater(FrontierV3ResidentEnvironment environment,ActorBodyOwnerState state,WaterJourney water,long now){
        if(water.targetShore().equals(water.crossing().entry())){gate="WATER_EGRESS_UNAVAILABLE";return true;}
        var retreat=water.retreat(now);var status=waterGeometry(environment,retreat,true);
        if(status==WaterCrossingSearch.Status.FOUND){
            confirmation.change(command("water-retreat",state.sequence()),new ActorBodyOwnerEvent.WaterRetreated(state.travel().orElseThrow(),now));
            gate="RETAINING_WATER_RETURN";
        }else gate=status==null?"PREPARING_WATER_RETURN":"WATER_EGRESS_UNAVAILABLE";
        return true;
    }
    private boolean settleSpatial(FrontierV3ResidentEnvironment environment,ActorBodyOwnerState state,ActorBodyTravel.Vacancy vacancy){
        var location=state.body().location();var geometry=environment.geometry();
        var regions=new HashSet<PedestrianGeometryRevision.Region>();
        for(int x=(location.body().x()-3)>>4;x<=(location.body().x()+3)>>4;x++)for(int z=(location.body().z()-3)>>4;z<=(location.body().z()+3)>>4;z++)regions.add(new PedestrianGeometryRevision.Region(x,z));
        if(spatialPreparation!=null&&spatialPreparation.isDone()){spatialContact=spatialPreparation.join();spatialPreparation=null;}
        if(spatialContact!=null&&spatialContact.location().equals(location)
                &&PreparedNavigationGeometry.find(geometry,regions).filter(spatialContact.proof()::matches).isPresent()){
            if(spatialContact.contact().isEmpty()){gate="UNSUPPORTED_SPATIAL_POSE";return false;}
            confirmation.change(command("spatial-settle",state.sequence()),new ActorBodyOwnerEvent.ColdSettled(vacancy,location.body(),spatialContact.contact().orElseThrow()));
            gate="SETTLING_SPATIAL_CONTACT";return true;
        }
        if(spatialPreparation==null)environment.<SpatialContact>prepareAssignedSlices(calculationOwner,command("spatial-contact",state.sequence()),ScheduledExecutionUrgency.ORDINARY,()->{
            var contact=PedestrianVerticalSettlement.spatialContact(location,KnownPedestrianRouteKnowledge.forFrontier(geometry).forProfile(location.navigationProfile()).geometry());
            return Optional.of(new SpatialContact(location,contact,PreparedNavigationGeometry.capture(geometry,regions)));
        }).ifPresent(future->{spatialPreparation=future;future.whenComplete((ignored,error)->ready.run());});
        gate="PREPARING_SPATIAL_CONTACT";return true;
    }
    private boolean advanceWater(ServerLevel level,FrontierV3ResidentEnvironment environment,ActorBodyOwnerState state,Optional<ActorBodyTravel.Vacancy> vacancy){
        var travel=state.travel().orElseThrow();var water=(WaterJourney)travel.journey();long now=level.getGameTime();
        var status=waterGeometry(environment,water,travel.coldAuthority().isEmpty());
        boolean valid=status==WaterCrossingSearch.Status.FOUND;
        boolean hot=FrontierV3SceneDemand.observe(level,state.body().location().withColdTransit(water.pointAt(now))).active();
        if(travel.coldAuthority().isPresent()){
            if(vacancy.isEmpty()||!vacancy.orElseThrow().equals(travel.vacancy())){gate="WATER_WAITING_NATIVE_CUSTODY";return true;}
            if(!valid||hot){
                confirmation.change(command("water-pause",state.sequence()),new ActorBodyOwnerEvent.WaterPaused(travel,now));
                gate="PAUSING_WATER_TRANSITION";return true;
            }
            if(water.arrivedBy(now)){
                confirmation.change(command("water-shore",state.sequence()),new ActorBodyOwnerEvent.WaterLanded(travel,water.targetShore(),now));
                gate="CONFIRMING_WATER_SHORE";return true;
            }
            travelDue.accept(water.arrivalTick());gate="COLD_SWIMMING";return true;
        }
        if(hot){gate="MATERIALIZING_WATER_POSE";return false;}
        if(valid&&vacancy.isPresent()){
            confirmation.change(command("water-resume",state.sequence()),new ActorBodyOwnerEvent.WaterResumed(travel,vacancy.orElseThrow(),now));
            gate="RESUMING_COLD_WATER";return true;
        }
        if(status==WaterCrossingSearch.Status.NO_SUPPORTED_CROSSING)return retreatWater(environment,state,water,now);
        gate="WAITING_WATER_GEOMETRY";return true;
    }
    /** Native physics owns progress while a body exists; there is no concurrent
     * COLD clock and no re-entry through a profession-specific controller. */
    boolean advanceNative(ServerLevel level,FrontierV3ResidentEnvironment environment,net.minecraft.world.entity.Mob nativeBody){
        var state=confirmation.current().orElseThrow();
        if(state.travel().filter(value->value.journey() instanceof WaterJourney).isPresent()){
            var travel=state.travel().orElseThrow();var water=(WaterJourney)travel.journey();
            if(travel.coldAuthority().isPresent())throw new IllegalStateException("native body raced an active water clock");
            var binding=state.body().recovery().current().get(io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId.recoveryBindingId(resident.declaration().id()));
            if(binding==null||binding.phase()!=FencedRecoveryPhase.RUNNING)return true;
            var actual=FrontierV3BodyObservation.capture(nativeBody);
            boolean atExit=actual.support().filter(water.targetShore().support()::equals).isPresent()
                    &&nativeBody.position().distanceTo(new net.minecraft.world.phys.Vec3(water.targetShore().x(),water.targetShore().feetY(),water.targetShore().z()))<.04;
            if(atExit&&!confirmation.pending()&&!confirmation.pinned()
                    &&state.body().location().departurePose().filter(pose->!pose.supported()).isEmpty()&&state.body().location().coldTransitPoint().isEmpty()
                    &&state.body().location().contact().support().equals(water.targetShore().support())){
                FrontierV3ControlledMobMotion.stopSwimming(nativeBody);
                confirmation.change(command("water-native-shore",state.sequence()),new ActorBodyOwnerEvent.WaterLanded(travel,state.body().location().contact(),level.getGameTime()));
                gate="CONFIRMING_NATIVE_WATER_SHORE";return true;
            }
            var status=waterGeometry(environment,water,false);
            if(status!=WaterCrossingSearch.Status.FOUND){
                FrontierV3ControlledMobMotion.holdSwimming(nativeBody);
                if(status==WaterCrossingSearch.Status.NO_SUPPORTED_CROSSING&&!confirmation.pending()&&!confirmation.pinned())return retreatWater(environment,state,water,level.getGameTime());
                gate="WAITING_NATIVE_WATER_GEOMETRY";return true;
            }
            FrontierV3ControlledMobMotion.swim(nativeBody,new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId(resident.declaration().id(),binding.authorityEpoch()),water);
            gate="HOT_SWIMMING";return true;
        }
        if(confirmation.pending()||confirmation.pinned()||!FrontierV3RouteNavigation.hasWaterHandoff(nativeBody))return false;
        var authority=resident.authorityView().map(value->value.state()).orElse(null);if(authority==null)return false;
        var goal=source.goal(authority,state.body(),environment.geometry());if(goal.isEmpty())return false;
        var selected=goal.orElseThrow();var candidate=FrontierV3RouteNavigation.waterHandoff(nativeBody,selected.order());
        if(candidate.isEmpty()||!authority.permitsActuation(selected.grant().execution()))return false;
        var crossing=candidate.orElseThrow();
        var observation=FrontierV3BodyObservation.capture(nativeBody);
        if(observation.support().filter(crossing.entry().support()::equals).isEmpty())return false;
        if(state.body().location().coldTransitPoint().isPresent()||state.body().location().departurePose().filter(pose->!pose.supported()).isPresent()
                ||observation.departureContact().filter(state.body().location().contact()::equals).isEmpty())return false;
        try{crossing=crossing.departingAt(state.body().location().contact());}
        catch(IllegalArgumentException beyondContinuousLimit){FrontierV3RouteNavigation.consumeWaterHandoff(nativeBody);gate="WATER_DEPARTURE_REQUIRES_NEW_ROUTE";return false;}
        if(waterGeometry(environment,crossing,crossing.corridor("water-native-admission",2),crossing.exit(),goal,false)!=WaterCrossingSearch.Status.FOUND){gate="PREPARING_NATIVE_WATER";return false;}
        var journey=WaterJourney.depart(selected.order(),crossing,level.getGameTime(),1d/selected.ticksPerEdge(),selected.grant().execution().generation()).pause(level.getGameTime());
        confirmation.change(command("water-native-departure",state.sequence()),new ActorBodyOwnerEvent.TravelStarted(new ActorBodyTravel(selected.grant(),journey,Optional.empty())));
        FrontierV3RouteNavigation.consumeWaterHandoff(nativeBody);gate="ADMITTING_NATIVE_WATER";return true;
    }
    private boolean advanceGeographic(ServerLevel level, FrontierV3ResidentEnvironment environment, ActorBodyOwnerState state,
            ResidentAuthorityState authority, Optional<ActorBodyTravel.Vacancy> vacancy) {
        var travel = state.travel().orElseThrow(); var journey = (GeographicJourney) travel.journey();
        state.lastAccepted().filter(receipt -> receipt.change() instanceof ActorBodyOwnerEvent.GeographicContinued
                && !receipt.operation().equals(lastContinuationReceipt)).ifPresent(receipt -> {
            lastContinuationReceipt = receipt.operation(); geographicContinuations++;
        });
        if (vacancy.isEmpty() || !vacancy.orElseThrow().equals(travel.vacancy())) { gate = "WAITING_NATIVE_CUSTODY"; return true; }
        long now = level.getGameTime();
        var goal = source.goal(authority, state.body(), environment.geometry());
        boolean current = authority.permitsActuation(travel.grant().execution()) && goal.filter(value -> value.grant().equals(travel.grant())
                && ActorMovement.sameGoalIdentity(value.order(), journey.order())).isPresent();
        var point = journey.pointAt(now);
        projectedChunkLoaded = level.getChunkSource().getChunkNow((int) Math.floor(point.x()) >> 4, (int) Math.floor(point.z()) >> 4) != null;
        boolean hot = FrontierV3SceneDemand.observe(level, new BlockPosition((int) Math.floor(point.x()), (int) Math.floor(point.y()), (int) Math.floor(point.z()))).active();
        if (!journey.paused()) {
            var corridor = journey.trajectory().corridor(); var passages = environment.geometry().navigationGeometry().passages();
            long stopAt = now; boolean changed = false;
            if (admittedPassages != passages) {
                var envelope = corridor.suffix(journey.trajectory().checkpointWork()).envelope();
                for (var passage : passages) if ((admittedPassages == null || !admittedPassages.contains(passage)) && passage.geography().equals(corridor.geography())) {
                    var area = passage.area();
                    if (envelope.minX() < area.maxXExclusive() && envelope.maxXExclusive() > area.minX()
                            && envelope.minZ() < area.maxZExclusive() && envelope.maxZExclusive() > area.minZ()) {
                        changed = true;
                        if (admittedPassages != null) stopAt = Math.min(stopAt, Math.max(journey.departedAtTick(), passage.learnedAtTick()));
                    }
                }
                admittedPassages = passages;
            }
            if (!current || hot || journey.arrivedBy(now) || changed
                    || !journey.trajectory().corridor().geography().equals(environment.geographicTravel().orElseThrow().policyIdentity())) {
                confirmation.change(command("geographic-pause", state.sequence()), new ActorBodyOwnerEvent.GeographicPaused(travel, stopAt));
                gate = "PAUSING_GEOGRAPHIC_POSITION"; return true;
            }
            if (canContinueGeographically(goal.orElseThrow(), point))
                geographicContinuation.read(environment, state, goal.orElseThrow());
            else geographicContinuation.clear();
            travelDue.accept(Math.min(journey.arrivalTick(), Math.addExact(now, 20)));
            gate = "GEOGRAPHIC_COLD_TRAVEL"; return true;
        }
        if (!journey.trajectory().corridor().geography().equals(environment.geographicTravel().orElseThrow().policyIdentity())) {
            confirmation.change(command("geographic-invalidated", state.sequence()), new ActorBodyOwnerEvent.GeographicInvalidated(
                    travel, environment.geographicTravel().orElseThrow().policyIdentity()));
            geographicContinuation.clear(); landing.clear(); approachRecovery.clear(); gate = "INVALIDATING_OBSOLETE_GEOGRAPHIC_FORECAST"; return true;
        }
        boolean endpoint = journey.trajectory().checkpointWork() == journey.trajectory().corridor().totalCost();
        if (current && !hot && endpoint && canContinueGeographically(goal.orElseThrow(), point)) {
            var next = geographicContinuation.read(environment, state, goal.orElseThrow());
            if (next.isPresent()) {
                var onward = new GeographicJourney(journey.order(),
                        io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelTrajectory.depart(next.orElseThrow(), now,
                                1.0 / goal.orElseThrow().ticksPerEdge()), journey.authorityEpoch(), false);
                confirmation.change(command("geographic-continuation", state.sequence()), new ActorBodyOwnerEvent.GeographicContinued(travel, onward));
                geographicContinuation.clear(); landing.clear(); approachRecovery.clear();
                admittedPassages = environment.geometry().navigationGeometry().passages();
                gate = "CONTINUING_GEOGRAPHIC_TRAJECTORY"; return true;
            }
            if (!geographicContinuation.requiresLanding()) {
                travelDue.accept(Math.addExact(now, 20)); gate = "WAITING_GEOGRAPHIC_CONTINUATION"; return true;
            }
        } else geographicContinuation.clear();
        var contact = landing.read(environment, calculationOwner, state, ready);
        if (contact.isPresent()) {
            confirmation.change(command("geographic-landing", state.sequence()), new ActorBodyOwnerEvent.GeographicLanded(travel, contact.orElseThrow()));
            geographicContinuation.clear(); landing.clear(); approachRecovery.clear(); gate = "CONFIRMING_GEOGRAPHIC_CONTACT"; return true;
        }
        if (landing.unresolved()) {
            var approach = approachRecovery.read(environment, calculationOwner, state, ready);
            if (approach.isPresent()) {
                var prepared = approach.orElseThrow();
                long ticks = goal.map(Goal::ticksPerEdge).orElseGet(() -> Math.max(1L, (long) Math.ceil(1 / journey.trajectory().workPerTick())));
                var order = ActorMovement.segmentOrder(journey.order(), prepared.path().getLast());
                var local = new TimedKnownRoute(order, prepared.path(), now, ticks, travel.grant().execution().generation());
                var replacement = new ActorBodyTravel(travel.grant(), local, travel.vacancy());
                environment.learnPassage(prepared.area());
                confirmation.change(command("geographic-approach", state.sequence()), new ActorBodyOwnerEvent.GeographicApproached(
                        travel, prepared.entryWork(), prepared.entry(), replacement));
                geographicContinuation.clear(); landing.clear(); approachRecovery.clear(); gate = "CONFIRMING_GEOGRAPHIC_APPROACH"; return true;
            }
            gate = approachRecovery.diagnostic(); travelDue.accept(Math.addExact(now, 20)); return true;
        }
        travelDue.accept(Math.addExact(now, 20));
        gate = landing.diagnostic(); return true;
    }
    /** Detailed contact is needed near the real activity, not at every virtual waypoint.
     * Check the projected pose: its historical support may still be in the departure town. */
    private static boolean canContinueGeographically(Goal goal,
            io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor.Point point) {
        if (goal.corridor().isEmpty() || goal.checkpoint().isPresent()) return false;
        for (var station : goal.order().legalStations())
            if (Math.hypot(point.x() - station.x() - .5, point.z() - station.z() - .5) <= 96) return false;
        var exterior = goal.corridor().orElseThrow().points().getLast();
        return Math.hypot(point.x() - exterior.x(), point.z() - exterior.z()) > 32;
    }
    private void routeKey(ActorBodyOwnerState state) {
        if (key == null) key = new PedestrianPreparationWaitIndex.Key(calculationOwner, command("cold-route", state.sequence()));
    }
    private void prefetch(FrontierV3ResidentEnvironment environment, ActorBodyOwnerState state, Goal selected, SurfaceAnchor origin) {
        routeKey(state);
        if (preparation != null && preparation.isDone()) {
            var step = preparation.join();
            if (step.observation().result().isEmpty()) {
                waiting = FrontierV3ResidentNavigation.awaitNative(key, step, ready);
                preparation = null;
            }
        }
        // One future departure at a time. A delivered dependency is replayed
        // with movement priority only when the actor reaches this checkpoint.
        if (preparation == null && !waiting && !FrontierV3ResidentNavigation.deferLookahead())
            prepare(environment, selected, state.body().location(), origin, Optional.empty());
    }
    private void prepare(FrontierV3ResidentEnvironment environment, Goal selected, ActorLocation location, SurfaceAnchor origin,
            Optional<ActorBodyTravel.Vacancy> vacancy) {
        retained = selected;
        preparationStartedNanos = System.nanoTime();
        preparationPasses = 0;
        preparationStage = "QUEUED";
        privateExitTargets = Map.of();
        preparationOrigin = origin;
        preparationContact = location.contact();
        speculative = vacancy.isEmpty();
        var view = PedestrianRoutePlanning.readView(); var reads = FrontierV3ResidentNavigation.nativeReads(key);
        var geographic = geographicRead;
        environment.<PedestrianRoutePlanning.Prepared<Optional<Route>>>prepareAssignedSlices(key.owner(), key.command(),
                vacancy.isPresent() ? selected.urgency() : ScheduledExecutionUrgency.BACKGROUND, () -> {
            Supplier<PedestrianRoutePlanning.Prepared<Optional<Route>>> read = () -> PedestrianRoutePlanning.prepare(view, reads, () -> {
                try {
                    preparationPasses++;
                    preparationStage = "KNOWLEDGE";
                    var knowledge = selected.knowledge().get();
                    preparationStage = "SUPPORT";
                    var landing = vacancy.isPresent()
                            ? PedestrianVerticalSettlement.confirmed(location, knowledge.geometry())
                            : Optional.<SurfaceAnchor>empty();
                    if (landing.isPresent()) return Optional.of(new Route(selected, new ActorBodyOwnerEvent.ColdSettled(
                            vacancy.orElseThrow(), location.body(), landing.orElseThrow()), location.navigationProfile()));
                    if (selected.corridor().isPresent()) {
                        var exits = PedestrianLocalDeparture.exteriorTargets(selected.geometry(), resident.declaration().settlementId(), origin, location.navigationProfile());
                        if (!exits.isEmpty()) {
                            preparationStage = "PRIVATE_EXIT";
                            privateExitTargets = Map.of("count", exits.size(), "targets",
                                    List.copyOf(exits.subList(0, Math.min(16, exits.size()))), "truncated", exits.size() > 16);
                            return Optional.of(new Route(selected, knowledge.plannedToAny(origin, exits), location.navigationProfile()));
                        }
                        var contact = location.contact();
                        var from = new io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor.Point(contact.x(), contact.feetY(), contact.z());
                        // The common corridor ends at the local exterior approach,
                        // not the merchandise station. Its forecast cannot carry a
                        // COLD body through a building's final collision boundary.
                        var end = selected.corridor().orElseThrow().points().getLast();
                        var approach = SurfaceAnchor.at((int) Math.floor(end.x()), (int) Math.floor(end.y()) - 1, (int) Math.floor(end.z()));
                        preparationStage = "GEOGRAPHIC_ESTIMATE";
                        var estimate = environment.geographicTravel().orElseThrow().nextLeg(from, List.of(approach), geographic);
                        preparationStage = "GEOGRAPHIC_REFINEMENT";
                        var refined = io.farfrontier.palemirror.frontier.v3.model.navigation.travel.GeographicRouteRefinement.prepare(selected.geometry().navigationGeometry().passages(),
                                knowledge.routeToAnyRequest(origin, List.of(origin)).geometry(), origin, estimate.corridor());
                        return Optional.of(refined.corridor().isPresent() ? Route.geographic(selected, refined.corridor().orElseThrow(), location.navigationProfile())
                                : new Route(selected, refined.local(), location.navigationProfile()));
                    }
                    var departure = selected.departure().flatMap(prefix -> prefix.validated(knowledge, origin));
                    if (departure.isPresent()) {
                        preparationStage = "PREPARED_DEPARTURE";
                        return Optional.of(new Route(selected, departure.orElseThrow(), location.navigationProfile(), "PREPARED_DEPARTURE"));
                    }
                    preparationStage = selected.routeHint().isEmpty() ? "ROUTE" : "JOIN_ROUTE_HINT";
                    List<SurfaceAnchor> path;
                    if(selected.routeHint().isEmpty()){
                        var planned=selected.localEnvelope().isEmpty()?knowledge.localPlaceApproach(resident.declaration().settlementId(),origin,selected.order())
                                :knowledge.movementApproach(origin,selected.order());
                        if(planned.route().size()==1&&planned.waterCrossing().isPresent()){
                            var crossing=planned.waterCrossing().orElseThrow();
                            if(vacancy.isPresent()&&!location.contact().equals(crossing.entry()))return Optional.of(new Route(selected,
                                    new ActorBodyOwnerEvent.ColdSettled(vacancy.orElseThrow(),location.body(),crossing.entry()),location.navigationProfile()));
                            return Optional.of(Route.water(selected,crossing,location.navigationProfile()));
                        }
                        path=planned.route();
                    }else path=KnownRouteJoining.path(knowledge,origin,selected.order(),selected.routeHint(),true);
                    preparationStage = "RESULT";
                    return Optional.of(new Route(selected, path, location.navigationProfile()));
                } catch (FrontierV3GeographicTravel.Waiting wait) {
                    return Optional.of(Route.waiting(selected, location.navigationProfile(), wait));
                } catch (FrontierV3GeographicTravel.Unavailable unavailable) {
                    if (!unavailable.attachments.isEmpty()) {
                        preparationStage = "GEOGRAPHIC_LOCAL_ATTACHMENT";
                        try {
                            var local = selected.knowledge().get().routeToAnyRequest(origin, List.of(origin)).geometry();
                            var path = io.farfrontier.palemirror.frontier.v3.model.navigation.travel.GeographicRouteRefinement.attach(local, origin, unavailable.attachments);
                            if (path.size() > 1) return Optional.of(new Route(selected, path, location.navigationProfile()));
                        } catch (KnownPedestrianNavigation.RouteUnavailable local) {
                            if (local.awaitable()) return Optional.empty(); // real local query owns its survey and addressed wake
                        }
                    }
                    return Optional.of(new Route(selected, location.navigationProfile(), PedestrianRouteResult.Status.FORECAST_EXHAUSTED, unavailable.getMessage()));
                } catch (KnownPedestrianNavigation.RouteUnavailable unavailable) {
                    return unavailable.awaitable() ? Optional.empty()
                            : Optional.of(new Route(selected, location.navigationProfile(), unavailable.status(), unavailable.getMessage()));
                }
            });
            return PedestrianRoutePlanning.completedStep(vacancy.isPresent() ? PedestrianRoutePlanning.forMovementExecution(read) : read.get());
        }).ifPresent(future -> { preparation = future; future.whenComplete((ignored, failure) -> ready.run()); });
    }
    private CommandId command(String kind, long sequence) {
        return FrontierV3CommandIds.bodyTravel(kind,
                io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId.entityId(resident.bodyId().world(), resident.declaration().id()), sequence);
    }
    private void clear() {
        if (preparation != null) preparation.cancel(false);
        if (preparingGeometry != null) preparingGeometry.cancel(false);
        preparingGeometry = null;
        if (key != null) FrontierV3ResidentNavigation.releaseNative(key);
        admittedPassages = null; geographicContinuation.clear(); approachRecovery.clear(); geographicRead = new FrontierV3GeographicTravel.Read(calculationOwner);
        preparation = null; retained = null; preparationOrigin = null; preparationContact = null; key = null; waiting = false; speculative = false; forecastWait = null;
    }
}
