package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import java.util.*;

/** Creates finite declared endowments once; later inventory changes belong to their resource owners. */
final class FrontierV3InitialSourceContent {
    record Source(ContainerRecord container, ContainerSurface surface, Map<Integer, ItemStack> slots, String fingerprint,
            Optional<CanonicalOwnerId> stockOwner) {
        Source {
            Objects.requireNonNull(stockOwner);
            stockOwner.ifPresent(owner -> {
                if (owner.kind() != CanonicalOwnerId.Kind.RESOURCE_CUSTODY || !owner.subject().equals(container.ownerId()))
                    throw new IllegalArgumentException("initial source has a foreign declared stock owner");
            });
        }
    }
    private final List<Source> sources;
    private final Map<SubjectId, Source> byId;
    private final Map<Long, List<SubjectId>> byColumn;
    private final java.util.concurrent.ConcurrentLinkedQueue<SubjectId> continuations = new java.util.concurrent.ConcurrentLinkedQueue<>();
    private final Set<SubjectId> continuationQueued = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private int cursor;
    private boolean serveContinuation = true;
    private FrontierV3OwnedStockSources presenter;
    void bind(FrontierV3OwnedStockSources presenter) {
        if (this.presenter != null) throw new IllegalStateException("initial source presenter bound twice");
        this.presenter = Objects.requireNonNull(presenter);
    }
    List<Source> declarations() { return sources; }
    Source require(SubjectId id) { return Objects.requireNonNull(byId.get(id), "undeclared initial source"); }
    /** Readiness carries only this declared source address, never an image or authority. */
    void ready(SubjectId id) {
        require(id);
        if (continuationQueued.add(id)) continuations.offer(id);
    }
    boolean changed(net.minecraft.world.level.ChunkPos column) {
        var local = byColumn.getOrDefault(column.toLong(), List.of());
        local.forEach(this::ready); return !local.isEmpty();
    }
    FrontierV3InitialSourceContent(ServerLevel level, WorldId world, List<ExactEquipmentGenesis> equipment, List<ResourceStockGenesis> stock) {
        var declarations = new TreeMap<SubjectId, ResourceStockGenesis.Source>();
        for (var resource : stock) for (var source : resource.sources()) declare(declarations, source);
        for (var item : equipment) declare(declarations, new ResourceStockGenesis.Source(item.container(), item.surface(), item.custody()));
        var owners = new HashMap<SubjectId, CanonicalOwnerId>();
        for (var resource : stock) for (var source : resource.sources()) {
            var owner = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.RESOURCE_CUSTODY, resource.settlement());
            var previous = owners.putIfAbsent(source.container().id(), owner);
            if (previous != null && !previous.equals(owner)) throw new IllegalArgumentException("initial source has competing stock owners");
        }
        var plans = new ArrayList<Source>();
        for (var source : declarations.values()) {
            var record = source.container(); var slots = new TreeMap<Integer, ItemStack>();
            for (var item : equipment) if (item.container().id().equals(record.id())) {
                int slot = ((InventoryCustody.ContainerSlot)item.item().custody()).slot();
                if (slots.put(slot, FrontierV3OwnedExactAddress.materializedStack(item.owner(world), item.item())) != null)
                    throw new IllegalArgumentException("initial exact items overlap");
            }
            for (var resource : stock) for (var account : resource.resources().accounts().values()) {
                if (!(account.custody() instanceof ResourceCustody.Container custody) || !custody.containerId().equals(record.id())) continue;
                var quantities = new TreeMap<String, Integer>();
                account.lotQuantities().forEach((id, count) -> quantities.merge(resource.resources().lots().get(id).itemKind(), count, Math::addExact));
                var excluded = new HashSet<>(slots.keySet());
                for (int slot = 0; slot < record.slotCount(); slot++) if (!record.compartmentLayout().slots(custody.section()).contains(slot)) excluded.add(slot);
                record.fungibleLayout().project(quantities, record.slotCount(), excluded, Set.of()).forEach((slot, value) -> {
                    var stack = FrontierV3FungibleItemStacks.stack(value.itemKind(), value.quantity());
                    if (stack.getCount() > stack.getMaxStackSize()) throw new IllegalArgumentException("initial stock exceeds native stack size");
                    slots.put(slot, stack);
                });
            }
            var tag = new CompoundTag(); tag.putString("world", world.value()); tag.putString("container", record.id().value());
            tag.putInt("capacity", record.slotCount()); var layout = new ListTag();
            slots.forEach((slot, stack) -> { var row = new CompoundTag(); row.putInt("slot", slot); row.put("item", stack.save(level.registryAccess())); layout.add(row); });
            tag.put("slots", layout);
            plans.add(new Source(record, source.surface(), Collections.unmodifiableMap(slots), FrontierV3OperationFingerprint.of(tag), Optional.ofNullable(owners.get(record.id()))));
        }
        sources = List.copyOf(plans); var index = new LinkedHashMap<SubjectId, Source>(); sources.forEach(source -> index.put(source.container().id(), source)); byId = Map.copyOf(index);
        byColumn = sources.stream().collect(java.util.stream.Collectors.groupingBy(source -> {
            var position = source.surface().position(); return net.minecraft.world.level.ChunkPos.asLong(position.x() >> 4, position.z() >> 4);
        }, java.util.stream.Collectors.mapping(source -> source.container().id(), java.util.stream.Collectors.toUnmodifiableList())));
    }
    private static void declare(Map<SubjectId, ResourceStockGenesis.Source> sources, ResourceStockGenesis.Source source) {
        var previous = sources.putIfAbsent(source.container().id(), source);
        if (previous != null && !previous.equals(source)) throw new IllegalArgumentException("initial stock has conflicting source declarations");
    }
    Set<Integer> occupiedSlots(SubjectId container) { return Objects.requireNonNull(byId.get(container), "unknown initial source").slots().keySet(); }
    String diagnostic(ServerLevel level) {
        var ledger = FrontierV3InitialSourceLedger.get(level); int initialized = 0, conflicted = 0;
        for (var source : sources) {
            var entry = ledger.find(source.container().id(), source.fingerprint());
            if (entry.isPresent()) { if (entry.orElseThrow().initialized()) initialized++; else conflicted++; }
        }
        return " initialSources=" + sources.size() + " initialized=" + initialized + " conflicted=" + conflicted;
    }
    boolean ready(ServerLevel level, SubjectId container) {
        var source = byId.get(container);
        if (source != null && source.stockOwner().isPresent() && (presenter == null || !presenter.ready(source.stockOwner().orElseThrow(), container))) return false;
        return source == null || FrontierV3InitialSourceLedger.get(level).find(container, source.fingerprint()).filter(FrontierV3InitialSourceLedger.Entry::initialized).isPresent();
    }
    void advance(ServerLevel level, FrontierV3PhysicalTransitionBudget budget, int limit) {
        if (sources.isEmpty()) return;
        var ledger = FrontierV3InitialSourceLedger.get(level);
        for (int count = 0; count < Math.min(limit, sources.size()) && budget.tryStart(); count++) {
            // Completed I/O/owner replies resume their own source. Alternate with
            // ordinary discovery so a steady ready stream cannot starve unloads.
            var selected = serveContinuation ? continuations.poll() : null;
            serveContinuation = !serveContinuation;
            Source source;
            if (selected != null) { continuationQueued.remove(selected); source = require(selected); }
            else { cursor = Math.floorMod(cursor, sources.size()); source = sources.get(cursor++); }
            var id = source.container().id();
            if (source.stockOwner().isPresent()) {
                if (presenter != null) presenter.advance(level, source);
                continue;
            }
            if (ledger.find(id, source.fingerprint()).isPresent()) continue;
            var p = source.surface().position();
            var physical = FrontierV3FixedContainerProviders.inspect(level, new BlockPos(p.x(), p.y(), p.z()), source.container())
                    .filter(FrontierV3PhysicalContainer::declared).orElse(null);
            if (physical != null) initialize(ledger, source, physical.inventory());
        }
    }
    static boolean initialize(FrontierV3InitialSourceLedger ledger, Source source, Container inventory) {
        return ledger.initialize(source.container().id(), source.fingerprint(), () -> {
            if (inventory.getContainerSize() != source.container().slotCount()) throw new IllegalArgumentException("initial provider capacity changed");
            boolean arranged = matches(source, inventory);
            if (!inventory.isEmpty() && !arranged) return false;
            if (!arranged) source.slots().forEach((slot, stack) -> inventory.setItem(slot, stack.copy()));
            inventory.setChanged(); return true;
        });
    }
    static boolean matches(Source source, Container inventory) {
        // A supplied layout may put fungibles in different free slots; quantities and compartments still must agree.
        var expected = new TreeMap<String, Integer>(); var actual = new TreeMap<String, Integer>();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            var value = inventory.getItem(slot); var planned = source.slots().getOrDefault(slot, ItemStack.EMPTY);
            if (FrontierV3ExactItemPresentation.marked(planned)) { if (!ItemStack.matches(value, planned)) return false; continue; }
            if (FrontierV3ExactItemPresentation.marked(value)) return false;
            var section = source.container().compartmentLayout().sectionAt(slot).value();
            if (!planned.isEmpty()) expected.merge(section + "/" + net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(planned.getItem()), planned.getCount(), Math::addExact);
            if (!value.isEmpty()) {
                if (!ItemStack.isSameItemSameComponents(value, new ItemStack(value.getItem()))) return false;
                actual.merge(section + "/" + net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(value.getItem()), value.getCount(), Math::addExact);
            }
        }
        return expected.equals(actual);
    }
}
