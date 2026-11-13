package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId;
import io.farfrontier.palemirror.frontier.v3.model.ownership.ResourceStockChange;
import io.farfrontier.palemirror.frontier.v3.model.ownership.ResourceStockGenesis;
import io.farfrontier.palemirror.frontier.v3.persistence.ResourceStockCodec;
import java.util.*;
import java.util.function.BiPredicate;
import java.util.function.BooleanSupplier;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.npc.Villager;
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
            return FrontierV3MinecraftOperation.applyDeferred(level, declaration, participants,
                    () -> admitted.getAsBoolean() && sourceBefore.getAsBoolean() && stacks.before(),
                    FrontierV3NativeEffect.observed(stacks::apply), () -> sourceAfter.getAsBoolean() && stacks.after());
        }
    }
    private FrontierV3ResourceTransferOperation() { }

    static String key(ResourceStockChange.Transfer request) {
        var operation = request.operation(); var producer = operation.producer();
        return producer.world().value() + "|" + producer.kind().wireTag() + "|" + producer.subject().value()
                + "|" + operation.kind().wireTag() + "|" + operation.sequence();
    }
    static String fingerprint(ResourceStockChange.Transfer request) {
        var tag = new CompoundTag(); tag.putByteArray("resourceTransfer", ResourceStockCodec.event(request));
        return FrontierV3OperationFingerprint.of(tag);
    }
    /** Expected postimage is usable as a consequence ONLY after the exact native
     * operation proves application. The unresolved stock owner still retains its
     * exclusive account preimage, including source slots untouched by this take. */
    static Images images(ResourceStockChange.Transfer request, List<PhysicalStackBinding> before) {
        var order = containerOrder(request);
        var portion = (ActorContainerItemOrder.Portion.Fungible) order.portion();
        var source = new LinkedHashMap<PhysicalStackAddress,FungiblePhysicalObservation.Stack>();
        for (var binding : before) {
            if (!binding.accountId().equals(portion.sourceAccountId()) || binding.authorityEpoch() != request.step().sourceEpoch()
                    || source.put(binding.address(), new FungiblePhysicalObservation.Stack(binding.address(), binding.itemKind(), binding.quantity())) != null)
                throw new IllegalArgumentException("resource take has a foreign or repeated source preimage");
        }
        for (var slice : request.step().source()) {
            var stack = source.get(slice.address());
            if (stack == null || stack.quantity() != slice.before() || !stack.itemKind().equals(portion.itemKind()))
                throw new IllegalArgumentException("resource take lost its exact retained source slice");
            if (slice.before() == slice.moved()) source.remove(slice.address());
            else source.put(slice.address(), new FungiblePhysicalObservation.Stack(slice.address(), stack.itemKind(), slice.before() - slice.moved()));
        }
        var destination = address(request);
        return new Images(List.copyOf(source.values()), List.of(new FungiblePhysicalObservation.Stack(destination, portion.itemKind(), portion.quantity())));
    }
    static Transfer prepare(ServerLevel level, ResourceStockChange.Transfer request, ResourceStockGenesis.Source source,
            FrontierV3PhysicalContainer storage, Villager resident, List<PhysicalStackBinding> before,
            BiPredicate<InventoryCustody.ContainerSlot,ItemStack> exactItem) {
        var order = containerOrder(request); var body = FrontierV3ActorCarrierComposition.declaredBy(resident).orElseThrow();
        var portion = (ActorContainerItemOrder.Portion.Fungible) order.portion();
        var custody = (ResourceCustody.Container) portion.sourceCustody();
        if (!source.container().id().equals(custody.containerId()) || !storage.containerId().equals(custody.containerId()) || !storage.declared()
                || source.custody().authorityEpoch() != request.step().sourceEpoch()
                || resident.level() != level || !resident.getUUID().equals(ActorBodyId.entityId(request.target().world(), order.actorId()))
                || !body.actorId().equals(order.actorId()) || body.epoch() != request.actuation().body().physicalEpoch()
                || body.kind() != ActorKind.RESIDENT || body.owner() != FrontierV3ActorCarrierComposition.Owner.ACTOR_BODY
                || body.representation() != FrontierV3ActorCarrierComposition.Representation.LIVE_BODY)
            throw new IllegalArgumentException("resource take lacks its exact native storage/body incarnation");
        var images = images(request, before);
        var original = before.stream().map(binding -> new FungiblePhysicalObservation.Stack(binding.address(), binding.itemKind(), binding.quantity())).toList();
        var slots = source.container().compartmentLayout().slots(custody.section());
        var stacks = new FrontierV3ActorItemTransfer.FungibleStep(order, storage, resident, resident.getUUID(),
                request.step().source(), request.step().destinationSlot(), request.step().destinationBefore());
        var participants = List.of(storage.persistence().get(), FrontierV3OperationEntityParticipant.current(resident, body.epoch()));
        var declaration = new FrontierV3OperationReceipt.Declaration(PROTOCOL, request.target().subject(), key(request), fingerprint(request),
                participants.stream().map(FrontierV3MinecraftOperation.Participant::identity).collect(java.util.stream.Collectors.toSet()));
        return new Transfer(declaration, participants, stacks,
                () -> matches(storage, slots, original, exactItem), () -> matches(storage, slots, images.source(), exactItem), images);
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
        return switch (request.order().actorSlot()) {
            case ActorItemSlot.Hand hand -> new PhysicalStackAddress.ActorHand(request.order().actorId(),
                    ActorBodyId.entityId(request.target().world(), request.order().actorId()), hand.hand());
            case ActorItemSlot.Pocket pocket -> new PhysicalStackAddress.ActorPocket(request.order().actorId(),
                    ActorBodyId.entityId(request.target().world(), request.order().actorId()), pocket.index());
            default -> throw new IllegalArgumentException("personal resource take requires its declared body slot");
        };
    }
    private static ActorContainerItemOrder containerOrder(ResourceStockChange.Transfer request) {
        if (!(request.order() instanceof ActorContainerItemOrder order) || !(order.containerEndpoint() instanceof ActorContainerItemOrder.ContainerEndpoint.FungibleContainer)
                || !(order.portion() instanceof ActorContainerItemOrder.Portion.Fungible portion) || !(portion.sourceCustody() instanceof ResourceCustody.Container)
                || order.actorSlot() instanceof ActorItemSlot.AttachedStorage || request.step().destinationSlot() != -1 || request.step().destinationBefore() != 0
                || request.step().destinationEpoch() != request.actuation().body().physicalEpoch())
            throw new IllegalArgumentException("resource take needs its explicitly adopted warehouse/personal-slot schema");
        return order;
    }
}
