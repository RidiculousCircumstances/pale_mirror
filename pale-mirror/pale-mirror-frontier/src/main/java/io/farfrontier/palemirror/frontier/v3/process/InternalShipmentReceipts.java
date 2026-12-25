package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Addressed one-shot owner acceptance, not a periodic global receipt scan. */
final class InternalShipmentReceipts {
    static final String RECEIVE = "frontier.internal_shipment_receive";

    private record Inputs(Shipment shipment, Optional<ExactItemStack> individual,
            Optional<CustodyAccount> account, Optional<ClaimAllocation> claim,
            Map<SubjectId, ResourceLot> lots, List<PhysicalStackBinding> bindings) {
        static Inputs capture(FrontierWorldState state, SubjectId id) {
            var shipment = state.shipments().shipments().get(id);
            if (shipment == null || shipment.reception().isEmpty()) return new Inputs(shipment, Optional.empty(), Optional.empty(), Optional.empty(), Map.of(), List.of());
            if (shipment.cargo() instanceof ShipmentCargo.Individual cargo)
                return new Inputs(shipment, Optional.ofNullable(state.inventory().items().get(cargo.itemId())),
                        Optional.empty(), Optional.empty(), Map.of(), List.of());
            var resources = state.inventory().fungibleResources();
            var account = resources.accounts().get(shipment.receivingAccountId());
            var lots = new LinkedHashMap<SubjectId, ResourceLot>();
            if (account != null) account.lotQuantities().keySet().forEach(key -> lots.put(key, resources.lots().get(key)));
            return new Inputs(shipment, Optional.empty(), Optional.ofNullable(account),
                    Optional.ofNullable(resources.claims().get(shipment.reception().orElseThrow().claimId())), Map.copyOf(lots),
                    FungibleBindingReadIndex.forAccount(resources, shipment.receivingAccountId()));
        }
    }

    static FrontierScheduledPlanner planner() {
        return new FrontierScheduledPlanner() {
            @Override public boolean admissionInPreparation(ScheduledAction action) { return true; }
            @Override public List<ProposedEvent> plan(FrontierWorldState state, ScheduledAction action) {
                return receive(state, action, action.dueAt());
            }
            @Override public List<ProposedEvent> plan(FrontierWorldState state, ScheduledAction action, SimInstant now) {
                return receive(state, action, now);
            }
            @Override public Optional<ScheduledAdvisory<FrontierWorldState>> advice(FrontierWorldState snapshot, ScheduledAction action, SimInstant at) {
                if (at.compareTo(action.dueAt()) < 0) throw new IllegalArgumentException("receipt preparation precedes its due instant");
                var input = Inputs.capture(snapshot, action.subject());
                Objects.requireNonNull(input.shipment(), "retained internal receipt shipment");
                var owner = new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, input.shipment().receiver().settlementId());
                return Optional.of(ScheduledAdvisory.owned(owner, () -> {
                    var selected = receipt(snapshot, action);
                    return (current, now) -> {
                        if (now.compareTo(at) < 0 || now.compareTo(action.dueAt()) < 0
                                || !input.equals(Inputs.capture(current, action.subject()))) return Optional.empty();
                        // This owner reconstructs its new wake at publication time.
                        // The acknowledged shipment/receipt/revision never changes.
                        return Optional.of(new ScheduledPreparation.Ready(() -> events(action, selected, now)));
                    };
                }));
            }
        };
    }
    static ScheduledAction at(Shipment shipment, long tick) {
        var receipt = shipment.reception().orElseThrow();
        return new ScheduledAction(new ScheduleId("schedule:internal-shipment/" + receipt.id().value().replace(':', '/')),
                new SimInstant(tick), 15, shipment.id(), RECEIVE, 1);
    }
    static List<ProposedEvent> wake(Shipment shipment, long tick) {
        return List.of(new ProposedEvent(shipment.id(), new ScheduleEffect.Created(at(shipment, Math.addExact(tick, 1)))));
    }
    static List<ProposedEvent> receive(FrontierWorldState state, ScheduledAction action, SimInstant now) {
        if (now.compareTo(action.dueAt()) < 0) throw new IllegalArgumentException("receipt publication precedes its due instant");
        return events(action, receipt(state, action), now);
    }
    private static Optional<InternalShipmentReceived> receipt(FrontierWorldState state, ScheduledAction action) {
        var shipment = Objects.requireNonNull(state.shipments().shipments().get(action.subject()), "internal receipt shipment");
        if (shipment.reception().isEmpty()) return Optional.empty();
        if (!action.kind().equals(RECEIVE) || !at(shipment, action.dueAt().ticks()).equals(action))
            throw new IllegalArgumentException("internal reception lost its exact addressed schedule");
        var event = new InternalShipmentReceived(shipment.id(), shipment.revision(), shipment.reception().orElseThrow().id());
        InternalShipmentStateSupport.receive(state, shipment.id(), event);
        return Optional.of(event);
    }
    private static List<ProposedEvent> events(ScheduledAction action, Optional<InternalShipmentReceived> receipt, SimInstant now) {
        var cancelled = new ProposedEvent(action.subject(), new ScheduleEffect.Cancelled(action.id()));
        return receipt.map(event -> List.of(new ProposedEvent(action.subject(), event), cancelled,
                ShipmentProcess.wake(action.subject(), now.ticks()))).orElseGet(() -> List.of(cancelled));
    }
    private InternalShipmentReceipts() { }
}
