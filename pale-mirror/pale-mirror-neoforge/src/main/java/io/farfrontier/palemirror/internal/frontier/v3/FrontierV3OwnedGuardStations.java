package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import java.util.*;

/** Disposable tactical feedback, never a position claim or permission to move.
 * Uses the shared combat obstruction bound, lifetime and target/execution scope.
 */
final class FrontierV3OwnedGuardStations {
    private ActorBodyId body;
    private CombatState.Obstruction obstruction;

    Set<SurfaceAnchor> observe(ActorActuationId actuation, CombatOrder order, SurfaceAnchor observed,
            boolean occluded, Optional<FrontierV3GoalNavigation.BlockReason> blockage, long tick, MeleeRules rules) {
        if (!actuation.execution().equals(order.execution())) throw new IllegalArgumentException("foreign station feedback execution");
        if (!actuation.body().equals(body) || obstruction != null && !obstruction.matches(order, tick, rules)) obstruction = null;
        body = actuation.body();
        // Planning, traffic, missing chunks and stalled paths are waits. Only
        // proven no-path feedback rejects an unreached destination.
        order.station().filter(station -> blockage.filter(reason -> reason == FrontierV3GoalNavigation.BlockReason.KNOWN_NO_PATH).isPresent()
                || occluded && station.equals(observed)).ifPresent(station -> {
            // Re-reading the same obstruction must not extend its life forever.
            if (obstruction == null || !obstruction.stations().contains(station))
                obstruction = CombatState.Obstruction.blocked(Optional.ofNullable(obstruction), order, station, tick, rules);
        });
        return obstruction == null ? Set.of() : Set.copyOf(obstruction.stations());
    }

    void clear() { body = null; obstruction = null; }
}
