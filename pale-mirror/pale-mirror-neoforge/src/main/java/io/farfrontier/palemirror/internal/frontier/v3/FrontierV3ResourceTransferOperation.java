package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId;
import io.farfrontier.palemirror.frontier.v3.model.ownership.ResourceStockChange;
import io.farfrontier.palemirror.frontier.v3.model.ownership.ResourceStockGenesis;
import io.farfrontier.palemirror.frontier.v3.model.ownership.ResourceStockTransferScope;
import io.farfrontier.palemirror.frontier.v3.persistence.ResourceStockCodec;
import java.util.*;
import java.util.function.BiPredicate;
import java.util.function.BooleanSupplier;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.horse.Donkey;
import net.minecraft.world.item.ItemStack;

/** The existing bounded stack mutation, admitted by one persistent stock intention.
 * No legacy world, job selection or canonical command journal enters this boundary. */
final class FrontierV3ResourceTransferOperation {
    static final FrontierV3OperationReceipt.Protocol PROTOCOL = FrontierV3OperationReceipt.Protocol.NATIVE_INVENTORY_TRANSFER;
    record Images(List<FungiblePhysicalObservation.Stack> source, List<FungiblePhysicalObservation.Stack> destination) {
        Images { source = List.copyOf(source); destination = List.copyOf(destination); }
    }
    record Transfer(FrontierV3OperationReceipt.Declaration declaration,
            List<FrontierV3MinecraftOperation.Participant> participants, FrontierV3ActorItemTransfer.FungibleStep stacks,
            BooleanSupplier sourceBefore, BooleanSupplier sourceAfter, Images images) {
        FrontierV3MinecraftOperation.Result apply(ServerLevel level, BooleanSupplier admitted) {
            return FrontierV3MinecraftOperation.apply(level, declaration, participants,
                    () -> admitted.getAsBoolean() && sourceBefore.getAsBoolean() && stacks.before(),
                    FrontierV3NativeEffect.observed(stacks::apply), () -> sourceAfter.getAsBoolean() && stacks.after());
        }
    }
    private FrontierV3ResourceTransferOperation() { }

    static String key(ResourceStockChange.Prepared request) {
        var operation = request.operation(); var producer = operation.producer();
        return producer.world().value() + "|" + producer.kind().wireTag() + "|" + producer.subject().value()
                + "|" + operation.kind().wireTag() + "|" + operation.sequence();
    }
    static String fingerprint(ResourceStockChange.Prepared request) {
        var tag = new CompoundTag(); tag.putByteArray("resourceTransfer", ResourceStockCodec.event(request));
        return FrontierV3OperationFingerprint.of(tag);
    }
    /** Expected postimage is usable as a consequence ONLY after the exact native
     * operation proves application. The unresolved stock owner still retains its
     * exclusive account preimage, including source slots untouched by this take. */
    static Images images(ResourceStockChange.Transfer request, List<PhysicalStackBinding> beforeSource, List<PhysicalStackBinding> beforeDestination) {
        var order = containerOrder(request);
        var portion = (ActorContainerItemOrder.Portion.Fungible) order.portion();
        var source = image(beforeSource, portion.sourceAccountId(), request.step().sourceEpoch());
        var destination = image(beforeDestination, portion.destinationAccountId(), request.step().destinationEpoch());
        for (var slice : request.step().source()) {
            var stack = source.get(slice.address());
            if (stack == null || stack.quantity() != slice.before() || !stack.itemKind().equals(portion.itemKind()))
                throw new IllegalArgumentException("resource transfer lost its exact retained source slice");
            if (slice.before() == slice.moved()) source.remove(slice.address());
            else source.put(slice.address(), new FungiblePhysicalObservation.Stack(slice.address(), stack.itemKind(), slice.before() - slice.moved()));
        }
        var target = address(request);
        var old = destination.get(target);
        if ((old == null ? 0 : old.quantity()) != request.step().destinationBefore() || old != null && !old.itemKind().equals(portion.itemKind()))
            throw new IllegalArgumentException("resource transfer changed its retained destination stack");
        destination.put(target, new FungiblePhysicalObservation.Stack(target, portion.itemKind(), Math.addExact(request.step().destinationBefore(), portion.quantity())));
        return new Images(List.copyOf(source.values()), List.copyOf(destination.values()));
    }
    private static LinkedHashMap<PhysicalStackAddress,FungiblePhysicalObservation.Stack> image(List<PhysicalStackBinding> bindings,
            io.farfrontier.palemirror.frontier.v3.api.SubjectId account, long epoch) {
        var result = new LinkedHashMap<PhysicalStackAddress,FungiblePhysicalObservation.Stack>();
        for (var binding : bindings) {
            if (!binding.accountId().equals(account) || binding.authorityEpoch() != epoch
                    || result.put(binding.address(), new FungiblePhysicalObservation.Stack(binding.address(), binding.itemKind(), binding.quantity())) != null)
                throw new IllegalArgumentException("resource transfer has a foreign or repeated preimage");
        }
        return result;
    }
    static Transfer prepare(ServerLevel level, ResourceStockChange.Transfer request, ResourceStockGenesis.Source source,
            FrontierV3PhysicalContainer storage, Mob resident, List<PhysicalStackBinding> beforeSource, List<PhysicalStackBinding> beforeDestination,
            BiPredicate<InventoryCustody.ContainerSlot,ItemStack> exactItem) {
        var order = containerOrder(request); var body = FrontierV3ActorCarrierComposition.declaredBy(resident).orElseThrow();
        var custody = ResourceStockTransferScope.container(order);
        boolean packed = order.actorSlot() instanceof ActorItemSlot.AttachedStorage;
        boolean taking = order.direction() == ActorContainerItemOrder.Direction.TAKE;
        if (!source.container().id().equals(custody.containerId()) || !storage.containerId().equals(custody.containerId()) || !storage.declared()
                || source.custody().authorityEpoch() != (taking ? request.step().sourceEpoch() : request.step().destinationEpoch())
                || resident.level() != level || !resident.getUUID().equals(ActorBodyId.entityId(request.target().world(), order.actorId()))
                || !body.actorId().equals(order.actorId()) || body.epoch() != request.actuation().body().physicalEpoch()
                || body.kind() != (packed ? ActorKind.PACK_ANIMAL : ActorKind.RESIDENT) || body.owner() != FrontierV3ActorCarrierComposition.Owner.ACTOR_BODY
                || body.representation() != FrontierV3ActorCarrierComposition.Representation.LIVE_BODY)
            throw new IllegalArgumentException("resource transfer lacks its exact native storage/body incarnation");
        return prepare(level, request, storage, resident, beforeSource, beforeDestination, exactItem,
                source.container().compartmentLayout().slots(custody.section()), storage.persistence().get());
    }
    static Transfer prepareMobile(ServerLevel level, ResourceStockChange.Transfer request, FrontierV3PhysicalContainer storage, Donkey donor, Mob recipient,
            List<PhysicalStackBinding> beforeSource, List<PhysicalStackBinding> beforeDestination, BiPredicate<InventoryCustody.ContainerSlot, ItemStack> exactItem) {
        var mobile = request.mobile().orElseThrow(); var source = mobile.source();
        var declaration = FrontierV3ActorCarrierComposition.declaredBy(donor).orElseThrow();
        if (!declaration.actorId().equals(source.carrier().body().actorId()) || declaration.epoch() != source.epoch()
                || !storage.containerId().equals(source.custody().containerId()) || !storage.declared()
                || !recipient.getUUID().equals(ActorBodyId.entityId(request.target().world(), request.order().actorId())))
            throw new IllegalArgumentException("mobile transfer changed its native donor or recipient incarnation");
        var slots = new HashSet<Integer>();
        for (var binding : beforeSource) {
            if (!(binding.address() instanceof PhysicalStackAddress.ContainerSlot address) || !address.slot().containerId().equals(storage.containerId())
                    || address.slot().slot() < 0 || address.slot().slot() >= source.slots() || binding.authorityEpoch() != source.epoch())
                throw new IllegalArgumentException("mobile transfer source has another compartment slot or body epoch");
            slots.add(address.slot().slot());
        }
        return prepare(level, request, storage, recipient, beforeSource, beforeDestination, exactItem, slots, FrontierV3OperationEntityParticipant.current(donor, source.epoch()));
    }
    private static Transfer prepare(ServerLevel level, ResourceStockChange.Transfer request, FrontierV3PhysicalContainer storage, Mob resident,
            List<PhysicalStackBinding> beforeSource, List<PhysicalStackBinding> beforeDestination, BiPredicate<InventoryCustody.ContainerSlot, ItemStack> exactItem,
            Set<Integer> slots, FrontierV3MinecraftOperation.Participant sourceParticipant) {
        var order = containerOrder(request); var body = FrontierV3ActorCarrierComposition.declaredBy(resident).orElseThrow();
        if (resident.level() != level || !body.actorId().equals(order.actorId()) || body.epoch() != request.actuation().body().physicalEpoch()
                || body.owner() != FrontierV3ActorCarrierComposition.Owner.ACTOR_BODY || body.representation() != FrontierV3ActorCarrierComposition.Representation.LIVE_BODY)
            throw new IllegalArgumentException("resource transfer changed its native recipient body");
        boolean taking = order.direction() == ActorContainerItemOrder.Direction.TAKE;
        var images = images(request, beforeSource, beforeDestination);
        var original = (taking ? beforeSource : beforeDestination).stream().map(binding -> new FungiblePhysicalObservation.Stack(binding.address(), binding.itemKind(), binding.quantity())).toList();
        FrontierV3PhysicalContainer attached = null;
        if (order.actorSlot() instanceof ActorItemSlot.AttachedStorage cargo) {
            if (!(resident instanceof Donkey donkey) || !cargo.containerId().value().equals(resident.getPersistentData().getString(FrontierV3ExactItemPresentation.CONTAINER_ID_KEY)))
                throw new IllegalArgumentException("pack transfer lost its declared attached container");
            attached = FrontierV3PhysicalContainer.attached(cargo.containerId(), 15, donkey);
        }
        var stacks = new FrontierV3ActorItemTransfer.FungibleStep(order, storage, attached, resident, resident.getUUID(),
                request.step().source(), request.step().destinationSlot(), request.step().destinationBefore());
        var participants = List.of(sourceParticipant, FrontierV3OperationEntityParticipant.current(resident, body.epoch()));
        var declaration = new FrontierV3OperationReceipt.Declaration(PROTOCOL, request.target().subject(), key(request), fingerprint(request),
                participants.stream().map(FrontierV3MinecraftOperation.Participant::identity).collect(java.util.stream.Collectors.toSet()));
        return new Transfer(declaration, participants, stacks,
                () -> matches(storage, slots, original, exactItem), () -> matches(storage, slots, taking ? images.source() : images.destination(), exactItem), images);
    }
    private static boolean matches(FrontierV3PhysicalContainer storage, Set<Integer> slots,
            List<FungiblePhysicalObservation.Stack> expected, BiPredicate<InventoryCustody.ContainerSlot,ItemStack> exactItem) {
        var remaining = new HashMap<PhysicalStackAddress,FungiblePhysicalObservation.Stack>();
        expected.forEach(stack -> remaining.put(stack.address(), stack));
        for (int slot : slots) {
            var physical = new InventoryCustody.ContainerSlot(storage.containerId(), slot);
            var stack = remaining.remove(new PhysicalStackAddress.ContainerSlot(physical));
            var actual = storage.inventory().getItem(slot);
            if (stack == null) {
                if (!actual.isEmpty() && !exactItem.test(physical, actual)) return false;
            } else if (actual.getCount() != stack.quantity() || !BuiltInRegistries.ITEM.getKey(actual.getItem()).toString().equals(stack.itemKind())
                    || !ItemStack.isSameItemSameComponents(actual, new ItemStack(actual.getItem(), actual.getCount()))) return false;
        }
        return remaining.isEmpty();
    }
    private static PhysicalStackAddress address(ResourceStockChange.Transfer request) {
        var order = containerOrder(request);
        if (order.direction() == ActorContainerItemOrder.Direction.PLACE)
            return new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(order.containerEndpoint().containerId(), request.step().destinationSlot()));
        return switch (request.order().actorSlot()) {
            case ActorItemSlot.Hand hand -> new PhysicalStackAddress.ActorHand(request.order().actorId(),
                    ActorBodyId.entityId(request.target().world(), request.order().actorId()), hand.hand());
            case ActorItemSlot.Pocket pocket -> new PhysicalStackAddress.ActorPocket(request.order().actorId(),
                    ActorBodyId.entityId(request.target().world(), request.order().actorId()), pocket.index());
            case ActorItemSlot.AttachedStorage attached -> new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(attached.containerId(), request.step().destinationSlot()));
        };
    }
    private static ActorContainerItemOrder containerOrder(ResourceStockChange.Transfer request) {
        if (!(request.order() instanceof ActorContainerItemOrder order)
                || !(order.containerEndpoint() instanceof ActorContainerItemOrder.ContainerEndpoint.FungibleContainer
                    || order.containerEndpoint() instanceof ActorContainerItemOrder.ContainerEndpoint.FungibleStation)
                || !(order.portion() instanceof ActorContainerItemOrder.Portion.Fungible portion))
            throw new IllegalArgumentException("resource transfer needs its declared personal/container schema");
        ResourceStockTransferScope.container(order);
        boolean taking = order.direction() == ActorContainerItemOrder.Direction.TAKE;
        var carried = order.actorSlot() instanceof ActorItemSlot.AttachedStorage attached ? new ResourceCustody.Container(attached.containerId()) : new ResourceCustody.Actor(order.actorId());
        boolean destinationSlot = order.actorSlot() instanceof ActorItemSlot.AttachedStorage ? request.step().destinationSlot() >= 0 && request.step().destinationSlot() < 15 : request.step().destinationSlot() == -1;
        if (!(taking ? portion.destinationCustody() : portion.sourceCustody()).equals(carried)
                || taking && (!destinationSlot || request.step().destinationBefore() != 0
                    || request.step().destinationEpoch() != request.actuation().body().physicalEpoch())
                || !taking && (request.step().destinationSlot() < 0 || request.step().sourceEpoch() != request.actuation().body().physicalEpoch()))
            throw new IllegalArgumentException("resource transfer lost its actual body direction or destination slot");
        return order;
    }
}
