package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.util.*;

/** Read only: the selected joint schedule proves issue at the producer. A
 * separate captured handoff or consuming reservation is needed to prove use. */
public final class EquipmentServiceEvidence {
    private EquipmentServiceEvidence() { }

    public enum Phase { BY_TARGET, BY_SHORTAGE, LATER_IN_WINDOW, RETURN_UNKNOWN, AFTER_WINDOW, NO_DATED_SHORTAGE }
    public record Receipt(String pool, String option, String operation, Optional<String> station,
            long issued, OptionalLong usable, OptionalLong target, OptionalLong positionsLost,
            OptionalLong wearLost, long horizon, Phase phase) { }

    public static List<Receipt> selected(ProductionPortfolioChoice.Alternative alternative,
            ProductionChainAllocation.JointSelection selected) {
        var proof = selected.next().materialWitness();
        if (proof.isEmpty()) return List.of();
        var scheduled = proof.orElseThrow();
        var processes = new HashMap<String, SupplyPlanner.Process>();
        alternative.production().basis.processes().forEach(process -> processes.put(process.id(), process));
        var receipts = new ArrayList<Receipt>();
        var byProduct = new HashMap<String, Deque<ProductionMaterialWitness.Event>>();
        for (var event : scheduled.events()) byProduct.computeIfAbsent(event.product(), ignored -> new ArrayDeque<>()).add(event);
        for (var demand : alternative.serviceDemands()) {
            if (demand.recovery().isEmpty()) continue;
            var window = demand.recovery().orElseThrow();
            for (var choice : new TreeMap<>(selected.serviceAssignments().getOrDefault(demand.key(), Map.of())).entrySet()) {
                if (choice.getValue() <= 0) continue;
                var offers = byProduct.get(choice.getKey());
                if (offers == null) continue;
                long remaining = choice.getValue();
                while (remaining > 0 && !offers.isEmpty()) {
                    var event = offers.removeFirst();
                    remaining -= Math.min(remaining, event.output());
                    var process = processes.get(event.process());
                    if (process == null) continue;
                    var service = process.finite().flatMap(FiniteProductionCapacity::equipment)
                            .filter(EquipmentTimeline.Use::service);
                    var returnTime = service.map(EquipmentTimeline.Use::returnTravel).orElse(OptionalLong.empty());
                    receipts.add(receipt(demand.key(), window, event, returnTime));
                }
            }
        }
        return List.copyOf(receipts);
    }

    static Receipt receipt(String key, ProductionServiceDemand.Recovery window, ProductionMaterialWitness.Event event,
            OptionalLong transfer) {
        long released = event.releasedAt();
        OptionalLong usable = transfer.isPresent() && transfer.getAsLong() <= Long.MAX_VALUE - released
                ? OptionalLong.of(Math.addExact(released, transfer.getAsLong())) : OptionalLong.empty();
        var target = window.targets().get(event.product());
        var gap = window.gap();
        var positions = gap.map(ProductionServiceDemand.Recovery.Gap::positionsAt).orElse(OptionalLong.empty());
        var wear = gap.map(ProductionServiceDemand.Recovery.Gap::wearAt).orElse(OptionalLong.empty());
        Phase phase;
        if (released > window.horizon() || usable.orElse(0) > window.horizon()) phase = Phase.AFTER_WINDOW;
        else if (usable.isEmpty()) phase = Phase.RETURN_UNKNOWN;
        else if (gap.isEmpty()) phase = Phase.NO_DATED_SHORTAGE;
        else if (target != null && usable.getAsLong() <= target) phase = Phase.BY_TARGET;
        else if (usable.getAsLong() <= gap.orElseThrow().afterTicks()) phase = Phase.BY_SHORTAGE;
        else phase = Phase.LATER_IN_WINDOW;
        return new Receipt(key, event.product(), event.id(), event.scope(), released, usable,
                target == null ? OptionalLong.empty() : OptionalLong.of(target), positions, wear, window.horizon(), phase);
    }
}
