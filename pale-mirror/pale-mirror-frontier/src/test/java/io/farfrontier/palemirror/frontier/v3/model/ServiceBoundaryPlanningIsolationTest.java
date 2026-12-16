package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ServiceBoundaryPlanningIsolationTest {
    @Test void anotherWorkerCannotEvictTheCurrentWorkersDeclarationOrColumnImage() throws Exception {
        var state = initial("frontier:boundary-owner");
        var other = initial("frontier:boundary-worker");
        var declared = ServiceBoundaryComposition.declarations(state);
        var columns = ServiceBoundaryComposition.nearbyDeclarationIndex(state);
        try (var worker = Executors.newSingleThreadExecutor()) {
            worker.submit(() -> {
                assertFalse(ServiceBoundaryComposition.declarations(other).isEmpty());
                assertFalse(ServiceBoundaryComposition.nearbyDeclarationIndex(other).isEmpty());
            }).get(10, TimeUnit.SECONDS);
        }
        assertSame(declared, ServiceBoundaryComposition.declarations(state),
                "an unchanged lane must not rebuild all service declarations after a foreign worker read");
        assertSame(columns, ServiceBoundaryComposition.nearbyDeclarationIndex(state),
                "an unchanged lane must retain its expanded service-column index");
    }


    private static FrontierWorldState initial(String id) {
        return FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId(id), 421L));
    }
}
