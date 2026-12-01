package io.farfrontier.palemirror.frontier.v3.model.navigation.travel;

import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/** Cheap advisory screening of one coarse edge. Biomes choose exact column
 * checks, never prove a barrier. A pass is not complete footprint evidence. */
public final class GeographicRiverScreen {
    private final TravelCorridor.Point from, to;
    private final int steps;
    private int next;
    private Boolean result;

    public GeographicRiverScreen(TravelCorridor.Point from, TravelCorridor.Point to) {
        if (Math.abs(from.x() - to.x()) + Math.abs(from.z() - to.z()) > 2048)
            throw new IllegalArgumentException("coarse water screen exceeds bounded edge");
        this.from = from; this.to = to;
        steps = (int) Math.ceil(Math.hypot(to.x() - from.x(), to.z() - from.z()) / 8);
    }

    public Optional<Boolean> advance(Predicate<GeographicSurfacePassage.Column> riverOrOcean,
            Predicate<GeographicSurfacePassage.Column> dry, BooleanSupplier allowance) {
        while (result == null && next <= steps && allowance.getAsBoolean()) {
            double t = steps == 0 ? 0 : (double) next / steps;
            next++;
            var column = new GeographicSurfacePassage.Column((int) Math.floor(from.x() + (to.x() - from.x()) * t),
                    (int) Math.floor(from.z() + (to.z() - from.z()) * t));
            if (riverOrOcean.test(column) && !dry.test(column)) result = false;
        }
        if (next > steps && result == null) result = true;
        return Optional.ofNullable(result);
    }
}
