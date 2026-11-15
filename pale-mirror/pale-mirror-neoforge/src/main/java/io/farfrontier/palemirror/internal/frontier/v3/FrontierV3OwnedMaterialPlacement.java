package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentResourceStock;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

/** Current native destination selection, bounded by the declared compartment.
 * It creates no stock and does not treat an arbitrary player stack as canonical. */
final class FrontierV3OwnedMaterialPlacement {
    private FrontierV3OwnedMaterialPlacement() { }
    static Optional<ActorItemTransferStep> step(ServerLevel level, ActorContainerItemOrder order, ActorActuationId actor, long bodySequence,
            List<MaterialSourceSelection.Slice> source, PersistentResourceStock.Indexed stock, ResourceStockGenesis.Source installed) {
        if (order.direction() == ActorContainerItemOrder.Direction.TAKE)
            return Optional.of(new ActorItemTransferStep(new ActorHotObservation(actor, bodySequence), source, actor.body().physicalEpoch()));
        var custody = ResourceStockTransferScope.container(order); var at = installed.surface().position();
        var position = new BlockPos(at.x(), at.y(), at.z()); if (!FrontierV3LoadedWorld.ready(level, position)) return Optional.empty();
        var physical = FrontierV3FixedContainerProviders.inspect(level, position, installed.container()).filter(FrontierV3PhysicalContainer::declared).orElse(null);
        if (physical == null) return Optional.empty();
        var portion = (ActorContainerItemOrder.Portion.Fungible) order.portion(); var before = new HashMap<Integer,PhysicalStackBinding>();
        stock.bindings().getOrDefault(portion.destinationAccountId(), List.of()).forEach(value -> before.put(((PhysicalStackAddress.ContainerSlot) value.address()).slot().slot(), value));
        for (boolean merge : List.of(true, false)) for (int slot : new TreeSet<>(installed.container().compartmentLayout().slots(custody.section()))) {
            var actual = physical.inventory().getItem(slot); var binding = before.get(slot);
            if (merge) {
                if (binding == null || binding.authorityEpoch() != installed.custody().authorityEpoch() || !binding.itemKind().equals(portion.itemKind())
                        || actual.getCount() != binding.quantity() || !BuiltInRegistries.ITEM.getKey(actual.getItem()).toString().equals(portion.itemKind())
                        || !ItemStack.isSameItemSameComponents(actual, new ItemStack(actual.getItem(), actual.getCount()))) continue;
            } else if (!actual.isEmpty() || binding != null) continue;
            var item = FrontierV3FungibleItemStacks.stack(portion.itemKind(), portion.quantity());
            if (actual.getCount() + portion.quantity() > Math.min(item.getMaxStackSize(), physical.inventory().getMaxStackSize())
                    || !physical.inventory().canPlaceItem(slot, item)) continue;
            return Optional.of(new ActorItemTransferStep(new ActorHotObservation(actor, bodySequence), source, installed.custody().authorityEpoch(), slot, actual.getCount()));
        }
        return Optional.empty();
    }
}
