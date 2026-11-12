package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.process.ActorMovementProviders;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/** Adapter for families still owned by the existing engine. No new authority or journal. */
record FrontierV3WorldActuationSource(ActorExecutionId captured, Supplier<Optional<FrontierWorldState>> currentState)
        implements FrontierV3ActorActuation.Source {
    FrontierV3WorldActuationSource { Objects.requireNonNull(captured); Objects.requireNonNull(currentState); }
    @Override public Optional<FrontierV3ActorActuation.Read> current() { return currentState.get().flatMap(this::read); }
    Optional<FrontierV3ActorActuation.Read> read(FrontierWorldState state) {
        var actor = state.actorLocations().get(captured.actorId());
        if (actor == null) return Optional.empty();
        var retained = state.actorExecutions().actors().get(captured.actorId());
        var execution = retained == null ? Optional.<ActorExecutionId>empty() : retained.current();
        var facts = new ActorActuationFacts(state.bootstrap().worldId(), captured.actorId(), actor,
                Optional.ofNullable(state.fencedRecovery().current().get(ActorBodyId.recoveryBindingId(captured.actorId()))),
                execution, execution.isPresent());
        return Optional.of(new FrontierV3ActorActuation.Read(facts, new Navigation(state, captured)));
    }
    private record Navigation(FrontierWorldState state, ActorExecutionId captured) implements FrontierV3ActuationNavigation {
        @Override public boolean permitsMovement(MovementOrder order) {
            var movement = state.actorMovements().get(captured.actorId());
            return movement != null && movement.executionId().equals(captured) && movement.order().equals(order) && movement.coldTravel().isEmpty();
        }
        @Override public boolean permitsActivityGoal(MovementOrder order) {
            return ActorExecutionComposition.CAPABILITIES.require(captured.activityKind()).permitsNavigationOrder(state, captured, order);
        }
        @Override public PedestrianTraversalPolicy traversal() { return KnownPedestrianPreferences.of(state.bootstrap()); }
        @Override public Optional<TravelPace> pace() { return ActorExecutionComposition.CAPABILITIES.require(captured.activityKind()).navigationPace(state, captured); }
        @Override public boolean permitsCourtesy() { return ActorSpatialCourtesy.assess(state, captured).ready(); }
        @Override public void requireWaiting(FrontierV3ServiceApproachNavigation.WaitingDirective waiting, ActorActuationId identity) {
            if (!identity.execution().equals(captured)) throw new IllegalArgumentException("foreign waiting actuator");
            waiting.require(state, identity);
        }
        @Override public KnownPedestrianRouteKnowledge waitingKnowledge(FrontierV3ServiceApproachNavigation.WaitingDirective waiting, SurfaceAnchor origin) {
            return waiting.knowledge(state, origin);
        }
        @Override public Optional<KnownPedestrianRouteKnowledge> movementKnowledge(MovementOrder order) {
            if (!permitsMovement(order)) return Optional.empty();
            var movement = state.actorMovements().get(captured.actorId());
            return Optional.of(ActorMovementProviders.require(movement).placementKnowledge(state, movement));
        }
        @Override public Optional<KnownPedestrianRouteKnowledge> activityKnowledge(MovementOrder order) {
            return ActorExecutionComposition.CAPABILITIES.require(captured.activityKind()).navigationKnowledge(state, captured, order);
        }
    }
}
