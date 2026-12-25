package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import java.util.*;

/** The admitted origin owns this exact traveller until arrival transfers membership.
 * The stored corridor owns the clock; a route calculation owns no elapsed-time retry. */
final class PopulationMigrationProgressAdvice {
    private PopulationMigrationProgressAdvice() { }
    private record Inputs(FrontierBootstrap bootstrap, ResidentMigrationJourney journey,
            ResidentProfile resident, ActorLocation location, ActorExecutionId execution, Household destination,
            boolean cold, ResidentMigrationBlockReason blocker, Optional<PedestrianGeometryRevision> approachGeometry) {
        static Inputs capture(FrontierWorldState state, SubjectId actor) {
            var journey = state.humanPopulation().migration(actor);
            if (journey == null) return new Inputs(state.bootstrap(), null, null, null, null, null, false, null, Optional.empty());
            var resident = state.humanPopulation().resident(actor);
            boolean cold = PopulationMigrationProcess.coldAvailable(state, actor);
            var blocker = journey.status() == ResidentMigrationStatus.BLOCKED ? null
                    : HumanPopulationStateSupport.migrationBlockReason(state, journey);
            var geometry = Optional.<PedestrianGeometryRevision>empty();
            if (journey.status() == ResidentMigrationStatus.EN_ROUTE && cold && blocker == null && journey.spatial().pending()) {
                var knowledge = KnownPedestrianRouteKnowledge.forFrontier(state).forActor(state, actor);
                var origin = journey.spatial().current(new SurfaceAnchor(journey.currentPosition()));
                geometry = Optional.of(knowledge.routeRequest(origin, new SurfaceAnchor(journey.nextColdPosition()), PedestrianRouteExtent.COMPLETE)
                        .geometry().regionalRevision().orElseThrow(() -> new IllegalArgumentException("migration approach lacks complete geometry facts")));
            }
            return new Inputs(state.bootstrap(), journey, resident, state.actorLocations().get(actor),
                    state.actorExecutions().current(ActorActivityKind.TRANSIT).get(actor),
                    state.humanPopulation().households().get(journey.destinationHouseholdId()), cold, blocker, geometry);
        }
    }
    private static ScheduledAdvisory.Completion<FrontierWorldState> waiting(ScheduledAction action, ResidentMigrationJourney journey, Inputs captured) {
        return ScheduledAdvisory.Completion.waiting(ScheduledHold.untimed(action,
                Set.of(journey.residentId(), journey.originSettlementId(), journey.destinationSettlementId()),
                current -> captured.equals(Inputs.capture(current, action.subject()))));
    }
    static FrontierScheduledPlanner planner() {
        return new FrontierScheduledPlanner() {
            @Override public boolean admissionInPreparation(ScheduledAction action) { return true; }
            @Override public List<ProposedEvent> plan(FrontierWorldState state, ScheduledAction action) {
                return PopulationMigrationProcess.planProgress(state, action);
            }
            @Override public Optional<ScheduledPreparation> preparation(FrontierWorldState state, ScheduledAction action, SimInstant at) {
                if (state.humanPopulation().migration(action.subject()) != null) return Optional.empty();
                return Optional.of(new ScheduledPreparation.Ready(() -> List.of(new ProposedEvent(action.subject(), new ScheduleEffect.Cancelled(action.id())))));
            }
            @Override public Optional<ScheduledAdvisory<FrontierWorldState>> advice(FrontierWorldState state, ScheduledAction action, SimInstant at) {
                var journey = state.humanPopulation().migration(action.subject());
                if (journey == null) return Optional.empty();
                if (!PopulationMigrationProcess.progress(journey, action.dueAt().ticks()).equals(action) || at.compareTo(action.dueAt()) < 0)
                    throw new IllegalArgumentException("foreign or future migration continuation");
                FrontierWorldStateSupport.settlement(state.bootstrap(), journey.originSettlementId());
                var owner = new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, journey.originSettlementId());
                return Optional.of(ScheduledAdvisory.owned(owner, () -> {
                    var captured = Inputs.capture(state, action.subject());
                    if (journey.status() != ResidentMigrationStatus.BLOCKED && captured.blocker() == null && !captured.cold())
                        return waiting(action, journey, captured);
                    var events = PopulationMigrationProcess.planProgress(state, action);
                    if (PedestrianRoutePlanning.awaitingDependency() && events.size() == 1
                            && events.getFirst().payload() instanceof ScheduleEffect.Created retry && retry.action().id().equals(action.id()))
                        return waiting(action, journey, captured);
                    return DeadlineScheduledAdvice.capture(owner, state, action, at,
                            current -> Inputs.capture(current, action.subject()), () -> events).prepare();
                }));
            }
        };
    }
}
