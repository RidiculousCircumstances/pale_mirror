package io.farfrontier.palemirror.frontier.v3.worldgen;

import io.farfrontier.palemirror.frontier.v3.api.FixedScalar;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.forestry.TreeHarvestProfile;
import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import io.farfrontier.palemirror.frontier.v3.model.tooling.*;
import java.util.*;

/** Renewable entry-level equipment over actual timber. No starter items, extra
 * resource sources or execution special cases are introduced. */
final class NaturalToolContent {
    record Catalog(ProductionCatalog production, WorkCatalog work, GoodsTradeRules trade, ToolCatalog tools) { }
    static Catalog create(NaturalTimberContent.Catalog timber, ToolCatalog priorTools, List<TreeHarvestProfile> harvests) {
        var recipes = new ArrayList<>(timber.production().recipes());
        var definitions = new TreeMap<>(priorTools.definitions());
        var policies = new EnumMap<GoodsPolicyKind, List<GoodsTradeRules.Commodity>>(GoodsPolicyKind.class);
        policies.putAll(timber.trade().policies());
        var goods = new ArrayList<>(policies.get(GoodsPolicyKind.PUBLIC_SETTLEMENT));
        var prior = timber.trade().supplyPlanning(); var supplies = new TreeMap<>(prior.commodities());
        var work = timber.work();
        var repairMaterials = harvests.stream().map(harvest -> harvest.species() + "_planks")
                .collect(java.util.stream.Collectors.toSet());
        for (var shape : List.of("hoe", "pickaxe", "shovel", "axe")) {
            var item = "minecraft:wooden_" + shape;
            var abilities = switch (shape) {
                case "hoe" -> Map.of(ToolAbilities.TILL, 0, ToolAbilities.HARVEST, 0);
                case "pickaxe" -> Map.of(ToolAbilities.MINE, 0);
                case "shovel" -> Map.of(ToolAbilities.DIG, 0);
                case "axe" -> Map.of(ToolAbilities.CHOP, 0);
                default -> throw new IllegalArgumentException("undeclared timber tool shape");
            };
            definitions.put(item, new ToolDefinition(item, abilities, 59, 500, 1));
            int planks = switch (shape) { case "hoe" -> 2; case "shovel" -> 1; default -> 3; };
            for (var harvest : harvests) {
                var species = harvest.species().substring("minecraft:".length());
                var id = new ProductionRecipe.Id("pale_mirror:make_wooden_" + shape + "_" + species);
                recipes.add(new ProductionRecipe(id, ProductionStationSpec.Capability.FABRICATION, List.of(
                        new ProductionRecipe.Ingredient(new ProductionRecipe.InputId("head"), Set.of("minecraft:" + species + "_planks"), planks),
                        new ProductionRecipe.Ingredient(new ProductionRecipe.InputId("handle"), Set.of("minecraft:stick"), 2)),
                        new ProductionRecipe.Product(item, 1), false, ProductionRecipe.ProcessingMode.ATTENDED,
                        new ProductionRecipeOutcome.Individual()).withNativeCraftingRecipe(new ProductionRecipe.Id(item)));
            }
            // The exact wooden tool has no species variant. Any admitted plank
            // can replace its worn parts through the ordinary maintenance port.
            recipes.add(new ProductionRecipe(new ProductionRecipe.Id("pale_mirror:repair_wooden_" + shape),
                    ProductionStationSpec.Capability.FABRICATION, new ProductionRecipe.Ingredient(repairMaterials, 1),
                    new ProductionRecipe.Product(item, 1), false, ProductionRecipe.ProcessingMode.ATTENDED,
                    new ProductionRecipeOutcome.Repair(definitions.get(item).durability() / 2)));
            var price = FixedScalar.whole(2L + planks);
            goods.add(new GoodsTradeRules.Commodity(item, 0, 0, price, price,
                    new GoodsStockSpecification(GoodsStockSpecification.Representation.INDIVIDUAL, 1000)));
            var wood = prior.require("minecraft:oak_planks");
            supplies.put(item, new SupplyPolicy(1000, 1, 1, wood.leadTicks(), wood.maximumWaitTicks(), true));
            work = work.withDefinition(new WorkCatalog.Definition(item, WorkOperation.PRODUCE, HumanCapability.INDUSTRY, 160));
        }
        policies.put(GoodsPolicyKind.PUBLIC_SETTLEMENT, List.copyOf(goods));
        var trade = timber.trade();
        return new Catalog(new ProductionCatalog(recipes, timber.production().fuels(), timber.production().equipment(),
                timber.production().automaticPolicies(), timber.production().stockPolicies()), work,
                new GoodsTradeRules(trade.reviewInterval(), trade.orderLifetime(), trade.maximumBatch(), trade.maximumPairReviews(), policies,
                        new SupplyPlanningRules(supplies, prior.maximumOrderItems(), prior.workCargoSlots(), prior.personalFoodItems(),
                                prior.maximumTripCargoStacks(), prior.reserves(), prior.sourcing(), prior.economics()), trade.pricing()), new ToolCatalog(definitions));
    }
    private NaturalToolContent() { }
}
