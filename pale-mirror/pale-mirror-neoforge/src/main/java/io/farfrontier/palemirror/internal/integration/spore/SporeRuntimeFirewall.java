package io.farfrontier.palemirror.internal.integration.spore;

import io.farfrontier.palemirror.internal.adapter.BlockedSourceItem;
import java.util.Optional;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;

/** Input boundary for an unsupported source; historical actor tags grant no authority. */
public final class SporeRuntimeFirewall {
    private SporeRuntimeFirewall() { }
    public static boolean rejectUnmanagedEntity(Entity entity) {
        return entity != null && "spore".equals(BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).getNamespace());
    }
    public static Optional<BlockedSourceItem> classifyExcludedItem(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return Optional.empty();
        var id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return "spore".equals(id.getNamespace())
                ? Optional.of(new BlockedSourceItem("pale_mirror:spore", id + "#" + stack.getCount())) : Optional.empty();
    }
}
