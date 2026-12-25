package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;

/** The decision, addressable stock change and delivery receipt are separate
 * transitions. Recruitment can only see the published stock projection. */
class SettlementAdmission {
    private final OwnerMailbox<SettlementEconomyState, SettlementEconomyEvent> economy;
    private final OwnerMailbox<ResourceStockState, ResourceStockChange> stock;
    private final CustodyBook book;
    private long publicationTick;
    /** Notified after each accepted stock publication. */
    TurnQueue.Delivery stockPublished = () -> { };
    private record Submission(OwnerOperationId operation, long mailboxSequence) { }
    private final Map<CanonicalOwnerId, Submission> transfers = new HashMap<>();

    SettlementAdmission(SettlementEconomyState initial, ResourceStockState resources) {
        economy = new OwnerMailbox<>(initial, SettlementEconomyState::revision, (s, event) -> event.apply(s));
        book = new CustodyBook(resources);
        stock = new OwnerMailbox<>(resources, ResourceStockState::revision, (state, change) -> book.apply(state, change, publicationTick));
    }

    SettlementEconomyState economy() { return economy.view(); }
    ResourceStockState stock() { return stock.view(); }
    CustodyBook book() { return book; }

    void transfer(ResourceStockChange action, long tick) {
        var before = stock();
        publicationTick = tick;
        var operation = action.operation();
        // A lease and its release use the same operation sequence in separate
        // namespaces. The owner transport counts both deliveries.
        var prior = transfers.get(operation.producer());
        long sequence = prior == null ? 1 : prior.operation().equals(operation) ? prior.mailboxSequence()
                : Math.incrementExact(prior.mailboxSequence());
        var receipt = stock.decide(new OwnerMailbox.Key(operation.producer(), sequence),
                before.revision(), current -> Optional.of(action));
        stock.publish(receipt);
        stock.acknowledge(receipt);
        if (!stock().accepted(action)) throw new IllegalStateException("stock owner declined " + operation);
        transfers.put(operation.producer(), new Submission(operation, sequence));
        stockPublished.run();
    }

    /** The accepted plan may leave no free units of a withdrawn item. The stock owner refuses such a request. */
    Optional<String> refusal(ResourceStockChange action) {
        if (!(action instanceof ResourceStockColdChange.Transfer transfer)) return Optional.empty();
        try {
            stock().allocations().spend(stock(), transfer.access(), transfer.order());
            return Optional.empty();
        } catch (IllegalArgumentException refused) {
            if (!Objects.toString(refused.getMessage(), "").startsWith("ECONOMIC_ALLOCATION_REQUIRED")) throw refused;
            return Optional.of(refused.getMessage());
        }
    }

    final void economicEvent(SettlementEconomyEvent event) {
        var state = economy();
        var key = new OwnerMailbox.Key(state.owner(), state.revision() + 1);
        var receipt = economy.decide(key, state.revision(), before -> Optional.of(event));
        economy.publish(receipt);
        economy.acknowledge(receipt);
    }

    OwnerMailbox.Receipt<ResourceStockChange> publishDecision(SettlementProductionPlan decision, long stockRevision) {
        return publishDecision(decision, stockRevision, publicationTick);
    }

    OwnerMailbox.Receipt<ResourceStockChange> publishDecision(SettlementProductionPlan decision, long stockRevision, long at) {
        publicationTick = at;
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
