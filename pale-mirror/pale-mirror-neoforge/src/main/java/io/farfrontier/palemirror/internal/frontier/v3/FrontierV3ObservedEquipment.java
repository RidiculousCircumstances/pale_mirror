package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.component.CustomData;
import io.farfrontier.palemirror.frontier.v3.persistence.ExactEquipmentOwnerCodec;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

/** Bounded ingress of existing native tools into the shared exact-item owner directory.
 * It neither creates a stack nor assigns a borrower. Unknown/custom items remain untouched. */
final class FrontierV3ObservedEquipment {
    private static final String DECLARATION_KEY = "pm_v3_observed_equipment";
    private record Source(FrontierV3SecurityOwners.ResourceHandle stock, ResourceStockGenesis.Source storage) { }
    private final FrontierV3SecurityOwners.Bindings owners;
    private final List<Source> sources;
    private final Map<Long, List<Source>> columns = new HashMap<>();
    private final FrontierBootstrap bootstrap;
    private final Supplier<WorldRegistration> registration;
    private final Function<ExactEquipmentOrigin, CompletableFuture<FrontierV3SecurityOwners.CreationReceipt>> admit;
    private final Predicate<SubjectId> ready;
    private final Runnable wake;
    private final Map<SubjectId, CompletableFuture<FrontierV3SecurityOwners.CreationReceipt>> pending = new HashMap<>();
    private static final class Cursor { int source, slot; List<Source> selection = List.of(); }
    private final Cursor ordinary = new Cursor(), headers = new Cursor();
    FrontierV3ObservedEquipment(FrontierBootstrap bootstrap, FrontierV3SecurityOwners.Bindings owners,
            Supplier<WorldRegistration> registration, Function<ExactEquipmentOrigin, CompletableFuture<FrontierV3SecurityOwners.CreationReceipt>> admit,
            Predicate<SubjectId> ready, Runnable wake) {
        this.bootstrap = bootstrap; this.owners = owners; this.registration = registration; this.admit = admit; this.ready = ready; this.wake = wake;
        sources = owners.resources().values().stream().flatMap(stock -> stock.sources.values().stream()
                .filter(source -> source.container().storage().isPresent()).map(source -> new Source(stock, source)))
                .sorted(Comparator.comparing(source -> source.storage().container().id())).toList();
        sources.forEach(source -> { var p = source.storage().surface().position();
            columns.computeIfAbsent(new net.minecraft.world.level.ChunkPos(p.x() >> 4, p.z() >> 4).toLong(), ignored -> new ArrayList<>()).add(source); });
    }
    void advance(ServerLevel level, FrontierV3PhysicalTransitionBudget budget) {
        var completed = pending.entrySet().iterator();
        while (completed.hasNext() && budget.tryStart()) {
            var entry = completed.next();
            if (entry.getValue().isDone()) { entry.getValue().join(); completed.remove(); }
        }
        scan(level, budget, ordinary, false);
    }
    void admitSourceHeaders(ServerLevel level, FrontierV3PhysicalTransitionBudget budget) { scan(level, budget, headers, true); }
    private void scan(ServerLevel level, FrontierV3PhysicalTransitionBudget budget, Cursor cursor, boolean headersOnly) {
        var visible = new TreeMap<SubjectId, Source>();
        FrontierV3PhysicalDemand.forEachRequestedChunk(level, column -> columns.getOrDefault(column.toLong(), List.of())
                .forEach(source -> visible.put(source.storage().container().id(), source)));
        var selection = List.copyOf(visible.values());
        if (!selection.equals(cursor.selection)) {
            var resume = cursor.selection.isEmpty() ? null : cursor.selection.get(cursor.source).storage().container().id();
            cursor.source = 0; cursor.slot = 0; cursor.selection = selection;
            if (resume != null && !selection.isEmpty()) {
                while (cursor.source < selection.size() && selection.get(cursor.source).storage().container().id().compareTo(resume) < 0) cursor.source++;
                cursor.source %= selection.size();
            }
        }
        for (int count = 0; count < 64 && !selection.isEmpty() && budget.tryStart(); count++) {
            var source = selection.get(cursor.source); var storage = source.storage(); var p = storage.surface().position();
            var physical = headersOnly || ready.test(storage.container().id()) ? FrontierV3FixedContainerProviders.inspect(level,
                    new BlockPos(p.x(), p.y(), p.z()), storage.container()).filter(FrontierV3PhysicalContainer::declared).orElse(null) : null;
            if (physical == null) { nextSource(cursor); continue; }
            if (cursor.slot >= physical.inventory().getContainerSize()) { nextSource(cursor); continue; }
            int slot = cursor.slot++; var actual = physical.inventory().getItem(slot);
            if (actual.isEmpty()) continue;
            if (FrontierV3OwnedExactAddress.declared(actual)) {
                acknowledge(level, source, slot, actual, physical.inventory()); continue;
            }
            if (headersOnly || pending.size() >= 128 || FrontierV3ExactItemPresentation.marked(actual) || actual.getCount() != 1
                    || !actual.isDamageableItem() || actual.getDamageValue() >= actual.getMaxDamage()) continue;
            var kind = BuiltInRegistries.ITEM.getKey(actual.getItem()).toString();
            if (bootstrap.ruleset().tools().find(kind).isEmpty() || !representable(actual)) continue;
            var id = new SubjectId("observed-equipment:" + UUID.randomUUID());
            var item = new ExactItemStack(id, source.stock().owner.subject(), kind, 1,
                    new InventoryCustody.ContainerSlot(storage.container().id(), slot), new ItemCondition(actual.getMaxDamage(), actual.getDamageValue()));
            var origin = new ObservedEquipmentOrigin(registration.get(), new ExactEquipmentGenesis(item, storage.container(), storage.surface(), storage.custody()));
            // Native identity is installed once on this existing instance. Normal exact-menu
            // handling holds unknown owner addresses until the asynchronous registration arrives.
            FrontierV3ExactItemPresentation.bindExactItemId(actual, id); FrontierV3OwnedExactAddress.bind(actual, itemOwner(origin));
            var declaration = new ExactEquipmentOwnerRecord.Initialized(origin.registration(), origin, origin.initial(bootstrap.worldId()));
            CustomData.update(DataComponents.CUSTOM_DATA, actual, tag -> tag.putByteArray(DECLARATION_KEY, ExactEquipmentOwnerCodec.event(declaration)));
            FrontierV3ExactItemPresentation.markPendingIngress(actual); physical.inventory().setChanged();
            var future = admit.apply(origin); pending.put(id, future); future.whenComplete((ignored, error) -> wake.run());
        }
    }
    private CanonicalOwnerId itemOwner(ObservedEquipmentOrigin origin) { return origin.owner(bootstrap.worldId()); }
    private void nextSource(Cursor cursor) { cursor.source = (cursor.source + 1) % cursor.selection.size(); cursor.slot = 0; }
    static boolean registrationPending(FrontierV3SecurityOwners.Bindings owners, net.minecraft.world.Container inventory) {
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            var stack = inventory.getItem(slot);
            if (FrontierV3ExactItemPresentation.pendingIngress(stack) && FrontierV3OwnedExactAddress.declared(stack)
                    && !owners.equipment().containsKey(FrontierV3OwnedExactAddress.read(stack).subject())) return true;
        }
        return false;
    }
    static boolean representable(ItemStack actual) {
        var basic = new ItemStack(actual.getItem()); basic.setDamageValue(actual.getDamageValue());
        return ItemStack.isSameItemSameComponents(actual, basic);
    }
    private void acknowledge(ServerLevel level, Source source, int slot, ItemStack actual, net.minecraft.world.Container inventory) {
        if (!FrontierV3ExactItemPresentation.pendingIngress(actual)) return;
        var container = source.storage().container().id();
        var owner = FrontierV3OwnedExactAddress.read(actual); var handle = owners.equipment().get(owner.subject());
        var future = pending.get(owner.subject());
        if (future != null && !future.isDone()) return;
        if (future != null) { future.join(); pending.remove(owner.subject()); }
        if (handle == null && future == null && pending.size() < 128) {
            var data = actual.get(DataComponents.CUSTOM_DATA).copyTag();
            if (!data.contains(DECLARATION_KEY, net.minecraft.nbt.Tag.TAG_BYTE_ARRAY)) return;
            ExactEquipmentOwnerRecord record;
            try { record = ExactEquipmentOwnerCodec.event(data.getByteArray(DECLARATION_KEY)); }
            catch (IllegalArgumentException | java.io.UncheckedIOException invalid) { return; }
            if (!(record instanceof ExactEquipmentOwnerRecord.Initialized declaration) || !(declaration.source() instanceof ObservedEquipmentOrigin origin)
                    || !declaration.world().equals(registration.get()) || !declaration.initial().owner().equals(owner)
                    || !origin.container().equals(source.storage().container()) || !origin.surface().equals(source.storage().surface())
                    || !origin.source().custody().equals(source.storage().custody()) || !origin.item().economicOwnerId().equals(source.stock().owner.subject())
                    || !origin.item().custody().equals(new InventoryCustody.ContainerSlot(container, slot))
                    || !FrontierV3ExactItemPresentation.exactMatch(actual, origin.item())) return;
            var retry = admit.apply(origin); pending.put(owner.subject(), retry); retry.whenComplete((ignored, error) -> wake.run()); return;
        }
        var state = handle == null || handle.failed() ? null : handle.state().orElse(null);
        if (state == null || !(handle.seed instanceof ObservedEquipmentOrigin) || state.retired()
                || !state.owner().equals(owner) || !state.item().custody().equals(new InventoryCustody.ContainerSlot(container, slot))
                || !FrontierV3ExactItemPresentation.exactMatch(actual, state.item())) return;
        FrontierV3ExactItemPresentation.clearPendingIngress(actual);
        CustomData.update(DataComponents.CUSTOM_DATA, actual, tag -> tag.remove(DECLARATION_KEY)); inventory.setChanged();
        io.farfrontier.palemirror.PaleMirrorMod.LOGGER.info("PMV3_NATIVE_EQUIPMENT_ADMITTED owner={} container={} slot={} damage={}/{} tick={}",
                owner, container, slot, state.item().condition().damage(), state.item().condition().maximumDamage(), level.getGameTime());
    }
}
