package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;

/** The decision, addressable stock change and delivery receipt are separate
 * transitions. Recruitment can only see the published stock projection. */
class SettlementAdmission {
    private final OwnerMailbox<SettlementEconomyState, SettlementEconomyEvent> economy;
    private final OwnerMailbox<ResourceStockState, ResourceStockChange> stock;

    SettlementAdmission(SettlementEconomyState initial, ResourceStockState resources) {
        economy = new OwnerMailbox<>(initial, SettlementEconomyState::revision, (s, event) -> event.apply(s));
        stock = new OwnerMailbox<>(resources, ResourceStockState::revision, ResourceStockState::apply);
    }

    SettlementEconomyState economy() { return economy.view(); }
    ResourceStockState stock() { return stock.view(); }

    final void economicEvent(SettlementEconomyEvent event) {
        var state = economy();
        var key = new OwnerMailbox.Key(state.owner(), state.revision() + 1);
        var receipt = economy.decide(key, state.revision(), before -> Optional.of(event));
        economy.publish(receipt);
        economy.acknowledge(receipt);
    }

    OwnerMailbox.Receipt<ResourceStockChange> publishDecision(SettlementProductionPlan decision, long stockRevision) {
        economicEvent(new SettlementEconomyEvent.ProductionPlanned(economy().productionAdmitted(), decision));
        var plan = economy().production().orElseThrow();
        var operation = new OwnerOperationId(plan.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, plan.sequence());
        var allocation = new ResourceAllocationChanged(stock().owner(), operation, plan);
        return stock.decide(new OwnerMailbox.Key(operation.producer(), operation.sequence()), stockRevision,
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
}
