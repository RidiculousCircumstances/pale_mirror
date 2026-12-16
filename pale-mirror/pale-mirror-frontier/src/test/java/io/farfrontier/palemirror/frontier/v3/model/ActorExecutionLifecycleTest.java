package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import io.farfrontier.palemirror.frontier.v3.process.ResidentMealProcess;
import io.farfrontier.palemirror.frontier.v3.process.ResidentActivityProcess;
import io.farfrontier.palemirror.frontier.v3.process.FrontierWorldProcessCatalog;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Map;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;

class ActorExecutionLifecycleTest {
    @Test void retainedWorkCannotRegisterWithoutItsOwnDeathAcknowledgement() {
        ActorActivityCapability incomplete = new ActorActivityCapability() {
            @Override public void validateAmbientRelease(FrontierWorldState state, ActorExecutionId id) { }
            @Override public ActorActivityBodyCheckpoint bodyCheckpoint() { return ActorActivityBodyCheckpoint.usesActorLocation(); }
            @Override public ActorActivityKind kind() { return ActorActivityKind.FIELD_HARVEST; }
            @Override public Interruption interruption() { return Interruption.RETAIN_CONTINUATION; }
            @Override public void validateReference(FrontierWorldState state, ActorExecutionId id) { }
            @Override public boolean permitsAmbientMotion(FrontierWorldState state, ActorExecutionId id, AmbientActorLease lease) { return false; }
            @Override public ActorActivityCheckpoint checkpoint(FrontierWorldState state, ActorExecutionId id) {
                return new ActorActivityCheckpoint(state, id, java.util.Optional.empty());
            }
            @Override public FrontierWorldState pause(FrontierWorldState state, ActorExecutionId id, long tick) { return state; }
            @Override public FrontierWorldState resume(FrontierWorldState state, ActorExecutionId id, long tick) { return state; }
            @Override public FrontierWorldState release(FrontierWorldState state, ActorExecutionId id) { return state; }
        };
        assertThrows(IllegalArgumentException.class, () -> new ActorActivityCapabilities(
                Set.of(ActorActivityKind.FIELD_HARVEST), List.of(incomplete)));
    }

    @Test void declaredRegistryRejectsMissingDuplicateAndForeignFamilies() {
        var capability = new HarvestActivityCapability();
        assertThrows(IllegalArgumentException.class, () -> new ActorActivityCapabilities(
                Set.of(ActorActivityKind.FIELD_HARVEST, ActorActivityKind.PRODUCTION), List.of(capability)));
        assertThrows(IllegalArgumentException.class, () -> new ActorActivityCapabilities(
                Set.of(ActorActivityKind.FIELD_HARVEST), List.of(capability, capability)));
        assertThrows(IllegalArgumentException.class, () -> new ActorActivityCapabilities(
                Set.of(ActorActivityKind.PRODUCTION), List.of(capability)));
        var harvestOnly = new ActorActivityCapabilities(Set.of(ActorActivityKind.FIELD_HARVEST), List.of(capability));
        assertThrows(IllegalArgumentException.class, () -> harvestOnly.require(ActorActivityKind.GROUP_MEMBER));
    }
}
