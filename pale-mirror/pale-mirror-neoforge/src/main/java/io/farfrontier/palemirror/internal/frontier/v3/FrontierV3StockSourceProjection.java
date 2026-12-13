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
            Container inventory, FrontierV3SecurityOwners.Bindings owners) {
        var record = plan.container();
        if (!plan.stockOwner().equals(Optional.of(stock.owner())) || inventory.getContainerSize() != record.slotCount())
            throw new IllegalArgumentException("source projection has another owner or native capacity");
        var result = new TreeMap<Integer, ItemStack>();
        for (var entry : currentExact(stock.owner(), record.id(), owners).slots().entrySet())
            result.put(entry.getKey(), FrontierV3OwnedExactAddress.materializedStack(entry.getValue().owner(), entry.getValue().item()));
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
        var actual = plainImage(inventory, plan.container().id());
        var desired = current(plan, stock, inventory, owners);
        var after = new HashMap<Integer, FungiblePhysicalObservation.Stack>();
        desired.forEach((slot, stack) -> {
            if (!stack.isEmpty() && !FrontierV3ExactItemPresentation.marked(stack)) after.put(slot,
                    new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(plan.container().id(), slot)),
                            BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(), stack.getCount()));
        });
        var desiredExact = currentExact(stock.owner(), plan.container().id(), owners);
        boolean matches = actual.equals(after) && matchesExact(inventory, desiredExact)
                || matchesPredecessor(plan, loading, inventory);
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
        if (!plainImage(inventory, plan.container().id()).equals(after) || !matchesExact(inventory, desiredExact))
            throw new IllegalArgumentException("source provider changed the projected inventory");
        inventory.setChanged();
    }
    /** Read-only predecessor comparison also closes a read that never became
     * live. It must not project into or mutate the saved inspection image. */
    static boolean matchesPredecessor(FrontierV3InitialSourceContent.Source plan, ResourceStockSource loading, Container inventory) {
        var actual = plainImage(inventory, plan.container().id());
        if (loading.loading().orElseThrow().predecessor() == ResourceStockSource.Phase.NEVER_WRITTEN)
            return (actual.isEmpty() || initialPlain(plan).equals(actual))
                    && (matchesExact(inventory, ContainerExactImage.empty(loading.owner(), loading.container())) || matchesInitialExact(plan, inventory));
        var before = new HashMap<Integer, FungiblePhysicalObservation.Stack>();
        for (var binding : loading.savedImage()) {
            var address = (PhysicalStackAddress.ContainerSlot) binding.address();
            before.put(address.slot().slot(), new FungiblePhysicalObservation.Stack(address, binding.itemKind(), binding.quantity()));
        }
        return actual.equals(before) && matchesExact(inventory, loading.savedExactImage());
    }
    static ContainerExactImage currentExact(CanonicalOwnerId source, SubjectId container, FrontierV3SecurityOwners.Bindings owners) {
        var stock = owners.resources().get(source.subject());
        return currentExact(source, container, owners, stock == null ? null : stock.state().orElse(null));
    }
    static ContainerExactImage currentExact(CanonicalOwnerId source, SubjectId container, FrontierV3SecurityOwners.Bindings owners,
            ResourceStockState stock) {
        var entries = new HashMap<Integer, ContainerExactImage.Entry>();
        var observed = new HashMap<SubjectId, Optional<ExactEquipmentState>>();
        for (var handle : owners.containerEquipment(container)) {
            var state = handle.state().orElseThrow(() -> new IllegalStateException("exact source owner has not recovered"));
            if (handle.failed()) throw new IllegalStateException("exact source owner stopped");
            observed.put(handle.owner.subject(), Optional.of(state));
        }
        // An adopted manufacture occupies its output until its exact owner has
        // recovered. Resolve each owner once even if recovery changed the
        // container index after it was read: current custody wins over birth.
        if (stock != null) {
            if (!stock.owner().equals(source)) throw new IllegalArgumentException("exact image has another stock owner");
            var uses = new ArrayList<StationStockUse>();
            stock.stationUses().values().forEach(value -> uses.add(value.use()));
            stock.nativeEffects().closed().values().stream().filter(value -> value instanceof ResourceStockNativeChange.Closed closed
                    && closed.observed().outcome() == ResourceStockChange.Outcome.APPLIED).map(value -> value.request().effect())
                    .filter(StationStockNative.class::isInstance).map(StationStockNative.class::cast).forEach(value -> uses.add(value.use()));
            for (var use : uses) if (use instanceof StationStockUse.Manufacture manufacture && manufacture.station().containerId().equals(container)) {
                var current = observed.computeIfAbsent(manufacture.output().id(), id -> {
                    var handle = owners.equipment().get(id);
                    if (handle == null) return Optional.empty();
                    if (handle.failed()) throw new IllegalStateException("exact source owner stopped");
                    return handle.state();
                });
                if (current.isEmpty()) {
                    var entry = new ContainerExactImage.Entry(new CanonicalOwnerId(source.world(), CanonicalOwnerId.Kind.EXACT_CUSTODY, manufacture.output().id()), manufacture.output());
                    var prior = entries.putIfAbsent(manufacture.station().outputSlot(), entry);
                    if (prior != null && !prior.equals(entry)) throw new IllegalArgumentException("unacknowledged equipment births share a source slot");
                }
            }
        }
        for (var state : observed.values().stream().flatMap(Optional::stream).toList()) {
            if (state.retired() || !(state.item().custody() instanceof InventoryCustody.ContainerSlot slot) || !slot.containerId().equals(container)) continue;
            var entry = new ContainerExactImage.Entry(state.owner(), state.item());
            var prior = entries.putIfAbsent(slot.slot(), entry);
            if (prior != null && !prior.equals(entry)) throw new IllegalArgumentException("exact owners share a source slot");
        }
        return new ContainerExactImage(source, container, entries);
    }
    static boolean matchesExact(Container inventory, ContainerExactImage image) {
        int observed = 0;
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            var actual = inventory.getItem(slot); if (!FrontierV3ExactItemPresentation.marked(actual)) continue;
            observed++; var expected = image.slots().get(slot);
            if (expected == null || !FrontierV3OwnedExactAddress.declared(actual) || !FrontierV3OwnedExactAddress.read(actual).equals(expected.owner())
                    || !ItemStack.matches(actual, FrontierV3OwnedExactAddress.materializedStack(expected.owner(), expected.item()))) return false;
        }
        return observed == image.slots().size();
    }
    private static boolean matchesInitialExact(FrontierV3InitialSourceContent.Source plan, Container inventory) {
        int observed = 0, expected = 0;
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            var actual = inventory.getItem(slot);
            if (FrontierV3ExactItemPresentation.marked(actual)) {
                observed++; var initial = plan.slots().get(slot);
                if (initial == null || !ItemStack.matches(actual, initial)) return false;
            }
        }
        for (var stack : plan.slots().values()) if (FrontierV3ExactItemPresentation.marked(stack)) expected++;
        return observed == expected;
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
