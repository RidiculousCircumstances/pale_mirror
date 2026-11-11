package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import java.util.Objects;

/** Exact admitted operation and input allocations. Replay validates the declared
 * selection; it never repeats economic demand or chooses another inventory. */
public record ProductionStationAutomaticStarted(SubjectId stationId, long machineRevision,
        AutomaticStationProduction.Offer selected, long atTick) implements FrontierPayload {
    public static final String TYPE = "frontier.production_station_automatic_started";
    public ProductionStationAutomaticStarted {
        Objects.requireNonNull(stationId); Objects.requireNonNull(selected);
        if (machineRevision < 1 || atTick < 0 || !stationId.equals(selected.operation().stationId()))
            throw new IllegalArgumentException("invalid automatic station admission");
    }
    public ProductionRecipe.Id recipeId() { return selected.operation().recipeId(); }
    @Override public String type() { return TYPE; }
}
