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

    /** First dated wave whose wear exceeds the service still available to
     * this demand. The commodity lead is a planning allowance for handoff,
     * never a receipt. If already late, keep the recovery alternative open. */
    public static long serviceDeadline(EquipmentStockProjection.Deficit deficit, FrontierRuleset rules,
            List<io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Process> sources,
            String item, long horizon) {
        var demand = deficit.demand();
        var policy = rules.goodsTrade().supplyPlanning().commodities().get(item);
        if (policy == null || demand.plannedWear() == 0 || deficit.missingWear() == 0) return horizon;
        long remaining = Math.max(0, demand.plannedWear() - deficit.missingWear());
        if (remaining == 0) return horizon;
        long next = horizon;
        for (var source : sources) {
            if (!demand.capacityConsumers().contains(source.product()) || source.finite().isEmpty()) continue;
            var finite = source.finite().orElseThrow();
            if (finite.equipment().isEmpty()) continue;
            var ids = new HashSet<String>();
            finite.equipment().get().items().forEach(unit -> ids.add(unit.id()));
            for (var requirement : finite.requirements()) {
                if (!ids.containsAll(requirement.available().keySet())) continue;
                for (var wave : requirement.cumulative()) if (wave.units() > remaining) {
                    next = Math.min(next, source.completionTicks(wave.recipes()));
                    break;
                }
            }
        }
        return next < horizon && next > policy.leadTicks() ? next - policy.leadTicks() : horizon;
    }

    public static long workPerWear(EquipmentDemand demand, ToolDefinition tool, long labourValuePerTick) {
        return Math.ceilDiv(Math.multiplyExact(Math.multiplyExact(demand.labourTicksPerWear(), 1000L), labourValuePerTick), tool.speedPermille());
    }

    /** Nominal continuation reserve: one whole operation per worker plus the
     * forecast consumption while compatible equipment is replenished. This is
     * not a dated proof of peak work or a grant of the whole forecast. */
    public static long continuityWear(EquipmentDemand demand, FrontierRuleset rules, long windowTicks) {
        if (windowTicks < 1) throw new IllegalArgumentException("invalid equipment renewal window");
        if (demand.plannedWear() == 0) return 0;
        long lead = rules.tools().definitions().values().stream().filter(demand::supports)
                .filter(tool -> demand.usableWear(tool, tool.pristine()) > 0)
                .map(tool -> rules.goodsTrade().supplyPlanning().commodities().get(tool.itemKind())).filter(Objects::nonNull)
                .mapToLong(io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPolicy::leadTicks).min().orElse(0);
        long operation = demand.requirements().stream().filter(EquipmentRequirement.Operation.class::isInstance)
                .map(EquipmentRequirement.Operation.class::cast).mapToLong(value -> value.requirement().wear()).max().orElse(1);
        long batch = Math.multiplyExact(demand.concurrentUnits(), operation);
        long duringLead = Math.ceilDiv(Math.multiplyExact(demand.plannedWear(), Math.min(lead, windowTicks)), windowTicks);
        return Math.min(demand.plannedWear(), Math.addExact(batch, duringLead));
    }

    /** Initial finite policy shared by all providers of one demand. The
     * work reference is the working technology, with a basic compatible fallback;
     * acquisition uses catalogue material/heat/work, never a seller's ask or
     * treasury. Capital and productive work are distinct benefits. Actual use is
     * charged at the provider's speed on assigned work only. */
    public record ServiceAnchor(long unitValue, long wearValue, long workValue) { }
    public static ServiceAnchor serviceAnchor(EquipmentDemand demand, FrontierRuleset rules, Collection<EquipmentStockProjection.Unit> working) {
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
        var current = working.stream().filter(unit -> anchors.containsKey(unit.kind())
                && demand.usableWear(rules.tools().require(unit.kind()), unit.condition()) > 0).map(EquipmentStockProjection.Unit::kind)
                .collect(java.util.stream.Collectors.toSet());
        var reference = anchors.entrySet().stream().filter(entry -> current.isEmpty() || current.contains(entry.getKey()))
                .min(Comparator.<Map.Entry<String, Long>>comparingInt(entry -> rules.tools().require(entry.getKey()).speedPermille()).thenComparing(Map.Entry.comparingByKey()))
                .orElseThrow(() -> new IllegalArgumentException("equipment service has no catalogue reference: " + demand.pool()));
        var tool = rules.tools().require(reference.getKey());
        long wearValue = Math.ceilDiv(reference.getValue(), demand.usableWear(tool, tool.pristine()));
        return new ServiceAnchor(reference.getValue(), wearValue, workPerWear(demand, tool, labour));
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
