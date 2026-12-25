package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Exact custody change under a short exclusive detached-container lease.
 * Owner messages complete it without a Minecraft body, tick or physical WAL. */
public final class ColdEquipmentUse {
    private ColdEquipmentUse() { }
    /** A fully captured detached source. Inventory presentation and native
     * admission stay with the caller. A declaration alone never grants custody. */
    public static Optional<ExactEquipmentChange> plan(ResourceStockState stock, ExactEquipmentState item,
            ExactEquipmentChange.Reserve claim, ResidentAuthorityState.Grant grant, ShipmentEndpoint endpoint, boolean taking,
            ActorBodyOwnerState body, ActorBodyTravel.Vacancy vacancy, ContainerRecord installed, ColdContainerCapacity capacity,
            ContainerExactImage exact) {
        var source = capacity.source();
        var direction = taking ? ActorContainerItemOrder.Direction.TAKE : ActorContainerItemOrder.Direction.PLACE;
        var slots = new ArrayList<Integer>();
        if (taking && item.item().custody() instanceof InventoryCustody.ContainerSlot slot && slot.containerId().equals(source.container())) slots.add(slot.slot());
        else if (!taking) slots.addAll(freeCompartments(item, endpoint, installed, capacity, exact));
        for (int slot : slots) {
            var use = new ContainerColdLease.Claim(source, new OwnerOperationId(item.owner(), OwnerOperationId.Kind.CONTAINER_COLD_USE, item.revision() + 1),
                    grant.execution().actorId(), item.item(), direction, slot, capacity, exact, endpoint);
            var request = new ColdEquipmentUse.Prepared(item.owner(), new OwnerOperationId(grant.controller(),
                    OwnerOperationId.Kind.EQUIPMENT_COLD_TRANSFER, item.acceptedSequences().getOrDefault(grant.controller(), 0L) + 1),
                    item.revision(), claim.operation(), grant, body, vacancy, use);
            try { use.requireCapacity(stock.resources()); return Optional.of(request); } catch (IllegalArgumentException full) { /* Try another declared compartment. */ }
        }
        return Optional.empty();
    }

    /** One free slot in every declared compartment that admits this item. */
    public static List<Integer> freeCompartments(ExactEquipmentState item, ShipmentEndpoint endpoint, ContainerRecord installed,
            ColdContainerCapacity capacity, ContainerExactImage exact) {
        var slots = new ArrayList<Integer>();
        var sections = new HashSet<ContainerSectionId>();
        for (int slot = 0; slot < capacity.layout().capacity(); slot++)
            if (!exact.slots().containsKey(slot) && EquipmentSourceAccess.permits(installed, item.item(), endpoint, slot, false)
                    && sections.add(capacity.layout().sectionAt(slot))) slots.add(slot);
        return slots;
    }

    /** Whether one of these compartments can receive a carried item now. Advice only: it takes no lease. */
    public static boolean receives(ResourceStockState stock, ExactEquipmentState item, InventoryCustody.Actor carrier, ShipmentEndpoint endpoint,
            List<Integer> slots, ColdContainerCapacity capacity, ContainerExactImage exact) {
        for (int slot : slots) {
            var use = new ContainerColdLease.Claim(capacity.source(), new OwnerOperationId(item.owner(), OwnerOperationId.Kind.CONTAINER_COLD_USE, item.revision() + 1),
                    carrier.actorId(), item.item(), ActorContainerItemOrder.Direction.PLACE, slot, capacity, exact, endpoint);
            try { use.requireCapacity(stock.resources()); return true; } catch (IllegalArgumentException full) { /* Try another declared compartment. */ }
        }
        return false;
    }

    public record Prepared(CanonicalOwnerId target, OwnerOperationId operation, long expectedRevision, OwnerOperationId reservation,
            ResidentAuthorityState.Grant activity, ActorBodyOwnerState actor, ActorBodyTravel.Vacancy vacancy, ContainerColdLease.Claim source) implements ExactEquipmentChange {
        public Prepared {
            Objects.requireNonNull(target); Objects.requireNonNull(operation); Objects.requireNonNull(reservation); Objects.requireNonNull(activity);
            Objects.requireNonNull(actor); Objects.requireNonNull(vacancy); Objects.requireNonNull(source); vacancy.require(actor.body());
            if (!target.equals(source.operation().producer()) || operation.kind() != OwnerOperationId.Kind.EQUIPMENT_COLD_TRANSFER
                    || !operation.producer().equals(activity.controller()) || expectedRevision < 0 || actor.travel().isPresent()
                    || !source.actor().equals(actor.body().owner().subject()) || !activity.execution().actorId().equals(source.actor())
                    || !target.world().equals(actor.body().owner().world()) || !target.world().equals(activity.controller().world())
                    || source.operation().sequence() != Math.incrementExact(expectedRevision)
                    || !actor.body().location().supportingSurface().equals(source.endpoint().station())
                    || reservation.kind() != OwnerOperationId.Kind.EQUIPMENT_RESERVE || !reservation.producer().equals(operation.producer()))
                throw new IllegalArgumentException("COLD item transfer lost its exact owner, worker, vacancy or source visit");
        }
        public ExactItemStack successor() {
            return source.item().withCustody(source.direction() == ActorContainerItemOrder.Direction.TAKE
                    ? new InventoryCustody.Actor(source.actor()) : new InventoryCustody.ContainerSlot(source.source().container(), source.slot()));
        }
        public boolean current(ExactEquipmentState state) {
            return state.owner().equals(target) && state.revision() == expectedRevision && !state.nativePending() && !state.retired()
                    && state.item().equals(source.item()) && operation.sequence() > state.acceptedSequences().getOrDefault(operation.producer(), Long.MAX_VALUE)
                    && state.permittedUses().getOrDefault(operation.producer(), Set.of()).contains(activity.execution().activityKind())
                    && state.reservation().filter(claim -> claim.operation().equals(reservation) && ExactEquipmentState.borrowerMatches(claim, activity.execution())
                        && (source.direction() != ActorContainerItemOrder.Direction.TAKE || claim.source().equals(source.endpoint()))).isPresent();
        }
    }
    public record Applied(Prepared request, ContainerColdLease lease) implements ExactEquipmentChange {
        public Applied { Objects.requireNonNull(request); Objects.requireNonNull(lease); if (!lease.claim().equals(request.source())) throw new IllegalArgumentException("foreign COLD source lease"); }
        public CanonicalOwnerId target() { return request.target(); }
        public OwnerOperationId operation() { return new OwnerOperationId(target(), OwnerOperationId.Kind.EQUIPMENT_COLD_APPLIED, request.source().operation().sequence()); }
    }
    public record Closed(Prepared request, boolean applied) implements ExactEquipmentChange {
        public Closed { Objects.requireNonNull(request); }
        public CanonicalOwnerId target() { return request.target(); }
        public OwnerOperationId operation() { return new OwnerOperationId(target(), OwnerOperationId.Kind.EQUIPMENT_COLD_CLOSED, request.source().operation().sequence()); }
    }
    public record Pending(Prepared request, Optional<ContainerColdLease> lease) {
        public Pending { Objects.requireNonNull(request); Objects.requireNonNull(lease); if (lease.filter(value -> !value.claim().equals(request.source())).isPresent()) throw new IllegalArgumentException("COLD item retained another source lease"); }
    }
    public record State(Optional<Pending> pending, Optional<Closed> last) {
        public State { Objects.requireNonNull(pending); Objects.requireNonNull(last); }
        public static State empty() { return new State(Optional.empty(), Optional.empty()); }
        public boolean accepted(ExactEquipmentChange change) {
            return change instanceof Prepared request && (pending.filter(value -> value.request().equals(request)).isPresent() || last.filter(value -> value.request().equals(request)).isPresent())
                    || change instanceof Applied applied && pending.filter(value -> value.request().equals(applied.request()) && value.lease().equals(Optional.of(applied.lease()))).isPresent()
                    || change instanceof Closed closed && last.equals(Optional.of(closed));
        }
    }
    static ExactEquipmentState apply(ExactEquipmentState state, ExactEquipmentChange change) {
        if (state.coldUse().accepted(change)) return state;
        ExactItemStack item = state.item(); var sequences = state.acceptedSequences(); State next;
        if (change instanceof Prepared request) {
            if (!request.current(state)) throw new IllegalArgumentException("COLD item transfer lost its current reservation or item predecessor");
            var updated = new LinkedHashMap<>(sequences); updated.put(request.operation().producer(), request.operation().sequence()); sequences = Map.copyOf(updated);
            next = new State(Optional.of(new Pending(request, Optional.empty())), state.coldUse().last());
        } else {
            var pending = state.coldUse().pending().orElseThrow(() -> new IllegalArgumentException("COLD consequence without its retained request"));
            if (change instanceof Applied applied) {
                if (!applied.request().equals(pending.request()) || pending.lease().isPresent()) throw new IllegalArgumentException("duplicate or foreign COLD application");
                item = applied.request().successor(); next = new State(Optional.of(new Pending(applied.request(), Optional.of(applied.lease()))), state.coldUse().last());
            } else {
                var closed = (Closed) change;
                if (!closed.request().equals(pending.request()) || closed.applied() != pending.lease().isPresent()) throw new IllegalArgumentException("COLD closure lost its exact custody outcome");
                next = new State(Optional.empty(), Optional.of(closed));
            }
        }
        return new ExactEquipmentState(state.owner(), item, Math.incrementExact(state.revision()), state.permittedUses(), sequences, state.reservation(), Optional.of(change),
                state.transfer(), state.lastSettled(), state.meleeUse(), state.death(), state.rangedUse(), state.groundPickup(), state.playerToss(), state.groundLoss(), state.containerMove(), state.actorDrop(), next, state.lastWork());
    }
}
