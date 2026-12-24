package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.ProductionPlanningContinuation;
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

    /** Only the opening quote goes through this adapter. Its physical inputs
     * are immutable until the stock owner has admitted the first proposal. */
    final class Opening {
        private final SettlementEconomyState economyBasis = economy();
        private final ResourceStockState stockBasis = stock();
        private final ProductionPlanningContinuation continuation = new ProductionPlanningContinuation();
        private SettlementProductionPlan answer;
        private final Map<Long, Integer> queries = new TreeMap<>();

        private Opening() {
            continuation.evidence(probe -> queries.put(probe.id(), probe.workLimit()));
        }

        long searchWork() { return continuation.summary().work(); }
        int trials() { return continuation.summary().trials(); }
        Map<Long, Integer> searchLimits() { return Collections.unmodifiableMap(queries); }

        ProductionPlanningContinuation.Progress progress() { return continuation.progress(); }
        boolean current() { return economyBasis == economy() && stockBasis == stock(); }
        long economyRevision() { return economyBasis.revision(); }
        long stockRevision() { return stockBasis.revision(); }

        boolean advance() {
            if (answer == null) answer = continuation.advance(() -> world.review(economyBasis,
                    stockBasis, world.tools, world.mine, 0)).orElse(null);
            return answer != null;
        }
    }

    private Opening active;

    Opening opening() {
        if (economy().production().isPresent()) throw new IllegalStateException("opening plan already issued");
        if (active == null || !active.current()) active = new Opening();
        return active;
    }

    OwnerMailbox.Receipt<ResourceStockChange> propose() {
        var task = opening();
        while (!task.advance()) {
            if (task.progress().visits() >= 256) throw new TurnQueue.Limit("planning visits", 0, "economy");
        }
        return accept(task).orElseThrow();
    }

    Optional<OwnerMailbox.Receipt<ResourceStockChange>> accept(Opening task) {
        if (task != active || !task.current()) return Optional.empty();
        if (task.answer == null) throw new IllegalStateException("unfinished opening search");
        active = null;
        return Optional.of(publishDecision(task.answer, task.stockRevision()));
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
