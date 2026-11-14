package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationFacts;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId;
import io.farfrontier.palemirror.frontier.v3.model.geometry.BlockInteractionReach;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentResourceStock;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;
import org.apache.pekko.actor.typed.*;
import org.apache.pekko.actor.typed.javadsl.AskPattern;
import org.apache.pekko.pattern.Patterns;

/** One client's retained stock transfer, inside the existing native guard executor.
 * Futures wake this continuation; none is joined before completion. */
final class FrontierV3OwnedResourceExecutor {
    record NativeAccess(ActorActuationFacts actor, ResourceStockGenesis.Source source, boolean serviceAdmitted) {
        boolean permitted(ResourceStockChange.Transfer request, Villager resident) {
            if (!(request.order() instanceof ActorContainerItemOrder order)) return false;
            var portion = (ActorContainerItemOrder.Portion.Fungible) order.portion();
            var container = source.container(); var surface = source.surface(); var custody = source.custody();
            return serviceAdmitted && actor.world().equals(request.target().world())
                    && FrontierV3ActorActuation.current(actor, request.actuation(), resident)
                    && ResourceStorageSelection.permitsWithdrawal(container, request.target().subject(), Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER))
                    && order.containerEndpoint().containerId().equals(container.id())
                    && portion.sourceCustody() instanceof ResourceCustody.Container storage
                    && storage.containerId().equals(container.id())
                    && container.storage().orElseThrow().endpoint().custody().equals(storage)
                    && surface.containerId().equals(container.id()) && surface.fixed() && surface.status() == ContainerSurfaceStatus.ACTIVE
                    && custody.status() == PhysicalCustodyLeaseStatus.ACQUIRED && custody.authorityEpoch() == request.step().sourceEpoch();
        }
        boolean ready(ResourceStockChange.Transfer request, Villager resident) {
            var station = request.order().station();
            return actor.location().supportingSurface().equals(station)
                    && BlockInteractionReach.VANILLA_ADULT_PEDESTRIAN.contains(station, source.surface().position())
                    && FrontierV3EquipmentServicePort.bodyAtAssignedStation(resident, station.support());
        }
    }
    record Access(PersistentResourceStock.Indexed read, Optional<NativeAccess> nativeAccess) { }
    interface Source {
        Optional<Access> current();
        boolean exactItem(InventoryCustody.ContainerSlot slot, ItemStack actual);
        default boolean stillAdmitted(ResourceStockChange.Prepared request) { return true; }
        default Optional<ActorActuationFacts> consumption(ResourceStockChange.Consume request) { return Optional.empty(); }
        default boolean consumptionAdmitted(ResourceStockChange.Consume request, Villager resident) { return false; }
    }
    enum Step { IDLE, WAITING_FACTS, WAITING_NATIVE, WAITING_CANONICAL, CONFLICT }
    private final CanonicalOwnerId owner, client;
    private final ActorRef<PersistentResourceStock.Command> resource;
    private final ActorSystem<?> system;
    private final Source source;
    private final Runnable ready;
    private final Duration timeout;
    private CompletableFuture<PersistentResourceStock.Receipt> reply;
    private Throwable failure;
    private java.util.UUID closingNative;

    FrontierV3OwnedResourceExecutor(CanonicalOwnerId owner, CanonicalOwnerId client, ActorRef<PersistentResourceStock.Command> resource,
            ActorSystem<?> system, Source source, Runnable ready, Duration timeout) {
        this.owner = Objects.requireNonNull(owner); this.client = Objects.requireNonNull(client); this.resource = Objects.requireNonNull(resource);
        this.system = Objects.requireNonNull(system); this.source = Objects.requireNonNull(source); this.ready = Objects.requireNonNull(ready); this.timeout = Objects.requireNonNull(timeout);
        if (owner.kind() != CanonicalOwnerId.Kind.RESOURCE_CUSTODY || !owner.world().equals(client.world())
                || timeout.isNegative() || timeout.isZero() || timeout.compareTo(Duration.ofSeconds(10)) > 0)
            throw new IllegalArgumentException("stock executor requires its declared owner/client and bounded timeout");
    }
    Optional<Throwable> failure() { return Optional.ofNullable(failure); }
    Step advance(ServerLevel level) {
        if (!level.getServer().isSameThread()) throw new IllegalStateException("owned stock execution outside server thread");
        if (reply != null) {
            if (!reply.isDone()) return Step.WAITING_CANONICAL;
            try {
                var received = reply.join();
                if (received.status() != PersistentResourceStock.Status.CURRENT || !received.state().owner().equals(owner))
                    throw new IllegalStateException("stock consequence refused or misaddressed: " + received.status());
                // The resource actor builds and publishes its own indexes. A
                // reply never rebuilds the ledger/indexes on the Minecraft thread.
                if(closingNative != null) { FrontierV3OperationLedger.get(level).forgetCheckpoint(closingNative); closingNative = null; }
                failure = null;
            } catch (CompletionException unavailable) { failure = unavailable.getCause(); return Step.WAITING_CANONICAL; }
            finally { reply = null; }
        }
        var access = source.current().orElse(null); if (access == null) return Step.WAITING_FACTS;
        var state = access.read().state();
        if (!state.owner().equals(owner)) throw new IllegalArgumentException("foreign stock executor read model");
        var pending = state.pending().get(client);
        if (pending == null) return Step.IDLE;
        if (client.kind() == CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY && pending.observed().isEmpty() && !source.stillAdmitted(pending.request())) {
            var request = pending.request();
            var protocol = request instanceof ResourceStockChange.Consume ? FrontierV3OperationReceipt.Protocol.MEAL_CONSUME : FrontierV3ResourceTransferOperation.PROTOCOL;
            var unused = FrontierV3MinecraftOperation.cancelUnusedOperation(level, protocol, owner.subject(), FrontierV3ResourceTransferOperation.key(request));
            if (unused.isPresent() && unused.orElseThrow().cancelledTicket().isEmpty()) {
                send(level, new ResourceStockChange.Unattempted(request, new CanonicalOwnerId(owner.world(), CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, request.actuation().body().actorId())));
                return Step.WAITING_CANONICAL;
            }
        }
        if (pending.request() instanceof ResourceStockChange.Consume request) return consume(level, pending, request);
        if (!(pending.request() instanceof ResourceStockChange.Transfer request)) return Step.IDLE;
        var observed = pending.observed().orElse(null);
        if (observed != null && observed.outcome() != ResourceStockChange.Outcome.AMBIGUOUS) return close(level, observed);
        var journal = FrontierV3OperationLedger.get(level);
        var retained = journal.find(FrontierV3ResourceTransferOperation.PROTOCOL, owner.subject(), FrontierV3ResourceTransferOperation.key(request)).orElse(null);
        var portion = (ActorContainerItemOrder.Portion.Fungible) request.order().portion();
        var before = access.read().bindings().getOrDefault(portion.sourceAccountId(), List.of());
        if (retained != null && valid(request, retained) && (retained.cancelled()
                || retained.applied().equals(retained.declaration().participants()) && FrontierV3MinecraftOperation.recoverOutcome(level, retained.ticket()))) {
            send(level, observation(request, retained, retained.cancelled() ? ResourceStockChange.Outcome.UNUSED : ResourceStockChange.Outcome.APPLIED,
                    retained.cancelled() ? null : FrontierV3ResourceTransferOperation.images(request, before)));
            return Step.WAITING_CANONICAL;
        }
        var physical = access.nativeAccess().orElse(null); if (physical == null) return Step.WAITING_FACTS;
        var position = physical.source().surface().position();
        var storage = FrontierV3FixedContainerProviders.inspect(level, new BlockPos(position.x(), position.y(), position.z()), physical.source().container())
                .filter(FrontierV3PhysicalContainer::declared).orElse(null);
        var entity = level.getEntity(ActorBodyId.entityId(owner.world(), request.actuation().body().actorId()));
        if (storage == null || !(entity instanceof Villager resident)) return Step.WAITING_FACTS;
        var body = FrontierV3ActorCarrierComposition.declaredBy(resident).orElse(null);
        if (body == null || body.epoch() != request.actuation().body().physicalEpoch()) return Step.WAITING_FACTS;
        var storageWrites=FrontierV3PersistentHosts.exactMenuMove(level);
        boolean disrupted=storageWrites!=null && storageWrites.disrupting(physical.source().container().id());
        if (!disrupted && physical.permitted(request, resident) && !physical.ready(request, resident)) return Step.WAITING_FACTS;
        var transfer = FrontierV3ResourceTransferOperation.prepare(level, request, physical.source(), storage, resident, before, source::exactItem);
        var result = transfer.apply(level, () -> !disrupted && source.current().filter(current -> {
            var retainedRequest = current.read().state().pending().get(client);
            return retainedRequest != null && retainedRequest.request().equals(request) && retainedRequest.observed().isEmpty()
                    && request.access().equals(current.read().state().access().get(client));
        }).flatMap(Access::nativeAccess).filter(current -> current.permitted(request, resident) && current.ready(request, resident)).isPresent());
        if (result.pending()) {
            return Step.WAITING_NATIVE;
        }
        var operation = journal.require(result.ticket()); if (!valid(request, operation)) return Step.CONFLICT;
        var outcome = result.complete() ? ResourceStockChange.Outcome.APPLIED
                : result.status() == FrontierV3MinecraftOperation.Status.NOT_APPLIED && operation.cancelled()
                    ? ResourceStockChange.Outcome.UNUSED : ResourceStockChange.Outcome.AMBIGUOUS;
        var next = observation(request, operation, outcome, outcome == ResourceStockChange.Outcome.APPLIED ? transfer.images() : null);
        if (!pending.observed().equals(Optional.of(next))) send(level, next);
        return outcome == ResourceStockChange.Outcome.AMBIGUOUS ? Step.CONFLICT : Step.WAITING_CANONICAL;
    }
    private Step consume(ServerLevel level, ResourceStockState.Pending pending, ResourceStockChange.Consume request) {
        var observed = pending.observed().orElse(null);
        if (observed != null && observed.outcome() != ResourceStockChange.Outcome.AMBIGUOUS) return close(level, observed);
        var journal = FrontierV3OperationLedger.get(level);
        var protocol = FrontierV3OperationReceipt.Protocol.MEAL_CONSUME;
        var retained = journal.find(protocol, owner.subject(), FrontierV3ResourceTransferOperation.key(request)).orElse(null);
        var images = new FrontierV3ResourceTransferOperation.Images(request.remaining(), List.of());
        if (retained != null && valid(request, retained) && (retained.cancelled()
                || retained.applied().equals(retained.declaration().participants()) && FrontierV3MinecraftOperation.recoverOutcome(level, retained.ticket()))) {
            send(level, observation(request, retained, retained.cancelled() ? ResourceStockChange.Outcome.UNUSED : ResourceStockChange.Outcome.APPLIED,
                    retained.cancelled() ? null : images)); return Step.WAITING_CANONICAL;
        }
        var facts = source.consumption(request).orElse(null);
        var entity = level.getEntity(ActorBodyId.entityId(owner.world(), request.actuation().body().actorId()));
        if (facts == null || !(entity instanceof Villager resident)) return Step.WAITING_FACTS;
        var declaration = FrontierV3ActorCarrierComposition.declaredBy(resident).orElse(null);
        if (declaration == null || declaration.epoch() != request.actuation().body().physicalEpoch()) return Step.WAITING_FACTS;
        var slot = switch (request.binding().address()) {
            case PhysicalStackAddress.ActorPocket pocket -> new ActorItemSlot.Pocket(pocket.slot());
            case PhysicalStackAddress.ActorHand hand -> new ActorItemSlot.Hand(hand.hand());
            default -> throw new IllegalArgumentException("food consumption lacks its carried slot");
        };
        var before = new ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.parse(request.binding().itemKind())), request.binding().quantity());
        var after = before.copy(); after.shrink(request.lots().values().stream().mapToInt(Integer::intValue).sum());
        var participant = FrontierV3OperationEntityParticipant.current(resident, declaration.epoch());
        var operation = new FrontierV3OperationReceipt.Declaration(protocol, owner.subject(), FrontierV3ResourceTransferOperation.key(request),
                FrontierV3ResourceTransferOperation.fingerprint(request), Set.of(participant.identity()));
        var result = FrontierV3MinecraftOperation.apply(level, operation, List.of(participant),
                () -> source.current().filter(current -> Optional.ofNullable(current.read().state().pending().get(client)).filter(value -> value.request().equals(request) && value.observed().isEmpty()).isPresent()).isPresent()
                        && source.consumptionAdmitted(request, resident)
                        && source.consumption(request).filter(current -> FrontierV3ActorActuation.current(current, request.actuation(), resident)).isPresent()
                        && ItemStack.matches(FrontierV3ActorResourceSlots.get(resident, slot), before),
                FrontierV3NativeEffect.observed(() -> { FrontierV3ActorResourceSlots.set(resident, slot, after.copy()); return true; }),
                () -> ItemStack.matches(FrontierV3ActorResourceSlots.get(resident, slot), after));
        if (result.pending()) return Step.WAITING_NATIVE;
        var receipt = journal.require(result.ticket());
        if (!valid(request, receipt)) return Step.CONFLICT;
        var outcome = result.complete() ? ResourceStockChange.Outcome.APPLIED
                : result.status() == FrontierV3MinecraftOperation.Status.NOT_APPLIED && receipt.cancelled() ? ResourceStockChange.Outcome.UNUSED : ResourceStockChange.Outcome.AMBIGUOUS;
        var next = observation(request, receipt, outcome, outcome == ResourceStockChange.Outcome.APPLIED ? images : null);
        if (!pending.observed().equals(Optional.of(next))) send(level, next);
        return outcome == ResourceStockChange.Outcome.AMBIGUOUS ? Step.CONFLICT : Step.WAITING_CANONICAL;
    }
    private boolean valid(ResourceStockChange.Prepared request, FrontierV3OperationReceipt operation) {
        return operation.declaration().protocol() == (request instanceof ResourceStockChange.Consume ? FrontierV3OperationReceipt.Protocol.MEAL_CONSUME : FrontierV3ResourceTransferOperation.PROTOCOL)
                && operation.declaration().owner().equals(owner.subject())
                && operation.declaration().operation().equals(FrontierV3ResourceTransferOperation.key(request))
                && operation.declaration().fingerprint().equals(FrontierV3ResourceTransferOperation.fingerprint(request));
    }
    private ResourceStockChange.Observed observation(ResourceStockChange.Prepared request, FrontierV3OperationReceipt operation,
            ResourceStockChange.Outcome outcome, FrontierV3ResourceTransferOperation.Images images) {
        var publisher = new CanonicalOwnerId(owner.world(), CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, request.actuation().body().actorId());
        return new ResourceStockChange.Observed(request, new OwnerOperationId(publisher, OwnerOperationId.Kind.RESOURCE_OUTCOME, operation.sequence()), outcome,
                images == null ? List.of() : images.source(), images == null ? List.of() : images.destination(), operation.ticket(), operation.declaration().fingerprint());
    }
    private Step close(ServerLevel level, ResourceStockChange.Observed observed) {
        var journal = FrontierV3OperationLedger.get(level); var operation = journal.find(observed.nativeTicket()).orElse(null);
        if (operation == null) return Step.CONFLICT;
        {
            if (!valid(observed.request(), operation)
                    || operation.sequence() != observed.operation().sequence() || !operation.declaration().fingerprint().equals(observed.nativeFingerprint())
                    || (observed.outcome() == ResourceStockChange.Outcome.UNUSED) != operation.cancelled()) return Step.CONFLICT;
            if (!FrontierV3MinecraftOperation.recoverOutcome(level, operation.ticket())) return Step.WAITING_NATIVE;
            journal.closeOwner(operation.ticket());
            closingNative = operation.ticket();
        }
        send(level, new ResourceStockChange.Closed(observed, new OwnerOperationId(observed.operation().producer(),
                OwnerOperationId.Kind.RESOURCE_CLOSED, observed.operation().sequence())));
        return Step.WAITING_CANONICAL;
    }
    private void send(ServerLevel level, ResourceStockChange change) {
        reply = Patterns.retry(
                () -> AskPattern.<PersistentResourceStock.Command,PersistentResourceStock.Receipt>ask(resource,
                        response -> new PersistentResourceStock.Change(change, response), timeout, system.scheduler()),
                2, Duration.ofMillis(50), system).toCompletableFuture();
        reply.whenComplete((ignored, error) -> ready.run());
    }
}
