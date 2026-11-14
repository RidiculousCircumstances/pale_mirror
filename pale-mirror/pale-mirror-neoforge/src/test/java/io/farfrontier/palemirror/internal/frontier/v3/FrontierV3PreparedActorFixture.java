package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.ActorKind;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.process.*;
import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

final class FrontierV3PreparedActorFixture {    private static final SubjectId ACTOR = new SubjectId("resident:1-1");

    static FrontierWorldState prepared() {
        return prepared(new WorldId("frontier:offline-plan"));
    }
    static io.farfrontier.palemirror.frontier.v3.kernel.FrontierEngineConfiguration<FrontierWorldState, io.farfrontier.palemirror.frontier.v3.model.FrontierWorldProjection> configuration(FrontierWorldState state) {
        var base = io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition.configuration(state.bootstrap().worldId(), 91L);
        return new io.farfrontier.palemirror.frontier.v3.kernel.FrontierEngineConfiguration<>(base.worldId(), state,
                new SimInstant(10L), base.commandPlanner(), base.scheduledPlanner(), base.reducer(), base.stateCodec(),
                base.projectionMapper(), base.limits(), List.of(), base.transactionCommitter(),
                io.farfrontier.palemirror.frontier.v3.model.FrontierWorldStateTransitionValidator.INSTANCE);
    }
    static FrontierWorldState prepared(WorldId world) {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(world, 91L));
        state = AmbientLeaseStateProcess.prepare(state, AmbientActorProcess.nextLease(state, ACTOR, SimInstant.ZERO));
        state = AmbientLeaseStateProcess.transition(state, ACTOR, AmbientLeaseStatus.DRAINING);
        var actor = state.actorLocations().get(ACTOR);
        state = AmbientLeaseStateProcess.release(state, new AmbientLeaseReleased(ACTOR, actor.body(), actor.condition().health()));
        return AmbientLeaseStateProcess.prepare(state, AmbientActorProcess.nextLease(state, ACTOR, new SimInstant(10L)));
    }
}
