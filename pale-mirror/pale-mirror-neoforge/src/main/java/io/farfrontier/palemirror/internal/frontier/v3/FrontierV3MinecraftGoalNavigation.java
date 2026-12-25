package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.LocalNavigationEnvelope;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.List;
import java.util.WeakHashMap;

/**
 * HOT pedestrian path provider for one already-selected semantic goal.
 *
 * <p>Minecraft finds and drives the short physical path. The canonical job chooses the target,
 * and only the scene's independent support/clearance observation may advance it. NoAI remains
 * enabled: an owned-body mixin permits ordinary {@code LivingEntity.travel} while cancelling
 * {@code Mob.serverAiStep}; we tick only Minecraft navigation/move/jump controls at the owned
 * entity boundary, never Villager Brain, goal selector or target selector.</p>
 */
final class FrontierV3MinecraftGoalNavigation {
    enum Status { IN_PROGRESS, WAITING, ARRIVED, BLOCKED, AMBIGUOUS }
    record Result(Status status, String reason, Optional<FrontierV3GoalNavigation.BlockReason> blockReason,
                  Optional<SurfaceAnchor> arrivedStation, List<SurfaceAnchor> transitHint) {
        Result {
            Objects.requireNonNull(status);
            Objects.requireNonNull(reason);
            Objects.requireNonNull(blockReason);
            Objects.requireNonNull(arrivedStation);
            transitHint = List.copyOf(transitHint);
            if ((status == Status.BLOCKED) != blockReason.isPresent()
                    || (status == Status.ARRIVED) != arrivedStation.isPresent())
                throw new IllegalArgumentException("physical goal result requires exact block or arrival evidence");
        }
        Result(Status status, String reason, Optional<FrontierV3GoalNavigation.BlockReason> blockReason,
                Optional<SurfaceAnchor> arrivedStation) { this(status, reason, blockReason, arrivedStation, List.of()); }
        Result(Status status, String reason) { this(status, reason, Optional.empty(), Optional.empty()); }
        Result(Status status, String reason, Optional<FrontierV3GoalNavigation.BlockReason> blockReason) {
            this(status, reason, blockReason, Optional.empty());
        }
    }

    private static final int RETRY_TICKS = 20;
    static int retryIntervalTicks() { return RETRY_TICKS; }
    private static final int STALLED_TICKS = 80;
    private static final double SPEED = 0.70D;
    private static final double MAX_PACED_SPEED = 1.0D; // Safety bound for an exact owner-issued distance pace, not the ambient walking default.
    private static final Map<Mob, Control> ACTIVE = new WeakHashMap<>();
    private static final Map<Mob, Failure> FAILURES = new WeakHashMap<>();
    private static final Map<Mob, CrossingWait> CROSSINGS = new WeakHashMap<>();
    private static final Map<Mob, Preparation> PREPARATIONS = new WeakHashMap<>();
    private record CrossingWait(Path path, long since) { }
    private static final class Preparation {
        final Demand demand; final Vec3 origin; final boolean brake;
        FrontierV3GoalNavigation.ProviderPermission permission;
        long refreshedAt;
        int stationIndex;
        SurfaceAnchor target; Path path;
        boolean unloaded;
        String rejection = "";
        FrontierV3NativePathFrontier.Approach frontier;
        FrontierV3GoalNavigation.BlockReason reason = FrontierV3GoalNavigation.BlockReason.PATH_UNAVAILABLE;
        FrontierV3PedestrianTraffic.Query traffic;
        Preparation(Demand demand, Mob actor, FrontierV3GoalNavigation.ProviderPermission permission, boolean brake) {
            this.demand = demand; origin = actor.position(); this.permission = permission; this.brake = brake;
            refreshedAt = actor.level().getGameTime();
        }
    }

    private FrontierV3MinecraftGoalNavigation() { }

    static Result pursue(ServerLevel level, Mob actor, List<SurfaceAnchor> legalStations,
                         FrontierV3NavigationScope scope, Optional<MovementOrder> order,
                         FrontierV3GoalNavigation.ProviderPermission permission, boolean brakeOnArrival) {
        Objects.requireNonNull(permission, "physical provider permission");
        if (!permission.current(actor)) return new Result(Status.AMBIGUOUS, "stale-provider-authority");
        Objects.requireNonNull(level); Objects.requireNonNull(actor);
        legalStations = List.copyOf(Objects.requireNonNull(legalStations));
        Objects.requireNonNull(scope);
        Objects.requireNonNull(order);
        if (legalStations.isEmpty()) throw new IllegalArgumentException("physical goal has no legal station");
        if (actor.level() != level || actor.isRemoved() || !actor.isAlive())
            return new Result(Status.AMBIGUOUS, "body-unavailable");
        var preparation = PREPARATIONS.get(actor);
        if (preparation != null && (!preparation.demand.matches(legalStations, scope, order)
                || !BlockPos.containing(preparation.origin).equals(actor.blockPosition()) || preparation.brake != brakeOnArrival)) {
            PREPARATIONS.remove(actor); FrontierV3NativePathPreparations.forget(actor, FrontierV3NativePathPreparations.Purpose.MOVEMENT); preparation = null;
        }
        List<SurfaceAnchor> observedStations = legalStations.stream()
                .filter(station -> FrontierV3SemanticMovement.arrived(level, actor, station)).toList();
        if (observedStations.size() > 1) {
            stop(actor);
            return new Result(Status.AMBIGUOUS, "multiple-legal-stations-observed");
        }
        if (observedStations.size() == 1) {
            boolean retainedLeg = preparation != null || ACTIVE.containsKey(actor);
            finishStation(actor, brakeOnArrival);
            if (brakeOnArrival && retainedLeg) permission.stationReached(actor);
            return new Result(Status.ARRIVED, "physical-goal-observed", Optional.empty(),
                    Optional.of(observedStations.getFirst()));
        }
        BlockPosition support = new BlockPosition(actor.getOnPos().getX(), actor.getOnPos().getY(), actor.getOnPos().getZ());
        if (!scope.permits(support)
                || legalStations.stream().anyMatch(station -> !scope.permits(station.support()))) {
            stop(actor);
            return new Result(Status.BLOCKED, "outside-task-scope",
                    Optional.of(FrontierV3GoalNavigation.BlockReason.OFF_CONTRACT));
        }
        Control current = ACTIVE.get(actor);
        Failure failed = FAILURES.get(actor);
        if (failed != null && (!failed.legalStations().equals(legalStations) || !failed.scope().equals(scope)
                || !failed.order().equals(order))) stop(actor);
        if (current != null && current.legalStations().equals(legalStations) && current.scope().equals(scope)
                && current.order().equals(order)) {
            Path activePath = actor.getNavigation().getPath();
            var rejected = activePath != null && !actor.getNavigation().isDone()
                    ? FrontierV3PhysicalPathInspection.inspect(level, actor, activePath, scope) : Optional.<FrontierV3PhysicalPathPolicy.Rejection>empty();
            if (rejected.isPresent()) {
                stop(actor);
                return new Result(Status.BLOCKED, "minecraft-path-invalid:" + rejected.orElseThrow().detail(),
                        Optional.of(rejected.orElseThrow().reason()));
            }
            Control observed = current.observed(actor, activePath, actor.position(), level.getGameTime());
            if (observed.lastProgressAt() > current.lastProgressAt()) FAILURES.remove(actor);
            current = observed;
            // Vanilla's ordinary graph ignores living bodies. Replan around a current
            // occupant before the no-motion deadline, without changing the semantic goal.
            var near = FrontierV3PedestrianTraffic.nearby(level, actor, activePath, permission.followingSpacing());
            boolean crossing = activePath != null && near.blocked() && near.crossing()
                    && waitForCrossing(actor, activePath, level.getGameTime());
            if (!near.blocked()) CROSSINGS.remove(actor);
            if (activePath != null && !actor.getNavigation().isDone() && near.blocked() && !crossing) {
                stopPath(actor);
                activePath = null;
            }
            double following = crossing ? 0 : FrontierV3PedestrianTraffic.followingPace(level, actor, activePath, permission.followingSpacing());
            current = current.following(following == 0, level.getGameTime());
            long baseProgressBudget = permission.pace().map(pace -> Math.max((long) STALLED_TICKS,
                    (long) Math.ceil(0.5 / pace.blocksPerTick())))
                    .orElse((long) STALLED_TICKS);
            long progressBudget = (long) Math.ceil(baseProgressBudget / (following == 0 ? 1 : following));
            // A deliberate headway stop is not a failed path. Exclude its duration,
            // including after the peer moves on, without fabricating body progress.
            if (following > 0 && level.getGameTime() - current.lastProgressAt()
                    - current.followingWait().duration(level.getGameTime()) >= progressBudget) {
                stopPath(actor);
                var alignment = FrontierV3NativeStationAlignment.rejection(level, actor, current.target(), current.progressPath(), current.scope(), current.permission().navigationProfile());
                return new Result(Status.BLOCKED, "minecraft-path-stalled;alignment=" + alignment.map(Enum::name).orElse("CLEAR"),
                        Optional.of(FrontierV3GoalNavigation.BlockReason.PATH_STALLED));
            }
            if (settleObservedStation(level, actor, current)) {
                // Native graph nodes offset their wanted point for wide bodies.
                // Finish the accepted last node at the semantic station centre
                // under an observed collision/support sweep. Exact arrival remains
                // a separate physical observation; retain the same permission/control.
                actor.getNavigation().stop();
                ACTIVE.put(actor, current.beginSettling(actor.position()).refreshed(level.getGameTime(), permission));
                return new Result(Status.IN_PROGRESS, "minecraft-final-station-settling");
            }
            if (activePath != null && !actor.getNavigation().isDone()) {
                ACTIVE.put(actor, current.refreshed(level.getGameTime(), permission));
                return new Result(Status.IN_PROGRESS, "minecraft-path-active");
            }
            stopPath(actor);
        } else if (current != null) {
            stopPath(actor);
        }
        failed = FAILURES.get(actor);
        if (failed != null) {
            // A validated fresh request may retain the same leg/deadline, but must
            // explicitly replace its old presentation witness, never look it up later.
            failed = failed.withPermission(permission);
            FAILURES.put(actor, failed);
        }
        if (failed != null && !failed.transitHint().isEmpty() && !failed.origin().equals(actor.blockPosition())) {
            FAILURES.remove(actor); failed = null; // Actual displacement invalidates advice prepared at the old departure.
        }
        FrontierV3BodyObservation.refreshGroundContact(level, actor);
        if (failed != null && failed.groundedAtAttempt() == actor.onGround()
                && failed.goalOccupants().equals(FrontierV3PedestrianTraffic.goalOccupants(level, actor, legalStations))
                && (!failed.transitHint().isEmpty() || level.getGameTime() - failed.lastAttemptAt() < RETRY_TICKS))
            return failureResult(failed);
        // The old custom actuator must not race the Minecraft path. This removes only an
        // ephemeral physical directive; it does not change the canonical work or route.
        if (!FAILURES.containsKey(actor)) FrontierV3ControlledMobMotion.retireLocalActuation(actor);
        actor.setNoAi(true);
        actor.setNoGravity(false);
        FrontierV3BodyObservation.refreshGroundContact(level, actor);
        if (preparation == null) preparation = new Preparation(new Demand(legalStations, scope, order), actor, permission, brakeOnArrival);
        preparation.permission = permission; preparation.refreshedAt = level.getGameTime();
        SurfaceAnchor target = preparation.target;
        Path path = preparation.path;
        boolean unloaded = preparation.unloaded;
        String rejection = preparation.rejection;
        var frontier = preparation.frontier;
        FrontierV3GoalNavigation.BlockReason rejectionReason = preparation.reason;
        FrontierV3PedestrianTraffic.Query traffic = preparation.traffic;
        // A service region is one semantic goal. Minecraft may choose whichever declared
        // support has a reachable, envelope-contained pedestrian path; this does not select
        // another work item or change the canonical task.
        for (int stationIndex = preparation.stationIndex; stationIndex < legalStations.size(); stationIndex++) {
            SurfaceAnchor station = legalStations.get(stationIndex);
            BlockPos feet = new BlockPos(station.x(), station.y() + 1, station.z());
            if (!FrontierV3LoadedWorld.ready(level, feet)) { unloaded = true; continue; }
            FrontierV3PedestrianTraffic.Query query;
            try { query = permission.nativePreparationMode() == FrontierV3GoalNavigation.NativePreparationMode.COOPERATIVE
                    ? FrontierV3PedestrianTraffic.progressQuery(level, actor, feet, scope, permission.navigationProfile(), permission.traversalPolicy())
                    : FrontierV3PedestrianTraffic.query(level, actor, feet, scope, permission.navigationProfile(), permission.traversalPolicy()); }
            catch (FrontierV3ClearanceProbe.Pending pending) {
                preparation.stationIndex = stationIndex; preparation.target = target; preparation.path = path;
                preparation.unloaded = unloaded; preparation.rejection = rejection; preparation.frontier = frontier;
                preparation.reason = rejectionReason; preparation.traffic = traffic;
                PREPARATIONS.put(actor, preparation);
                if (pending instanceof FrontierV3PedestrianTraffic.DetourPending blocked)
                    FrontierV3PedestrianYieldRequests.request(level, actor, permission, blocked.obstruction(), preparation.demand);
                return new Result(Status.WAITING, pending.getMessage());
            }
            Path candidate = query.path();
            var refused = FrontierV3PhysicalPathPolicy.reject(level, candidate, scope);
            if (refused.isPresent() || !query.clearanceVerified()) {
                var approach = frontier == null ? FrontierV3NativePathFrontier.hint(level, actor,
                        query.advisoryPath(), feet, scope, permission.navigationProfile()) : null;
                if (approach != null && approach.path().isPresent()) frontier = approach;
                if (traffic == null && query.trafficBlocked(level, scope)) traffic = query;
                if (rejection.isEmpty()) {
                    rejection = FrontierV3PathExplanation.rejected(level, station, candidate, scope)
                            + ";frontier=" + (approach == null ? "PREVIOUS_VERIFIED" : approach.disposition());
                    rejectionReason = query.budgetExhausted()
                            ? FrontierV3GoalNavigation.BlockReason.SEARCH_BUDGET_EXHAUSTED
                            : refused.map(FrontierV3PhysicalPathPolicy.Rejection::reason).orElse(FrontierV3GoalNavigation.BlockReason.PATH_UNAVAILABLE);
                }
                continue;
            }
            if (path == null || pathCost(candidate, permission.traversalPolicy()) < pathCost(path, permission.traversalPolicy())) {
                path = candidate;
                target = station;
            }
            // Transit candidates are ordered farthest first by the route owner.
            // Exact work goals retain their ordinary shortest reachable selection.
            if (!brakeOnArrival) break;
        }
        PREPARATIONS.remove(actor);
        if (path == null) {
            if (traffic != null) {
                FrontierV3PedestrianYieldRequests.request(level, actor, permission, traffic,
                        new Demand(legalStations, scope, order));
                return retry(level, actor, legalStations, scope, order, permission, level.getGameTime(),
                        "traffic-blocked[" + FrontierV3PedestrianYieldRequests.explanation(level, traffic) + "]",
                        FrontierV3GoalNavigation.BlockReason.TRAFFIC_BLOCKED);
            }
            FrontierV3PedestrianYieldRequests.clear(actor);
            retry(level, actor, legalStations, scope, order, permission, level.getGameTime(),
                    unloaded ? "target-chunk-unloaded" : "minecraft-path-unavailable[" + rejection + "]",
                    unloaded ? FrontierV3GoalNavigation.BlockReason.TARGET_CHUNK_UNLOADED : rejectionReason);
            var ready = FAILURES.get(actor).withFrontier(Optional.ofNullable(frontier));
            FAILURES.put(actor, ready);
            return failureResult(ready);
        }
        return admitPath(level, actor, legalStations, target, scope, order, permission, path, current, brakeOnArrival);
    }

    private static Result admitPath(ServerLevel level, Mob actor, List<SurfaceAnchor> legalStations, SurfaceAnchor target,
            FrontierV3NavigationScope scope, Optional<MovementOrder> order, FrontierV3GoalNavigation.ProviderPermission permission,
            Path path, Control current, boolean brakeOnArrival) {
        if (!permission.current(actor)) return new Result(Status.AMBIGUOUS, "stale-provider-authority");
        // A prior candidate can have waited while another station was prepared. It is
        // advice until its complete current native proof passes again at admission.
        if (FrontierV3PhysicalPathPolicy.reject(level, path, scope).isPresent()
                || !FrontierV3PathClearance.path(level, actor, path)
                || !FrontierV3PedestrianTraffic.permitsProfile(path, permission.navigationProfile()))
            return retry(level, actor, legalStations, scope, order, permission, level.getGameTime(),
                    "prepared-native-path-changed", FrontierV3GoalNavigation.BlockReason.PATH_UNAVAILABLE);
        FrontierV3PedestrianYieldRequests.clear(actor);
        if (!actor.getNavigation().moveTo(path, speed(actor, permission)))
            return retry(level, actor, legalStations, scope, order, permission, level.getGameTime(),
                    "minecraft-path-refused", FrontierV3GoalNavigation.BlockReason.PATH_UNAVAILABLE);
        // Finding another path is not progress. Keep the same no-motion deadline
        // across path recomputations; only a real body displacement can reset it.
        Control retained = current != null && current.legalStations().equals(legalStations)
                && current.scope().equals(scope) && current.order().equals(order)
                ? current : null;
        ACTIVE.put(actor, retained == null
                ? new Control(legalStations, target, scope, FrontierV3PhysicalPathPolicy.corridor(path, target), order, permission,
                    level.getGameTime(), level.getGameTime(), actor.position(), path, remainingDistance(path, actor.position()), FollowingWait.empty(), false, brakeOnArrival)
                : new Control(legalStations, target, scope, FrontierV3PhysicalPathPolicy.corridor(path, target), order, permission,
                    level.getGameTime(), retained.lastProgressAt(),
                        actor.position(), path, remainingDistance(path, actor.position()), retained.followingWait(), false, brakeOnArrival));
        return new Result(Status.IN_PROGRESS, "minecraft-path-started");
    }

    private static int pathCost(Path path, io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianTraversalPolicy policy) {
        int cost = 0;
        for (int i=1; i<path.getNodeCount(); i++) {
            var node = path.getNode(i);
            cost += 1 + policy.penalty(new io.farfrontier.palemirror.frontier.v3.model.BlockPosition(node.x, node.y-1, node.z));
        }
        return cost;
    }

    /** A local hint is a pass-through point, never a work-arrival receipt. The next
     * accepted path starts from the actual body and still checks terrain and scope. */
    static Optional<SurfaceAnchor> transitHandoff(Mob actor, Demand demand, List<SurfaceAnchor> terminalStations) {
        var control = ACTIVE.get(actor);
        if (control == null || control.brakeOnArrival() || !control.permission().current(actor)
                || !demand.matches(control.legalStations(), control.scope(), control.order())
                || terminalStations.contains(control.target())) return Optional.empty();
        Path path = actor.getNavigation().getPath();
        if (path == null || path != control.progressPath() || !path.canReach()
                || path.getNextNodeIndex() < path.getNodeCount() - 2
                || FrontierV3BodyObservation.capture(actor).support().isEmpty()) return Optional.empty();
        Vec3 endpoint = path.getEntityPosAtNode(actor, path.getNodeCount() - 1);
        double lead = Math.max(1.0, actor.getBbWidth());
        if (actor.position().distanceToSqr(endpoint) > lead * lead) return Optional.empty();
        finishStation(actor, false); // Retire the old directive even if preparation of its successor must wait.
        return Optional.of(control.target());
    }

    /** Called before the ordinary entity tick; NoAI prevents a second vanilla goal owner. */
    static boolean advanceAtEntityBoundary(Mob actor) {
        if (actor.level() instanceof ServerLevel level) FrontierV3NativePathPreparations.advance(level);
        var preparation = PREPARATIONS.get(actor);
        if (preparation != null) {
            if (!preparation.permission.current(actor) || !(actor.level() instanceof ServerLevel level)
                    || actor.isRemoved() || !actor.isAlive()
                    || preparation.permission.requiresPeriodicRefresh() && level.getGameTime() - preparation.refreshedAt > RETRY_TICKS) {
                stop(actor); return false;
            }
            long refreshedAt = preparation.refreshedAt;
            pursue(level, actor, preparation.demand.stations(), preparation.demand.scope(), preparation.demand.order(),
                    preparation.permission, preparation.brake);
            var retained = PREPARATIONS.get(actor);
            if (retained != null) retained.refreshedAt = refreshedAt; // Only an owner refresh renews a periodic permission.
        }
        Control control = ACTIVE.get(actor);
        if (control == null) {
            if (PREPARATIONS.containsKey(actor)) return true;
            var failure = FAILURES.get(actor);
            if (failure == null) return false;
            if (!failure.permission().current(actor)) { stop(actor); return false; }
            // Waiting for a retry retains no steering command. The registered body still
            // receives passive native travel, including external impulses and landing.
            return true;
        }
        if (!control.permission().current(actor)) { stop(actor); return false; }
        if (!(actor.level() instanceof ServerLevel level) || actor.isRemoved() || !actor.isAlive()
                || control.permission().requiresPeriodicRefresh() && level.getGameTime() - control.refreshedAt() > RETRY_TICKS) {
            stop(actor);
            return true;
        }
        // Physical centering can complete without a new integer body position.
        // Retire the terminal leg before notifying its still-current activity.
        if (FrontierV3SemanticMovement.arrived(level, actor, control.target())) {
            if (control.brakeOnArrival()) {
                finishStation(actor, true);
                control.permission().stationReached(actor);
            } else actor.getNavigation().stop(); // The next local leg keeps this provider.
            return true;
        }
        if (actor.getNavigation().isDone() || actor.getNavigation().getPath() == null) {
            // Native node tolerance is looser than station arrival. Keep the physical bridge
            // alive through final landing and centering, under the same exact permission.
            // Replanning a one-node path alone never gives MoveControl a final wanted point.
            settleObservedStation(level, actor, control);
            actor.getMoveControl().tick();
            actor.getJumpControl().tick();
            return true;
        }
        Path path = actor.getNavigation().getPath();
        if (!FrontierV3PedestrianTraffic.permitsProfile(path, control.permission().navigationProfile())) {
            stopPath(actor); return true;
        }
        if (!FrontierV3PassageNavigation.approach(level, actor, path, control.scope(), control.permission())) {
            actor.setXxa(0); actor.setZza(0); actor.setJumping(false);
            return true;
        }
        if (FrontierV3PhysicalPathInspection.inspect(level, actor, path, control.scope()).isPresent()) {
            stopPath(actor);
            return true;
        }
        // Vanilla may replace its path. Validate the new candidate before updating local latitude.
        if (path != control.progressPath()) {
            control = control.observed(actor, path, actor.position(), level.getGameTime())
                    .withCorridor(FrontierV3PhysicalPathPolicy.corridor(path, control.target()));
            ACTIVE.put(actor, control);
        }
        actor.setNoAi(true);
        // The owned isEffectiveAi bridge enables LivingEntity.travel below, which
        // supplies its own gravity/collision. Applying the old NoAI gravity bridge
        // here as well would double-integrate each HOT pedestrian turn.
        FrontierV3BodyObservation.refreshGroundContact(level, actor);
        actor.getNavigation().setSpeedModifier(speed(actor, control.permission()));
        int previousNode = path.getNextNodeIndex();
        actor.getNavigation().tick();
        // Vanilla waypoint tolerance/corner cutting may skip the safe exit from a low-roof
        // pocket and aim directly at an impossible riser. Preserve the accepted native path;
        // undo only that unsafe skip before MoveControl/JumpControl can actuate it.
        if (actor.getNavigation().getPath() == path && !path.isDone()
                && path.getNextNodeIndex() > previousNode
                && !FrontierV3PathClearance.move(level, actor, actor.position(),
                        FrontierV3PathClearance.point(level, actor, path.getNextNodePos()))) {
            path.setNextNodeIndex(previousNode);
            var point = FrontierV3PathClearance.point(level, actor, path.getNextNodePos());
            if (!FrontierV3PathClearance.move(level, actor, actor.position(), point)) { stopPath(actor); return true; }
            actor.getMoveControl().setWantedPosition(point.x, point.y, point.z, speed(actor, control.permission()));
        }
        if (actor.getNavigation().isDone()) settleObservedStation(level, actor, control);
        actor.getMoveControl().tick();
        actor.getJumpControl().tick();
        return true;
    }

    /** Native endpoint centering under the retained path, never another route/arrival writer. */
    private static boolean settleObservedStation(ServerLevel level, Mob actor, Control control) {
        if (FrontierV3SemanticMovement.arrived(level, actor, control.target())
                || !FrontierV3NativeStationAlignment.safe(level, actor, control.target(), control.progressPath(), control.scope(), control.permission().navigationProfile())) return false;
        Vec3 point = FrontierV3SemanticMovement.point(level, control.target(), actor.getBbWidth());
        actor.getMoveControl().setWantedPosition(point.x, point.y, point.z, speed(actor, control.permission()));
        return true;
    }

    static boolean controls(Mob actor) {
        var control = ACTIVE.get(actor);
        var preparation = PREPARATIONS.get(actor);
        return control != null && control.permission().current(actor)
                || preparation != null && preparation.permission.current(actor);
    }

    /** A pending computation owns its lifecycle, but supplies no walking command. */
    static boolean steering(Mob actor) {
        var control = ACTIVE.get(actor);
        return control != null && control.permission().current(actor);
    }

    /** A current unfinished physical leg, not velocity imparted by another body. */
    static boolean travelling(Mob actor) {
        var control = ACTIVE.get(actor);
        return control != null && actor.isAlive() && !actor.isRemoved()
                && actor.level() instanceof ServerLevel level && control.permission().current(actor)
                && (!control.permission().requiresPeriodicRefresh() || level.getGameTime() - control.refreshedAt() <= RETRY_TICKS)
                && !FrontierV3SemanticMovement.arrived(level, actor, control.target());
    }

    /** Exact currently requested native leg, including failed legs awaiting a traffic retry. */
    record Demand(List<SurfaceAnchor> stations, FrontierV3NavigationScope scope, Optional<MovementOrder> order) {
        Demand {
            stations = List.copyOf(stations); Objects.requireNonNull(scope); Objects.requireNonNull(order);
            if (stations.isEmpty()) throw new IllegalArgumentException("navigation demand has no station");
        }
        boolean matches(List<SurfaceAnchor> currentStations, FrontierV3NavigationScope currentScope, Optional<MovementOrder> currentOrder) {
            return stations.equals(currentStations) && scope.equals(currentScope) && order.equals(currentOrder);
        }
        /** A canonical destination survives replacement of its bounded native leg.
         * Unversioned native requests still require their exact stations. */
        boolean sameCommand(List<SurfaceAnchor> currentStations, FrontierV3NavigationScope currentScope, Optional<MovementOrder> currentOrder) {
            return order.isPresent() ? scope.equals(currentScope) && order.equals(currentOrder)
                    : matches(currentStations, currentScope, currentOrder);
        }
    }

    static boolean hasDemand(Mob actor, Demand demand) {
        var preparation = PREPARATIONS.get(actor);
        if (preparation != null) return preparation.permission.current(actor)
                && demand.equals(preparation.demand);
        var control = ACTIVE.get(actor);
        if (control != null) return control.permission().current(actor)
                && demand.matches(control.legalStations(), control.scope(), control.order());
        var failure = FAILURES.get(actor);
        return failure != null && failure.permission().current(actor)
                && demand.matches(failure.legalStations(), failure.scope(), failure.order());
    }

    static boolean hasCommand(Mob actor, Demand demand) {
        return hasDemand(actor, demand) || FrontierV3RouteNavigation.hasCommand(actor, demand);
    }

    /** Passive explanation of a lost courtesy command, before retiring the hold. */
    static String demandDifference(Mob actor, Demand expected) {
        var preparation = PREPARATIONS.get(actor); var control = ACTIVE.get(actor); var failure = FAILURES.get(actor);
        Demand current = preparation != null ? preparation.demand : control != null
                ? new Demand(control.legalStations(), control.scope(), control.order()) : failure != null
                ? new Demand(failure.legalStations(), failure.scope(), failure.order()) : null;
        return (preparation != null ? "PREPARATION" : control != null ? "CONTROL" : failure != null ? "FAILURE" : "ABSENT")
                + ";stations=" + (current != null && expected.stations().equals(current.stations()))
                + ";scope=" + (current != null && expected.scope().equals(current.scope()))
                + ";order=" + (current != null && expected.order().equals(current.order()))
                + ";journey=" + FrontierV3RouteNavigation.demandDifference(actor, expected);
    }

    static Path acceptedPath(Mob actor, Demand demand) {
        var control = ACTIVE.get(actor);
        if (control == null || !control.permission().current(actor)
                || !demand.sameCommand(control.legalStations(), control.scope(), control.order())) return null;
        Path path = actor.getNavigation().getPath();
        return path == control.progressPath() ? path : null;
    }

    /** Read-only selected endpoint, scoped to the exact live native demand. */
    static Optional<SurfaceAnchor> selectedTarget(Mob actor, Demand demand) {
        var control = ACTIVE.get(actor);
        return control != null && control.permission().current(actor)
                && demand.matches(control.legalStations(), control.scope(), control.order())
                ? Optional.of(control.target()) : Optional.empty();
    }

    record Observation(String status, String reason, List<SurfaceAnchor> targets,
                       List<io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId> blockers) {
        static Observation idle() { return new Observation("IDLE", "", List.of(), List.of()); }
    }

    static Observation observation(Mob actor) {
        var courtesy = FrontierV3PedestrianCourtesy.observation(actor);
        if (courtesy.isEmpty()) return providerObservation(actor);
        var visible = courtesy.orElseThrow();
        var provider = providerObservation(actor);
        return new Observation(visible.status(), visible.reason() + ";provider=" + provider.status() + ";" + provider.reason(),
                visible.targets(), provider.blockers());
    }

    private static Observation providerObservation(Mob actor) {
        var pendingRoute = FrontierV3RouteNavigation.waitingObservation(actor);
        if (pendingRoute.isPresent()) return pendingRoute.orElseThrow();
        var preparation = PREPARATIONS.get(actor);
        if (preparation != null && preparation.permission.current(actor))
            return new Observation("PLANNING", "native-path-planning;station=" + preparation.stationIndex+";"+FrontierV3NativePathPreparations.describe(actor),
                    preparation.demand.stations(), List.of());
        var control = ACTIVE.get(actor);
        var crossing = CROSSINGS.get(actor);
        if (control != null && control.permission().current(actor) && crossing != null
                && crossing.path() == actor.getNavigation().getPath()
                && actor.level().getGameTime() - crossing.since() < RETRY_TICKS
                && FrontierV3PedestrianTraffic.nearby((ServerLevel) actor.level(), actor, crossing.path()).crossing())
            return new Observation("WAITING_FOR_CROSSING", "bounded-native-crossing-wait", control.legalStations(), List.of());
        if (control != null && control.permission().current(actor)) {
            String alignment = "";
            if (actor.level() instanceof ServerLevel level && FrontierV3LoadedWorld.ready(level, new BlockPos(control.target().x(), control.target().y(), control.target().z()))) {
                var requestedPoint = FrontierV3SemanticMovement.point(level, control.target(), actor.getBbWidth());
                if (actor.position().distanceToSqr(requestedPoint) <= 9.0D)
                    alignment = ";endpoint-alignment=" + FrontierV3NativeStationAlignment.rejection(level, actor, control.target(),
                            control.progressPath(), control.scope(), control.permission().navigationProfile()).map(Enum::name).orElse("CLEAR")
                            + ";semanticEnd=" + requestedPoint;
            }
            var path = actor.getNavigation().getPath();
            String progress = ";native-done=" + actor.getNavigation().isDone() + ";no-progress-ticks="
                    + (actor.level().getGameTime() - control.lastProgressAt()) + ";following-wait="
                    + control.followingWait().duration(actor.level().getGameTime());
            if (path != null) {
                progress += ";node=" + path.getNextNodeIndex() + "/" + path.getNodeCount()
                        + ";nativeEnd=" + path.getEntityPosAtNode(actor, path.getNodeCount() - 1)
                        + ";selectedSupport=" + control.target()
                        + FrontierV3RouteNavigation.describeLeg(actor);
                if (!path.isDone()) {
                    var next = path.getNextNodePos();
                    progress += ";next=" + next.getX() + "," + next.getY() + "," + next.getZ();
                    if (actor.level() instanceof ServerLevel currentLevel && FrontierV3LoadedWorld.ready(currentLevel, next))
                        progress += ";next-block=" + currentLevel.getBlockState(next);
                }
            }
            return new Observation("MOVING", control.permission().pace().map(pace -> "pace-blocks-per-tick="
                    + pace.blocksPerTick() + ";native-speed-modifier=" + speed(actor, control.permission())).orElse("") + alignment + progress,
                    control.legalStations(), List.of());
        }
        var failure = FAILURES.get(actor);
        return failure != null && failure.permission().current(actor)
                ? new Observation(failure.blockReason().name(), failure.reason() + ";ready-prefix-size=" + failure.transitHint().size(), failure.legalStations(),
                    FrontierV3PedestrianYieldRequests.observedBlockers(actor)) : Observation.idle();
    }

    static boolean canReach(ServerLevel level, Mob actor, List<SurfaceAnchor> stations, FrontierV3NavigationScope scope) {
        return canReach(level, actor, stations, scope, java.util.Optional.empty(), false);
    }
    static boolean canReachForParking(ServerLevel level, Mob actor, List<SurfaceAnchor> stations, FrontierV3NavigationScope scope,
            java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile> profile) {
        return canReach(level, actor, stations, scope, profile, true);
    }
    private static boolean canReach(ServerLevel level, Mob actor, List<SurfaceAnchor> stations, FrontierV3NavigationScope scope,
            java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile> profile, boolean cooperative) {
        if (actor.level() != level || !actor.isAlive() || actor.isRemoved()) return false;
        for (SurfaceAnchor station : stations) {
            BlockPos feet = new BlockPos(station.x(), station.y() + 1, station.z());
            if (!scope.permits(station.support()) || !FrontierV3LoadedWorld.ready(level, feet)) continue;
            var path = (cooperative ? FrontierV3PedestrianTraffic.progressProbe(level, actor, feet, scope, profile,
                    io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianTraversalPolicy.ORDINARY,
                    FrontierV3NativePathPreparations.Purpose.SERVICE_PARKING_PROBE)
                    : FrontierV3PedestrianTraffic.query(level, actor, feet, scope, profile)).path();
            if (FrontierV3PhysicalPathPolicy.reject(level, path, scope).isEmpty()
                    && FrontierV3PathClearance.path(level, actor, path)
                    && FrontierV3PedestrianTraffic.permitsProfile(path, profile)) return true;
        }
        return false;
    }

    static void stop(Mob actor) {
        if (actor == null) return;
        FrontierV3PedestrianYieldRequests.clear(actor);
        stopPath(actor);
        FAILURES.remove(actor);
        actor.getJumpControl().tick();
        actor.setJumping(false);
        actor.stopInPlace();
    }

    private static void stopPath(Mob actor) {
        PREPARATIONS.remove(actor);
        ACTIVE.remove(actor);
        CROSSINGS.remove(actor);
        FrontierV3PedestrianTraffic.forget(actor);
        FrontierV3PhysicalPathInspection.forget(actor);
        actor.getNavigation().stop();
        FrontierV3MobMotionLifecycle.retireSteering(actor);
    }

    private static void finishStation(Mob actor, boolean brake) {
        if (brake) {
            stop(actor);
            actor.setDeltaMovement(Vec3.ZERO);
        } else {
            // Replacing a completed advisory leg must not zero momentum or stop
            // the body. The same turn installs its successor under the same owner.
            stopPath(actor);
            FAILURES.remove(actor);
        }
    }

    private static double speed(Mob actor, FrontierV3GoalNavigation.ProviderPermission permission) {
        var crossing = CROSSINGS.get(actor);
        if (crossing != null && crossing.path() == actor.getNavigation().getPath()
                && actor.level().getGameTime() - crossing.since() < RETRY_TICKS
                && FrontierV3PedestrianTraffic.nearby((ServerLevel) actor.level(), actor, crossing.path()).crossing()) return 0;
        double following = FrontierV3PedestrianTraffic.followingPace((ServerLevel) actor.level(), actor, actor.getNavigation().getPath(), permission.followingSpacing());
        if (following == 0) return 0;
        return permission.pace().map(pace -> {
            var support = actor.getBlockPosBelowThatAffectsMyMovement();
            double friction = actor.level().getBlockState(support).getFriction(actor.level(), support, actor);
            return FrontierV3NavigationPace.speedModifier(new io.farfrontier.palemirror.frontier.v3.model.navigation.TravelPace(pace.blocksPerTick() * following),
                    actor.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED), friction, MAX_PACED_SPEED);
        }).orElse(SPEED * Math.sqrt(following));
    }

    private static Result retry(ServerLevel level, Mob actor, List<SurfaceAnchor> legalStations, FrontierV3NavigationScope scope,
                                Optional<MovementOrder> order, FrontierV3GoalNavigation.ProviderPermission permission, long tick,
                                String reason, FrontierV3GoalNavigation.BlockReason blockReason) {
        Failure previous = FAILURES.get(actor);
        Failure next = previous == null || !previous.legalStations().equals(legalStations) || !previous.scope().equals(scope)
                || !previous.order().equals(order)
                ? new Failure(legalStations, scope, order, permission, tick, tick, reason, blockReason, actor.onGround(),
                        FrontierV3PedestrianTraffic.goalOccupants(level, actor, legalStations), actor.blockPosition(), Optional.empty())
                : new Failure(legalStations, scope, order, permission, previous.since(), tick, reason, blockReason, actor.onGround(),
                        FrontierV3PedestrianTraffic.goalOccupants(level, actor, legalStations), actor.blockPosition(), Optional.empty());
        FAILURES.put(actor, next);
        return failureResult(next);
    }

    private static Result failureResult(Failure failure) {
        // The query has FINISHED. Backoff limits its next physical retry, not
        // delivery of this outcome. Hiding it as IN_PROGRESS lets a cooperative
        // retry start before the route owner ever observes a refusal, endlessly
        // replacing finished searches while the body never moves.
        return new Result(Status.BLOCKED, failure.reason(), Optional.of(failure.blockReason()), Optional.empty(), failure.transitHint());
    }

    /** Admit the actual ready trajectory once, without repeating its terrain search. */
    static Optional<Result> acceptFrontier(ServerLevel level, Mob actor, FrontierV3GoalNavigation.Goal goal, Result result,
                                   FrontierV3GoalNavigation.ProviderPermission permission) {
        var failure = FAILURES.get(actor);
        if (failure == null || result.transitHint().isEmpty() || !permission.current(actor)
                || !failure.permission().current(actor) || !failure.scope().equals(goal.scope())
                || !failure.order().equals(goal.order()) || !failure.origin().equals(actor.blockPosition())
                || !failure.transitHint().equals(result.transitHint()) || failure.frontier().isEmpty()) return Optional.empty();
        if (failure.blockReason() == FrontierV3GoalNavigation.BlockReason.TRAFFIC_BLOCKED
                && level.getGameTime() - failure.lastAttemptAt() < RETRY_TICKS)
            return Optional.of(new Result(Status.WAITING, "prepared-path-awaiting-traffic"));
        var frontier = failure.frontier().orElseThrow();
        var path = frontier.path().orElseThrow(); var target = frontier.route().getLast();
        FrontierV3PedestrianTraffic.Query query;
        try { query = FrontierV3PedestrianTraffic.progressPreparedQuery(level, actor, path, goal.scope(),
                permission.navigationProfile(), permission.traversalPolicy()); }
        catch (FrontierV3ClearanceProbe.Pending pending) {
            if (pending instanceof FrontierV3PedestrianTraffic.DetourPending blocked)
                FrontierV3PedestrianYieldRequests.request(level, actor, permission, blocked.obstruction(),
                        new Demand(failure.legalStations(), goal.scope(), goal.order()));
            return Optional.of(new Result(Status.WAITING, pending.getMessage()));
        }
        if (query.trafficBlocked(level, goal.scope()) || query.budgetExhausted()) {
            if (query.trafficBlocked(level, goal.scope())) FrontierV3PedestrianYieldRequests.request(level, actor, permission, query,
                        new Demand(failure.legalStations(), goal.scope(), goal.order()));
            FAILURES.put(actor, new Failure(failure.legalStations(), failure.scope(), failure.order(), permission,
                    failure.since(), level.getGameTime(), "prepared-path-awaiting-traffic", FrontierV3GoalNavigation.BlockReason.TRAFFIC_BLOCKED,
                    actor.onGround(), failure.goalOccupants(), failure.origin(), failure.frontier()));
            return Optional.of(new Result(Status.WAITING, "prepared-path-awaiting-traffic"));
        }
        if (!query.clearanceVerified() || FrontierV3PhysicalPathPolicy.reject(level, query.path(), goal.scope()).isPresent()) {
            FAILURES.remove(actor, failure);
            return Optional.of(retry(level, actor, failure.legalStations(), goal.scope(), goal.order(), permission,
                    level.getGameTime(), "prepared-frontier-changed", FrontierV3GoalNavigation.BlockReason.PATH_UNAVAILABLE));
        }
        if (!FAILURES.remove(actor, failure)) return Optional.empty();
        return Optional.of(admitPath(level, actor, List.of(target), target, goal.scope(), goal.order(), permission,
                query.path(), ACTIVE.get(actor), false));
    }

    static boolean pathWithinEnvelope(ServerLevel level, Path path, LocalNavigationEnvelope envelope) {
        if (path == null || path.getNodeCount() < 1 || path.getNodeCount() > FrontierV3PhysicalPathPolicy.MAX_PATH_NODES) return false;
        for (int index = path.getNextNodeIndex(); index < path.getNodeCount(); index++) {
            BlockPos feet = path.getNode(index).asBlockPos();
            BlockPos support = feet.below();
            if (!FrontierV3LoadedWorld.ready(level, feet) || !envelope.contains(new BlockPosition(
                    support.getX(), support.getY(), support.getZ()))
                    || !level.getFluidState(feet).isEmpty()) return false;
        }
        return true;
    }

    record Control(List<SurfaceAnchor> legalStations, SurfaceAnchor target, FrontierV3NavigationScope scope,
                           LocalNavigationEnvelope corridor,
                           Optional<MovementOrder> order, FrontierV3GoalNavigation.ProviderPermission permission, long refreshedAt,
                           long lastProgressAt, Vec3 lastProgressPosition, Path progressPath, double bestRemaining, FollowingWait followingWait, boolean settling, boolean brakeOnArrival) {
        Control observed(Mob actor, Path path, Vec3 position, long tick) {
            // Our endpoint bridge stops vanilla navigation, but that cannot retire
            // the accepted terminal witness while the same body is still settling.
            Path observedPath = settling && path == null ? progressPath : path;
            double remaining = settling && (path == null || path == progressPath) ? goalDistance(position, target)
                    : path == null ? goalDistance(position, target) : FrontierV3PhysicalPathInspection.remainingDistance(actor, path, position);
            // A legal detour can move away from the goal. Replacing a path is not
            // physical progress; endpoint centering has its own remaining distance.
            if (progressPath != observedPath)
                return new Control(legalStations, target, scope, corridor, order, permission, refreshedAt,
                        lastProgressAt, position, observedPath, remaining, followingWait, false, brakeOnArrival);
            double displacement = Math.hypot(position.x - lastProgressPosition.x, position.z - lastProgressPosition.z);
            if (bestRemaining - remaining >= 0.25D && displacement >= 0.25D)
                return new Control(legalStations, target, scope, corridor, order, permission, refreshedAt, tick, position, observedPath, remaining,
                        followingWait.since() < 0 ? FollowingWait.empty() : new FollowingWait(tick, 0), settling, brakeOnArrival);
            return this;
        }
        Control beginSettling(Vec3 position) {
            if (settling) return this;
            return new Control(legalStations, target, scope, corridor, order, permission, refreshedAt, lastProgressAt,
                    position, progressPath, goalDistance(position, target), followingWait, true, brakeOnArrival);
        }
        private Control refreshed(long tick, FrontierV3GoalNavigation.ProviderPermission currentPermission) {
            return new Control(legalStations, target, scope, corridor, order, currentPermission, tick, lastProgressAt,
                    lastProgressPosition, progressPath, bestRemaining, followingWait, settling, brakeOnArrival);
        }
        private Control withCorridor(LocalNavigationEnvelope value) {
            return new Control(legalStations, target, scope, value, order, permission, refreshedAt, lastProgressAt,
                    lastProgressPosition, progressPath, bestRemaining, followingWait, settling, brakeOnArrival);
        }
        private Control following(boolean waiting, long tick) {
            return new Control(legalStations, target, scope, corridor, order, permission, refreshedAt, lastProgressAt,
                    lastProgressPosition, progressPath, bestRemaining, followingWait.at(waiting, tick), settling, brakeOnArrival);
        }
    }
    private static boolean waitForCrossing(Mob actor, Path path, long tick) {
        var wait = CROSSINGS.get(actor);
        if (wait == null || wait.path() != path) { wait = new CrossingWait(path, tick); CROSSINGS.put(actor, wait); }
        return tick - wait.since() < RETRY_TICKS;
    }
    /** Local deadline accounting only; never movement progress or durable world time. */
    record FollowingWait(long since, long elapsed) {
        static FollowingWait empty() { return new FollowingWait(-1, 0); }
        FollowingWait at(boolean waiting, long tick) {
            if (waiting) return since >= 0 ? this : new FollowingWait(tick, elapsed);
            return since < 0 ? this : new FollowingWait(-1, duration(tick));
        }
        long duration(long tick) { return elapsed + (since < 0 ? 0 : tick - since); }
    }
    static double remainingDistance(Path path, Vec3 position) {
        double distance = 0.0D;
        double x = position.x, z = position.z;
        for (int index = path.getNextNodeIndex(); index < path.getNodeCount(); index++) {
            var node = path.getNode(index);
            double nextX = node.x + 0.5D, nextZ = node.z + 0.5D;
            distance += Math.hypot(nextX - x, nextZ - z);
            x = nextX; z = nextZ;
        }
        return distance;
    }
    static double goalDistance(Vec3 position, SurfaceAnchor target) {
        return Math.hypot(position.x - (target.x() + 0.5D), position.z - (target.z() + 0.5D));
    }
    private record Failure(List<SurfaceAnchor> legalStations, FrontierV3NavigationScope scope,
                           Optional<MovementOrder> order, FrontierV3GoalNavigation.ProviderPermission permission,
                           long since, long lastAttemptAt, String reason,
                           FrontierV3GoalNavigation.BlockReason blockReason, boolean groundedAtAttempt,
                           List<FrontierV3PedestrianTraffic.Body> goalOccupants, BlockPos origin, Optional<FrontierV3NativePathFrontier.Approach> frontier) {
        private Failure { origin = origin.immutable(); Objects.requireNonNull(frontier); }
        private List<SurfaceAnchor> transitHint() { return frontier.map(FrontierV3NativePathFrontier.Approach::route).orElse(List.of()); }
        private Failure withFrontier(Optional<FrontierV3NativePathFrontier.Approach> ready) {
            return new Failure(legalStations, scope, order, permission, since, lastAttemptAt, reason, blockReason, groundedAtAttempt, goalOccupants, origin, ready);
        }
        private Failure withPermission(FrontierV3GoalNavigation.ProviderPermission currentPermission) {
            return new Failure(legalStations, scope, order, currentPermission, since, lastAttemptAt, reason,
                    blockReason, groundedAtAttempt, goalOccupants, origin, frontier);
        }
    }
}
