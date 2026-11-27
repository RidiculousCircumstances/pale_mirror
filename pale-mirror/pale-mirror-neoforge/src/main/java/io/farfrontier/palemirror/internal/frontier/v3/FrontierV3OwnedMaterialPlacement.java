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
        if (order.direction() == ActorContainerItemOrder.Direction.TAKE) {
            var observation = new ActorHotObservation(actor, bodySequence);
            if (!(order.actorSlot() instanceof ActorItemSlot.AttachedStorage attached)) {
                var portion = (ActorContainerItemOrder.Portion.Fungible) order.portion();
                var account = stock.state().resources().accounts().get(portion.destinationAccountId());
                if (account == null) return Optional.of(new ActorItemTransferStep(observation, source, actor.body().physicalEpoch()));
                var entity = level.getEntity(ActorBodyId.entityId(stock.state().owner().world(), order.actorId()));
                if (!(entity instanceof net.minecraft.world.entity.Mob resident)
                        || !account.actorPresentation().equals(Optional.of(order.actorSlot()))
                        || !account.custody().equals(portion.destinationCustody()) || !account.claimQuantities().isEmpty()
                        || !FrontierV3ActorCarrierComposition.declaredBy(resident)
                            .filter(value -> value.actorId().equals(order.actorId()) && value.epoch() == actor.body().physicalEpoch()).isPresent()) return Optional.empty();
                var address = FrontierV3ActorResourceSlots.address(order.actorId(), resident, order.actorSlot());
                var previous = stock.bindings().getOrDefault(account.id(), List.of());
                var actual = FrontierV3ActorResourceSlots.get(resident, order.actorSlot());
                if (previous.size() != 1 || !previous.getFirst().address().equals(address)
                        || previous.getFirst().authorityEpoch() != actor.body().physicalEpoch()
                        || !previous.getFirst().itemKind().equals(portion.itemKind())
                        || actual.getCount() != previous.getFirst().quantity()
                        || !BuiltInRegistries.ITEM.getKey(actual.getItem()).toString().equals(portion.itemKind())
                        || !ItemStack.isSameItemSameComponents(actual, new ItemStack(actual.getItem(), actual.getCount()))
                        || actual.getCount() + portion.quantity() > actual.getMaxStackSize()) return Optional.empty();
                return Optional.of(new ActorItemTransferStep(observation, source, actor.body().physicalEpoch(), -1, actual.getCount()));
            }
            var asset = stock.state().mobile().get(attached.containerId());
            var entity = level.getEntity(ActorBodyId.entityId(stock.state().owner().world(), order.actorId()));
            if (asset == null || !asset.actorId().equals(order.actorId()) || !(entity instanceof net.minecraft.world.entity.animal.horse.Donkey donkey)
                    || !FrontierV3ActorCarrierComposition.declaredBy(donkey).filter(value -> value.actorId().equals(order.actorId()) && value.epoch() == actor.body().physicalEpoch()).isPresent())
                return Optional.empty();
            var physical = FrontierV3PhysicalContainer.attached(attached.containerId(), asset.stackSlots(), donkey);
            if (!physical.declared()) return Optional.empty();
            var occupied = new HashSet<Integer>();
            for (var account : FungibleResourceCustodySupport.accountsAtContainer(stock.state().resources(), attached.containerId()))
                for (var binding : stock.bindings().getOrDefault(account.id(), List.of()))
                    if (binding.address() instanceof PhysicalStackAddress.ContainerSlot slot) occupied.add(slot.slot().slot());
            var item = FrontierV3FungibleItemStacks.stack(order.portion().itemKind(), order.portion().quantity());
            for (int slot = 0; slot < asset.stackSlots(); slot++) if (!occupied.contains(slot) && physical.inventory().getItem(slot).isEmpty()
                    && physical.inventory().canPlaceItem(slot, item) && item.getCount() <= Math.min(item.getMaxStackSize(), physical.inventory().getMaxStackSize()))
                return Optional.of(new ActorItemTransferStep(observation, source, actor.body().physicalEpoch(), slot, 0));
            return Optional.empty();
        }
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
