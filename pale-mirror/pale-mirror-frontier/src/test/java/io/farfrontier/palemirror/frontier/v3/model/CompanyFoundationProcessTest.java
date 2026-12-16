package io.farfrontier.palemirror.frontier.v3.model;
import io.farfrontier.palemirror.frontier.v3.process.*;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;
import io.farfrontier.palemirror.frontier.v3.api.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Public work is moneyless; optional inter-owner invoices still conserve money. */
class CompanyFoundationProcessTest {
    private static ProductionJob job(FrontierWorldState state, SubjectId homeId, SubjectId worker) {
        var home = FrontierWorldStateSupport.settlement(state.bootstrap(), homeId);
        return new ProductionJob(new SubjectId("job:production-community"), new SubjectId("task:production-community"),
                home.id(), home.structures().stream().filter(structure -> structure.kind() == StructureKind.WORKSHOP).findFirst().orElseThrow().id(),
                worker, new SubjectId("item:community-wheat"), new SubjectId("item:community-bread"), "minecraft:bread", 64);
    }
    private static FrontierWorldState initial() {
        return FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:community-foundation"), 71));
    }
}
