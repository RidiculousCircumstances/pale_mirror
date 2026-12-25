package io.farfrontier.palemirror.frontier.v3.model.navigation.travel;

import java.util.Objects;

/** Continuous game-time progress; callers retain body custody and decide interruption/physical contact. */
public record TravelTrajectory(TravelCorridor corridor, long checkpointTick, double checkpointWork, double workPerTick) {
    public TravelTrajectory {
        Objects.requireNonNull(corridor);
        if (checkpointTick < 0 || !Double.isFinite(checkpointWork) || checkpointWork < 0
                || checkpointWork > corridor.totalCost() || !Double.isFinite(workPerTick) || workPerTick <= 0)
            throw new IllegalArgumentException("invalid geographic trajectory clock or progress");
    }
    public static TravelTrajectory depart(TravelCorridor corridor, long tick, double pace) {
        return new TravelTrajectory(corridor, tick, 0, pace);
    }
    public double workAt(long tick) {
        if (tick < checkpointTick) throw new IllegalArgumentException("trajectory queried before its checkpoint");
        return Math.min(corridor.totalCost(), checkpointWork + (tick - checkpointTick) * workPerTick);
    }
    public TravelCorridor.Point pointAt(long tick) { return corridor.pointAt(workAt(tick)); }
    public boolean arrivedBy(long tick) { return workAt(tick) >= corridor.totalCost(); }
    public TravelTrajectory checkpoint(long tick) { return withPace(tick, workPerTick); }
    public TravelTrajectory withPace(long tick, double pace) { return new TravelTrajectory(corridor, tick, workAt(tick), pace); }
    public long arrivalTick() {
        double remaining = Math.ceil((corridor.totalCost() - checkpointWork) / workPerTick);
        if (remaining >= Long.MAX_VALUE) throw new IllegalArgumentException("trajectory duration overflow");
        return Math.addExact(checkpointTick, (long) remaining);
    }
}
