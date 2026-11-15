package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;

/** Current stock image under a frozen source load. No quantity, title or exact-item mutation. */
final class FrontierV3StockSourceProjection {
    private FrontierV3StockSourceProjection() { }
    static boolean plain(ItemStack stack) { return stack.isEmpty() || ItemStack.isSameItemSameComponents(stack, new ItemStack(stack.getItem())); }
    static Map<Integer, FungiblePhysicalObservation.Stack> plainImage(Container inventory, SubjectId container) {
        var image = new HashMap<Integer, FungiblePhysicalObservation.Stack>();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            var actual = inventory.getItem(slot); if (actual.isEmpty() || FrontierV3ExactItemPresentation.marked(actual)) continue;
            if (!plain(actual)) throw new IllegalArgumentException("source has foreign item components");
            image.put(slot, new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(container, slot)),
                    BuiltInRegistries.ITEM.getKey(actual.getItem()).toString(), actual.getCount()));
        }
        return Map.copyOf(image);
    }
    static Map<Integer, ItemStack> current(FrontierV3InitialSourceContent.Source plan, ResourceStockState stock,
            Container inventory, FrontierV3SecurityOwners.Bindings owners, boolean first) {
        var record = plan.container();
        if (!plan.stockOwner().equals(Optional.of(stock.owner())) || inventory.getContainerSize() != record.slotCount())
            throw new IllegalArgumentException("source projection has another owner or native capacity");
        var result = new TreeMap<Integer, ItemStack>();
        // Unchanged exact slots belong to their independent owners. Never clear
        // or replace them as a side effect of projecting fungible stock.
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            var actual = inventory.getItem(slot); if (FrontierV3ExactItemPresentation.marked(actual)) result.put(slot, actual.copy());
        }
        if (first) plan.slots().forEach((slot, initial) -> {
            var id = FrontierV3ExactItemPresentation.itemId(initial).orElse(null); if (id == null || result.containsKey(slot)) return;
            var handle = owners.equipment().get(id); var exact = handle == null ? null : handle.state().orElse(null);
            if (exact != null && !exact.retired() && exact.item().custody().equals(new InventoryCustody.ContainerSlot(record.id(), slot)))
                result.put(slot, FrontierV3OwnedExactAddress.materializedStack(exact.owner(), exact.item()));
        });
        for (var account : stock.resources().accounts().values()) {
            if (!(account.custody() instanceof ResourceCustody.Container custody) || !custody.containerId().equals(record.id())) continue;
            var quantities = new TreeMap<String, Integer>();
            account.lotQuantities().forEach((id, count) -> quantities.merge(stock.resources().lots().get(id).itemKind(), count, Math::addExact));
            var excluded = new HashSet<>(result.keySet());
            for (int slot = 0; slot < record.slotCount(); slot++) if (!record.compartmentLayout().slots(custody.section()).contains(slot)) excluded.add(slot);
            record.fungibleLayout().project(quantities, record.slotCount(), excluded, Set.of()).forEach((slot, value) ->
                    result.put(slot, FrontierV3FungibleItemStacks.stack(value.itemKind(), value.quantity())));
        }
        return result;
    }
    static void apply(FrontierV3InitialSourceContent.Source plan, ResourceStockState stock, ResourceStockSource loading,
            Container inventory, FrontierV3SecurityOwners.Bindings owners) {
        var load = loading.loading().orElseThrow();
        boolean first = load.predecessor() == ResourceStockSource.Phase.NEVER_WRITTEN;
        var actual = plainImage(inventory, plan.container().id());
        var desired = current(plan, stock, inventory, owners, first);
        var after = new HashMap<Integer, FungiblePhysicalObservation.Stack>();
        desired.forEach((slot, stack) -> {
            if (!stack.isEmpty() && !FrontierV3ExactItemPresentation.marked(stack)) after.put(slot,
                    new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(plan.container().id(), slot)),
                            BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(), stack.getCount()));
        });
        var before = new HashMap<Integer, FungiblePhysicalObservation.Stack>();
        for (var binding : loading.savedImage()) {
            var address = (PhysicalStackAddress.ContainerSlot) binding.address();
            before.put(address.slot().slot(), new FungiblePhysicalObservation.Stack(address, binding.itemKind(), binding.quantity()));
        }
        boolean matches = actual.equals(after) || (first ? actual.isEmpty() || initialPlain(plan).equals(actual) : actual.equals(before));
        if (!matches) throw new IllegalArgumentException("source native predecessor differs from its saved or already projected image");
        for (var entry : desired.entrySet()) {
            var stack = entry.getValue();
            if (entry.getKey() < 0 || entry.getKey() >= inventory.getContainerSize() || stack.getCount() > Math.min(stack.getMaxStackSize(), inventory.getMaxStackSize())
                    || !ItemStack.matches(inventory.getItem(entry.getKey()), stack) && !inventory.canPlaceItem(entry.getKey(), stack))
                throw new IllegalArgumentException("source provider cannot hold its complete current stock image");
        }
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            var value = desired.getOrDefault(slot, ItemStack.EMPTY);
            if (!ItemStack.matches(inventory.getItem(slot), value)) inventory.setItem(slot, value.copy());
        }
        if (!plainImage(inventory, plan.container().id()).equals(after)) throw new IllegalArgumentException("source provider changed the projected quantity");
        inventory.setChanged();
    }
    private static Map<Integer, FungiblePhysicalObservation.Stack> initialPlain(FrontierV3InitialSourceContent.Source plan) {
        var image = new HashMap<Integer, FungiblePhysicalObservation.Stack>();
        plan.slots().forEach((slot, stack) -> {
            if (!stack.isEmpty() && !FrontierV3ExactItemPresentation.marked(stack)) image.put(slot,
                    new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(plan.container().id(), slot)),
                            BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(), stack.getCount()));
        });
        return image;
    }
}
