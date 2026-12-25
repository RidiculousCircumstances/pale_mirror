package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.FrontierBootstrap;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;

/** Shared saved generated-structure declaration, independent of any resource
 * family. Reading provenance never permits replacing a player/world block. */
final class FrontierV3StoredFabric {
    private FrontierV3StoredFabric() { }
    static Set<BlockPos> positions(FrontierBootstrap bootstrap, CompoundTag raw) {
        var attachments = raw.getCompound(net.neoforged.neoforge.attachment.AttachmentHolder.ATTACHMENTS_NBT_KEY);
        var fabric = FrontierV3GeneratedStructures.CODEC.optionalFieldOf("baseline").codec().parse(NbtOps.INSTANCE, attachments.getCompound("pale_mirror:generated_structures"))
                .result().orElseThrow(() -> new IllegalArgumentException("invalid saved structure provenance"));
        if (fabric.isEmpty()) return Set.of();
        var declaration = fabric.orElseThrow(); FrontierV3GenerationConfiguration.require(bootstrap, declaration.seed(), declaration.configuration());
        return Set.copyOf(declaration.cells().keySet());
    }
}
