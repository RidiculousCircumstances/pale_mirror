package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentExactEquipment;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.npc.Villager;
import org.apache.pekko.actor.typed.ActorSystem;
import org.apache.pekko.actor.typed.javadsl.AskPattern;

/** Shared exact-item message/native ports. The caller retains its own work and
 * request cursor; this adapter owns neither a job nor canonical item state. */
final class FrontierV3OwnedEquipmentTransactions {
    record Facts(Optional<ExactEquipmentState> item, Optional<ExactEquipmentChange> rejected) { }
    private static final class Entry {
        FrontierV3OwnedEquipmentExecutor executor;
        CompletableFuture<PersistentExactEquipment.Receipt> reply;
        ExactEquipmentChange sent, rejected;
        ColdEquipmentUse.Prepared pin;
    }
    private final FrontierV3SecurityOwners.Bindings bindings;
    private final ActorSystem<?> system;
    private final Runnable ready;
    private final Function<SubjectId, Optional<ActorActuationFacts>> actors;
    private final Map<SubjectId, Entry> entries = new HashMap<>();
    FrontierV3OwnedEquipmentTransactions(FrontierV3SecurityOwners.Bindings bindings, ActorSystem<?> system, Runnable ready,
            Function<SubjectId, Optional<ActorActuationFacts>> actors) {
        this.bindings = bindings; this.system = system; this.ready = ready; this.actors = actors;
    }
    Facts advance(ServerLevel level, CanonicalOwnerId target, Optional<ExactEquipmentChange> request) {
        var handle = bindings.equipment().get(target.subject());
        if (handle == null || handle.failed() || handle.state().isEmpty()) return new Facts(Optional.empty(), Optional.empty());
        if (!handle.owner.equals(target)) throw new IllegalArgumentException("foreign equipment transaction");
        if (request.isEmpty() && !entries.containsKey(target.subject())) return new Facts(handle.state(), Optional.empty());
        var entry = entries.computeIfAbsent(target.subject(), ignored -> new Entry());
        if (entry.reply != null && entry.reply.isDone()) {
            try {
                var receipt = entry.reply.join(); handle.published(new PersistentExactEquipment.Projection(receipt.state().revision(), receipt.state()));
                entry.rejected = receipt.status() == PersistentExactEquipment.Status.REJECTED ? entry.sent : null;
            } catch (java.util.concurrent.CompletionException unavailable) { entry.sent = null; }
            entry.reply = null;
        }
        var item = handle.state().orElseThrow();
        if (entry.pin != null && (item.coldUse().accepted(entry.pin) || Objects.equals(entry.rejected, entry.pin))) {
            handle.completeCold(entry.pin); entry.pin = null;
        }
        if (item.transfer().filter(value -> request.filter(value.request()::equals).isPresent()).isPresent()) {
            if (entry.executor == null) entry.executor = new FrontierV3OwnedEquipmentExecutor(target, handle.actor, system,
                    FrontierV3OwnedEquipmentSources.source(bindings, handle, actors), ready, Duration.ofSeconds(3));
            entry.executor.advance(level);
        }
        if (request.isEmpty() && entry.reply == null) { entry.rejected = null; entry.sent = null; }
        else if (entry.reply == null && !request.orElseThrow().equals(entry.sent) && !accepted(item, request.orElseThrow())) {
            entry.sent = request.orElseThrow(); entry.rejected = null;
            if (entry.sent instanceof ColdEquipmentUse.Prepared cold) { handle.prepareCold(cold); entry.pin = cold; }
            var change = entry.sent;
            entry.reply = AskPattern.<PersistentExactEquipment.Command, PersistentExactEquipment.Receipt>ask(handle.actor,
                    reply -> new PersistentExactEquipment.Change(change, reply), Duration.ofSeconds(3), system.scheduler()).toCompletableFuture();
            entry.reply.whenComplete((ignored, error) -> ready.run());
        }
        var result = new Facts(handle.state(), Optional.ofNullable(entry.rejected));
        if (request.isEmpty() && entry.reply == null && entry.pin == null) entries.remove(target.subject());
        return result;
    }
    private static boolean accepted(ExactEquipmentState item, ExactEquipmentChange change) {
        return item.lastAccepted().filter(change::equals).isPresent()
                || change instanceof ExactEquipmentChange.Reserve claim && item.reservation().equals(Optional.of(claim))
                || change instanceof ExactEquipmentChange.Transfer transfer && (item.transfer().filter(value -> value.request().equals(transfer)).isPresent()
                    || item.lastClosedTransfer().filter(value -> value.observed().transfer().equals(transfer)).isPresent())
                || change instanceof ColdEquipmentUse.Prepared cold && item.coldUse().accepted(cold)
                || change instanceof ExactEquipmentChange.Release release && item.reservation().isEmpty()
                    && item.acceptedSequences().getOrDefault(release.operation().producer(), 0L) >= release.operation().sequence();
    }
    static Optional<ExactEquipmentChange> prepare(ServerLevel level, FrontierV3SecurityOwners.Bindings bindings,
            FrontierV3SecurityOwners.ResourceHandle resources, ExactEquipmentState item, ExactEquipmentChange.Reserve claim,
            ResidentAuthorityState.Grant grant, ShipmentEndpoint endpoint, boolean taking, ServiceAccessDemand.Kind service, Optional<ActorActuationId> hot,
            ActorBodyOwnerState body, Optional<ActorColdTravel.Vacancy> vacancy) {
        if (item.nativePending() || item.retired() || !item.reservation().equals(Optional.of(claim)) || body.travel().isPresent()
                || !body.body().location().supportingSurface().equals(endpoint.station())) return Optional.empty();
        if (taking ? !(item.item().custody() instanceof InventoryCustody.ContainerSlot slot && slot.containerId().equals(endpoint.containerId()))
                : !item.item().custody().equals(new InventoryCustody.Actor(grant.execution().actorId()))) return Optional.empty();
        var provider = bindings.equipmentSources().get(endpoint.containerId()); if (provider == null) return Optional.empty();
        var direction = taking ? ActorContainerItemOrder.Direction.TAKE : ActorContainerItemOrder.Direction.PLACE;
        if (hot.isPresent()) {
            if (!hot.orElseThrow().execution().equals(grant.execution())) return Optional.empty();
            var entity = level.getEntity(ActorBodyId.entityId(item.owner().world(), grant.execution().actorId()));
            if (!(entity instanceof Villager resident) || !FrontierV3EquipmentServicePort.bodyAtAssignedStation(resident, endpoint.station().support())) return Optional.empty();
            InventoryCustody.ContainerSlot slot = taking && item.item().custody() instanceof InventoryCustody.ContainerSlot value ? value : null;
            if (!taking) {
                var at = provider.surface().position(); var physical = FrontierV3FixedContainerProviders.inspect(level, new BlockPos(at.x(), at.y(), at.z()), provider.container()).orElse(null);
                if (physical != null && physical.declared()) for (int index = 0; index < physical.inventory().getContainerSize(); index++)
                    if (physical.inventory().getItem(index).isEmpty() && EquipmentSourceAccess.permits(provider.container(), item.item(), endpoint, index, false)) { slot = new InventoryCustody.ContainerSlot(endpoint.containerId(), index); break; }
            }
            if (slot == null || !EquipmentSourceAccess.permits(provider.container(), item.item(), endpoint, slot.slot(), taking)) return Optional.empty();
            var origin = new FixedPosition(new FixedScalar(Math.round(resident.getX() * FixedScalar.SCALE)),
                    new FixedScalar(Math.round(resident.getY() * FixedScalar.SCALE)), new FixedScalar(Math.round(resident.getZ() * FixedScalar.SCALE)));
            return Optional.of(new ExactEquipmentChange.Transfer(item.owner(), operation(item, grant, OwnerOperationId.Kind.EQUIPMENT_TRANSFER), claim.operation(), item.revision(), item.item(), hot.orElseThrow(),
                    new EquipmentVisit(direction, new EquipmentServiceRequest(new ServiceAccessDemand.Identity(service,
                            grant.execution().activityOwnerId(), grant.execution().actorId(), endpoint.containerId()), level.getGameTime()),
                        origin), endpoint, slot, provider.custody()));
        }
        if (vacancy.isEmpty()) return Optional.empty();
        var stock = resources.state().orElseThrow(); var source = stock.sources().containers().get(endpoint.containerId());
        if (source == null || !source.permitsCold() || bindings.containerEquipment(source.container()).stream()
                .anyMatch(handle -> handle.state().isEmpty() || handle.failed() || handle.state().orElseThrow().nativePending())) return Optional.empty();
        var capacity = FrontierV3ColdStorageCapacity.captureExact(bindings, resources, source); if (capacity.isEmpty()) return Optional.empty();
        var exact = FrontierV3StockSourceProjection.currentExact(source.owner(), source.container(), bindings); var slots = new ArrayList<Integer>();
        if (taking && item.item().custody() instanceof InventoryCustody.ContainerSlot slot && slot.containerId().equals(source.container())) slots.add(slot.slot());
        else if (!taking) {
            var sections = new HashSet<ContainerSectionId>();
            for (int slot = 0; slot < capacity.orElseThrow().layout().capacity(); slot++) if (!exact.slots().containsKey(slot) && EquipmentSourceAccess.permits(provider.container(), item.item(), endpoint, slot, false)
                    && sections.add(capacity.orElseThrow().layout().sectionAt(slot))) slots.add(slot);
        }
        for (int slot : slots) {
            var use = new ContainerColdLease.Claim(source, new OwnerOperationId(item.owner(), OwnerOperationId.Kind.CONTAINER_COLD_USE, item.revision() + 1),
                    grant.execution().actorId(), item.item(), direction, slot, capacity.orElseThrow(), exact, endpoint);
            var request = new ColdEquipmentUse.Prepared(item.owner(), operation(item, grant, OwnerOperationId.Kind.EQUIPMENT_COLD_TRANSFER),
                    item.revision(), claim.operation(), grant, body, vacancy.orElseThrow(), use);
            try { use.requireCapacity(stock.resources()); return Optional.of(request); } catch (IllegalArgumentException full) { /* Try another declared compartment. */ }
        }
        return Optional.empty();
    }
    /** Capacity/source advice only. Unknown loading/lease state is not a rejection. */
    static Optional<Boolean> receiverAvailable(ServerLevel level, FrontierV3SecurityOwners.Bindings bindings,
            FrontierV3SecurityOwners.ResourceHandle resources, ExactEquipmentState item, ShipmentEndpoint endpoint, boolean hot) {
        var source = resources.state().orElseThrow().sources().containers().get(endpoint.containerId());
        var provider = bindings.equipmentSources().get(endpoint.containerId());
        // DETACHED is a positively saved COLD source, not a missing receiver.
        // Loading and an active source lease remain waits below; actual space
        // is checked against the independent exact and fungible owners.
        if (source == null || provider == null) return Optional.of(false);
        if (hot) {
            var at = provider.surface().position(); var position = new BlockPos(at.x(), at.y(), at.z());
            if (!FrontierV3LoadedWorld.ready(level, position)) return Optional.empty();
            var nativeContainer = FrontierV3FixedContainerProviders.inspect(level, position, provider.container()).orElse(null);
            if (nativeContainer == null) return Optional.of(false);
            if (!nativeContainer.declared()) return Optional.empty();
            for (int index = 0; index < nativeContainer.inventory().getContainerSize(); index++)
                if (nativeContainer.inventory().getItem(index).isEmpty() && EquipmentSourceAccess.permits(provider.container(), item.item(), endpoint, index, false)) return Optional.of(true);
            return Optional.of(false);
        }
        if (!source.permitsCold()) return Optional.empty();
        var capacity = FrontierV3ColdStorageCapacity.captureExact(bindings, resources, source); if (capacity.isEmpty()) return Optional.empty();
        var exact = FrontierV3StockSourceProjection.currentExact(source.owner(), source.container(), bindings);
        var sections = new HashSet<ContainerSectionId>();
        for (int slot = 0; slot < capacity.orElseThrow().layout().capacity(); slot++)
            if (!exact.slots().containsKey(slot) && EquipmentSourceAccess.permits(provider.container(), item.item(), endpoint, slot, false)
                    && sections.add(capacity.orElseThrow().layout().sectionAt(slot))) {
                if (!(item.item().custody() instanceof InventoryCustody.Actor actor)) return Optional.empty();
                var use = new ContainerColdLease.Claim(source, new OwnerOperationId(item.owner(), OwnerOperationId.Kind.CONTAINER_COLD_USE, item.revision() + 1),
                        actor.actorId(), item.item(), ActorContainerItemOrder.Direction.PLACE, slot, capacity.orElseThrow(), exact, endpoint);
                try { use.requireCapacity(resources.state().orElseThrow().resources()); return Optional.of(true); }
                catch (IllegalArgumentException full) { /* Try another declared compartment. */ }
            }
        return Optional.of(false);
    }
    private static OwnerOperationId operation(ExactEquipmentState item, ResidentAuthorityState.Grant grant, OwnerOperationId.Kind kind) {
        return new OwnerOperationId(grant.controller(), kind, item.acceptedSequences().getOrDefault(grant.controller(), 0L) + 1);
    }
}
