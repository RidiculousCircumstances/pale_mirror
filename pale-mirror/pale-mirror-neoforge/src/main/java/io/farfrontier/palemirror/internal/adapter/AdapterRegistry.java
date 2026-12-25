package io.farfrontier.palemirror.internal.adapter;

import io.farfrontier.palemirror.internal.integration.crimson.CrimsonItemPolicy;
import io.farfrontier.palemirror.internal.integration.spore.SporeRuntimeFirewall;
import java.util.Optional;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;

/** Composition of the retained source input policies; no simulation or mutable adapter state. */
public final class AdapterRegistry {
    private AdapterRegistry() { }
    public static Optional<BlockedSourceItem> classifyExcludedItem(ItemStack stack) {
        var crimson = CrimsonItemPolicy.classify(stack);
        return crimson.isPresent() ? crimson : SporeRuntimeFirewall.classifyExcludedItem(stack);
    }
    public static boolean rejectsUnmanagedEntity(Entity entity) {
        return SporeRuntimeFirewall.rejectUnmanagedEntity(entity);
    }
}
