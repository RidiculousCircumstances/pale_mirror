package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.FrontierWorldState;
import net.minecraft.server.level.ServerLevel;

/** Ordered physical-effect seam from an exact birth-food receipt to its one observed child. */
final class FrontierV3HouseholdBirthObservationExecutor {
    private FrontierV3HouseholdBirthObservationExecutor() { }

    static void tick(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime) {
        FrontierV3HouseholdBirthSceneExecutor.observeDueBirths(level, runtime);
    }
}
