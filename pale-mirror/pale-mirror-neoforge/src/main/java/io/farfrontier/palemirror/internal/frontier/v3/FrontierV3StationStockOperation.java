package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;

/** Station policy inside the shared native resource executor. One atomic
 * material boundary; duration and attendance remain in the station owner. */
final class FrontierV3StationStockOperation {
    private FrontierV3StationStockOperation() { }
    /** Only an admitted station effect may request its registered native block.
     * This is readiness, never a replacement for its exact mutation preimages. */
    static Optional<BlockPos> sourceFootprint(FrontierV3SecurityOwners.ResourceHandle stock, StationStockNative request) {
        var source = stock.sources.get(request.use().station().containerId());
        if (source == null || !source.container().productionStation().equals(Optional.of(request.use().station()))
                || !source.custody().equals(request.authority().authority())) return Optional.empty();
        var point = source.surface().position();
        return Optional.of(new BlockPos(point.x(), point.y(), point.z()));
    }
    static Optional<FrontierV3OwnedStockOperation.Attempt> attempt(ServerLevel level, FrontierV3SecurityOwners.ResourceHandle stock, StationStockNative request) {
        var source = stock.sources.get(request.use().station().containerId());
        var read = stock.state().orElse(null);
        if (source == null || read == null || !source.container().productionStation().equals(Optional.of(request.use().station()))
                || !source.custody().equals(request.authority().authority())) return Optional.empty();
        var position = source.surface().position(); var at = new BlockPos(position.x(), position.y(), position.z());
        if (!FrontierV3LoadedWorld.ready(level, at)) return Optional.empty();
        var storage = FrontierV3FixedContainerProviders.inspect(level, at, source.container()).filter(FrontierV3PhysicalContainer::declared).orElse(null);
        if (storage == null) return Optional.empty();
        var before = image(request.before()); var after = image(request.after());
        var slots = new TreeSet<>(source.container().compartmentLayout().slots(request.authority().custody().section()));
        if (request.use() instanceof StationStockUse.Manufacture manufacture) after.put(request.use().station().outputSlot(),
                FrontierV3OwnedExactAddress.materializedStack(new CanonicalOwnerId(request.use().producer().world(), CanonicalOwnerId.Kind.EXACT_CUSTODY, manufacture.output().id()), manufacture.output()));
        if (request.use() instanceof StationStockUse.Repair repair) {
            int maintenance = request.use().station().maintenanceSlot().orElseThrow(); slots.add(maintenance);
            before.put(maintenance, FrontierV3OwnedExactAddress.materializedStack(repair.maintenance().target(), repair.maintenance().before()));
            after.put(request.use().station().outputSlot(), FrontierV3OwnedExactAddress.materializedStack(repair.maintenance().target(), repair.maintenance().after()));
        }
        if (!(request.use() instanceof StationStockUse.Fuel)) slots.add(request.use().station().outputSlot());
        for (var row : after.entrySet()) if (row.getValue().getCount() > Math.min(storage.inventory().getMaxStackSize(), row.getValue().getMaxStackSize()))
            throw new IllegalArgumentException("station product exceeds its real native stack capacity");
        var writes = FrontierV3PersistentHosts.exactMenuMove(level);
        return Optional.of(new FrontierV3OwnedStockOperation.Attempt(List.of(storage.persistence().get()),
                () -> (writes == null || !writes.disrupting(source.container().id())) && matches(storage.inventory(), slots, before),
                FrontierV3NativeEffect.observed(() -> {
                    for (int slot : slots) storage.inventory().setItem(slot, after.getOrDefault(slot, ItemStack.EMPTY).copy());
                    storage.inventory().setChanged(); return matches(storage.inventory(), slots, after);
                }), () -> matches(storage.inventory(), slots, after)));
    }
    private static Map<Integer,ItemStack> image(List<FungiblePhysicalObservation.Stack> rows) {
        var result = new HashMap<Integer,ItemStack>();
        for (var row : rows) {
            int slot = ((PhysicalStackAddress.ContainerSlot) row.address()).slot().slot();
            if (result.put(slot, new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(row.itemKind())), row.quantity())) != null)
                throw new IllegalArgumentException("station image repeats a native slot");
        }
        return result;
    }
    private static boolean matches(Container inventory, Set<Integer> slots, Map<Integer,ItemStack> image) {
        for (int slot : slots) if (!ItemStack.matches(inventory.getItem(slot), image.getOrDefault(slot, ItemStack.EMPTY))) return false;
        return true;
    }
}
