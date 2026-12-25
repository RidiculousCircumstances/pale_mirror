package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.ownership.SettlementManufacturing;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.function.Supplier;

/** One coalesced economic projection per home. Route continuations never own it. */
final class FrontierV3OwnedCropDemand {
    record Advice(Map<ResourceSiteKind, Long> missing, Map<ResourceSiteKind, Long> immediateMissing, Map<ResourceSiteKind, Long> deadlines,
            Map<ResourceSiteKind, OwnedCropDemand.DeliveryBatch> batches, long atTick) {
        Advice { missing = Map.copyOf(missing); immediateMissing = Map.copyOf(immediateMissing); deadlines = Map.copyOf(deadlines); batches = Map.copyOf(batches); }
        static Advice calculate(SettlementManufacturing.Input input) {
            var food = HouseholdFoodDemand.calculate(input.rules(), input.living(), input.activities(), input.stock(), input.tick());
            var production = input.economy().production().orElseThrow();
            return new Advice(OwnedCropDemand.read(input.rules(), food, production.shortfalls(), production.supply()),
                    Map.of(ResourceSiteKind.WHEAT_FIELD, food.wheatSafety()),
                    OwnedCropDemand.deadlines(input.rules(), food, production.supply()), OwnedCropDemand.deliveryBatches(input.rules(), production, food), input.tick());
        }
    }
    private CompletableFuture<Advice> pending;
    private SettlementManufacturing.Input basis;
    private Advice current;
    private OwnerCalculationDependency lastIdentity;
    Optional<OwnerCalculationDependency> lastIdentity() { return Optional.ofNullable(lastIdentity); }
    private long nextRefresh;
    Optional<Advice> current() { return Optional.ofNullable(current); }
    long nextRefresh() { return nextRefresh; }
    boolean ready() { return pending != null && pending.isDone(); }
    boolean pending() { return pending != null; }
    Optional<io.farfrontier.palemirror.frontier.v3.model.ownership.OwnerWait> condition(long tick) {
        if (!(pending instanceof FrontierV3CalculationFuture<?> calculation)) return Optional.empty();
        return Optional.of(new io.farfrontier.palemirror.frontier.v3.model.ownership.OwnerWait(calculation.identity(),
                io.farfrontier.palemirror.frontier.v3.model.ownership.OwnerWait.ExpectedResult.CALCULATION_COMPLETION, "FIELD_DEMAND", tick));
    }
    void advance(SettlementManufacturing.Input latest,
            Function<Supplier<Optional<Advice>>, Optional<CompletableFuture<Advice>>> schedule, Runnable wake) {
        // Advice is not a reservation/commit. Accept progress even if another
        // publication arrived, then coalesce a refresh; exact revision rejection
        // would starve this projection while residents continuously consume/work.
        if (ready()) {
            if (pending instanceof FrontierV3CalculationFuture<?> calculation) { calculation.observed(); calculation.traceStage("CONSUMED"); lastIdentity = calculation.identity(); }
            else lastIdentity = null;
            current = pending.join(); pending = null;
        }
        if (latest.economy().production().isEmpty()) { current = null; return; }
        if (pending != null || basis != null && sameInputs(basis, latest) && latest.tick() < nextRefresh) return;
        schedule.apply(() -> Optional.of(Advice.calculate(latest))).ifPresent(future -> {
            basis = latest;
            nextRefresh = latest.tick() + Math.max(1, latest.rules().cadence().resourceHarvestRetryInterval());
            pending = future; future.whenComplete((ignored, error) -> wake.run());
        });
    }
    private static boolean sameInputs(SettlementManufacturing.Input a, SettlementManufacturing.Input b) {
        return a.bootstrap() == b.bootstrap() && a.home().equals(b.home())
                && a.stock().resources() == b.stock().resources() && a.stock().sources() == b.stock().sources()
                && a.activities().people() == b.activities().people() && a.stores().equals(b.stores())
                && a.equipment().equals(b.equipment()) && a.stations().equals(b.stations()) && a.living().equals(b.living())
                && a.clinical() == b.clinical() && a.economy().permissions().equals(b.economy().permissions())
                && a.economy().guardTarget() == b.economy().guardTarget()
                && a.economy().production().equals(b.economy().production())
                && a.security() == b.security() && a.incoming().equals(b.incoming())
                && a.field().map(CultivationOwnerState::fields).orElse(null) == b.field().map(CultivationOwnerState::fields).orElse(null)
                && a.forest().map(ForestryOwnerState::sources).orElse(null) == b.forest().map(ForestryOwnerState::sources).orElse(null)
                && a.mining().map(ExtractionOwnerState::sources).orElse(null) == b.mining().map(ExtractionOwnerState::sources).orElse(null);
    }
}
