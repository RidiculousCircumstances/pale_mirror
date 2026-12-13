package io.farfrontier.palemirror.frontier.v3.model.tooling;

import io.farfrontier.palemirror.frontier.v3.api.FixedScalar;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.market.ProductionValuation;
import java.math.BigInteger;
import java.util.*;

/** Values replenishment and productive work over the usable service life of equipment. */
public final class EquipmentWearValuation {
    private EquipmentWearValuation() { }

    public record ServiceCost(long acquisition, long usefulWear, long workPerWear) implements Comparable<ServiceCost> {
        public ServiceCost {
            if (acquisition < 0 || usefulWear < 1 || workPerWear < 0) throw new IllegalArgumentException("invalid equipment service cost");
        }
        private BigInteger total() {
            return BigInteger.valueOf(usefulWear).multiply(BigInteger.valueOf(workPerWear)).add(BigInteger.valueOf(acquisition));
        }
        @Override public int compareTo(ServiceCost other) {
            return total().multiply(BigInteger.valueOf(other.usefulWear)).compareTo(other.total().multiply(BigInteger.valueOf(usefulWear)));
        }
    }

    public static long workPerWear(EquipmentDemand demand, ToolDefinition tool, long labourValuePerTick) {
        return Math.ceilDiv(Math.multiplyExact(Math.multiplyExact(demand.labourTicksPerWear(), 1000L), labourValuePerTick), tool.speedPermille());
    }

    /** Initial finite policy shared by all providers of one demand. The
     * reference is catalogue technology, not a locally selected recipe, seller
     * ask or treasury. Productive work is included in the reference benefit and
     * charged separately at the actual provider's speed on assigned work only. */
    public record ServiceAnchor(long unitValue, long wearValue) { }
    public static ServiceAnchor serviceAnchor(EquipmentDemand demand, FrontierRuleset rules) {
        var prices = new HashMap<String, FixedScalar>();
        rules.goodsTrade().policies().getOrDefault(GoodsPolicyKind.PUBLIC_SETTLEMENT, List.of())
                .forEach(commodity -> prices.put(commodity.itemKind(), commodity.minimumSellPrice()));
        var fuels = rules.production().fuels().stream().filter(fuel -> prices.containsKey(fuel.itemKind()))
                .map(fuel -> new ProductionValuation.Fuel(prices.get(fuel.itemKind()), fuel.burnTicks())).toList();
        long labour = rules.goodsTrade().supplyPlanning().sourcing().orElseThrow().labourValuePerTick();
        var manufacture = new HashMap<String, Long>();
        for (var recipe : rules.production().recipes()) if (recipe.outcome() instanceof ProductionRecipeOutcome.Individual) {
            var inputs = ProductionRecipeInputs.select(recipe, item -> prices.containsKey(item) ? prices.get(item).raw() : Long.MAX_VALUE);
            ProductionValuation.unitCost(inputs, recipe.product().quantity(), recipe.nominalBurnTicksPerBatch(rules.workCatalog()), prices, fuels)
                    .ifPresent(material -> {
                        long work = recipe.processingMode() == ProductionRecipe.ProcessingMode.AUTOMATIC ? 0
                                : rules.workCatalog().require(recipe.product().itemKind(), WorkOperation.PRODUCE).workUnits();
                        manufacture.merge(recipe.product().itemKind(), Math.addExact(material.raw(), Math.multiplyExact(work, labour)), Math::min);
                    });
        }
        var anchors = new TreeMap<String, Long>();
        for (var tool : rules.tools().definitions().values()) if (demand.supports(tool) && demand.usableWear(tool, tool.pristine()) > 0) {
            var price = prices.get(tool.itemKind());
            if (price != null) anchors.put(tool.itemKind(), Math.max(price.raw(), manufacture.getOrDefault(tool.itemKind(), price.raw())));
        }
        var reference = anchors.entrySet().stream().min(Map.Entry.<String, Long>comparingByValue().thenComparing(Map.Entry.comparingByKey()))
                .orElseThrow(() -> new IllegalArgumentException("equipment service has no catalogue reference: " + demand.pool()));
        var tool = rules.tools().require(reference.getKey());
        long wearValue = Math.addExact(Math.ceilDiv(reference.getValue(), demand.usableWear(tool, tool.pristine())), workPerWear(demand, tool, labour));
        return new ServiceAnchor(reference.getValue(), wearValue);
    }

    public static Map<String, Long> read(FrontierRuleset rules, Collection<ProductionStationSpec> stations) {
        var prices = new HashMap<String, FixedScalar>();
        rules.goodsTrade().policies().getOrDefault(GoodsPolicyKind.PUBLIC_SETTLEMENT, List.of())
                .forEach(commodity -> prices.put(commodity.itemKind(), commodity.minimumSellPrice()));
        var fuels = rules.production().fuels().stream().filter(fuel -> prices.containsKey(fuel.itemKind()))
                .map(fuel -> new ProductionValuation.Fuel(prices.get(fuel.itemKind()), fuel.burnTicks())).toList();
        var labour = rules.goodsTrade().supplyPlanning().sourcing().orElseThrow().labourValuePerTick();
        var result = new HashMap<String, Long>();
        for (var recipe : rules.production().recipes()) {
            var tool = rules.tools().find(recipe.product().itemKind()).orElse(null);
            if (tool == null || stations.stream().noneMatch(station -> station.capability() == recipe.capability()
                    && (!(recipe.outcome() instanceof ProductionRecipeOutcome.Repair) || station.maintenanceSlot().isPresent())
                    && rules.production().requireEquipment(station.equipmentType()).processingModes().contains(recipe.processingMode()))) continue;
            int usable = tool.durability() - tool.maintenanceReserve();
            int restored = switch (recipe.outcome()) {
                case ProductionRecipeOutcome.Repair repair -> Math.min(usable, repair.restoredDurability());
                case ProductionRecipeOutcome.Individual individual -> usable;
                case ProductionRecipeOutcome.Fungible fungible -> 0;
            };
            if (restored == 0) continue;
            var inputs = ProductionRecipeInputs.select(recipe, item -> {
                var price = prices.get(item);
                return price == null ? Long.MAX_VALUE : price.raw();
            });
            var materials = ProductionValuation.unitCost(inputs, 1, recipe.nominalBurnTicksPerBatch(rules.workCatalog()), prices, fuels);
            if (materials.isEmpty()) continue;
            long work = recipe.processingMode() == ProductionRecipe.ProcessingMode.AUTOMATIC ? 0
                    : rules.workCatalog().require(tool.itemKind(), WorkOperation.PRODUCE).workUnits();
            long expense = Math.addExact(materials.orElseThrow().raw(), Math.multiplyExact(work, labour));
            result.merge(tool.itemKind(), Math.ceilDiv(expense, restored), Math::min);
        }
        return Map.copyOf(result);
    }
}
