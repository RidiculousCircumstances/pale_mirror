package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.*;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ProductionSpecializationTest {
    private FrontierWorldState initial() {
        return FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:fuel-specialization"), 41,
                FrontierRulesets.fuelledQuarryGraybox()));
    }
    @Test void finiteMixedFacesAndDifferentFieldsUseOnePinnedRecoverableDeclaration() {
        var state = initial(); var profile = state.bootstrap().ruleset();
        var deposits = state.extractionSites().deposits().values();
        assertEquals(6, deposits.size());
        assertEquals(3, deposits.stream().filter(deposit -> deposit.site().layout().cells().stream()
                .anyMatch(cell -> cell.definition().before().kind().equals("minecraft:coal_ore"))).count());
        assertEquals(24, deposits.stream().flatMap(deposit -> deposit.site().layout().cells().stream())
                .filter(cell -> cell.definition().before().kind().equals("minecraft:coal_ore")).count());
        var producers = GrayboxQuarryPlan.producerSettlements(state.bootstrap()).stream().map(Settlement::id).collect(java.util.stream.Collectors.toSet());
        for (var site : FrontierResourceSitePlan.compile(state.bootstrap()).values())
            assertEquals(producers.contains(site.settlementId()) ? 64 : 256, site.layout().cells().size());
        var coal = profile.extraction().definitionFor(new BlockExtraction.Block("minecraft:coal_ore", Map.of())).orElseThrow();
        assertEquals(List.of(new BlockExtraction.Output("minecraft:coal", 1)), coal.coldOutput());
        var codec = new FrontierWorldStateCodec(); assertEquals(state, codec.decode(codec.encode(state)));
    }
}
