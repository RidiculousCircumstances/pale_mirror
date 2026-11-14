package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;

/** HOT adapter of the same owned goal used by COLD travel. All physical motion stays in GoalNavigation. */
final class FrontierV3OwnedActivityNavigation {
    private final FrontierV3ResidentOwners.ResidentHandle resident;
    private final FrontierV3OwnedBodyTravel.Source source;
    private final Runnable ready;
    private FrontierV3ResidentEnvironment environment;
    private FrontierV3OwnedBodyTravel.Goal preparedGoal;
    private KnownPedestrianRouteKnowledge knowledge;
    private CompletableFuture<KnownPedestrianRouteKnowledge> preparing;
    FrontierV3OwnedActivityNavigation(FrontierV3ResidentOwners.ResidentHandle resident, FrontierV3OwnedBodyTravel.Source source, Runnable ready) {
        this.resident = resident; this.source = source; this.ready = ready;
    }
    private Optional<FrontierV3OwnedBodyTravel.Goal> goal() {
        if (environment == null || resident.failed()) return Optional.empty();
        return resident.authorityView().flatMap(authority -> resident.bodyView().flatMap(body -> source.goal(authority.state(), body.state().body(), environment.geometry())));
    }
    private Optional<FrontierV3ActorActuation.Read> read() {
        return resident.actuationFacts().map(facts -> new FrontierV3ActorActuation.Read(facts, new Navigation()));
    }
    void advance(ServerLevel level, FrontierV3ResidentEnvironment environment) {
        this.environment = environment;
        var facts = resident.actuationFacts().orElse(null);
        if (facts == null || !facts.executionAdmitted() || facts.execution().filter(value -> value.activityKind() == ActorActivityKind.MEAL).isEmpty()) return;
        var entity = level.getEntity(ActorBodyId.entityId(facts.world(), facts.actorId()));
        if (!(entity instanceof Mob actor) || facts.body().filter(value -> value.phase() == FencedRecoveryPhase.RUNNING).isEmpty()) return;
        var execution = facts.execution().orElseThrow();
        var actuation = FrontierV3ActorActuation.capture(read().orElseThrow(), actor, execution, this::read);
        var current = goal().orElse(null);
        if (current == null) { FrontierV3GoalNavigation.stop(actor, actuation); return; }
        if (preparedGoal == null || !preparedGoal.order().equals(current.order()) || !preparedGoal.grant().equals(current.grant())
                || !KnownPedestrianRouteKnowledge.sameGeometryInputs(preparedGoal.geometry(), current.geometry())) {
            if (preparing != null) preparing.cancel(false); preparing = null; preparedGoal = current; knowledge = null;
        }
        if (knowledge == null) {
            if (preparing == null) environment.<KnownPedestrianRouteKnowledge>prepareOwnerSlices(
                    new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, current.grant().controller().subject()), current.urgency(),
                    () -> Optional.of(current.knowledge().get())).ifPresent(value -> { preparing = value; value.whenComplete((ignored, error) -> ready.run()); });
            if (preparing == null || !preparing.isDone()) return;
            knowledge = preparing.join(); preparing = null;
        }
        if (!FrontierV3LocalGoalCorrection.pursueActivity(level, actor, actuation))
            FrontierV3GoalNavigation.pursue(level, actor, FrontierV3GoalNavigation.Goal.routed(current.order(), List.of(), current.geometry().bootstrap().bounds()), actuation);
    }
    private final class Navigation implements FrontierV3ActuationNavigation {
        public boolean permitsMovement(MovementOrder order) { return false; }
        public boolean permitsActivityGoal(MovementOrder order) { return goal().filter(value -> value.order().equals(order)).isPresent(); }
        public PedestrianTraversalPolicy traversal() { return KnownPedestrianPreferences.of(environment.geometry().bootstrap()); }
        public Optional<TravelPace> pace() {
            return resident.authorityView().flatMap(value -> value.state().profile()).map(profile -> ResidentWalkingPace.read(environment.geometry().bootstrap().ruleset(), profile, LocomotionMode.WALK));
        }
        public boolean permitsCourtesy() { return true; }
        public void requireWaiting(FrontierV3ServiceApproachNavigation.WaitingDirective waiting, ActorActuationId captured) { throw new IllegalArgumentException("activity has no addressed service courtesy claim"); }
        public KnownPedestrianRouteKnowledge waitingKnowledge(FrontierV3ServiceApproachNavigation.WaitingDirective waiting, SurfaceAnchor origin) { throw new IllegalArgumentException("activity has no addressed service courtesy claim"); }
        public Optional<KnownPedestrianRouteKnowledge> movementKnowledge(MovementOrder order) { return Optional.empty(); }
        public Optional<KnownPedestrianRouteKnowledge> activityKnowledge(MovementOrder order) { return preparedGoal != null && preparedGoal.order().equals(order) && permitsActivityGoal(order) ? Optional.ofNullable(knowledge) : Optional.empty(); }
    }
}
