package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.LocalNavigationEnvelope;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.TraversalCapability;
import io.farfrontier.palemirror.frontier.v3.model.WorldBounds;
import io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder;
import io.farfrontier.palemirror.frontier.v3.model.navigation.TravelPace;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;

import java.util.Objects;
import java.util.Optional;
import java.util.List;

/** Provider-neutral HOT boundary: the caller names one retained goal, never a path engine. */
final class FrontierV3GoalNavigation {
    private static final java.util.Map<Mob, FrontierV3ActorActuation> ACTUATIONS = new java.util.WeakHashMap<>();
    /** Opaque provider permission, minted here only and bound to the original command/body. */
    abstract static sealed class ProviderPermission permits CapturedPermission, UnmodeledPermission {
        private ProviderPermission() { }
        Optional<SubjectId> assignedSettlement() { return Optional.empty(); }
        abstract boolean current(Mob actor);
        abstract boolean nativePlanningOnly();
        abstract NativePreparationMode nativePreparationMode();
        abstract Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile> navigationProfile();
        io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianTraversalPolicy traversalPolicy() {
            return io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianTraversalPolicy.ORDINARY;
        }
        Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianPreparationWaitIndex.Key> routeWaitKey(Goal goal) { return Optional.empty(); }
        Optional<TravelPace> pace() { return Optional.empty(); }
        double followingSpacing() { return 0; }
        boolean requiresPeriodicRefresh() { return true; }
        void stationReached(Mob actor) { }
        Optional<io.farfrontier.palemirror.frontier.v3.model.KnownPedestrianRouteKnowledge> routeKnowledge(Goal goal) {
            return Optional.empty();
        }
    }
    enum NativePreparationMode { INLINE, COOPERATIVE }
    private static final class CapturedPermission extends ProviderPermission {
        @Override boolean nativePlanningOnly() { return false; }
        @Override NativePreparationMode nativePreparationMode() { return NativePreparationMode.COOPERATIVE; }
        private final io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianTraversalPolicy traversal;
        private final java.lang.ref.WeakReference<Mob> actor;
        private final FrontierV3ActorActuation actuation;
        private final Optional<TravelPace> pace;
        private final double followingSpacing;
        private final boolean courtesy;
        private final Optional<MovementOrder> retainedOrder;
        private final Optional<MovementOrder> activityOrder;
        private final Optional<FrontierV3LocalGoalCorrection.Correction> correction;
        private final Optional<FrontierV3ServiceApproachNavigation.WaitingDirective> waiting;
        private final io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile profile;
        private CapturedPermission(Mob actor, FrontierV3ActorActuation actuation, Optional<TravelPace> pace, double followingSpacing,
                Optional<MovementOrder> retainedOrder, Optional<MovementOrder> activityOrder, Optional<FrontierV3LocalGoalCorrection.Correction> correction,
                Optional<FrontierV3ServiceApproachNavigation.WaitingDirective> waiting, boolean courtesy) {
            this.courtesy = courtesy;
            this.actor = new java.lang.ref.WeakReference<>(Objects.requireNonNull(actor)); this.actuation = Objects.requireNonNull(actuation);
            this.traversal = actuation.navigation().orElseThrow().traversal();
            this.pace = Objects.requireNonNull(pace);
            if (!Double.isFinite(followingSpacing) || followingSpacing < 0) throw new IllegalArgumentException("invalid following spacing");
            this.followingSpacing = followingSpacing;
            this.retainedOrder = Objects.requireNonNull(retainedOrder);
            this.activityOrder = Objects.requireNonNull(activityOrder);
            this.correction = Objects.requireNonNull(correction);
            this.waiting = Objects.requireNonNull(waiting);
            if (retainedOrder.isPresent() && activityOrder.isPresent())
                throw new IllegalArgumentException("native continuation has competing order authorities");
            this.profile = actuation.navigationProfile().orElseThrow(() -> new IllegalArgumentException("navigation lost its declared profile"));
        }
        @Override void stationReached(Mob candidate) {
            if (activityOrder.isPresent() && current(candidate)) actuation.movementChangedIfCurrent(candidate);
        }
        @Override Optional<SubjectId> assignedSettlement() { return actuation.navigation().flatMap(FrontierV3ActuationNavigation::assignedSettlement); }
        @Override boolean current(Mob candidate) {
            return candidate == actor.get() && actuation.current(candidate) && actuation.navigationProfile().equals(Optional.of(profile))
                    && (!courtesy || actuation.navigation().filter(FrontierV3ActuationNavigation::permitsCourtesy).isPresent())
                    && retainedOrder.map(actuation::currentMovement).orElse(true)
                    && activityOrder.map(actuation::currentActivityGoal).orElse(true)
                    && waiting.map(directive -> {
                        try { actuation.navigation().orElseThrow().requireWaiting(directive, actuation.id()); return true; }
                        catch (IllegalArgumentException stale) { return false; }
                    }).orElse(true)
                    && correction.map(claim->FrontierV3LocalGoalCorrection.current(candidate,actuation,claim.parent())
                        .filter(value->value.token()==claim.token() && value.station().equals(claim.station()) && value.expiresAt()==claim.expiresAt()).isPresent()).orElse(true);
        }
        @Override Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile> navigationProfile() { return Optional.of(profile); }
        @Override io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianTraversalPolicy traversalPolicy() { return traversal; }
        @Override Optional<TravelPace> pace() { return pace; }
        @Override double followingSpacing() { return followingSpacing; }
        @Override boolean requiresPeriodicRefresh() { return retainedOrder.isEmpty() && activityOrder.isEmpty(); }
        @Override Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianPreparationWaitIndex.Key> routeWaitKey(Goal goal) {
            if (!FrontierV3ResidentNavigation.available() || goal.order().isEmpty()) return Optional.empty();
            return actuation.source().current().map(value -> FrontierV3ResidentNavigation.movementKey(value.authority().world(), actuation.id(), goal.order().orElseThrow()));
        }
        @Override Optional<io.farfrontier.palemirror.frontier.v3.model.KnownPedestrianRouteKnowledge> routeKnowledge(Goal goal) {
            var body = actor.get();
            if (body == null || goal.order().isEmpty() || correction.isPresent() || !current(body)) return Optional.empty();
            var current = actuation.source().current().orElse(null);
            if (current == null) return Optional.empty();
            try { current.authority().require(actuation.id()); }
            catch (IllegalArgumentException stale) { return Optional.empty(); }
            var navigation = current.navigation();
            if (waiting.filter(directive -> directive.goal().equals(goal)).isPresent())
                return Optional.of(navigation.waitingKnowledge(waiting.orElseThrow(),
                        FrontierV3SurfaceObservation.observedBody(body).supportingSurface()).forOwnedActor(current.authority()));
            if (retainedOrder.filter(goal.order().orElseThrow()::equals).isPresent()) {
                return navigation.movementKnowledge(goal.order().orElseThrow()).map(value -> value.forOwnedActor(current.authority()));
            }
            if (activityOrder.filter(goal.order().orElseThrow()::equals).isPresent())
                return navigation.activityKnowledge(goal.order().orElseThrow()).map(value -> value.forOwnedActor(current.authority()));
            return Optional.empty();
        }
    }
    /** Unmodeled physical fixtures have no canonical identity and cannot acquire one through this permission. */
    private static final class UnmodeledPermission extends ProviderPermission {
        @Override boolean nativePlanningOnly() { return true; }
        // Preserve this immediate physical-only API; it owns no resident continuation.
        @Override NativePreparationMode nativePreparationMode() { return NativePreparationMode.INLINE; }
        private final java.lang.ref.WeakReference<Mob> actor;
        private final Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile> profile;
        private UnmodeledPermission(Mob actor, Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile> profile) {
            this.actor = new java.lang.ref.WeakReference<>(Objects.requireNonNull(actor)); this.profile = Objects.requireNonNull(profile);
            if (profile.isPresent() && !profile.orElseThrow().matchesDimensions(actor.getBbWidth(), actor.getBbHeight()))
                throw new IllegalArgumentException("unmodeled body does not fit its explicit profile");
        }
        @Override boolean current(Mob candidate) {
            return candidate == actor.get() && permitsUnmodeledNavigation(candidate.getPersistentData(), ACTUATIONS.containsKey(candidate));
        }
        @Override Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile> navigationProfile() { return profile; }
    }
    enum Status { IN_PROGRESS, WAITING, ARRIVED, BLOCKED, AMBIGUOUS }
    enum BlockReason { PATH_UNAVAILABLE, KNOWN_NO_PATH, PATH_STALLED, TRAFFIC_BLOCKED, TARGET_CHUNK_UNLOADED, OFF_CONTRACT,
        UNSUPPORTED_CAPABILITY, UNSUPPORTED_MEDIUM, SEARCH_BUDGET_EXHAUSTED, FORECAST_EXHAUSTED }
    record Goal(List<SurfaceAnchor> legalStations, TraversalCapability capability, FrontierV3NavigationScope scope,
                Optional<MovementOrder> order, List<SurfaceAnchor> routeHint, Optional<FrontierV3PreparedDeparture> departure) {
        Goal(List<SurfaceAnchor> stations, TraversalCapability capability, FrontierV3NavigationScope scope,
                Optional<MovementOrder> order, List<SurfaceAnchor> routeHint) {
            this(stations, capability, scope, order, routeHint, Optional.empty());
        }
        Goal {
            legalStations = List.copyOf(Objects.requireNonNull(legalStations, "navigation goal stations"));
            Objects.requireNonNull(capability, "navigation capability");
            Objects.requireNonNull(scope, "navigation scope");
            order = Objects.requireNonNull(order, "navigation order identity");
            routeHint = List.copyOf(Objects.requireNonNull(routeHint, "navigation route hint"));
            if (legalStations.isEmpty() || legalStations.size() > 8
                    || legalStations.stream().anyMatch(Objects::isNull)
                    || legalStations.stream().distinct().count() != legalStations.size()
                    || legalStations.stream().anyMatch(station -> !scope.permits(station.support()))
                    || routeHint.size() > io.farfrontier.palemirror.frontier.v3.model.navigation.HierarchicalPedestrianSearch.MAX_ROUTE_SURFACES
                    || routeHint.stream().anyMatch(station -> !scope.permits(station.support()))
                    || !routeHint.isEmpty() && !legalStations.contains(routeHint.getLast())
                    || order.isPresent() && (!order.orElseThrow().legalStations().equals(legalStations)
                        || order.orElseThrow().capability() != capability))
                throw new IllegalArgumentException("navigation stations/hint must fit the declared goal and hard scope");
        }
        Goal(List<SurfaceAnchor> legalStations, TraversalCapability capability, LocalNavigationEnvelope envelope) {
            this(legalStations, capability, new FrontierV3NavigationScope.Restricted(envelope), Optional.empty(), List.of());
        }
        Goal(SurfaceAnchor target, TraversalCapability capability, LocalNavigationEnvelope envelope) {
            this(List.of(target), capability, envelope);
        }
        Goal(MovementOrder order, LocalNavigationEnvelope envelope) {
            this(order.legalStations(), order.capability(), new FrontierV3NavigationScope.Restricted(envelope),
                    Optional.of(order), List.of());
        }
        static Goal routed(MovementOrder order, List<SurfaceAnchor> routeHint, WorldBounds bounds) {
            return new Goal(order.legalStations(), order.capability(), new FrontierV3NavigationScope.ObservedWorld(bounds),
                    Optional.of(order), routeHint);
        }
        static Goal station(SurfaceAnchor station, FrontierV3NavigationScope scope) {
            return new Goal(List.of(station), TraversalCapability.PEDESTRIAN, scope, Optional.empty(), List.of());
        }
    }
    record Result(Status status, String reason, Optional<BlockReason> blockReason,
                  Optional<SurfaceAnchor> arrivedStation) {
        Result {
            Objects.requireNonNull(status); Objects.requireNonNull(reason); Objects.requireNonNull(blockReason);
            Objects.requireNonNull(arrivedStation);
            if ((status == Status.BLOCKED) != blockReason.isPresent()
                    || (status == Status.ARRIVED) != arrivedStation.isPresent())
                throw new IllegalArgumentException("goal navigation result requires exact block or arrival evidence");
        }
    }

    private FrontierV3GoalNavigation() { }

    /** Physical tactical/presentation target, not a producer of canonical ownership or progress. */
    static Result pursueLocalFeetTarget(ServerLevel level, Mob actor, net.minecraft.world.phys.Vec3 feet,
                                        FrontierV3NavigationScope scope, FrontierV3ActorActuation actuation) {
        Objects.requireNonNull(actuation, "local target actuation");
        if (!actuation.current(actor))
            return new Result(Status.AMBIGUOUS, "stale-body-or-execution-authority", Optional.empty(), Optional.empty());
        // Feet can lie on a fractional collision top (farmland/slab). This conversion names
        // the requested column; only the ordinary shared collision observation can award arrival.
        SurfaceAnchor station = SurfaceAnchor.at((int) Math.floor(feet.x), (int) Math.ceil(feet.y) - 1,
                (int) Math.floor(feet.z));
        if (!Double.isFinite(feet.x) || !Double.isFinite(feet.y) || !Double.isFinite(feet.z)
                || !scope.permits(station.support())) {
            stop(actor, actuation);
            return new Result(Status.BLOCKED, "physical-target-outside-task-scope",
                    Optional.of(BlockReason.OFF_CONTRACT), Optional.empty());
        }
        return pursue(level, actor, Goal.station(station, scope), actuation);
    }

    /** A topology owner supplies its retained edge; shared navigation owns physical actuation. */
    static Result pursueRetainedEdge(ServerLevel level, Mob actor, SurfaceAnchor current, SurfaceAnchor next,
                                     FrontierV3ActorActuation actuation) {
        return pursue(level, actor, Goal.station(next, new FrontierV3NavigationScope.Restricted(
                io.farfrontier.palemirror.frontier.v3.model.LocalNavigationEnvelope.around(
                        current.standingBody(), next.standingBody()))), actuation);
    }

    static Result pursue(ServerLevel level, Mob actor, Goal goal) {
        requireUnfenced(actor);
        return pursueProvider(level, actor, goal, new UnmodeledPermission(actor, Optional.empty()));
    }

    /** Explicit envelope for an unmodeled native body; cannot borrow canonical actor authority. */
    static Result pursueUnmodeled(ServerLevel level, Mob actor, Goal goal,
            io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile profile) {
        requireUnfenced(actor);
        return pursueProvider(level, actor, goal, new UnmodeledPermission(actor, Optional.of(profile)));
    }

    /** A successor may replace a path, but stale authority cannot refresh or cancel that path. */
    static Result pursue(ServerLevel level, Mob actor, Goal goal, FrontierV3ActorActuation actuation) {
        return pursue(level, actor, goal, actuation, Optional.empty());
    }
    static Result pursue(ServerLevel level, Mob actor, Goal goal, FrontierV3ActorActuation actuation,
                          Optional<TravelPace> pace) {
        Objects.requireNonNull(actuation, "navigation actuation");
        if (!actuation.current(actor))
            return new Result(Status.AMBIGUOUS, "stale-body-or-execution-authority", Optional.empty(), Optional.empty());
        if (FrontierV3PedestrianCourtesy.active(actor))
            return new Result(Status.IN_PROGRESS, "owner-authorized-spatial-yield", Optional.empty(), Optional.empty());
        return pursueCaptured(level, actor, goal, actuation, pace, 0, Optional.empty());
    }
    static Result pursue(ServerLevel level, Mob actor, Goal goal, FrontierV3ActorActuation actuation,
                          io.farfrontier.palemirror.frontier.v3.model.navigation.MovementPermission movement) {
        if (!movement.allowed()) throw new IllegalArgumentException("held movement cannot actuate navigation");
        if (!actuation.current(actor))
            return new Result(Status.AMBIGUOUS, "stale-body-or-execution-authority", Optional.empty(), Optional.empty());
        if (FrontierV3PedestrianCourtesy.active(actor))
            return new Result(Status.IN_PROGRESS, "owner-authorized-spatial-yield", Optional.empty(), Optional.empty());
        return pursueCaptured(level, actor, goal, actuation, movement.pace(),
                movement.spacing().map(value -> (double) value.normalSpacing()).orElse(0.0),
                Optional.of(goal.order().orElseThrow(() -> new IllegalArgumentException("movement permission requires its retained order"))));
    }

    /** A finite physical correction retains the original order's permission and arrival owner. */
    static Result pursueCorrection(ServerLevel level,Mob actor,FrontierV3LocalGoalCorrection.Correction correction,
            FrontierV3ActorActuation actuation,io.farfrontier.palemirror.frontier.v3.model.navigation.MovementPermission movement){
        if(!movement.allowed())throw new IllegalArgumentException("held correction cannot actuate navigation");
        if(!actuation.current(actor) || !FrontierV3LocalGoalCorrection.retained(actuation,correction.parent())
                || !correction.current(actuation.id(),correction.parent(),level.getGameTime()))
            return FrontierV3LocalGoalCorrection.consumed(actor,correction,new Result(Status.AMBIGUOUS,"stale-local-correction",Optional.empty(),Optional.empty()));
        if(FrontierV3PedestrianCourtesy.active(actor))return FrontierV3LocalGoalCorrection.consumed(actor,correction,new Result(Status.IN_PROGRESS,"owner-authorized-spatial-yield",Optional.empty(),Optional.empty()));
        return FrontierV3LocalGoalCorrection.consumed(actor,correction,pursueCaptured(level,actor,new Goal(correction.station(),correction.parent().capability(),correction.envelope()),actuation,
                movement.pace(),movement.spacing().map(value->(double)value.normalSpacing()).orElse(0.0),
                actuation.currentMovement(correction.parent())?Optional.of(correction.parent()):Optional.empty(),
                actuation.currentActivityGoal(correction.parent()) && !actuation.currentMovement(correction.parent())
                        ?Optional.of(correction.parent()):Optional.empty(),Optional.of(correction)));
    }

    static Result pursueCourtesy(ServerLevel level, Mob actor, Goal goal, FrontierV3ActorActuation actuation) {
        if (!FrontierV3PedestrianCourtesy.active(actor))
            return new Result(Status.AMBIGUOUS, "stale-courtesy-owner-checkpoint", Optional.empty(), Optional.empty());
        return pursueCaptured(level, actor, goal, actuation, Optional.empty(), 0, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), true);
    }

    static Result pursueWaiting(ServerLevel level, Mob actor,
            FrontierV3ServiceApproachNavigation.WaitingDirective waiting, FrontierV3ActorActuation actuation) {
        if (!actuation.current(actor)) return new Result(Status.AMBIGUOUS, "stale-waiting-authority", Optional.empty(), Optional.empty());
        actuation.navigation().orElseThrow().requireWaiting(waiting, actuation.id());
        if (FrontierV3PedestrianCourtesy.active(actor))
            return new Result(Status.IN_PROGRESS, "owner-authorized-spatial-yield", Optional.empty(), Optional.empty());
        return pursueCaptured(level, actor, waiting.goal(), actuation, Optional.empty(), 0, Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.of(waiting));
    }

    private static Result pursueCaptured(ServerLevel level, Mob actor, Goal goal, FrontierV3ActorActuation actuation,
                                          Optional<TravelPace> pace, double followingSpacing, Optional<MovementOrder> retainedOrder) {
        return pursueCaptured(level,actor,goal,actuation,pace,followingSpacing,retainedOrder,Optional.empty(),Optional.empty());
    }
    private static Result pursueCaptured(ServerLevel level, Mob actor, Goal goal, FrontierV3ActorActuation actuation,
                                          Optional<TravelPace> pace, double followingSpacing, Optional<MovementOrder> retainedOrder,
                                          Optional<MovementOrder> localActivityOrder, Optional<FrontierV3LocalGoalCorrection.Correction> correction) {
        return pursueCaptured(level, actor, goal, actuation, pace, followingSpacing, retainedOrder,
                localActivityOrder, correction, Optional.empty());
    }
    private static Result pursueCaptured(ServerLevel level, Mob actor, Goal goal, FrontierV3ActorActuation actuation,
                                          Optional<TravelPace> pace, double followingSpacing, Optional<MovementOrder> retainedOrder,
                                          Optional<MovementOrder> localActivityOrder, Optional<FrontierV3LocalGoalCorrection.Correction> correction,
                                          Optional<FrontierV3ServiceApproachNavigation.WaitingDirective> waiting) {
        return pursueCaptured(level, actor, goal, actuation, pace, followingSpacing, retainedOrder, localActivityOrder, correction, waiting, false);
    }
    private static Result pursueCaptured(ServerLevel level, Mob actor, Goal goal, FrontierV3ActorActuation actuation,
            Optional<TravelPace> pace, double followingSpacing, Optional<MovementOrder> retainedOrder,
            Optional<MovementOrder> localActivityOrder, Optional<FrontierV3LocalGoalCorrection.Correction> correction,
            Optional<FrontierV3ServiceApproachNavigation.WaitingDirective> waiting, boolean courtesy) {
        Objects.requireNonNull(actuation, "navigation actuation");
        if(FrontierV3ControlledMobMotion.swimming(actor))
            return new Result(Status.WAITING,"body-water-transition",Optional.empty(),Optional.empty());
        if (!actuation.current(actor))
            return new Result(Status.AMBIGUOUS, "stale-body-or-execution-authority", Optional.empty(), Optional.empty());
        if(pace.isEmpty()) {
            pace=actuation.navigation().orElseThrow().pace();
        }
        var previous = ACTUATIONS.get(actor);
        if (previous == null || !previous.id().equals(actuation.id())) {
            clearProvider(actor);
            FrontierV3ControlledMobMotion.retireLocalActuation(actor);
        }
        if(FrontierV3WorkPresentation.active(actor) && goal.legalStations().stream().noneMatch(station->FrontierV3SemanticMovement.arrived(level,actor,station)))
            FrontierV3WorkPresentation.clear(actor);
        ACTUATIONS.put(actor, actuation);
        var activityOrder = waiting.isPresent() ? Optional.<MovementOrder>empty() : localActivityOrder.isPresent() ? localActivityOrder
                : retainedOrder.isEmpty() ? goal.order().filter(actuation::currentActivityGoal) : Optional.<MovementOrder>empty();
        return pursueProvider(level, actor, goal, new CapturedPermission(actor, actuation, pace, followingSpacing,
                retainedOrder, activityOrder, correction, waiting, courtesy));
    }

    private static Result pursueProvider(ServerLevel level, Mob actor, Goal goal, ProviderPermission permission) {
        Objects.requireNonNull(level, "navigation level");
        Objects.requireNonNull(actor, "navigation actor");
        Objects.requireNonNull(goal, "navigation goal");
        if(FrontierV3ControlledMobMotion.swimming(actor))
            return new Result(Status.WAITING,"body-water-transition",Optional.empty(),Optional.empty());
        if (goal.capability() != TraversalCapability.PEDESTRIAN
                || permission.navigationProfile().filter(profile -> !profile.capabilities().contains(goal.capability())).isPresent()) {
            clearProvider(actor);
            return new Result(Status.BLOCKED, "no-registered-provider-for-" + goal.capability(),
                    Optional.of(BlockReason.UNSUPPORTED_CAPABILITY), Optional.empty());
        }
        var physical = FrontierV3RouteNavigation.pursue(level, actor, goal, permission);
        return new Result(switch (physical.status()) {
            case IN_PROGRESS -> Status.IN_PROGRESS;
            case WAITING -> Status.WAITING;
            case ARRIVED -> Status.ARRIVED;
            case BLOCKED -> Status.BLOCKED;
            case AMBIGUOUS -> Status.AMBIGUOUS;
        }, physical.reason(), physical.blockReason(), physical.arrivedStation());
    }

    static boolean advanceAtEntityBoundary(Mob actor) {
        if (actor.level() instanceof ServerLevel level) {
            FrontierV3PassageNavigation.tick(level);
            FrontierV3NativePathPreparations.advance(level); // Read-only work has no steering authority to validate here.
        }
        if (!validateRetainedActuation(actor)) return false;
        if (actor.level() instanceof ServerLevel level) FrontierV3RouteNavigation.advanceAtEntityBoundary(level, actor);
        return FrontierV3MinecraftGoalNavigation.advanceAtEntityBoundary(actor);
    }
    /** Read-only feasibility probe for owner-selected alternatives; never starts movement or awards work. */
    static boolean canReach(ServerLevel level, Mob actor, Goal goal) {
        return goal.capability() == TraversalCapability.PEDESTRIAN
                && FrontierV3MinecraftGoalNavigation.canReach(level, actor, goal.legalStations(), goal.scope());
    }
    static boolean canReachForParking(ServerLevel level, Mob actor, Goal goal, FrontierV3ActorActuation actuation) {
        return actuation.current(actor) && goal.capability() == TraversalCapability.PEDESTRIAN
                && FrontierV3MinecraftGoalNavigation.canReachForParking(level, actor, goal.legalStations(), goal.scope(),
                    actuation.navigationProfile());
    }
    /** Planning a yield may wait for another eligible pedestrian, never cross an ancestor or a solid. */
    static boolean canReachForCourtesy(ServerLevel level, Mob actor, Goal goal, FrontierV3ActorActuation actuation,
            FrontierV3PedestrianYieldRequests.Request request, List<net.minecraft.world.phys.AABB> refusedBodies) {
        if (!actuation.current(actor) || !request.current(level)
                || goal.capability() != TraversalCapability.PEDESTRIAN
                || !actuation.navigation().orElseThrow().permitsCourtesy()) return false;
        var ancestors = java.util.stream.Stream.concat(request.continuation().stream().map(link -> link.source().get().getBoundingBox()),
                refusedBodies.stream()).distinct().toList();
        var profile = actuation.navigationProfile().orElseThrow();
        for (var station : goal.legalStations()) {
            var feet = new net.minecraft.core.BlockPos(station.x(), station.y() + 1, station.z());
            if (!goal.scope().permits(station.support()) || !FrontierV3LoadedWorld.ready(level, feet)) continue;
            var path = FrontierV3PedestrianTraffic.clearancePath(level, actor, feet, goal.scope(), profile, ancestors);
            if (FrontierV3PhysicalPathPolicy.reject(level, path, goal.scope()).isEmpty()
                    && FrontierV3PathClearance.path(level, actor, path)
                    && FrontierV3PedestrianTraffic.permitsProfile(path, Optional.of(profile))) return true;
        }
        return false;
    }
    static boolean controls(Mob actor) {
        return validateRetainedActuation(actor) && FrontierV3MinecraftGoalNavigation.controls(actor);
    }
    static boolean steering(Mob actor) {
        return validateRetainedActuation(actor) && FrontierV3MinecraftGoalNavigation.steering(actor);
    }
    static void stop(Mob actor) {
        requireUnfenced(actor);
        clearProvider(actor);
    }
    static boolean stop(Mob actor, FrontierV3ActorActuation actuation) {
        if (FrontierV3PedestrianCourtesy.active(actor)) return false;
        return stopCourtesy(actor, actuation);
    }

    static boolean stopCourtesy(Mob actor, FrontierV3ActorActuation actuation) {
        Objects.requireNonNull(actuation, "stop actuation");
        if (!actuation.current(actor)) return false;
        var retained = ACTUATIONS.get(actor);
        if (retained != null && !retained.id().equals(actuation.id()) && retained.current(actor)) return false;
        ACTUATIONS.put(actor, actuation);
        clearProvider(actor);
        FrontierV3ControlledMobMotion.retireLocalActuation(actor);
        return true;
    }
    private static boolean validateRetainedActuation(Mob actor) {
        if(FrontierV3ControlledMobMotion.swimming(actor))return false;
        var retained = ACTUATIONS.get(actor);
        if (retained == null && permitsUnmodeledNavigation(actor.getPersistentData(), false)
                || retained != null && retained.current(actor)) return true;
        // Keep the fence after quiescing: an unversioned legacy refresh cannot revive this path.
        clearProvider(actor);
        FrontierV3ControlledMobMotion.retireLocalActuation(actor);
        return false;
    }
    /** Join/inspection cannot take a new activity's STOP authority; only obsolete commands quiesce. */
    static void quiesceStaleActuation(Mob actor) {
        validateRetainedActuation(Objects.requireNonNull(actor, "physical actor"));
    }
    /** Physical retirement, not a stale activity STOP or a lookup of its successor execution. */
    static boolean retireIncarnation(Mob actor, io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId body) {
        var declaration = FrontierV3ActorCarrierComposition.declaredBy(actor).orElse(null);
        if (declaration == null || !declaration.actorId().equals(body.actorId()) || declaration.epoch() != body.physicalEpoch())
            return false;
        var retained = ACTUATIONS.get(actor);
        if (retained != null && !retained.id().body().equals(body)) return false;
        clearProvider(actor);
        FrontierV3NativePathPreparations.forget(actor);
        FrontierV3ControlledMobMotion.retireLocalActuation(actor);
        ACTUATIONS.remove(actor);
        return true;
    }
    private static void requireUnfenced(Mob actor) {
        if (!permitsUnmodeledNavigation(actor.getPersistentData(), ACTUATIONS.containsKey(actor)))
            throw new IllegalArgumentException("actor navigation requires its captured actuation authority");
    }
    static boolean permitsUnmodeledNavigation(net.minecraft.nbt.CompoundTag metadata, boolean captured) {
        return !captured && !FrontierV3ActorCarrierComposition.hasDeclarationMetadata(metadata);
    }
    private static void clearProvider(Mob actor) {
        FrontierV3RouteNavigation.stop(actor);
        FrontierV3MinecraftGoalNavigation.stop(actor);
    }
}
