package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;

/** The decision, addressable stock change and delivery receipt are separate
 * transitions. Recruitment can only see the published stock projection. */
final class WorkshopReview {
    private final WorkshopMap world;
    private final OwnerMailbox<SettlementEconomyState, SettlementEconomyEvent> economy;
    private final OwnerMailbox<ResourceStockState, ResourceStockChange> stock;

    WorkshopReview(WorkshopMap world) {
        this.world = world;
        economy = new OwnerMailbox<>(world.economy, SettlementEconomyState::revision, (s, event) -> event.apply(s));
        stock = new OwnerMailbox<>(world.stock, ResourceStockState::revision, ResourceStockState::apply);
    }

    SettlementEconomyState economy() { return economy.view(); }
    ResourceStockState stock() { return stock.view(); }

    private void economicEvent(SettlementEconomyEvent event) {
        var state = economy();
        var key = new OwnerMailbox.Key(state.owner(), state.revision() + 1);
        var receipt = economy.decide(key, state.revision(), before -> Optional.of(event));
        economy.publish(receipt);
        economy.acknowledge(receipt);
    }

    OwnerMailbox.Receipt<ResourceStockChange> propose() {
        economicEvent(new SettlementEconomyEvent.ProductionPlanned(economy().productionAdmitted(), world.review()));
        var plan = economy().production().orElseThrow();
        var operation = new OwnerOperationId(plan.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, plan.sequence());
        var allocation = new ResourceAllocationChanged(stock().owner(), operation, plan);
        return stock.decide(new OwnerMailbox.Key(operation.producer(), operation.sequence()), stock().revision(),
                before -> Optional.of(allocation));
    }

    void publish(OwnerMailbox.Receipt<ResourceStockChange> receipt) {
        stock.publish(receipt);
    }

    void acknowledge(OwnerMailbox.Receipt<ResourceStockChange> receipt) {
        stock.acknowledge(receipt);
        var plan = economy().production().orElseThrow();
        if (!(receipt.event().orElseThrow() instanceof ResourceAllocationChanged admitted)
                || !admitted.plan().equals(plan) || !stock().accepted(admitted))
            throw new IllegalStateException("stock has not confirmed this decision");
        if (economy().productionAdmitted() < plan.sequence())
            economicEvent(new SettlementEconomyEvent.ProductionAdmitted(plan.sequence()));
    }

    ResidentWorkPermissions allocation() {
        var kind = ResidentWorkKind.EXTRACTION;
        var policy = world.rules.labour().entries().get(kind);
        int target = MiningProductionRequests.staffingTarget(stock(), world.mine, policy.targetWorkers());
        var demand = new SettlementStaffingPort.Demand(kind, HumanCapability.EXTRACTION, target, target, policy.priority(), world.mine.jobs().keySet());
        var available = world.living.stream().map(profile -> new SettlementStaffingPolicy.Worker(profile, true, true, true, false)).toList();
        return SettlementStaffingPolicy.allocate(world.home, economy().permissions(), available, List.of(demand));
    }

    void staff() {
        var state = economy();
        economicEvent(new SettlementEconomyEvent.Staffed(state.permissions(), state.guardTarget(), state.offerSequence(),
                allocation(), state.guardTarget()));
    }
}
