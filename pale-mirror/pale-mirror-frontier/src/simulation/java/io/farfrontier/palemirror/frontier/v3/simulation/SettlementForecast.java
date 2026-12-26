package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.ProductionPlanningContinuation;
import io.farfrontier.palemirror.frontier.v3.model.supply.ProductionPlanningIncomplete;
import java.util.*;

/** The dated capacity forecast that the server prepares beside its production plans. The plan itself never
 * contains it: without this calculation neither a mine nor the forest learns that the ovens lack heat. */
final class SettlementForecast {
    /** The server asks again one strategic review after an answer, but this background work yields to every
     * plan: an isolated server at 100 ticks per second published 37 forecasts in 280 000 ticks, typically 3000–9000 apart. */
    private static final long OBSERVED_INTERVAL = 6000;
    private final SettlementOpening opening;
    private final SettlementAdmission owners;
    private final TurnQueue queue;
    private final List<TurnQueue.Wake> turns;
    private final List<Map<String, Object>> audit = new ArrayList<>();
    private ProductionForecast current;
    private ProductionPlanningContinuation continuation;
    private SettlementManufacturing.Input input;
    private SettlementManufacturing.Market market;

    SettlementForecast(SettlementOpening opening, SettlementAdmission owners, TurnQueue queue, List<TurnQueue.Wake> turns) {
        this.opening = opening;
        this.owners = owners;
        this.queue = queue;
        this.turns = turns;
    }

    List<Map<String, Object>> audit() { return List.copyOf(audit); }

    /** Consumers read the latest publication that is still valid, as on the server. */
    OwnedProductionDemand.FuelProspect heat() {
        long tick = queue.dispatch().tick();
        return Optional.ofNullable(current).filter(value -> value.current(tick)).flatMap(ProductionForecast::outlook)
                .map(OwnedProductionDemand.FoodOutlook::fuelProspect).orElse(OwnedProductionDemand.FuelProspect.NONE);
    }

    void begin() {
        turns.add(queue.dispatch());
        input = opening.planning.apply(owners.economy(), owners.stock());
        market = opening.market(queue.dispatch().tick());
        continuation = new ProductionPlanningContinuation();
        queue.resume("economy/forecast", this::prepare);
    }

    private void prepare() {
        turns.add(queue.dispatch());
        long tick = queue.dispatch().tick();
        try {
            var answer = FrontierWorldState.duringUnpublishedTransition(() -> ImmutablePlanningScope.within(() ->
                    continuation.advance(() -> market.forecast(input))));
            if (answer.isEmpty()) {
                queue.resume("economy/forecast", this::prepare);
                return;
            }
            var next = answer.orElseThrow();
            // An answer older than its own horizon is no longer advice.
            if (next.current(tick)) current = next;
            var facts = new TreeMap<String, Object>(Map.of("tick", tick, "capturedAt", next.asOfTick(), "validUntil", next.validUntilTick(),
                    "pending", next.pendingAssessments().stream().sorted().toList()));
            next.outlook().ifPresent(food -> facts.putAll(Map.of("need", food.householdNeed(), "bread", food.availableBread(),
                    "covered", food.datedBreadWithSelectedPurchases(), "bake", food.plannedBake(), "harvest", food.plannedHarvest(),
                    "extraHeat", food.fuelProspect().additionalHeat(), "plannedFuel", food.fuelProspect().plannedSourceUnits())));
            audit.add(facts);
        } catch (ProductionPlanningIncomplete refused) {
            audit.add(Map.of("tick", tick, "capturedAt", input.tick(), "incomplete", Objects.toString(refused.getMessage(), "")));
        }
        continuation = null;
        input = null;
        market = null;
        queue.post(Math.addExact(tick, Math.max(OBSERVED_INTERVAL, opening.state.world.ruleset().cadence().strategicReviewInterval())),
                TurnQueue.Lane.REVIEW, "economy/forecast-due", this::begin);
    }
}
