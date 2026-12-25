package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationFacts;
import io.farfrontier.palemirror.frontier.v3.model.geometry.BlockInteractionReach;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentExactEquipment;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.npc.Villager;
import org.apache.pekko.actor.typed.ActorRef;
import org.apache.pekko.actor.typed.ActorSystem;
import org.apache.pekko.actor.typed.javadsl.AskPattern;
import org.apache.pekko.pattern.Patterns;

/** Main-thread port for a persistent item's retained intention. Item custody remains exclusively in its owner. */
final class FrontierV3OwnedEquipmentExecutor {
    record NativeAccess(ActorActuationFacts actor, ContainerRecord container, ContainerSurface surface,
            PhysicalCustodyLease custody, ServiceAccessDemand.Identity service, SurfaceAnchor station) {
        NativeAccess {
            Objects.requireNonNull(actor); Objects.requireNonNull(container); Objects.requireNonNull(surface); Objects.requireNonNull(custody);
            Objects.requireNonNull(service); Objects.requireNonNull(station);
        }
        boolean permitted(ExactEquipmentChange.Transfer request, Villager resident) {
            var endpoint = request.endpoint(); var record = container;
            boolean taking = request.visit().direction() == ActorContainerItemOrder.Direction.TAKE;
            return EquipmentSourceAccess.permits(record, request.expectedItem(), endpoint, request.slot().slot(), taking)
                    && surface.containerId().equals(record.id()) && surface.status() == ContainerSurfaceStatus.ACTIVE && surface.fixed()
                    && custody.equals(request.containerCustody()) && custody.status() == PhysicalCustodyLeaseStatus.ACQUIRED
                    && actor.world().equals(request.target().world())
                    && FrontierV3ActorActuation.current(actor, request.actuation(), resident);
        }
        boolean ready(ExactEquipmentChange.Transfer request, Villager resident) {
            return service.equals(request.visit().service().identity()) && station.equals(request.endpoint().station())
                    && actor.location().supportingSurface().equals(station)
                    && BlockInteractionReach.VANILLA_ADULT_PEDESTRIAN.contains(station, surface.position())
                    && FrontierV3EquipmentServicePort.bodyAtAssignedStation(resident, station.support());
        }
        boolean admits(ExactEquipmentChange.Transfer request, Villager resident) {
            return permitted(request, resident) && ready(request, resident);
        }
    }
    record Access(ExactEquipmentState equipment, Optional<NativeAccess> nativeAccess) {
        Access { Objects.requireNonNull(equipment); Objects.requireNonNull(nativeAccess); }
    }
    interface Source {
        Optional<Access> current();
        Optional<EquipmentContainerMove.Source> storage(ExactEquipmentChange.TransferRequest request);
        default Optional<EquipmentContainerMove.Source> storageFor(SubjectId container) { return Optional.empty(); }
        default Optional<ResourceStockSource> stockSource(SubjectId container) { return Optional.empty(); }
        default boolean canonicalActorCurrent(ServerLevel level, ResidentAuthorityState.Grant grant, ResourceStockColdChange.Actor actor) { return false; }
        /** Merge the actual actor receipt into the read model by its own owner/revision; never write canonical state here. */
        void published(PersistentExactEquipment.Receipt receipt);
    }
    enum Step { IDLE, WAITING_FACTS, WAITING_NATIVE, WAITING_CANONICAL, PROGRESSED, CONFLICT }
    private final CanonicalOwnerId owner;
    private final ActorRef<PersistentExactEquipment.Command> resource;
    private final ActorSystem<?> system;
    private final Source source;
    private final Runnable ready;
    private final Duration timeout;
    private CompletableFuture<PersistentExactEquipment.Receipt> reply;
    private Throwable failure;
    private final FrontierV3NativeSourceLease sourceLeases;
    private record SourcePreparation(ExactEquipmentChange.Reserve claim, ExactItemStack item, ResidentAuthorityState.Grant activity,
            ResourceStockColdChange.Actor actor, ShipmentEndpoint endpoint, java.util.function.BooleanSupplier visitCurrent) {
        UUID lease() { return UUID.nameUUIDFromBytes(("source-ready/" + claim.operation() + "/" + endpoint.containerId()).getBytes(java.nio.charset.StandardCharsets.UTF_8)); }
    }
    private SourcePreparation sourcePreparation;
    void releaseNativeSources(ServerLevel level) { sourcePreparation = null; sourceLeases.retain(level, Set.of()); }
    private boolean current(ServerLevel level, ExactEquipmentState state, SourcePreparation preparation) {
        var store = source.stockSource(preparation.endpoint().containerId()).orElse(null);
        return !state.nativePending() && !state.retired() && state.item().equals(preparation.item())
                && state.reservation().equals(Optional.of(preparation.claim())) && preparation.visitCurrent().getAsBoolean()
                && source.canonicalActorCurrent(level, preparation.activity(), preparation.actor())
                && store != null && (store.phase() == ResourceStockSource.Phase.HOT || store.phase() == ResourceStockSource.Phase.LOADING);
    }
    Optional<ExactEquipmentChange.SourceTransfer> prepareSourceTransfer(ServerLevel level, ExactEquipmentState item, ExactEquipmentChange.Reserve claim,
            ResidentAuthorityState.Grant grant, ResourceStockColdChange.Actor actor, ShipmentEndpoint endpoint, boolean taking,
            ServiceAccessDemand.Kind service, java.util.function.BooleanSupplier visitCurrent) {
        if (!item.owner().equals(owner) || !actor.state().body().location().supportingSurface().equals(endpoint.station())) return Optional.empty();
        var preparation = new SourcePreparation(claim, item.item(), grant, actor, endpoint, visitCurrent);
        if (!current(level, item, preparation)) return Optional.empty();
        var provider = source.storageFor(endpoint.containerId()).orElse(null);
        if (provider == null || provider.capacityAuthority() != EquipmentContainerMove.CapacityAuthority.INDEPENDENT_RESOURCE_OWNERS) return Optional.empty();
        var point = provider.surface().position(); var position = new BlockPos(point.x(), point.y(), point.z());
        sourcePreparation = preparation;
        if (!sourceLeases.request(level, preparation.lease(), List.of(position))) return Optional.empty();
        var store = source.stockSource(endpoint.containerId()).filter(value -> value.phase() == ResourceStockSource.Phase.HOT).orElse(null);
        var storage = FrontierV3FixedContainerProviders.inspect(level, position, provider.container()).filter(FrontierV3PhysicalContainer::declared).orElse(null);
        if (store == null || storage == null) return Optional.empty();
        InventoryCustody.ContainerSlot slot = taking && item.item().custody() instanceof InventoryCustody.ContainerSlot value ? value : null;
        if (!taking) for (int index = 0; index < storage.inventory().getContainerSize(); index++)
            if (storage.inventory().getItem(index).isEmpty() && EquipmentSourceAccess.permits(provider.container(), item.item(), endpoint, index, false)) {
                slot = new InventoryCustody.ContainerSlot(endpoint.containerId(), index); break;
            }
        if (slot == null || !EquipmentSourceAccess.permits(provider.container(), item.item(), endpoint, slot.slot(), taking)
                || taking && !FrontierV3ExactItemPresentation.exactMatch(storage.inventory().getItem(slot.slot()), item.item())) return Optional.empty();
        var feet = actor.state().body().location().body();
        var origin = new FixedPosition(new FixedScalar((long) feet.x() * FixedScalar.SCALE + FixedScalar.SCALE / 2),
                new FixedScalar((long) feet.y() * FixedScalar.SCALE), new FixedScalar((long) feet.z() * FixedScalar.SCALE + FixedScalar.SCALE / 2));
        return Optional.of(new ExactEquipmentChange.SourceTransfer(owner,
                new OwnerOperationId(grant.controller(), OwnerOperationId.Kind.EQUIPMENT_TRANSFER, item.acceptedSequences().getOrDefault(grant.controller(), 0L) + 1),
                claim.operation(), item.revision(), item.item(), grant, actor,
                new EquipmentVisit(taking ? ActorContainerItemOrder.Direction.TAKE : ActorContainerItemOrder.Direction.PLACE,
                    new EquipmentServiceRequest(new ServiceAccessDemand.Identity(service, grant.execution().activityOwnerId(), actor.id(), endpoint.containerId()), level.getGameTime()), origin),
                endpoint, slot, provider.custody(), store));
    }


    FrontierV3OwnedEquipmentExecutor(CanonicalOwnerId owner, ActorRef<PersistentExactEquipment.Command> resource,
            ActorSystem<?> system, Source source, Runnable ready, Duration timeout) {
        this.owner = Objects.requireNonNull(owner); this.resource = Objects.requireNonNull(resource); this.system = Objects.requireNonNull(system);
        this.source = Objects.requireNonNull(source); this.sourceLeases = new FrontierV3NativeSourceLease(owner, ready); this.ready = Objects.requireNonNull(ready); this.timeout = Objects.requireNonNull(timeout);
        if (owner.kind() != CanonicalOwnerId.Kind.EXACT_CUSTODY || timeout.isNegative() || timeout.isZero() || timeout.compareTo(Duration.ofSeconds(10)) > 0)
            throw new IllegalArgumentException("equipment executor requires its exact owner and bounded transport timeout");
    }
    Optional<Throwable> failure() { return Optional.ofNullable(failure); }
    void retainNativeSources(ServerLevel level) {
        var state = source.current().map(Access::equipment).orElse(null);
        if (state == null) { releaseNativeSources(level); return; }
        retainNativeSources(level, state);
    }
    private void retainNativeSources(ServerLevel level, ExactEquipmentState state) {
        var retainedSources = new HashSet<UUID>();
        state.transfer().map(ExactEquipmentState.PendingTransfer::request).filter(ExactEquipmentChange.SourceTransfer.class::isInstance)
                .map(ExactEquipmentChange.SourceTransfer.class::cast).ifPresent(transfer -> {
                    var lease = sourceLease(transfer);
                    // retain runs for every admitted item, whereas native advance
                    // is round-robin. Install the successor demand before retiring
                    // its preparation, including while a later interruption settles.
                    source.storage(transfer).ifPresent(provider -> {
                        var point = provider.surface().position();
                        sourceLeases.request(level, lease, List.of(new BlockPos(point.x(), point.y(), point.z())));
                    });
                    retainedSources.add(lease);
                });
        if (sourcePreparation != null) {
            if (current(level, state, sourcePreparation)) retainedSources.add(sourcePreparation.lease()); else sourcePreparation = null;
        }
        sourceLeases.retain(level, retainedSources);
    }
    Step advance(ServerLevel level) {
        if (!level.getServer().isSameThread()) throw new IllegalStateException("owned equipment execution outside server thread");
        if (reply != null) {
            if (!reply.isDone()) return Step.WAITING_CANONICAL;
            try {
                var received = reply.join();
                if (received.status() != PersistentExactEquipment.Status.COMPLETED || !received.state().owner().equals(owner))
                    throw new IllegalStateException("native equipment consequence rejected or misaddressed: " + received.status());
                source.published(received); failure = null;
            } catch (CompletionException unavailable) { failure = unavailable.getCause(); reply = null; return Step.WAITING_CANONICAL; }
            finally { reply = null; }
        }
        var access = source.current().orElse(null);
        if (access == null) { releaseNativeSources(level); return Step.WAITING_FACTS; }
        var state = access.equipment();
        if (!state.owner().equals(owner)) throw new IllegalArgumentException("equipment executor received a foreign read model");
        var pending = state.transfer().orElse(null);
        retainNativeSources(level, state);
        state.lastClosedTransfer().ifPresent(closed -> journalForget(level,closed.observed().nativeTicket()));
        if (pending == null) return Step.IDLE;
        if (pending.resolved()) return close(level, pending.observed().orElseThrow());
        var request = pending.request(); var journal = FrontierV3OperationLedger.get(level);
        var retained = journal.find(FrontierV3OperationReceipt.Protocol.OWNED_EQUIPMENT_TRANSFER, owner.subject(), FrontierV3EquipmentTransferOperation.key(request)).orElse(null);
        if (retained != null && !valid(level, request, retained)) return Step.CONFLICT;
        if (retained != null && valid(level, request, retained)
                && (retained.cancelled() || retained.applied().equals(retained.declaration().participants()) && FrontierV3MinecraftOperation.recoverOutcome(level, retained.ticket()))) {
            send(level, observed(request, retained, retained.cancelled() ? ExactEquipmentChange.Outcome.UNUSED : ExactEquipmentChange.Outcome.APPLIED));
            return Step.WAITING_CANONICAL;
        }
        if (request instanceof ExactEquipmentChange.SourceTransfer transfer) return sourceTransfer(level, state, transfer);
        var nativeRequest = (ExactEquipmentChange.Transfer) request;
        var physical = access.nativeAccess().orElse(null);
        if (physical == null || !physical.surface().fixed()) return Step.WAITING_FACTS;
        var provider=source.storage(request).orElse(null);if(provider==null)return Step.WAITING_FACTS;
        if(provider.capacityAuthority()!=EquipmentContainerMove.CapacityAuthority.INDEPENDENT_RESOURCE_OWNERS)return Step.CONFLICT;
        if(!provider.container().equals(physical.container().declaration()) || !provider.surface().equals(physical.surface())
                || !provider.custody().equals(physical.custody()))return Step.CONFLICT;
        var position = physical.surface().position();
        var storage = FrontierV3FixedContainerProviders.inspect(level, new BlockPos(position.x(), position.y(), position.z()), physical.container())
                .filter(FrontierV3PhysicalContainer::declared).orElse(null);
        var entity = level.getEntity(io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId.entityId(owner.world(), nativeRequest.actuation().body().actorId()));
        if (storage == null || !(entity instanceof Villager resident)) return Step.WAITING_FACTS;
        // A different body cannot supply mutation ports for the retained incarnation.
        var declaration = FrontierV3ActorCarrierComposition.declaredBy(resident).orElse(null);
        if (declaration == null || declaration.epoch() != nativeRequest.actuation().body().physicalEpoch()) return Step.WAITING_FACTS;
        // A live grant with an unfinished approach/service turn is waiting, not a rejected attempt.
        // Revoked authority still goes through the native journal to positively record an unused effect.
        var storageWrites=FrontierV3PersistentHosts.exactMenuMove(level);
        boolean disrupted=storageWrites!=null && storageWrites.disrupting(request.slot().containerId());
        if (!disrupted && physical.permitted(nativeRequest, resident) && !physical.ready(nativeRequest, resident)) return Step.WAITING_FACTS;
        var transfer = FrontierV3EquipmentTransferOperation.prepare(level, nativeRequest, storage, resident);
        var result = transfer.apply(level, () -> !disrupted && source.current().filter(current -> current.equipment().transfer()
                .filter(value -> value.request().equals(request) && !value.resolved()).isPresent())
                .flatMap(Access::nativeAccess).filter(current -> current.admits(nativeRequest, resident)).isPresent());
        if (result.pending()) {
            return Step.WAITING_NATIVE;
        }
        var operation = journal.require(result.ticket());
        if (!valid(level, request, operation)) return Step.CONFLICT;
        var outcome = result.complete() ? ExactEquipmentChange.Outcome.APPLIED
                : result.status() == FrontierV3MinecraftOperation.Status.NOT_APPLIED && operation.cancelled()
                    ? ExactEquipmentChange.Outcome.UNUSED : ExactEquipmentChange.Outcome.AMBIGUOUS;
        var observation = observed(request, operation, outcome);
        if (!pending.observed().equals(Optional.of(observation))) send(level, observation);
        return outcome == ExactEquipmentChange.Outcome.AMBIGUOUS ? Step.CONFLICT : Step.WAITING_CANONICAL;
    }
    private static UUID sourceLease(ExactEquipmentChange.SourceTransfer request) {
        return UUID.nameUUIDFromBytes(FrontierV3EquipmentTransferOperation.key(request).getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
    private Step sourceTransfer(ServerLevel level, ExactEquipmentState state, ExactEquipmentChange.SourceTransfer request) {
        // Authority/body changes invalidate a source-only visit without needing
        // its former container to become FULL. Existing effects still settle
        // through their real native receipts, never an invented UNUSED result.
        if (!source.canonicalActorCurrent(level, request.activity(), request.actor())) {
            var unused = FrontierV3MinecraftOperation.cancelUnusedOperation(level,
                    FrontierV3OperationReceipt.Protocol.OWNED_EQUIPMENT_TRANSFER, owner.subject(), FrontierV3EquipmentTransferOperation.key(request));
            if (unused.isEmpty()) return Step.WAITING_NATIVE;
            if (unused.orElseThrow().cancelledTicket().isPresent()) {
                var operation = FrontierV3OperationLedger.get(level).require(unused.orElseThrow().cancelledTicket().orElseThrow());
                if (!valid(level, request, operation)) return Step.CONFLICT;
                send(level, observed(request, operation, ExactEquipmentChange.Outcome.UNUSED));
            } else send(level, new ExactEquipmentChange.Unattempted(request,
                    new CanonicalOwnerId(owner.world(), CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, request.execution().actorId())));
            return Step.WAITING_CANONICAL;
        }
        var provider = source.storage(request).orElse(null);
        if (provider == null) return Step.WAITING_FACTS;
        var point = provider.surface().position(); var position = new BlockPos(point.x(), point.y(), point.z());
        if (!sourceLeases.request(level, sourceLease(request), List.of(position))) return Step.WAITING_FACTS;
        var storage = FrontierV3FixedContainerProviders.inspect(level, position, provider.container()).filter(FrontierV3PhysicalContainer::declared).orElse(null);
        if (storage == null) return Step.WAITING_FACTS;
        var attempt = FrontierV3EquipmentTransferOperation.prepareSource(request, storage);
        var writes = FrontierV3PersistentHosts.exactMenuMove(level);
        var declaration = new FrontierV3OperationReceipt.Declaration(FrontierV3OperationReceipt.Protocol.OWNED_EQUIPMENT_TRANSFER,
                owner.subject(), FrontierV3EquipmentTransferOperation.key(request), FrontierV3EquipmentTransferOperation.fingerprint(level, request),
                attempt.participants().stream().map(FrontierV3MinecraftOperation.Participant::identity).collect(java.util.stream.Collectors.toSet()));
        var result = FrontierV3MinecraftOperation.apply(level, declaration, attempt.participants(), () -> {
            var current = source.current().map(Access::equipment).orElse(null);
            return current != null && current.transfer().filter(value -> value.request().equals(request) && !value.resolved()).isPresent()
                    && source.canonicalActorCurrent(level, request.activity(), request.actor()) && source.stockSource(request.slot().containerId()).equals(Optional.of(request.source()))
                    && provider.capacityAuthority() == EquipmentContainerMove.CapacityAuthority.INDEPENDENT_RESOURCE_OWNERS
                    && provider.custody().equals(request.containerCustody()) && provider.surface().status() == ContainerSurfaceStatus.ACTIVE
                    && EquipmentSourceAccess.permits(provider.container(), request.expectedItem(), request.endpoint(), request.slot().slot(), request.visit().direction() == ActorContainerItemOrder.Direction.TAKE)
                    && BlockInteractionReach.VANILLA_ADULT_PEDESTRIAN.contains(request.endpoint().station(), provider.surface().position())
                    && (writes == null || !writes.disrupting(request.slot().containerId())) && attempt.permitted().getAsBoolean();
        }, attempt.effect(), attempt.completed());
        if (result.pending()) return Step.WAITING_NATIVE;
        var operation = FrontierV3OperationLedger.get(level).require(result.ticket());
        if (!valid(level, request, operation)) return Step.CONFLICT;
        var outcome = result.complete() ? ExactEquipmentChange.Outcome.APPLIED : operation.cancelled() ? ExactEquipmentChange.Outcome.UNUSED : ExactEquipmentChange.Outcome.AMBIGUOUS;
        send(level, observed(request, operation, outcome));
        return outcome == ExactEquipmentChange.Outcome.AMBIGUOUS ? Step.CONFLICT : Step.WAITING_CANONICAL;
    }
    private Step close(ServerLevel level, ExactEquipmentChange.Observed observed) {
        var journal = FrontierV3OperationLedger.get(level); var operation = journal.find(observed.nativeTicket()).orElse(null);
        if (operation == null) return Step.CONFLICT;
        else {
            if (!valid(level, observed.transfer(), operation) || operation.sequence() != observed.operation().sequence()
                    || !operation.declaration().fingerprint().equals(observed.nativeFingerprint())
                    || (observed.outcome() == ExactEquipmentChange.Outcome.UNUSED) != operation.cancelled()) return Step.CONFLICT;
            if (!FrontierV3MinecraftOperation.recoverOutcome(level, operation.ticket())) return Step.WAITING_NATIVE;
        }
        if(operation!=null)journal.closeOwner(operation.ticket());
        var closed = new ExactEquipmentChange.Closed(observed, new OwnerOperationId(observed.operation().producer(),
                OwnerOperationId.Kind.EQUIPMENT_NATIVE_CLOSED, observed.operation().sequence()));
        reply = request(closed).toCompletableFuture();
        reply.whenComplete((ignored, error) -> ready.run()); return Step.WAITING_CANONICAL;
    }
    private static void journalForget(ServerLevel level, UUID ticket) {
        FrontierV3OperationLedger.get(level).forgetCheckpoint(ticket);
    }
    private boolean valid(ServerLevel level, ExactEquipmentChange.TransferRequest request, FrontierV3OperationReceipt operation) {
        return operation.declaration().protocol() == FrontierV3OperationReceipt.Protocol.OWNED_EQUIPMENT_TRANSFER && operation.declaration().owner().equals(owner.subject())
                && operation.declaration().operation().equals(FrontierV3EquipmentTransferOperation.key(request))
                && operation.declaration().fingerprint().equals(FrontierV3EquipmentTransferOperation.fingerprint(level, request));
    }
    private ExactEquipmentChange.Observed observed(ExactEquipmentChange.TransferRequest request, FrontierV3OperationReceipt operation, ExactEquipmentChange.Outcome outcome) {
        var publisher = new CanonicalOwnerId(owner.world(), CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, request.execution().actorId());
        return new ExactEquipmentChange.Observed(request, new OwnerOperationId(publisher, OwnerOperationId.Kind.EQUIPMENT_NATIVE_OUTCOME, operation.sequence()),
                outcome, operation.ticket(), operation.declaration().fingerprint());
    }
    private void send(ServerLevel level, ExactEquipmentChange change) {
        reply = request(change).toCompletableFuture();
        reply.whenComplete((ignored, error) -> ready.run());
    }
    private CompletionStage<PersistentExactEquipment.Receipt> request(ExactEquipmentChange change) {
        return Patterns.retry(() -> AskPattern.ask(resource, response -> new PersistentExactEquipment.Change(change, response), timeout, system.scheduler()),
                2, Duration.ofMillis(50), system);
    }
}
