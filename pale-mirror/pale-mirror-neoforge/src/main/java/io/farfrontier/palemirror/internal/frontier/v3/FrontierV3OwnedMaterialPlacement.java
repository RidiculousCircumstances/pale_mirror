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
            var part = (ActorContainerItemOrder.Portion.Fungible) order.portion();
            var held = stock.state().resources().accounts().get(part.destinationAccountId());
            if (!(order.actorSlot() instanceof ActorItemSlot.AttachedStorage attached)) {
                if (held == null) return Optional.of(new ActorItemTransferStep(observation, source, actor.body().physicalEpoch()));
                var entity = level.getEntity(ActorBodyId.entityId(stock.state().owner().world(), order.actorId()));
                if (!(entity instanceof net.minecraft.world.entity.Mob body)) return Optional.empty();
                var binding = refillBinding(order, stock, actor.body().physicalEpoch());
                if (binding.isEmpty() || !binding.orElseThrow().address().equals(FrontierV3ActorResourceSlots.address(order.actorId(), body, order.actorSlot()))
                        || !plainStack(FrontierV3ActorResourceSlots.get(body, order.actorSlot()), binding.orElseThrow(), part.quantity())) return Optional.empty();
                return Optional.of(new ActorItemTransferStep(observation, source, actor.body().physicalEpoch(), -1, binding.orElseThrow().quantity()));
            }
            var asset = stock.state().mobile().get(attached.containerId());
            var entity = level.getEntity(ActorBodyId.entityId(stock.state().owner().world(), order.actorId()));
            if (asset == null || !asset.actorId().equals(order.actorId()) || !(entity instanceof net.minecraft.world.entity.animal.horse.Donkey donkey)
                    || !FrontierV3ActorCarrierComposition.declaredBy(donkey).filter(value -> value.actorId().equals(order.actorId()) && value.epoch() == actor.body().physicalEpoch()).isPresent())
                return Optional.empty();
            var physical = FrontierV3PhysicalContainer.attached(attached.containerId(), asset.stackSlots(), donkey);
            if (!physical.declared()) return Optional.empty();
            if (held != null) {
                var binding = refillBinding(order, stock, actor.body().physicalEpoch());
                if (binding.isEmpty() || !(binding.orElseThrow().address() instanceof PhysicalStackAddress.ContainerSlot at)
                        || !at.slot().containerId().equals(attached.containerId()) || at.slot().slot() >= asset.stackSlots()
                        || !plainStack(physical.inventory().getItem(at.slot().slot()), binding.orElseThrow(), part.quantity())) return Optional.empty();
                return Optional.of(new ActorItemTransferStep(observation, source, actor.body().physicalEpoch(), at.slot().slot(), binding.orElseThrow().quantity()));
            }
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
    private static Optional<PhysicalStackBinding> refillBinding(ActorContainerItemOrder order, PersistentResourceStock.Indexed stock, long epoch) {
        var part = (ActorContainerItemOrder.Portion.Fungible) order.portion();
        if (!(order.actorSlot() instanceof ActorItemSlot.Pocket || order.actorSlot() instanceof ActorItemSlot.AttachedStorage)) return Optional.empty();
        var target = new ActorResourceLoadTarget(part.destinationAccountId(), order.actorId(), part.destinationCustody(), part.itemKind(), order.actorSlot(), 64);
        if (!target.admits(stock.state().resources(), stock.state().owner().subject(), part.quantity())) return Optional.empty();
        var held = stock.state().resources().accounts().get(target.account());
        var bindings = stock.bindings().getOrDefault(target.account(), List.of());
        if (held == null || bindings.size() != 1) return Optional.empty();
        var binding = bindings.getFirst();
        return binding.authorityEpoch() == epoch && binding.itemKind().equals(target.item()) && binding.lotQuantities().equals(held.lotQuantities())
                && binding.claimQuantities().equals(held.claimQuantities()) ? Optional.of(binding) : Optional.empty();
    }
    private static boolean plainStack(ItemStack actual, PhysicalStackBinding binding, int added) {
        return actual.getCount() == binding.quantity() && binding.quantity() + added <= actual.getMaxStackSize()
                && BuiltInRegistries.ITEM.getKey(actual.getItem()).toString().equals(binding.itemKind())
                && ItemStack.isSameItemSameComponents(actual, new ItemStack(actual.getItem(), actual.getCount()));
    }

}
