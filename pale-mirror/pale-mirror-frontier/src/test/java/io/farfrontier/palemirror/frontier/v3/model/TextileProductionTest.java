package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class TextileProductionTest {
    private static final FrontierRuleset RULES = FrontierRulesets.installed("frontier-v3-textiles-terrain-r32");
    private static final class World {
        static final FrontierWorldState STATE = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:textile-crop-mounts"), 139, RULES));
    }
    private static ProductionStationSpec remount(ProductionStationSpec original, ProductionStationSpec.Capability capability,
            ProductionStationSpec.WorkplaceId workplace) {
        return new ProductionStationSpec(new SubjectId("station:textile-replacement"), original.facilityId(), new SubjectId("container:textile-replacement"),
                original.equipmentType(), capability, workplace, original.workerStation(), original.socketSurface(), original.facing(),
                original.inputSlots(), original.outputSlot(), original.fuelSlot(), original.maintenanceSlot());
    }
    private static FrontierWorldState install(FrontierWorldState state, ProductionStationSpec spec) {
        var record = new ContainerRecord(spec.containerId(), state.bootstrap().settlements().getFirst().id(), spec.inventorySize(),
                ContainerPurpose.PRODUCTION_STATION, Optional.of(spec));
        return new ProductionStationInstalled(record, spec.socketSurface().support().offset(0, 1, 0), List.of())
                .apply(state, spec.id(), ProductionInstallationComposition::installed);
    }

}
