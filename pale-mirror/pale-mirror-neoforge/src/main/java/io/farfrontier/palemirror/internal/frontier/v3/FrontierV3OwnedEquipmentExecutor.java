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
            boolean taking = request.intent().kind() == PhysicalIntentKind.EQUIPMENT_ISSUE;
            boolean storage = taking ? ResourceStorageSelection.permitsWithdrawal(record, request.expectedItem().economicOwnerId(), Set.of(ResourceStorageRole.WAREHOUSE))
                    : ResourceStorageSelection.permits(record, request.expectedItem().economicOwnerId(), request.expectedItem().itemKind(), Set.of(ResourceStorageRole.WAREHOUSE));
            return storage && record.id().equals(endpoint.containerId()) && request.slot().slot() < record.slotCount()
                    && record.storage().orElseThrow().endpoint().withStation(endpoint.station()).equals(endpoint)
                    && surface.containerId().equals(record.id()) && surface.status() == ContainerSurfaceStatus.ACTIVE && surface.fixed()
                    && custody.equals(request.containerCustody()) && custody.status() == PhysicalCustodyLeaseStatus.ACQUIRED
                    && actor.world().equals(request.target().world())
                    && FrontierV3ActorActuation.current(actor, request.actuation(), resident);
        }
        boolean ready(ExactEquipmentChange.Transfer request, Villager resident) {
            return service.equals(request.intent().equipmentServiceRequest().orElseThrow().identity()) && station.equals(request.endpoint().station())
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
        Optional<EquipmentContainerMove.Storage> storage(ExactEquipmentChange.Transfer request);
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

    FrontierV3OwnedEquipmentExecutor(CanonicalOwnerId owner, ActorRef<PersistentExactEquipment.Command> resource,
            ActorSystem<?> system, Source source, Runnable ready, Duration timeout) {
        this.owner = Objects.requireNonNull(owner); this.resource = Objects.requireNonNull(resource); this.system = Objects.requireNonNull(system);
        this.source = Objects.requireNonNull(source); this.ready = Objects.requireNonNull(ready); this.timeout = Objects.requireNonNull(timeout);
        if (owner.kind() != CanonicalOwnerId.Kind.EXACT_CUSTODY || timeout.isNegative() || timeout.isZero() || timeout.compareTo(Duration.ofSeconds(10)) > 0)
            throw new IllegalArgumentException("equipment executor requires its exact owner and bounded transport timeout");
    }
    Optional<Throwable> failure() { return Optional.ofNullable(failure); }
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
        if (access == null) return Step.WAITING_FACTS;
        var state = access.equipment();
        if (!state.owner().equals(owner)) throw new IllegalArgumentException("equipment executor received a foreign read model");
        var pending = state.transfer().orElse(null);
        if (pending == null) return Step.IDLE;
        if (pending.resolved()) return close(level, pending.observed().orElseThrow());
        var request = pending.request(); var journal = FrontierV3OperationLedger.get(level);
        var retained = journal.find(FrontierV3OperationReceipt.Protocol.EQUIPMENT_TRANSFER, owner.subject(), FrontierV3EquipmentTransferOperation.key(request)).orElse(null);
        if (retained != null && valid(level, request, retained)
                && (retained.cancelled() || retained.applied().equals(retained.declaration().participants()) && FrontierV3MinecraftOperation.recoverOutcome(level, retained.ticket()))) {
            send(level, observed(request, retained, retained.cancelled() ? ExactEquipmentChange.Outcome.UNUSED : ExactEquipmentChange.Outcome.APPLIED));
            return Step.WAITING_CANONICAL;
        }
        var physical = access.nativeAccess().orElse(null);
        if (physical == null || !physical.surface().fixed()) return Step.WAITING_FACTS;
        var provider=source.storage(request).orElse(null);if(provider==null)return Step.WAITING_FACTS;
        if(!provider.container().equals(physical.container().declaration()) || !provider.surface().equals(physical.surface())
                || !provider.custody().equals(physical.custody()))return Step.CONFLICT;
        var position = physical.surface().position();
        var storage = FrontierV3FixedContainerProviders.inspect(level, new BlockPos(position.x(), position.y(), position.z()), physical.container())
                .filter(FrontierV3PhysicalContainer::declared).orElse(null);
        var entity = level.getEntity(io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId.entityId(owner.world(), request.actuation().body().actorId()));
        if (storage == null || !(entity instanceof Villager resident)) return Step.WAITING_FACTS;
        // A different body cannot supply mutation ports for the retained incarnation.
        var declaration = FrontierV3ActorCarrierComposition.declaredBy(resident).orElse(null);
        if (declaration == null || declaration.epoch() != request.actuation().body().physicalEpoch()) return Step.WAITING_FACTS;
        // A live grant with an unfinished approach/service turn is waiting, not a rejected attempt.
        // Revoked authority still goes through the native journal to positively record an unused effect.
        var storageWrites=FrontierV3PersistentHosts.exactMenuMove(level);
        boolean disrupted=storageWrites!=null && storageWrites.disrupting(request.slot().containerId());
        if (!disrupted && physical.permitted(request, resident) && !physical.ready(request, resident)) return Step.WAITING_FACTS;
        boolean returning=request.intent().kind()==PhysicalIntentKind.EQUIPMENT_RETURN;
        var allocation=returning && !disrupted && physical.admits(request,resident)
                ?FrontierV3IndependentContainerSlots.delegate(level,provider,new IndependentContainerSlot(request.slot(),request.expectedItem().economicOwnerId(),
                    request.target(),new IndependentContainerSlot.Move(request.operation())))
                :FrontierV3IndependentContainerSlots.Allocation.READY;
        if(allocation==FrontierV3IndependentContainerSlots.Allocation.WAITING)return Step.WAITING_CANONICAL;
        boolean capacity=allocation==FrontierV3IndependentContainerSlots.Allocation.READY
                && FrontierV3IndependentContainerSlots.holds(level,provider,request.slot(),owner);
        var transfer = FrontierV3EquipmentTransferOperation.prepare(level, request, storage, resident);
        var result = transfer.apply(level, () -> capacity && !disrupted && source.current().filter(current -> current.equipment().transfer()
                .filter(value -> value.request().equals(request) && !value.resolved()).isPresent())
                .flatMap(Access::nativeAccess).filter(current -> current.admits(request, resident)).isPresent());
        if (result.pending()) {
            journal.find(transfer.declaration()).ifPresent(operation -> journal.notifyWhenDurable(operation.ticket(), ready));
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
    private Step close(ServerLevel level, ExactEquipmentChange.Observed observed) {
        var journal = FrontierV3OperationLedger.get(level); var operation = journal.find(observed.nativeTicket()).orElse(null);
        if (operation == null) {
            if (!journal.retired(observed.nativeTicket(), observed.operation().sequence())) {
                if (journal.isDirty() || !journal.durableReady()) {
                    journal.persistAsync(level).whenComplete((ignored, error) -> ready.run()); return Step.WAITING_NATIVE;
                }
                return Step.CONFLICT;
            }
        } else {
            if (!valid(level, observed.transfer(), operation) || operation.sequence() != observed.operation().sequence()
                    || !operation.declaration().fingerprint().equals(observed.nativeFingerprint())
                    || (observed.outcome() == ExactEquipmentChange.Outcome.UNUSED) != operation.cancelled()) return Step.CONFLICT;
            if (!FrontierV3MinecraftOperation.recoverOutcome(level, operation.ticket())) return Step.WAITING_NATIVE;
        }
        boolean release=observed.transfer().intent().kind()==PhysicalIntentKind.EQUIPMENT_RETURN
                ?observed.outcome()==ExactEquipmentChange.Outcome.UNUSED:observed.outcome()==ExactEquipmentChange.Outcome.APPLIED;
        if(release) {
            var provider=source.storage(observed.transfer()).orElse(null);if(provider==null)return Step.WAITING_FACTS;
            if(!FrontierV3IndependentContainerSlots.release(level,provider,observed.transfer().slot().slot(),owner,new IndependentContainerSlotChanged.TransferRelease(observed)))return Step.WAITING_CANONICAL;
        }
        if(operation!=null){journal.closeOwner(operation.ticket());if(journal.require(operation.ticket()).retirable())journal.retire(operation.ticket());}
        var closed = new ExactEquipmentChange.Closed(observed, new OwnerOperationId(observed.operation().producer(),
                OwnerOperationId.Kind.EQUIPMENT_NATIVE_CLOSED, observed.operation().sequence()));
        reply = journal.persistAsync(level).thenCompose(ignored -> request(closed)).toCompletableFuture();
        reply.whenComplete((ignored, error) -> ready.run()); return Step.WAITING_CANONICAL;
    }
    private boolean valid(ServerLevel level, ExactEquipmentChange.Transfer request, FrontierV3OperationReceipt operation) {
        return operation.declaration().protocol() == FrontierV3OperationReceipt.Protocol.EQUIPMENT_TRANSFER && operation.declaration().owner().equals(owner.subject())
                && operation.declaration().operation().equals(FrontierV3EquipmentTransferOperation.key(request))
                && operation.declaration().fingerprint().equals(FrontierV3EquipmentTransferOperation.fingerprint(level, request));
    }
    private ExactEquipmentChange.Observed observed(ExactEquipmentChange.Transfer request, FrontierV3OperationReceipt operation, ExactEquipmentChange.Outcome outcome) {
        var publisher = new CanonicalOwnerId(owner.world(), CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, request.actuation().body().actorId());
        return new ExactEquipmentChange.Observed(request, new OwnerOperationId(publisher, OwnerOperationId.Kind.EQUIPMENT_NATIVE_OUTCOME, operation.sequence()),
                outcome, operation.ticket(), operation.declaration().fingerprint());
    }
    private void send(ServerLevel level, ExactEquipmentChange change) {
        // The positive native outcome/cancellation must survive before the
        // canonical item can publish it or prepare a successor operation.
        reply = FrontierV3OperationLedger.get(level).persistAsync(level).thenCompose(ignored -> request(change)).toCompletableFuture();
        reply.whenComplete((ignored, error) -> ready.run());
    }
    private CompletionStage<PersistentExactEquipment.Receipt> request(ExactEquipmentChange change) {
        return Patterns.retry(() -> AskPattern.ask(resource, response -> new PersistentExactEquipment.Change(change, response), timeout, system.scheduler()),
                2, Duration.ofMillis(50), system);
    }
}
