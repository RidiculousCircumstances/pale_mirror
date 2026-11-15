package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Native station consequence with its complete input-port preimage. There is
 * no actor, representative stack, ground carrier or invented entity incarnation. */
public record StationStockNative(StationStockUse use, ResourceStockLayout.Container authority,
        List<PhysicalStackBinding> bindings) implements ResourceStockNativeEffect {
    public StationStockNative {
        Objects.requireNonNull(use); Objects.requireNonNull(authority); bindings = List.copyOf(bindings);
        if (!authority.custody().equals(use.expected().custody()) || bindings.isEmpty() || bindings.size() > 9
                || bindings.stream().map(PhysicalStackBinding::id).distinct().count() != bindings.size()
                || bindings.stream().map(PhysicalStackBinding::address).distinct().count() != bindings.size()
                || bindings.stream().anyMatch(binding -> !binding.accountId().equals(use.expected().id()) || binding.authorityEpoch() != authority.epoch()
                    || !(binding.address() instanceof PhysicalStackAddress.ContainerSlot slot) || !slot.slot().containerId().equals(use.station().containerId())
                    || !use.station().compartmentLayout().slots(authority.custody().section()).contains(slot.slot().slot()))
                || use instanceof StationStockUse.Fuel fuel && fuel.burn().authorityEpoch() != authority.epoch())
            throw new IllegalArgumentException("native station use lacks its complete declared port/epoch");
    }
    @Override public CustodyAccount expected() { return use.expected(); }
    @Override public Set<SubjectId> accounts() { return use.accounts(); }
    @Override public Set<SubjectId> containers() { return Set.of(use.station().containerId()); }
    @Override public Optional<SubjectId> actor() { return Optional.empty(); }
    @Override public void requireScope(CanonicalOwnerId owner) {
        if (!authority.stock().equals(owner) || !use.producer().world().equals(owner.world())) throw new IllegalArgumentException("station use belongs to another stock owner");
    }
    @Override public void requirePreimage(CanonicalOwnerId owner, FungibleResourceLedger resources) {
        requireScope(owner);
        if (!expected().equals(resources.accounts().get(expected().id())) || !new HashSet<>(bindings).equals(new HashSet<>(resources.bindingsAtAccount(expected().id()))))
            throw new IllegalArgumentException("station material changed before its native consequence");
        // Validate complete quantity arithmetic before allowing any Minecraft write.
        use.apply(owner, resources.releaseBindings(expected().id(), authority.epoch()));
    }
    public List<FungiblePhysicalObservation.Stack> before() {
        return bindings.stream().map(binding -> new FungiblePhysicalObservation.Stack(binding.address(), binding.itemKind(), binding.quantity())).toList();
    }
    /** The physical postimage belongs to this retained intention, including
     * after its stock debit. A newer resource publication cannot change it. */
    public List<FungiblePhysicalObservation.Stack> after() {
        var decrements = new HashMap<PhysicalStackAddress,Integer>();
        var remaining = new TreeMap<>(use.lots());
        for (var binding : bindings.stream().sorted(Comparator.comparing(PhysicalStackBinding::id)).toList()) {
            int moved = 0;
            for (var lot : remaining.keySet()) {
                int count = Math.min(remaining.get(lot), binding.lotQuantities().getOrDefault(lot, 0));
                remaining.put(lot, remaining.get(lot) - count); moved = Math.addExact(moved, count);
            }
            if (moved > 0) decrements.put(binding.address(), moved);
        }
        if (remaining.values().stream().anyMatch(count -> count != 0)) throw new IllegalArgumentException("station retained bindings do not contain its complete declared debit");
        var after = new ArrayList<FungiblePhysicalObservation.Stack>();
        for (var binding : bindings) {
            int quantity = binding.quantity() - decrements.getOrDefault(binding.address(), 0);
            if (quantity > 0) after.add(new FungiblePhysicalObservation.Stack(binding.address(), binding.itemKind(), quantity));
        }
        if (use instanceof StationStockUse.Recipe recipe) after.add(new FungiblePhysicalObservation.Stack(
                new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(use.station().containerId(), use.station().outputSlot())), recipe.output().itemKind(), recipe.output().quantity()));
        return List.copyOf(after);
    }
    @Override public FungibleResourceLedger apply(CanonicalOwnerId owner, FungibleResourceLedger resources) {
        requirePreimage(owner, resources); var after = after();
        var next = use.apply(owner, resources.releaseBindings(expected().id(), authority.epoch()));
        if (next.accounts().containsKey(expected().id())) next = next.rebind(expected().id(), authority.epoch(), FungiblePhysicalObservation.bind(next, expected().id(), authority.epoch(),
                after.stream().filter(stack -> stack.address() instanceof PhysicalStackAddress.ContainerSlot slot && use.station().compartmentLayout().slots(authority.custody().section()).contains(slot.slot().slot())).toList()));
        if (use instanceof StationStockUse.Recipe recipe) next = next.rebind(recipe.outputAccount(), authority.epoch(),
                FungiblePhysicalObservation.bind(next, recipe.outputAccount(), authority.epoch(), after.stream().filter(stack -> stack.address() instanceof PhysicalStackAddress.ContainerSlot slot
                    && slot.slot().slot() == use.station().outputSlot()).toList()));
        return next;
    }
}
