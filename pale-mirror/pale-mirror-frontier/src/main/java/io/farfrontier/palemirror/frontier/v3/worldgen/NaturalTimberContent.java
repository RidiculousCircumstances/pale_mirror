package io.farfrontier.palemirror.frontier.v3.worldgen;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.forestry.TreeHarvestProfile;
import io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanningRules;
import java.util.*;

/** Native species use the same existing vanilla timber ratios, work, fuel and market policy. */
final class NaturalTimberContent {
    record Catalog(ProductionCatalog production, WorkCatalog work, GoodsTradeRules trade) { }
    static Catalog create(FrontierRuleset base,List<TreeHarvestProfile> harvests) {
        var recipes=new ArrayList<>(base.production().recipes());
        var fuels=new ArrayList<>(base.production().fuels());
        var mandates=new ArrayList<>(base.production().stockPolicies());
        var work=base.workCatalog();var trade=base.goodsTrade();
        var policies=new EnumMap<GoodsPolicyKind,List<GoodsTradeRules.Commodity>>(GoodsPolicyKind.class);
        trade.policies().forEach((kind,goods)->policies.put(kind,new ArrayList<>(goods)));
        var supplies=new TreeMap<>(trade.supplyPlanning().commodities());
        var plankRecipe=base.production().require(new ProductionRecipe.Id("pale_mirror:oak_planks"));
        var plankPolicy=base.production().stockPolicies().stream().filter(policy->policy.recipeId().equals(plankRecipe.id())).findFirst().orElseThrow();
        var stickRecipe=base.production().require(new ProductionRecipe.Id("pale_mirror:sticks"));
        var crossbow=base.production().require(new ProductionRecipe.Id("pale_mirror:make_crossbow"));
        var stickPolicy=base.production().stockPolicies().stream().filter(policy->policy.recipeId().equals(stickRecipe.id())).findFirst().orElseThrow();
        for(var harvest:harvests) {
            var species=harvest.species().substring("minecraft:".length());var plank="minecraft:"+species+"_planks";
            if(species.equals("oak")) continue;
            var id=new ProductionRecipe.Id("pale_mirror:"+species+"_planks");
            recipes.add(new ProductionRecipe(id,plankRecipe.capability(),
                    new ProductionRecipe.Ingredient(Set.of(harvest.outputItem()),plankRecipe.singleIngredient().quantity()),
                    new ProductionRecipe.Product(plank,plankRecipe.product().quantity()),plankRecipe.requiresCombustion(),plankRecipe.processingMode())
                    .withNativeCraftingRecipe(new ProductionRecipe.Id(plank)));
            mandates.add(new ProductionCatalog.StockPolicy(id,0,plankPolicy.maximumBatches()));
            var sticks=new ProductionRecipe.Id("pale_mirror:sticks_"+species);
            recipes.add(new ProductionRecipe(sticks,stickRecipe.capability(),
                    new ProductionRecipe.Ingredient(Set.of(plank),stickRecipe.singleIngredient().quantity()),
                    stickRecipe.product(),stickRecipe.requiresCombustion(),stickRecipe.processingMode())
                    .withNativeCraftingRecipe(new ProductionRecipe.Id("minecraft:stick")));
            mandates.add(new ProductionCatalog.StockPolicy(sticks,0,stickPolicy.maximumBatches()));
            // Each species has an explicit native-backed recipe, as for sticks.
            // Keep the startup compiler's single-material declarations exact.
            var bowId = new ProductionRecipe.Id("pale_mirror:make_crossbow_" + species);
            var bowInputs = crossbow.ingredients().stream().map(input -> input.id().equals(new ProductionRecipe.InputId("stock"))
                    ? new ProductionRecipe.Ingredient(input.id(), Set.of(plank), input.quantity()) : input).toList();
            recipes.add(new ProductionRecipe(bowId, crossbow.capability(), bowInputs, crossbow.product(),
                    crossbow.requiresCombustion(), crossbow.processingMode(), crossbow.outcome()).withNativeCraftingRecipe(bowId));
            fuels.add(new ProductionCatalog.Fuel(harvest.outputItem(),base.production().requireFuel("minecraft:oak_log").burnTicks()));
            fuels.add(new ProductionCatalog.Fuel(plank,base.production().requireFuel("minecraft:oak_planks").burnTicks()));
            work=work.withDefinition(new WorkCatalog.Definition(harvest.logKind(),WorkOperation.EXTRACT,HumanCapability.EXTRACTION,
                    base.workCatalog().require("minecraft:oak_log",WorkOperation.EXTRACT).workUnits()))
                    .withDefinition(new WorkCatalog.Definition(plank,WorkOperation.PRODUCE,HumanCapability.INDUSTRY,
                            base.workCatalog().require("minecraft:oak_planks",WorkOperation.PRODUCE).workUnits()));
            for(var pair:Map.of("minecraft:oak_log",harvest.outputItem(),"minecraft:oak_planks",plank).entrySet()) {
                supplies.put(pair.getValue(),trade.supplyPlanning().require(pair.getKey()));
                for(var entry:policies.entrySet()) trade.policies().get(entry.getKey()).stream()
                        .filter(goods->goods.itemKind().equals(pair.getKey())).findFirst().ifPresent(goods->entry.getValue().add(
                                new GoodsTradeRules.Commodity(pair.getValue(),goods.targetPerResident(),goods.targetFixed(),
                                        goods.minimumSellPrice(),goods.maximumBuyPrice(),goods.stock())));
            }
        }
        var prior=trade.supplyPlanning();
        return new Catalog(new ProductionCatalog(recipes,fuels,base.production().equipment(),base.production().automaticPolicies(),mandates),work,
                new GoodsTradeRules(trade.reviewInterval(),trade.orderLifetime(),trade.maximumBatch(),trade.maximumPairReviews(),policies,
                        new SupplyPlanningRules(supplies,prior.maximumOrderItems(),prior.workCargoSlots(),prior.personalFoodItems(),prior.maximumTripCargoStacks(),
                                prior.reserves(),prior.sourcing(),prior.economics()),trade.pricing()));
    }
    private NaturalTimberContent() { }
}
