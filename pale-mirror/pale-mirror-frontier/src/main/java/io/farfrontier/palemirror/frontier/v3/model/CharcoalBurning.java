package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import java.util.*;

/** Wood charred in the smelter, by the ordinary furnace recipe of the game. One log burned as it is
 * bakes a loaf; charred first, it bakes several and travels as one item instead of four planks. */
final class CharcoalBurning {
    static final String CHARCOAL = "minecraft:charcoal";
    private static final long BURN_TICKS = 1600;
    private CharcoalBurning() { }

    static FrontierRuleset extend(FrontierRuleset base, String id) {
        var catalog = base.production();
        var iron = catalog.require(new ProductionRecipe.Id("pale_mirror:iron_smelting"));
        var schedule = catalog.automaticPolicies().stream().filter(policy -> policy.recipeId().equals(iron.id())).findFirst().orElseThrow();
        var recipes = new ArrayList<>(catalog.recipes()); var automatic = new ArrayList<>(catalog.automaticPolicies());
        for (var harvest : base.forestry().harvests()) {
            // One exact material per recipe, as for planks: a bench never mixes species.
            var recipe = new ProductionRecipe.Id("pale_mirror:charcoal_" + harvest.species().substring(harvest.species().indexOf(':') + 1));
            recipes.add(new ProductionRecipe(recipe, iron.capability(), new ProductionRecipe.Ingredient(Set.of(harvest.outputItem()), 1),
                    new ProductionRecipe.Product(CHARCOAL, 1), true, ProductionRecipe.ProcessingMode.AUTOMATIC));
            automatic.add(new ProductionCatalog.AutomaticPolicy(recipe, 0, schedule.maximumBatches()));
        }
        var fuels = new ArrayList<>(catalog.fuels()); fuels.add(new ProductionCatalog.Fuel(CHARCOAL, BURN_TICKS));
        var production = new ProductionCatalog(recipes, fuels, catalog.equipment(), automatic, catalog.stockPolicies());
        var trade = base.goodsTrade(); var prior = trade.supplyPlanning();
        var policies = new EnumMap<GoodsPolicyKind, List<GoodsTradeRules.Commodity>>(GoodsPolicyKind.class); policies.putAll(trade.policies());
        var goods = new ArrayList<>(policies.get(GoodsPolicyKind.PUBLIC_SETTLEMENT));
        var coal = goods.stream().filter(value -> value.itemKind().equals("minecraft:coal")).findFirst().orElseThrow();
        goods.add(new GoodsTradeRules.Commodity(CHARCOAL, 0, 0, coal.minimumSellPrice(), coal.maximumBuyPrice(), coal.stock()));
        policies.put(GoodsPolicyKind.PUBLIC_SETTLEMENT, List.copyOf(goods));
        var supplies = new TreeMap<>(prior.commodities()); supplies.put(CHARCOAL, prior.require("minecraft:coal"));
        trade = new GoodsTradeRules(trade.reviewInterval(), trade.orderLifetime(), trade.maximumBatch(), trade.maximumPairReviews(), policies,
                new SupplyPlanningRules(supplies, prior.maximumOrderItems(), prior.workCargoSlots(), prior.personalFoodItems(), prior.maximumTripCargoStacks(),
                        prior.reserves(), prior.sourcing(), prior.economics()), trade.pricing());
        var smelting = base.workCatalog().require(iron.product().itemKind(), WorkOperation.PRODUCE);
        return new FrontierRuleset(id, base.schemaVersion(), base.cadence(), base.spatial(), base.rates(),
                base.facilityCapacity(), base.combat(), base.hiveCommand(), base.residentLife(), base.resourceHarvestColdTravelTicksPerEdge(),
                base.workCatalog().withDefinition(new WorkCatalog.Definition(CHARCOAL, WorkOperation.PRODUCE, smelting.capability(), smelting.workUnits())),
                trade, base.initialSettlementStocks(), base.labour(), base.expedition(), base.extraction(),
                base.execution(), production, base.fields(), base.tools(), base.worldLayout(), base.forestry(), base.security(), base.ranged(),
                base.clinical(), base.genesis());
    }
}
