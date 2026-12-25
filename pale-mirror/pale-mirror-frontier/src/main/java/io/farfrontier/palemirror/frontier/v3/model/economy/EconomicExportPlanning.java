package io.farfrontier.palemirror.frontier.v3.model.economy;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.TradeMarketPricing;
import java.util.*;

/** Conditional export production consumes spare capacity, never a neighbour's money or an assumed sale. */
public final class EconomicExportPlanning {
    record Plan(List<EconomicPlan.Export> exports, Map<String, Long> additionalProduction,
                Map<EconomicSnapshot.ExportInterest, Long> priceableQuantities) {
        Plan { exports = List.copyOf(exports); additionalProduction = Map.copyOf(additionalProduction);
            priceableQuantities = Map.copyOf(priceableQuantities); }
    }
    Plan plan(EconomicSnapshot facts, SupplyPlanner.Plan supply,
                                  Map<String, Long> saleable, EconomicPlanningRules policy, long horizonTicks,
                                  List<EconomicSnapshot.ExportInterest> conditional) {
        var labour = new TreeMap<String, Long>(); var capacity = new HashMap<String, Long>();
        var heat = new HashMap<String, Long>();
        var usedRecipes = new HashMap<String, Long>();
        var inputs = new TreeMap<String, Long>();
        facts.stocks().forEach((item, stock) -> inputs.put(item, saleable.get(item)));
        for (var process : facts.processes()) process.labourCapacity().forEach((worker, ticks) -> {
            var previous = labour.putIfAbsent(worker, ticks);
            if (previous != null && !previous.equals(ticks)) throw new IllegalArgumentException("inconsistent economic labour capacity");
        });
        for (var process : facts.processes()) {
            long domesticBatches = supply.backedRecipes().getOrDefault(process.id(), 0L);
            // A later crop wave is not spare export capacity inside this plan.
            // Use the same owner-dated release boundary as domestic forecasts.
            capacity.put(process.id(), Math.max(0, process.recipesAvailableBy(horizonTicks) - domesticBatches));
            usedRecipes.put(process.id(), domesticBatches);
            heat.put(process.id(), Math.max(0, process.availableFuelTicks() - Math.multiplyExact(domesticBatches, process.burnTicksPerBatch())));
        }
        var buyerCash = new TreeMap<String, Long>();
        record BudgetKey(String buyer, String item) { }
        var budgets = new HashMap<BudgetKey, Long>();
        var all = new ArrayList<>(facts.exportInterest()); all.addAll(conditional);
        for (var interest : all) buyerCash.merge(interest.buyer(), interest.availableCash(), Math::min);
        for (var interest : all)
            budgets.merge(new BudgetKey(interest.buyer(), interest.item()), interest.commodityBudget(), Math::min);
        var result = new TreeMap<String, EconomicPlan.Export>();
        var valuation = new ExportProductionValuation(facts);
        var allocation = new ProductionChainAllocation(facts.processes(), inputs, usedRecipes, labour, heat, facts.replacementPrices()).withLabourCalendar(facts.labourCalendar()).reserveLabour(usedRecipes);
        long remaining = policy.maximumExportItems();
        var quoted = new LinkedHashMap<EconomicSnapshot.ExportInterest, Long>();
        Map<String, Long> committedProduction = Map.of();
        for (int phase = 0; phase < 2; phase++) {
          // Quotes share only capacity left by consented production. Their
          // hypothetical use can never become an executor production ceiling.
          if (phase == 1) committedProduction = allocation.additionalProduction();
          var interests = phase == 0 ? facts.exportInterest() : conditional;
          for (var interest : interests.stream().sorted(valuation.order(facts, capacity)).toList()) {
            var budget = new BudgetKey(interest.buyer(), interest.item());
            long spending = Math.min(buyerCash.get(interest.buyer()), budgets.get(budget));
            // Owned journey supplies consume resources, not the buyer's cash twice.
            long wanted = Math.min(remaining, Math.min(interest.quantity(), spending / interest.buyerUnitCash()));
            String item = interest.item();
            var allowed = facts.processes().stream().filter(p -> p.product().equals(item)
                            && valuation.returnOn(p, interest.unitPrice()).margin() >= 0)
                    .map(SupplyPlanner.Process::id).collect(java.util.stream.Collectors.toSet());
            var selected = allocation.allocate(item, wanted, horizonTicks, allowed);
            allocation = selected.next();
            long held = selected.existingStock(), made = selected.quantity() - held;
            long quantity = selected.quantity(); if (quantity == 0) continue;
            long proceeds = Math.multiplyExact(quantity, interest.unitPrice());
            long expense = Math.multiplyExact(quantity, interest.buyerUnitCash());
            buyerCash.merge(interest.buyer(), -expense, Long::sum); remaining -= quantity;
            budgets.merge(budget, -expense, Long::sum);
            quoted.put(interest, quantity);
            if (phase == 0) {
                var previous = result.getOrDefault(item, new EconomicPlan.Export(item, 0, 0, 0));
                result.put(item, new EconomicPlan.Export(item, Math.addExact(previous.existingStock(), held),
                        Math.addExact(previous.additionalProduction(), made), Math.addExact(previous.conditionalRevenue(), proceeds)));
            }
          }
        }
        return new Plan(List.copyOf(result.values()), committedProduction, quoted);
    }
    /** Adds a conditional direct-source branch to the already scoped domestic allocation.
     * Local reserve, tool-limited output dates and labour share that allocation.
     * Neither application nor prices treat the result as physical saleable stock. */
    public record SourceSale(TradeMarketPricing.ProspectiveExport order,int quantity,OptionalLong receiptTick) {
        public SourceSale(TradeMarketPricing.ProspectiveExport order,int quantity,long receiptTick) { this(order,quantity,OptionalLong.of(receiptTick)); }
        public SourceSale {
            Objects.requireNonNull(order);Objects.requireNonNull(receiptTick);
            if(quantity<1 || quantity>order.lane().quantity() || receiptTick.isPresent() && receiptTick.getAsLong()<0)
                throw new IllegalArgumentException("invalid source sale outlook");
        }
    }
    public record SourceOutlook(ProductionChainAllocation allocation, List<EconomicPlan.Export> sales, List<SourceSale> orders) {
        public SourceOutlook { sales = List.copyOf(sales); orders = List.copyOf(orders); }
    }
    public static SourceOutlook extendSources(ProductionChainAllocation domestic, List<SupplyPlanner.Process> processes, Map<String, Long> unitCosts,
            Collection<TradeMarketPricing.ProspectiveExport> qualified, Map<String, Long> residualReserves, Map<String, Integer> availableOutput, long tick, long horizon,
            long maximumItems, long labourValue) {
        var accepted = domestic;
        var remainingOutput = new HashMap<>(availableOutput);
        var reserved = new HashSet<String>();
        var sales = new TreeMap<String, EconomicPlan.Export>();
        var orders = new ArrayList<SourceSale>();
        var buyerCash = new HashMap<SubjectId, Long>();
        for (var quote : qualified) buyerCash.merge(quote.lane().buyer(), quote.buyerCash(), Math::min);
        var costs = new ExportProductionValuation(unitCosts);
        var offers = qualified.stream().sorted(Comparator
                .<TradeMarketPricing.ProspectiveExport, ExportProductionValuation.Return>comparing(quote ->
                        processes.stream().filter(p -> p.product().equals(quote.lane().item()) && p.recipesAvailableBy(horizon) > 0)
                                .map(p -> costs.returnOn(p, quote.lane().goods().raw()))
                                .max(Comparator.naturalOrder()).orElse(new ExportProductionValuation.Return(0, 1, 1)))
                .reversed()
                .thenComparingLong(quote -> quote.lane().deliveryTicks()).thenComparing(quote -> quote.lane().reference())).toList();
        long remaining = maximumItems;
        for (var quote : offers) {
            var route = quote.lane();
            String item = route.item();
            long deadline = Math.min(horizon, quote.productionWindow(tick));
            long wanted = Math.min(remainingOutput.getOrDefault(item, 0), Math.min(remaining, quote.affordable(labourValue, buyerCash.get(route.buyer()))));
            if (wanted == 0 || deadline <= 0) continue;
            var options = processes.stream().filter(process -> process.product().equals(item))
                    .filter(process -> domestic.expenditure().isPresent() || unitCosts.getOrDefault(process.id(), Long.MAX_VALUE) <= route.goods().raw())
                    .toList();
            if (options.isEmpty()) continue;
            var allowed = options.stream().map(SupplyPlanner.Process::id).collect(java.util.stream.Collectors.toUnmodifiableSet());
            boolean manufactured = options.stream().anyMatch(process -> !process.inputs().isEmpty() || process.burnTicksPerBatch() > 0);
            // Raw releases have explicit dates. For an assembled cargo the input and oven
            // schedule must all fit before the first quotation could expire.
            if (manufactured) deadline = Math.min(deadline, route.expires() - tick - 1);
            if (deadline < 1) continue;
            var candidate = accepted;
            if (!reserved.contains(item)) {
                long local = residualReserves.getOrDefault(item, 0L);
                var reserve = accepted.allocate(item, local, deadline, allowed);
                if (reserve.quantity() < local) continue;
                candidate = reserve.next();
            }
            var sale = candidate.allocateNewOutput(item, wanted, deadline, allowed);
            int actual = Math.toIntExact(sale.quantity());
            // A route worth using at full volume may become a loss when finite
            // cultivation can only supply a smaller load.
            if (actual == 0 || !quote.supports(actual, labourValue)) continue;
            long ready;
            if (manufactured) {
                var dated = candidate.dateNewOutput(item, sale, deadline, allowed);
                sale = dated.lot();
                ready = dated.afterTicks();
            } else {
                ready = candidate.sourceReleaseTick(item, sale, deadline);
            }
            // For a foreign pickup there is no later own-crew trial. Price the
            // cumulative production witness here, including any extra reserve,
            // rather than admitting a loss after removing the mean-cost gate.
            // Our own journey is valued with its provisions and absence by its
            // organizer's complete portfolio comparison.
            if (!route.organizer().equals(route.seller()) && accepted.expenditure().isPresent()
                    && Math.subtractExact(sale.next().expenditure().orElseThrow().total(), accepted.expenditure().orElseThrow().total())
                        >= route.invoice(actual)) continue;
            accepted = sale.next();
            // A deferred crew has no dated departure witness yet. Cargo can
            // be commissioned with its mandatory provisions, but these proceeds
            // cannot fund a linked purchase until the loading date is known.
            var receipt=route.departure()==io.farfrontier.palemirror.frontier.v3.model.market.ProcurementSelection.Departure.READY
                    ? OptionalLong.of(Math.addExact(tick,Math.addExact(ready,route.deliveryTicks()))) : OptionalLong.empty();
            orders.add(new SourceSale(quote,actual,receipt));
            reserved.add(item);
            var previous = sales.getOrDefault(item, new EconomicPlan.Export(item, 0, 0, 0));
            sales.put(item, new EconomicPlan.Export(item, Math.addExact(previous.existingStock(), sale.existingStock()),
                    Math.addExact(previous.additionalProduction(), actual - sale.existingStock()),
                    Math.addExact(previous.conditionalRevenue(), Math.multiplyExact(actual, route.goods().raw()))));
            buyerCash.merge(route.buyer(), -quote.budgetCost(actual), Math::addExact);
            remainingOutput.merge(item, -actual, Math::addExact);
            remaining -= actual;
        }
        return new SourceOutlook(accepted, List.copyOf(sales.values()), orders);
    }
}
