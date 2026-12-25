package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.navigation.travel.*;
import java.util.Objects;

/** Continuous forecast transit. Pausing retains the same point and never asserts a supporting surface. */
public record GeographicJourney(MovementOrder order, TravelTrajectory trajectory, long authorityEpoch, boolean paused) implements BodyJourney {
    public GeographicJourney {
        Objects.requireNonNull(order); Objects.requireNonNull(trajectory);
        if (authorityEpoch < 1) throw new IllegalArgumentException("geographic journey lacks movement authority");
    }
    @Override public long departedAtTick() { return trajectory.checkpointTick(); }
    @Override public long arrivalTick() { return paused ? Long.MAX_VALUE : trajectory.arrivalTick(); }
    @Override public boolean arrivedBy(long tick) { return !paused && trajectory.arrivedBy(tick); }
    @Override public TravelCorridor.Point pointAt(long tick) {
        if (tick < departedAtTick()) throw new IllegalArgumentException("geographic pose precedes checkpoint");
        return trajectory.pointAt(paused ? departedAtTick() : tick);
    }
    @Override public int waypointCount() { return trajectory.corridor().points().size(); }
    public GeographicJourney pause(long tick) {
        if (tick < departedAtTick()) throw new IllegalArgumentException("geographic pause precedes checkpoint");
        return paused ? this : new GeographicJourney(order, trajectory.checkpoint(tick), authorityEpoch, true);
    }
}
