package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;

/** Adoption of a finished calculation by an owner whose stock has moved on.
 * The premises come from the shared admission rule; remaining work is projected
 * onto current publications instead of restarting the calculation. */
final class ProductionAdoption {
    private ProductionAdoption() { }

    private static ProductionAdmissionFacts facts(SettlementManufacturing.Input input, SettlementManufacturing.Market market) {
        return new ProductionAdmissionFacts(ProductionSourceCatalog.read(input.field(), input.forest(), input.mining(), input.mineralOpportunities()),
                input.living(), OwnedGuardEquipmentDemand.read(input.economy(), input.security()),
                input.stations().stream().map(ProductionStationOwnerState::station).toList(), market.activeConsumptions());
    }

    static String gate(SettlementManufacturing.Input before, SettlementManufacturing.Input current, SettlementManufacturing.Market market,
            OwnedProductionDemand.Result demand) {
        var gate = facts(before, market).gate(facts(current, market), before.sourceUse(demand));
        if (!gate.equals(ProductionAdmissionFacts.READY)) return gate;
        if (current.tick() >= market.validUntil(demand)) return "INTENT_EXPIRED";
        if (ProductionExecutionProgramme.needsFreshForecast(demand, current.stock(), current.stations())) return "PREPARATION_BASIS_CHANGED";
        return gate;
    }

    static OwnedProductionDemand.Execution project(SettlementManufacturing.Input before, Collection<LogisticsJob> formerCouriers,
            SettlementManufacturing.Input current, Collection<LogisticsJob> couriers, SettlementManufacturing.Market market,
            OwnedProductionDemand.Result demand) {
        var progress = ProductionPlanningProgress.compare(before.stock().resources(), formerCouriers, current.stock().resources(), couriers);
        if (progress == ProductionPlanningProgress.Result.UNCHANGED && before.stations().equals(current.stations())
                && before.equipment().equals(current.equipment()) && before.activities().equals(current.activities())
                && before.stock().sources().equals(current.stock().sources()))
            return new OwnedProductionDemand.Execution(demand, Set.of());
        return market.projectExecution(current, demand);
    }
}
