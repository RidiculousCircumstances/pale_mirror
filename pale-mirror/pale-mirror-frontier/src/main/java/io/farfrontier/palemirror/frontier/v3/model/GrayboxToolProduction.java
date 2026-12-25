package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.FixedScalar;
import io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanningRules;
import io.farfrontier.palemirror.frontier.v3.model.tooling.ToolAbilities;
import io.farfrontier.palemirror.frontier.v3.model.tooling.ToolCatalog;
import io.farfrontier.palemirror.frontier.v3.model.tooling.ToolDefinition;
import java.util.*;

/** Initial content only. Recipe execution and equipment selection have no material/tool-name branches. */
public final class GrayboxToolProduction {
    static FrontierRuleset extend(FrontierRuleset base) {
        var recipes = new ArrayList<>(base.production().recipes());
        var equipment = new ArrayList<>(base.production().equipment()); equipment.add(ProductionEquipment.forge());
        var work = base.workCatalog();
        var policies = new EnumMap<GoodsPolicyKind, List<GoodsTradeRules.Commodity>>(GoodsPolicyKind.class);
        policies.putAll(base.goodsTrade().policies());
        var commodities = new ArrayList<>(policies.get(GoodsPolicyKind.PUBLIC_SETTLEMENT));
        var supply = base.goodsTrade().supplyPlanning();
        var supplies = new TreeMap<>(supply.commodities());
        for (var material : List.of("stone", "iron")) for (var shape : List.of("pickaxe", "shovel", "hoe")) {
            var item = "minecraft:" + material + "_" + shape;
            String input = material.equals("stone") ? "minecraft:cobblestone" : "minecraft:iron_ingot";
            int quantity = switch (shape) { case "pickaxe" -> 3; case "hoe" -> 2; case "shovel" -> 1;
                default -> throw new IllegalArgumentException("undeclared graybox shape"); };
            boolean combustion = material.equals("iron");
            recipes.add(new ProductionRecipe(new ProductionRecipe.Id("pale_mirror:make_" + material + "_" + shape),
                    ProductionStationSpec.Capability.FABRICATION, new ProductionRecipe.Ingredient(Set.of(input), quantity),
                    new ProductionRecipe.Product(item, 1), combustion, ProductionRecipe.ProcessingMode.ATTENDED, new ProductionRecipeOutcome.Individual()));
            recipes.add(new ProductionRecipe(new ProductionRecipe.Id("pale_mirror:repair_" + material + "_" + shape),
                    ProductionStationSpec.Capability.FABRICATION, new ProductionRecipe.Ingredient(Set.of(input), 1),
                    new ProductionRecipe.Product(item, 1), combustion, ProductionRecipe.ProcessingMode.ATTENDED,
                    new ProductionRecipeOutcome.Repair(base.tools().require(item).durability() / 2)));
            long seed = material.equals("stone") ? 2L + quantity : 4L + 2L * quantity;
            commodities.add(new GoodsTradeRules.Commodity(item, 0, 0,
                    io.farfrontier.palemirror.frontier.v3.api.FixedScalar.whole(seed),
                    io.farfrontier.palemirror.frontier.v3.api.FixedScalar.whole(seed),
                    new GoodsStockSpecification(GoodsStockSpecification.Representation.INDIVIDUAL, 1000)));
            supplies.put(item, new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPolicy(1000, 1, 1,
                    supply.require(input).leadTicks(), supply.require(input).maximumWaitTicks(), true));
            work = work.withDefinition(new WorkCatalog.Definition(item, WorkOperation.PRODUCE, HumanCapability.INDUSTRY, 160));
        }
        var production = new ProductionCatalog(recipes, base.production().fuels(), equipment, base.production().automaticPolicies().stream()
                .map(policy -> new ProductionCatalog.AutomaticPolicy(policy.recipeId(), 0, policy.maximumBatches())).toList());
        policies.put(GoodsPolicyKind.PUBLIC_SETTLEMENT, List.copyOf(commodities));
        var trade = new GoodsTradeRules(base.goodsTrade().reviewInterval(), base.goodsTrade().orderLifetime(),
                base.goodsTrade().maximumBatch(), base.goodsTrade().maximumPairReviews(), policies,
                new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanningRules(supplies, supply.maximumOrderItems(),
                    supply.workCargoSlots(), supply.personalFoodItems(), supply.maximumTripCargoStacks(),
                    supply.reserves(), supply.sourcing(), supply.economics()), base.goodsTrade().pricing());
        return new FrontierRuleset("frontier-v3-quarry-graybox-r25", base.schemaVersion(), base.cadence(), base.spatial(), base.rates(),
                base.facilityCapacity(), base.combat(), base.hiveCommand(), base.residentLife(), base.resourceHarvestColdTravelTicksPerEdge(),
                work, trade, base.initialSettlementStocks(), base.labour(), base.expedition(), base.extraction(),
                base.execution(), production, base.fields(), base.tools());
    }
    /** Attended maintenance consumes the replacement part without firing the forge.
     * Work that produces new metal, tools or weapons keeps its declared heat need. */
    static FrontierRuleset renewableTools(FrontierRuleset base, String id, List<InitialSettlementStock> foundingStocks) {
        var extractionAbilities = Set.of(ToolAbilities.CHOP, ToolAbilities.MINE, ToolAbilities.DIG, ToolAbilities.TILL, ToolAbilities.HARVEST);
        var prior = base.production();
        var recipes = new ArrayList<>(prior.recipes().stream().map(recipe -> {
            if (!recipe.requiresCombustion() || !(recipe.outcome() instanceof ProductionRecipeOutcome.Repair)
                    || base.tools().find(recipe.product().itemKind()).filter(tool ->
                        !Collections.disjoint(tool.abilities().keySet(), extractionAbilities)).isEmpty()) return recipe;
            return new ProductionRecipe(recipe.id(), recipe.capability(), recipe.ingredients(), recipe.product(), false,
                    recipe.processingMode(), recipe.outcome(), recipe.nativeCraftingRecipe());
        }).toList());
        String axe = "minecraft:stone_axe", stone = "minecraft:cobblestone";
        var tool = new ToolDefinition(axe, Map.of(ToolAbilities.CHOP, 1), 131, 1000, 1);
        var definitions = new TreeMap<>(base.tools().definitions()); definitions.put(axe, tool);
        var product = new ProductionRecipe.Product(axe, 1);
        var fabrication = ProductionStationSpec.Capability.FABRICATION;
        var attended = ProductionRecipe.ProcessingMode.ATTENDED;
        recipes.add(new ProductionRecipe(new ProductionRecipe.Id("pale_mirror:make_stone_axe"), fabrication, List.of(
                new ProductionRecipe.Ingredient(new ProductionRecipe.InputId("head"), Set.of(stone), 3),
                new ProductionRecipe.Ingredient(new ProductionRecipe.InputId("handle"), Set.of("minecraft:stick"), 2)),
                product, false, attended, new ProductionRecipeOutcome.Individual()).withNativeCraftingRecipes(List.of(
                        new ProductionRecipe.Id(axe), new ProductionRecipe.Id("quark:tweaks/crafting/utility/better_stone_tools/axe"))));
        recipes.add(new ProductionRecipe(new ProductionRecipe.Id("pale_mirror:repair_stone_axe"), fabrication,
                new ProductionRecipe.Ingredient(Set.of(stone), 1), product, false, attended,
                new ProductionRecipeOutcome.Repair(tool.durability() / 2)));
        var production = new ProductionCatalog(recipes, prior.fuels(), prior.equipment(), prior.automaticPolicies(), prior.stockPolicies());
        var work = base.workCatalog().withDefinition(new WorkCatalog.Definition(axe, WorkOperation.PRODUCE, HumanCapability.INDUSTRY, 160));
        var oldTrade = base.goodsTrade(); var oldSupply = oldTrade.supplyPlanning();
        var goods = new ArrayList<>(oldTrade.policies().get(GoodsPolicyKind.PUBLIC_SETTLEMENT));
        var seed = FixedScalar.whole(5);
        goods.add(new GoodsTradeRules.Commodity(axe, 0, 0, seed, seed,
                new GoodsStockSpecification(GoodsStockSpecification.Representation.INDIVIDUAL, 1000)));
        var policies = new EnumMap<GoodsPolicyKind, List<GoodsTradeRules.Commodity>>(GoodsPolicyKind.class);
        policies.putAll(oldTrade.policies()); policies.put(GoodsPolicyKind.PUBLIC_SETTLEMENT, List.copyOf(goods));
        var supplies = new TreeMap<>(oldSupply.commodities()); supplies.put(axe, oldSupply.require("minecraft:stone_pickaxe"));
        var trade = new GoodsTradeRules(oldTrade.reviewInterval(), oldTrade.orderLifetime(), oldTrade.maximumBatch(), oldTrade.maximumPairReviews(),
                policies, new SupplyPlanningRules(supplies, oldSupply.maximumOrderItems(), oldSupply.workCargoSlots(), oldSupply.personalFoodItems(),
                        oldSupply.maximumTripCargoStacks(), oldSupply.reserves(), oldSupply.sourcing(), oldSupply.economics()), oldTrade.pricing());
        return new FrontierRuleset(id, base.schemaVersion(), base.cadence(), base.spatial(), base.rates(),
                base.facilityCapacity(), base.combat(), base.hiveCommand(), base.residentLife(), base.resourceHarvestColdTravelTicksPerEdge(),
                work, trade, foundingStocks, base.labour(), base.expedition(), base.extraction(),
                base.execution(), production, base.fields(), new ToolCatalog(definitions), base.worldLayout(), base.forestry(), base.security(), base.ranged(),
                base.clinical(), base.genesis());
    }
    /** A pickaxe loosens soil no faster than a bare hand, a quarter of a stone
     * shovel. Worlds pinned to earlier rules keep separate tools. */
    private static final int PICKAXE_DIGGING_SPEED = 250;
    public static FrontierRuleset pickaxeDigging(FrontierRuleset base, String id) {
        var definitions = new TreeMap<>(base.tools().definitions());
        definitions.replaceAll((item, tool) -> {
            if (!tool.abilities().containsKey(ToolAbilities.MINE) || tool.abilities().containsKey(ToolAbilities.DIG)) return tool;
            var abilities = new HashMap<>(tool.abilities()); abilities.put(ToolAbilities.DIG, 0);
            return new ToolDefinition(item, abilities, tool.durability(), tool.speedPermille(), tool.maintenanceReserve(),
                    Map.of(ToolAbilities.DIG, PICKAXE_DIGGING_SPEED));
        });
        return new FrontierRuleset(id, base.schemaVersion(), base.cadence(), base.spatial(), base.rates(),
                base.facilityCapacity(), base.combat(), base.hiveCommand(), base.residentLife(), base.resourceHarvestColdTravelTicksPerEdge(),
                base.workCatalog(), base.goodsTrade(), base.initialSettlementStocks(), base.labour(), base.expedition(), base.extraction(),
                base.execution(), base.production(), base.fields(), new ToolCatalog(definitions), base.worldLayout(), base.forestry(), base.security(), base.ranged(),
                base.clinical(), base.genesis());
    }
    private GrayboxToolProduction() { }
}
