package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.extraction.NativeMineralRules;
import java.util.*;

/** What settlers bring with them. The amounts follow the size of the party: food until its own
 * first harvest can be baked, and enough field tools to sow that harvest. Finite, never renewed. */
public final class FoundingSupplies {
    /** Ripening takes under three days; sowing, harvest, milling and carrying take the rest. */
    private static final int DAYS_TO_FIRST_BREAD = 5;
    private static final int RESIDENTS_PER_HOE = 4;
    private FoundingSupplies() { }

    public static FrontierRuleset forParty(FrontierRuleset base, String id, SubjectId settlement, int residents) {
        if (residents < 1) throw new IllegalArgumentException("a founding party needs residents");
        var life = base.residentLife();
        long nutrition = Math.multiplyExact((long) residents, Math.ceilDiv(life.dayTicks(), life.satietyUnitTicks())) * DAYS_TO_FIRST_BREAD;
        int bread = Math.toIntExact(Math.ceilDiv(nutrition, life.foods().require(FoodCatalog.BREAD).nutritionPerItem()));
        var stocks = new ArrayList<>(base.initialSettlementStocks());
        stocks.removeIf(stock -> stock.settlementId().equals(settlement) && stock.itemKind().equals(FoodCatalog.BREAD));
        stocks.add(new InitialSettlementStock(settlement, FoodCatalog.BREAD, bread));
        var minerals = base.extraction().nativeSources()
                .orElseThrow(() -> new IllegalArgumentException("founding equipment requires a natural settlement"));
        var tools = new ArrayList<>(minerals.starterTools());
        tools.removeIf(tool -> tool.itemKind().equals("minecraft:stone_hoe"));
        tools.add(new NativeMineralRules.StarterTool("minecraft:stone_hoe", Math.ceilDiv(residents, RESIDENTS_PER_HOE)));
        var extraction = base.extraction().withNativeSources(new NativeMineralRules(minerals.materials(), minerals.prospectRadius(),
                minerals.maximumSitesPerSettlement(), minerals.maximumCellsPerSite(), minerals.cellsPerAdmission(),
                minerals.maximumProspectsPerMaterial(), minerals.maximumInitialDepth(), tools));
        return new FrontierRuleset(id, base.schemaVersion(), base.cadence(), base.spatial(), base.rates(),
                base.facilityCapacity(), base.combat(), base.hiveCommand(), base.residentLife(), base.resourceHarvestColdTravelTicksPerEdge(),
                base.workCatalog(), base.goodsTrade(), stocks, base.labour(), base.expedition(), extraction,
                base.execution(), base.production(), base.fields(), base.tools(), base.worldLayout(), base.forestry(), base.security(), base.ranged(),
                base.clinical(), base.genesis());
    }
}
