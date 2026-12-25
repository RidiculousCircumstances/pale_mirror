package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.expedition.TransportAsset;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.animal.horse.Donkey;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;

/** The stock owner's mobile-container port of the common fatality continuation.
 * Body declarations select the compartment; neither work nor cargo kind selects it. */
final class FrontierV3AttachedStockDeath {
    private FrontierV3AttachedStockDeath() { }
    static boolean settled(ServerLevel level, FrontierV3SecurityOwners.ResourceHandle owner, FrontierV3OwnedStockNative service,
            TransportAsset asset, ActorBodyDied death, FrontierV3OperationReceipt fatality, FrontierV3BodyResourceSnapshot snapshot,
            Set<PhysicalStackAddress.ContainerSlot> accounted) {
        var read = owner == null ? null : owner.read().orElse(null); if (read == null || snapshot.attached().isEmpty()) return false;
        var image = FrontierV3StoredAttachedStorage.load(snapshot.attached());
        if (!image.containerId().equals(asset.containerId())) throw new IllegalStateException("fatality changed its declared attached compartment");
        var completed = new HashSet<PhysicalStackAddress.ContainerSlot>();
        for (var request : read.nativeIntentions()) if (request.effect() instanceof ResourceStockNativeEffect.AttachedCorpseDrop drop
                && drop.death().equals(death) && drop.fatalityTicket().equals(fatality.ticket()) && drop.fatalitySequence() == fatality.sequence()) {
            var terminal = read.state().nativeEffects().closed().get(request.operation().sequence());
            if (!(terminal instanceof ResourceStockNativeChange.Closed closed) || closed.observed().outcome() != ResourceStockChange.Outcome.APPLIED) return false;
            for (var binding : drop.bindings()) {
                var address = (PhysicalStackAddress.ContainerSlot) binding.address(); var observed = image.slots().get(address.slot().slot());
                if (observed.empty() || observed.count() != binding.quantity() || !observed.itemKind().equals(binding.itemKind())) return false;
                if (!completed.add(address)) throw new IllegalStateException("competing corpse accounts used one attached slot");
            }
        }
        for (var account : read.accounts()) if (account.custody().equals(new ResourceCustody.Container(asset.containerId())) && !account.lotQuantities().isEmpty()) {
            var bindings = read.bindings().getOrDefault(account.id(), List.of());
            if (bindings.isEmpty() || !account.claimQuantities().isEmpty() || read.busyAccounts().contains(account.id())) return false;
            var body = level.getEntity(ActorBodyId.entityId(owner.owner.world(), asset.actorId()));
            if (!(body instanceof Donkey corpse) || corpse.isAlive()) return false;
            var physical = FrontierV3PhysicalContainer.attached(asset.containerId(), asset.stackSlots(), corpse);
            if (!physical.declared() || !physical.provenance().equals(image.provenance())) return false;
            var source = FrontierV3OperationEntityParticipant.current(corpse, death.body().physicalEpoch());
            if (!fatality.declaration().participants().equals(Set.of(source.identity())) || !fatality.applied().equals(fatality.declaration().participants())) return false;
            var portions = new ArrayList<ResourceStockNativeEffect.DropPortion>();
            for (var binding : bindings) {
                if (!(binding.address() instanceof PhysicalStackAddress.ContainerSlot address) || !address.slot().containerId().equals(asset.containerId())
                        || binding.authorityEpoch() != death.body().physicalEpoch() || address.slot().slot() >= image.slots().size() || completed.contains(address)) return false;
                var observed = image.slots().get(address.slot().slot());
                if (observed.empty() || observed.count() != binding.quantity() || !observed.itemKind().equals(binding.itemKind())
                        || !FrontierV3OwnedStockNativeEffects.matches(physical.inventory().getItem(address.slot().slot()), binding)) return false;
                var carrier = UUID.nameUUIDFromBytes((owner.owner.world().value() + "/stock-death/" + fatality.ticket() + "/" + account.id().value() + "/" + address.slot().slot()).getBytes(StandardCharsets.UTF_8));
                var detached = new ItemEntity(level, corpse.getX(), corpse.getY() + .25, corpse.getZ(), physical.inventory().getItem(address.slot().slot()).copy()); detached.setUUID(carrier);
                long incarnation = FrontierV3OperationEntityParticipant.birth(detached).identity().incarnation();
                portions.add(new ResourceStockNativeEffect.DropPortion(address.slot().slot(), binding.quantity(), carrier, incarnation,
                        new BlockPosition(corpse.getBlockX(), corpse.getBlockY(), corpse.getBlockZ())));
            }
            service.begin(owner, new ResourceStockNativeEffect.AttachedCorpseDrop(account, bindings, asset, death, fatality.ticket(), fatality.sequence(), source.identity().incarnation(), portions));
            return false;
        }
        for (var address : completed) if (!accounted.add(address)) throw new IllegalStateException("competing stock owners settled one attached corpse slot");
        return true;
    }
    static Optional<FrontierV3OwnedStockOperation.Attempt> attempt(ServerLevel level, FrontierV3SecurityOwners.ResourceHandle owner, ResourceStockNativeEffect.AttachedCorpseDrop request) {
        var body = level.getEntity(ActorBodyId.entityId(owner.owner.world(), request.asset().actorId()));
        if (!(body instanceof Donkey corpse) || corpse.isAlive()) return Optional.empty();
        var inventory = FrontierV3PhysicalContainer.attached(request.asset().containerId(), request.asset().stackSlots(), corpse);
        if (!inventory.declared()) return Optional.empty();
        var source = FrontierV3OperationEntityParticipant.current(corpse, request.death().body().physicalEpoch());
        if (source.identity().incarnation() != request.sourceIncarnation()) return Optional.empty();
        var fatality = FrontierV3OperationLedger.get(level).find(request.fatalityTicket()).orElse(null);
        if (fatality == null || fatality.sequence() != request.fatalitySequence() || !fatality.declaration().participants().equals(Set.of(source.identity()))
                || !fatality.applied().equals(fatality.declaration().participants())) return Optional.empty();
        var participants = new ArrayList<FrontierV3MinecraftOperation.Participant>(); participants.add(source);
        var before = new HashMap<Integer, ItemStack>(); var drops = new LinkedHashMap<Integer, ItemEntity>();
        for (var portion : request.portions()) {
            var binding = request.bindings().stream().filter(value -> ((PhysicalStackAddress.ContainerSlot) value.address()).slot().slot() == portion.slot()).findFirst().orElseThrow();
            var stack = inventory.inventory().getItem(portion.slot()).copy();
            if (!FrontierV3OwnedStockNativeEffects.matches(stack, binding) || level.getEntity(portion.carrier()) != null) return Optional.empty();
            var p = portion.position(); var drop = new ItemEntity(level, p.x() + .5, p.y() + .25, p.z() + .5, stack.copy());
            drop.setUUID(portion.carrier()); drop.setDefaultPickUpDelay(); drop.getPersistentData().putLong(FrontierV3NativeObjectIdentity.LIFETIME, portion.incarnation());
            new FrontierV3OwnedGroundAddress(owner.owner, portion.account(), portion.carrier(), 1, portion.incarnation()).bind(drop);
            participants.add(FrontierV3OperationEntityParticipant.birth(drop)); before.put(portion.slot(), stack); drops.put(portion.slot(), drop);
        }
        return Optional.of(new FrontierV3OwnedStockOperation.Attempt(participants,
                () -> !corpse.isAlive() && level.getEntity(corpse.getUUID()) == corpse && before.entrySet().stream()
                        .allMatch(entry -> ItemStack.matches(entry.getValue(), inventory.inventory().getItem(entry.getKey())))
                        && drops.values().stream().allMatch(drop -> level.getEntity(drop.getUUID()) == null),
                FrontierV3NativeEffect.observed(() -> {
                    for (var entry : drops.entrySet()) {
                        if (!level.addFreshEntity(entry.getValue())) return false;
                        if (level.getEntity(entry.getValue().getUUID()) != entry.getValue() || entry.getValue().isRemoved()
                                || !ItemStack.matches(entry.getValue().getItem(), before.get(entry.getKey()))
                                || !ItemStack.matches(inventory.inventory().getItem(entry.getKey()), before.get(entry.getKey()))) return false;
                        inventory.inventory().setItem(entry.getKey(), ItemStack.EMPTY);
                    }
                    inventory.inventory().setChanged(); return true;
                }), () -> drops.entrySet().stream().allMatch(entry -> inventory.inventory().getItem(entry.getKey()).isEmpty()
                        && level.getEntity(entry.getValue().getUUID()) == entry.getValue() && !entry.getValue().isRemoved() && ItemStack.matches(entry.getValue().getItem(), before.get(entry.getKey())))));
    }
}
