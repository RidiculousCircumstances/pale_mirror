package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.ActorKind;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static io.farfrontier.palemirror.internal.frontier.v3.FrontierV3ActorCarrierComposition.*;

class FrontierV3ActorOwnerBindingTest {
    private static final SubjectId ACTOR = new SubjectId("resident:1-1");
    private static final Declaration OLD = new Declaration(ACTOR, ActorKind.RESIDENT, Owner.ACTOR_BODY,
            UUID.fromString("120e1611-65a6-465e-84bd-1d5a2bd1c864"), Representation.INACTIVE_CARRIER, 0L, 2L);
    private static final Declaration LIVE = OLD.liveBody(Owner.ACTOR_BODY, 0L, 3L);
    private static CompoundTag entity() {
        var entity = new CompoundTag(); entity.putUUID("UUID", LIVE.entityId()); entity.putString("id", "minecraft:villager");
        var tag = new CompoundTag();
        tag.putString(ACTOR_KEY, ACTOR.value()); tag.putString(KIND_KEY, LIVE.kind().name());
        tag.putString(OWNER_KEY, LIVE.owner().name()); tag.putString(REPRESENTATION_KEY, LIVE.representation().name());
        tag.putLong(REVISION_KEY, LIVE.authorityRevision()); tag.putLong(EPOCH_KEY, LIVE.epoch());
        tag.putLong(FrontierV3ActorBodyController.RESIDENCE_KEY, 1L);
        entity.put("NeoForgeData", tag); return entity;
    }
    @Test void storedDeclarationNeedsEveryExactDimension() {
        var binding = FrontierV3ActorOwnerBinding.body(LIVE);
        assertTrue(binding.matchesSaved(entity()));
        assertEquals(java.util.Optional.of(LIVE), declaredBySaved(entity()));
        for (String key : java.util.List.of(ACTOR_KEY, KIND_KEY, OWNER_KEY, REPRESENTATION_KEY, REVISION_KEY, EPOCH_KEY)) {
            var missing = entity(); missing.getCompound("NeoForgeData").remove(key);
            assertFalse(binding.matchesSaved(missing));
            assertTrue(declaredBySaved(missing).isEmpty());
        }
        var foreign = entity(); foreign.putUUID("UUID", new UUID(0, 1));
        assertFalse(binding.matchesSaved(foreign));
        var wrongEntity = entity(); wrongEntity.putString("id", "minecraft:zombie");
        assertFalse(binding.matchesSaved(wrongEntity));
        var stale = entity(); stale.getCompound("NeoForgeData").putLong(EPOCH_KEY, 2L);
        assertFalse(binding.matchesSaved(stale));
    }
}
