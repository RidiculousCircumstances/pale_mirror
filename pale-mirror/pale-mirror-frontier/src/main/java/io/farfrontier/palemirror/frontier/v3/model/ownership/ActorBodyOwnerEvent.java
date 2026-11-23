package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.FrontierPayload;
import io.farfrontier.palemirror.frontier.v3.model.ActorBodyState;
import io.farfrontier.palemirror.frontier.v3.model.WorldBounds;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import java.util.Objects;

/** Body-only canonical facts. Native operation witnesses remain with the physical executor. */
public record ActorBodyOwnerEvent(CanonicalOwnerId owner, java.util.UUID operation, long predecessorSequence, Change change) {
    public sealed interface Change permits Prepared, PreparationCancelled, Observed, TravelStarted, TravelCheckpointed, ColdRecovered, SeatExited, ColdSettled { }
    /** A geometry-confirmed local contact, independent of any work or destination arrival. */
    public record ColdSettled(ActorColdTravel.Vacancy vacancy,
            io.farfrontier.palemirror.frontier.v3.model.BodyPosition from,
            io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor landing) implements Change {
        public ColdSettled {
            Objects.requireNonNull(vacancy); Objects.requireNonNull(from); Objects.requireNonNull(landing);
            if (from.x() != landing.x() || from.z() != landing.z() || from.equals(landing.standingBody()))
                throw new IllegalArgumentException("COLD settling must refine contact in the same column");
        }
    }
    public record SeatExited(ActorSeatExit contact) implements Change {
        public SeatExited { Objects.requireNonNull(contact); }
    }
    public record ColdRecovered(VitalityRecovery request, ActorColdTravel.Vacancy vacancy) implements Change {
        public ColdRecovered { Objects.requireNonNull(request); Objects.requireNonNull(vacancy); }
    }
    public record TravelStarted(ActorColdTravel travel) implements Change {
        public TravelStarted { Objects.requireNonNull(travel); }
    }
    /** A supported trajectory checkpoint, including before HOT admission or an activity handoff. */
    public record TravelCheckpointed(ActorColdTravel expected, long atTick, int routeIndex) implements Change {
        public TravelCheckpointed {
            Objects.requireNonNull(expected);
            if (atTick < expected.journey().departedAtTick() || routeIndex < 0 || routeIndex > expected.journey().indexAt(atTick))
                throw new IllegalArgumentException("body checkpoint exceeds elapsed travel");
        }
    }
    public record Prepared(ActorBodyId body) implements Change {
        public Prepared { Objects.requireNonNull(body); }
    }
    /** Published by the common native body controller after proving no insertion was attempted. */
    public record PreparationCancelled(ActorBodyId body) implements Change {
        public PreparationCancelled { Objects.requireNonNull(body); }
    }
    public record Observed(FrontierPayload observation) implements Change {
        public Observed {
            Objects.requireNonNull(observation);
            if (!(observation instanceof ActorBodyPresent || observation instanceof ActorBodyInspected || observation instanceof ActorBodyDied || observation instanceof ActorBodyUnloaded))
                throw new IllegalArgumentException("unsupported body observation; it cannot settle a family's work or resources");
        }
    }
    public ActorBodyOwnerEvent {
        Objects.requireNonNull(owner); Objects.requireNonNull(operation); Objects.requireNonNull(change);
        if (predecessorSequence < 0 || predecessorSequence == Long.MAX_VALUE)
            throw new IllegalArgumentException("invalid body operation predecessor");
    }
    public ActorBodyState apply(ActorBodyState state, WorldBounds bounds) {
        if (!state.owner().equals(owner)) throw new IllegalArgumentException("body event belongs to a foreign canonical owner");
        if (change instanceof Prepared prepared) return state.prepare(prepared.body());
        if (change instanceof PreparationCancelled cancelled) return state.cancelPreparation(cancelled.body());
        if (!(change instanceof Observed observed)) throw new IllegalArgumentException("travel must be applied by the complete body owner");
        var observation = observed.observation();
        if (observation instanceof ActorBodyPresent present) return state.present(present, bounds);
        if (observation instanceof ActorBodyInspected inspected) return state.inspected(inspected, bounds);
        if (observation instanceof ActorBodyUnloaded unloaded) return state.unloaded(unloaded, bounds);
        return state.died((ActorBodyDied) observation, bounds);
    }
}
