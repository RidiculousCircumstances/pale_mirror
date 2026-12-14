package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.SupplyReservePlanner;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3EconomicPreparationRecoveryTest {
    private static FrontierV3OwnedProductionAllocation.Basis basis(Object resources, Object field) {
        var empty = Map.of();
        return new FrontierV3OwnedProductionAllocation.Basis(resources, empty, empty, field, empty, empty,
                List.of(), new ProductionSourceCatalog(Map.of(), Map.of(), Map.of(), Map.of()), empty, 0, empty, 0, Set.of(),
                List.of(), List.of(), List.of(), List.of(), empty, empty, List.of(), List.of(), Map.of(),
                new HouseholdFoodDemand.Demand(0, 0, 0, 0, SupplyReservePlanner.Rate.ZERO, 0), List.of(), List.of());
    }
    @Test void changedInputsCanRecoverWithoutAnAlreadyAcceptedReplacementButAnUnchangedFailureDoesNotSpin() {
        var resources = new Object(); var field = new Object(); var before = basis(resources, field);
        var failure = new FrontierV3PreparationContinuation.Failure(null, "FAILED", "foreign continued material source", false);
        var fault = new FrontierV3OwnedProductionAllocation.PreparationFault(7, 10, before, failure);
        assertTrue(fault.blocks(7, before));
        assertTrue(fault.blocks(7, basis(resources, field)), "a new capture alone is not a changed input");
        assertFalse(fault.blocks(7, basis(new Object(), field)), "stock changes can wake preparation without a new accepted plan");
        assertFalse(fault.blocks(7, basis(resources, new Object())), "source progress can recover its renewal");
        assertFalse(fault.blocks(8, before));
        var linkage = new FrontierV3OwnedProductionAllocation.PreparationFault(7, 10, before,
                new FrontierV3PreparationContinuation.Failure(null, "FAILED", "LinkageError", true));
        assertTrue(linkage.blocks(8, basis(new Object(), new Object())), "a broken runtime cannot be retried by gameplay changes");
    }
}
