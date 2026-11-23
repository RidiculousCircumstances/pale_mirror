package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId;
import io.farfrontier.palemirror.frontier.v3.model.expedition.TransportAsset;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.horse.Donkey;
import net.minecraft.world.item.ItemStack;

/** Shared body/container boundary. Stock owners retain every quantity; this
 * adapter projects a private body or compares observed inventory, never repairs live stock. */
final class FrontierV3OwnedAttachedStock {
    private record Cell(SubjectId account, String item, int quantity, long epoch) { }
    private record Account(CustodyAccount value, FungibleResourceLedger ledger, List<PhysicalStackBinding> bindings) { }
    private record Image(TransportAsset asset, Map<Integer, Cell> cells) {
        Image { cells = Map.copyOf(cells); }
        ItemStack stack(int slot) {
            var cell = cells.get(slot);
            return cell == null ? ItemStack.EMPTY : new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(cell.item())), cell.quantity());
        }
        List<FungiblePhysicalObservation.Stack> observed(SubjectId account, FrontierV3PhysicalContainer physical) {
            var result = new ArrayList<FungiblePhysicalObservation.Stack>();
            for (int slot = 0; slot < asset.stackSlots(); slot++) {
                var actual = physical.inventory().getItem(slot);
                if (!ItemStack.matches(actual, stack(slot))) throw new IllegalArgumentException("attached inventory differs from retained custody");
                var cell = cells.get(slot);
                if (cell != null && cell.account().equals(account)) result.add(new FungiblePhysicalObservation.Stack(
                        new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(asset.containerId(), slot)), cell.item(), cell.quantity()));
            }
            return List.copyOf(result);
        }
    }
    private FrontierV3OwnedAttachedStock() { }
    private static Optional<Image> image(FrontierV3SecurityOwners.Bindings owners, TransportAsset asset) {
        if (!FrontierV3OwnedBodyStock.idle(owners, asset.actorId())) return Optional.empty();
        var accounts = new TreeMap<SubjectId, Account>();
        for (var handle : owners.stockInputs(asset.actorId())) {
            var read = handle.read().orElseThrow();
            for (var account : read.accounts()) if (account.custody().equals(new ResourceCustody.Container(asset.containerId())) && !account.lotQuantities().isEmpty()) {
                if (accounts.putIfAbsent(account.id(), new Account(account, read.state().resources(), read.bindings().getOrDefault(account.id(), List.of()))) != null)
                    return Optional.empty();
            }
        }
        var cells = new HashMap<Integer, Cell>();
        // Retain saved physical slots first. Reconstructed bodies may not repack
        // cargo into different slots while a saved native image still exists.
        for (var account : accounts.values()) for (var binding : account.bindings()) {
            if (!(binding.address() instanceof PhysicalStackAddress.ContainerSlot slot) || !slot.slot().containerId().equals(asset.containerId())
                    || slot.slot().slot() < 0 || slot.slot().slot() >= asset.stackSlots()
                    || cells.putIfAbsent(slot.slot().slot(), new Cell(account.value().id(), binding.itemKind(), binding.quantity(), binding.authorityEpoch())) != null)
                return Optional.empty();
        }
        for (var account : accounts.values()) {
            var totals = new TreeMap<String, Integer>();
            account.value().lotQuantities().forEach((lot, count) -> totals.merge(account.ledger().lots().get(lot).itemKind(), count, Math::addExact));
            if (!account.bindings().isEmpty()) {
                var retained = new TreeMap<String, Integer>();
                account.bindings().forEach(binding -> retained.merge(binding.itemKind(), binding.quantity(), Math::addExact));
                if (!retained.equals(totals)) return Optional.empty();
                continue;
            }
            for (var item : totals.entrySet()) {
                int remaining = item.getValue();
                int maximum = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(item.getKey()))).getMaxStackSize();
                while (remaining > 0) {
                    int slot = 0; while (slot < asset.stackSlots() && cells.containsKey(slot)) slot++;
                    if (slot >= asset.stackSlots() || maximum < 1) return Optional.empty();
                    int count = Math.min(remaining, maximum); cells.put(slot, new Cell(account.value().id(), item.getKey(), count, 0)); remaining -= count;
                }
            }
        }
        return Optional.of(new Image(asset, cells));
    }
    static FrontierV3NativeEffect.Admission prepareBirth(ServerLevel level, FrontierV3SecurityOwners.Bindings owners, ResidentAuthorityState authority, Mob body) {
        var asset = owners.attachedStorage(authority.owner().subject()).orElse(null);
        if (asset == null) {
            if (body instanceof Donkey) throw new IllegalStateException("private pack body has no declared attached stock");
            return FrontierV3NativeEffect.Admission.READY;
        }
        var declaration = FrontierV3ActorCarrierComposition.declaredBy(body).orElse(null);
        if (!(body instanceof Donkey donkey) || declaration == null || !declaration.actorId().equals(asset.actorId()))
            throw new IllegalStateException("private attached-stock body changed its actor or carrier kind");
        var expected = image(owners, asset).orElse(null);
        if (expected == null) return FrontierV3NativeEffect.Admission.waiting("ATTACHED_STOCK_PUBLICATION");
        if (level.getEntity(body.getUUID()) != null || expected.cells().values().stream().anyMatch(cell -> cell.epoch() >= declaration.epoch()))
            return FrontierV3NativeEffect.Admission.waiting("ATTACHED_STOCK_PRIOR_INCARNATION");
        var physical = FrontierV3PhysicalContainer.attached(asset.containerId(), asset.stackSlots(), donkey);
        for (int slot = 0; slot < asset.stackSlots(); slot++) {
            var actual = physical.inventory().getItem(slot);
            if (!actual.isEmpty() && !ItemStack.matches(actual, expected.stack(slot)))
                throw new IllegalStateException("private attached-stock slot conflicts with its owned image");
        }
        var metadata = body.getPersistentData();
        metadata.putString(FrontierV3ExactItemPresentation.CONTAINER_ID_KEY, asset.containerId().value());
        metadata.putString(FrontierV3ReferenceContainerCustodyExecutor.REPLICA_PROVENANCE_KEY, ReferenceContainerCustody.provenance(asset.containerId()));
        for (int slot = 0; slot < asset.stackSlots(); slot++) physical.inventory().setItem(slot, expected.stack(slot));
        return FrontierV3NativeEffect.Admission.READY;
    }
    static boolean departureReady(FrontierV3SecurityOwners.Bindings owners, FrontierV3ActorBodyDeparture departure) {
        var asset = owners.attachedStorage(departure.identity().actorId()).orElse(null);
        if (asset == null) return departure.attachedStorage().isEmpty();
        var expected = image(owners, asset).orElse(null); var saved = departure.attachedStorage().orElse(null);
        if (expected == null || saved == null || !saved.containerId().equals(asset.containerId())
                || !saved.provenance().equals(ReferenceContainerCustody.provenance(asset.containerId()))
                || expected.cells().values().stream().anyMatch(cell -> cell.epoch() > departure.identity().epoch())) return false;
        for (int slot = 0; slot < asset.stackSlots(); slot++) {
            var cell = expected.cells().get(slot); var actual = saved.slots().get(slot);
            if (cell == null ? !actual.empty() : actual.empty() || !actual.itemKind().equals(cell.item()) || actual.count() != cell.quantity()) return false;
        }
        return true;
    }
    static String diagnostic(ServerLevel level, FrontierV3SecurityOwners.Bindings owners, SubjectId actor) {
        var asset = owners.attachedStorage(actor).orElse(null); if (asset == null) return "";
        var carried = new TreeMap<String, Integer>(); var ground = new TreeMap<String, Integer>(); var nativeGround = new TreeMap<String, Integer>();
        int nativeGroundEntities = 0;
        for (var stock : owners.stockInputs(actor)) {
            var read = stock.read().orElse(null); if (read == null) continue;
            for (var account : read.accounts()) {
                if (account.custody().equals(new ResourceCustody.Container(asset.containerId()))) account.lotQuantities().forEach((lot, count) ->
                        carried.merge(read.state().resources().lots().get(lot).itemKind(), count, Math::addExact));
                if (account.custody() instanceof ResourceCustody.Ground position) {
                    account.lotQuantities().forEach((lot, count) -> ground.merge(read.state().resources().lots().get(lot).itemKind(), count, Math::addExact));
                    var entity = level.getEntity(position.entityId());
                    if (entity instanceof net.minecraft.world.entity.item.ItemEntity item && !item.isRemoved() && FrontierV3OwnedGroundAddress.declared(item)) {
                        nativeGround.merge(BuiltInRegistries.ITEM.getKey(item.getItem().getItem()).toString(), item.getItem().getCount(), Math::addExact); nativeGroundEntities++;
                    }
                }
            }
        }
        var physical = new TreeMap<String, Integer>(); var body = level.getEntity(ActorBodyId.entityId(owners.world(), actor));
        if (body instanceof Donkey donkey) FrontierV3StoredAttachedStorage.capture(asset, donkey).ifPresent(image -> image.slots().forEach(slot -> {
            if (!slot.empty()) physical.merge(slot.itemKind(), slot.count(), Math::addExact);
        }));
        var json = new com.google.gson.JsonObject(); var gson = new com.google.gson.Gson();
        json.add("attachedCanonicalItems", gson.toJsonTree(carried)); json.add("attachedNativeItems", gson.toJsonTree(physical));
        json.add("attachedHomeGroundItems", gson.toJsonTree(ground)); json.add("attachedHomeNativeGroundItems", gson.toJsonTree(nativeGround));
        json.addProperty("attachedHomeNativeGroundEntities", nativeGroundEntities);
        var encoded = json.toString(); return "," + encoded.substring(1, encoded.length() - 1);
    }
    static ResourceStockLayout observe(ServerLevel level, FrontierV3SecurityOwners.Bindings owners,
            Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> actors, CustodyAccount account, List<PhysicalStackBinding> before) {
        if (!(account.custody() instanceof ResourceCustody.Container container)) return null;
        var asset = owners.attachedContainer(container.containerId()).orElse(null); if (asset == null) return null;
        var handle = actors.get(asset.actorId()); var owner = handle == null ? null : handle.bodyView().map(view -> view.state()).orElse(null);
        var body = level.getEntity(ActorBodyId.entityId(owners.world(), asset.actorId()));
        if (owner == null || !(body instanceof Donkey donkey) || !FrontierV3ActorBodyRecognition.recorded(level, owner.body(), body)) return null;
        var declaration = FrontierV3ActorCarrierComposition.declaredBy(body).orElseThrow(); var expected = image(owners, asset).orElse(null);
        if (expected == null || account.lotQuantities().isEmpty()) return null;
        var physical = FrontierV3PhysicalContainer.attached(asset.containerId(), asset.stackSlots(), donkey);
        var source = new ResourceStockLayout.Attached(new ResourceStockLayout.Actor(new ActorBodyId(asset.actorId(), declaration.epoch()), owner), container, asset.stackSlots());
        return new ResourceStockLayout(account, before, source, expected.observed(account.id(), physical));
    }
}
