package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.*;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class CoalDepositReserveTest {
    private static FrontierWorldState initial() {
        return FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:finite-coal"),
                20260918065L, FrontierRulesets.marketQuarryGraybox()));
    }
    @Test void longReserveIsFinitePhysicalOreNotFreeInventoryOrAnExpandedInitialJobPool() {
        var state = initial(); var rules = state.bootstrap().ruleset();
        assertTrue(rules.goodsTrade().supplyPlanning().economics().isPresent());
        assertTrue(rules.initialSettlementStocks().stream().noneMatch(stock -> stock.itemKind().equals("minecraft:coal")));
        assertTrue(state.inventory().fungibleResources().lots().values().stream().noneMatch(lot -> lot.itemKind().equals("minecraft:coal")));
        assertTrue(rules.goodsTrade().supplyPlanning().reserves().isPresent());
        long coal = 0; int producers = 0;
        for (var deposit : state.extractionSites().deposits().values()) {
            assertEquals(64, deposit.site().layout().cells().size(), "geology is not a pre-admitted giant work pool");
            var ore = ExtractionWorksiteBlocks.declared(deposit).stream()
                    .filter(block -> block.block().kind().equals("minecraft:coal_ore")).toList();
            if (ore.isEmpty()) continue;
            producers++;
            assertTrue(Set.of(1336, 384).contains(ore.size()), "primary and secondary finite ore bodies"); coal += ore.size();
            var outside = ore.stream().filter(block -> block.key().role() == WorksiteBlock.Role.NATURAL_TERRAIN).findFirst().orElseThrow();
            var sample = ExtractionGroundKnowledge.forSite(state, deposit).at(outside.position()).orElseThrow();
            assertEquals("minecraft:coal_ore", sample.block().kind());
            assertEquals(io.farfrontier.palemirror.frontier.v3.model.geometry.KnownBlockGeometry.Sample.Permission.PUBLIC, sample.permission());
            assertTrue(state.bootstrap().bounds().contains(outside.position()));
        }
        assertEquals(12, producers); assertEquals(10320, coal);
        long required = ProductionFuelReserve.requiredItems(rules.production(), rules.workCatalog(), BakeryRecipes.BREAD,
                "minecraft:coal", 64, state.bootstrap().settlements().size(), 100_000);
        assertTrue(coal >= required, "finite veins cover every existing bakery at the maximum normal rate");
        assertEquals(state, new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(state)));
    }

    static FrontierWorldState withoutFinishedFood(FrontierWorldState state) {
        var ledger = state.inventory().fungibleResources();
        for (var account : List.copyOf(ledger.accounts().values())) {
            var bread = new TreeMap<SubjectId, Integer>();
            for (var lot : account.lotQuantities().entrySet())
                if (ledger.lots().get(lot.getKey()).itemKind().equals("minecraft:bread") && lot.getValue() > 1)
                    bread.put(lot.getKey(), lot.getValue() - 1);
            if (!bread.isEmpty()) ledger = ledger.destroy(account.id(), bread, Map.of());
        }
        return state.withInventory(state.inventory().withFungibleResources(ledger));
    }
}
