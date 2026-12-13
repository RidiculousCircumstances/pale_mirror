package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.util.*;

/** Finite batch expenditure over one captured production model. This neither
 * reserves materials/workers nor changes the participant's accepted portfolio. */
public final class ProductionBatchValuation {
    private ProductionBatchValuation() { }
    private record Key(Basis basis,String item,int quantity,boolean availableSupply) { }
    private static final io.farfrontier.palemirror.frontier.v3.model.BoundedValueMemo<Key,Optional<Quote>> COMPLETED=
            io.farfrontier.palemirror.frontier.v3.model.BoundedValueMemo.readMostly(128);
    public record Basis(List<SupplyPlanner.Process> processes, Map<String,Long> stock,
            Map<String,Long> prices, Map<String,Long> labour, long horizon,
            ProductionChainAllocation.Costing costing, Optional<LabourCalendar> labourCalendar) {
        public Basis(List<SupplyPlanner.Process> processes, Map<String,Long> stock, Map<String,Long> prices,
                Map<String,Long> labour, long horizon, ProductionChainAllocation.Costing costing) {
            this(processes, stock, prices, labour, horizon, costing, Optional.empty());
        }
        public Basis {
            processes=List.copyOf(processes);stock=Map.copyOf(stock);prices=Map.copyOf(prices);labour=Map.copyOf(labour);
            Objects.requireNonNull(costing); Objects.requireNonNull(labourCalendar);
            if(horizon<1 || !stock.keySet().equals(prices.keySet()) || prices.values().stream().anyMatch(value->value<1 || value==Long.MAX_VALUE))
                throw new IllegalArgumentException("invalid finite replacement basis");
        }
        public Optional<Quote> quote(String item,int quantity) {
            if(quantity<1 || !stock.containsKey(item)) throw new IllegalArgumentException("invalid replacement quantity");
            return COMPLETED.get(new Key(this,item,quantity,false),()->calculate(item,quantity));
        }
        /** Value on-hand supply once at its captured reference, and manufacture
         * only the missing part. This is a feasible ready-first quote, not a
         * globally cheapest policy or permission to withdraw these materials. */
        public Optional<Quote> supplyQuote(String item, int quantity) {
            if (quantity < 1 || !stock.containsKey(item)) throw new IllegalArgumentException("invalid supply quantity");
            return COMPLETED.get(new Key(this, item, quantity, true), () -> {
                int owned = Math.toIntExact(Math.min(quantity, stock.get(item)));
                long cost = Math.multiplyExact(owned, prices.get(item));
                if (owned == quantity) return Optional.of(new Quote(item, quantity, cost, List.of(), owned));
                var remaining = new TreeMap<>(stock); remaining.merge(item, -(long) owned, Math::addExact);
                return new Basis(processes, remaining, prices, labour, horizon, costing, labourCalendar).quote(item, quantity - owned)
                        .map(fresh -> new Quote(item, quantity, Math.addExact(cost, fresh.expense()), fresh.branch(), owned));
            });
        }
        /** Only facts reachable from this product can invalidate its costing. */
        public Basis forProduct(String item) {
            var items=new HashSet<String>();items.add(item);
            boolean changed;
            do {
                changed=false;
                for(var process:processes) if(items.contains(process.product())) {
                    changed|=items.addAll(process.inputs().keySet());changed|=items.addAll(process.fuels().keySet());
                }
            } while(changed);
            var needed=processes.stream().filter(process->items.contains(process.product())).toList();
            var materials=new TreeMap<String,Long>();var references=new TreeMap<String,Long>();
            items.forEach(key->{materials.put(key,stock.getOrDefault(key,0L));references.put(key,Objects.requireNonNull(prices.get(key),"unpriced batch input"));});
            var workers=new TreeMap<String,Long>();var expenses=new TreeMap<String,Long>();
            needed.forEach(process->{process.labourCapacity().keySet().forEach(worker->workers.put(worker,labour.getOrDefault(worker,0L)));
                if(costing.expenses().containsKey(process.id())) expenses.put(process.id(),costing.expenses().get(process.id()));});
            return new Basis(needed,materials,references,workers,horizon,new ProductionChainAllocation.Costing(costing.labourValuePerTick(),expenses), labourCalendar);
        }
        private Optional<Quote> calculate(String item,int quantity) {
            var allowed=processes.stream().filter(process->process.product().equals(item)).map(SupplyPlanner.Process::id)
                    .collect(java.util.stream.Collectors.toSet());
            if(allowed.isEmpty()) return Optional.empty();
            // Owned intermediate stocks remain finite usable inputs, valued at
            // explicit published prices. Preparing food does not require first
            // reproducing every ingredient; the root itself must be new output.
            var allocation=new ProductionChainAllocation(processes,stock,Map.of(),labour,Map.of(),prices).withLabourCalendar(labourCalendar).costing(costing);
            var selected=allocation.allocateNewOutput(item,quantity,horizon,allowed);
            if(selected.quantity()!=quantity) return Optional.empty();
            return Optional.of(new Quote(item,quantity,selected.next().monetaryCost(),selected.next().plannedProcesses()));
        }
    }
    /** A feasible branch cost; no assertion of current physical availability or global optimality. */
    public record Quote(String item,int quantity,long expense,List<ProductionChainAllocation.PlannedProcess> branch,int fromStock) {
        public Quote(String item,int quantity,long expense,List<ProductionChainAllocation.PlannedProcess> branch) { this(item,quantity,expense,branch,0); }
        public Quote {
            branch=List.copyOf(branch);
            if(quantity<1 || expense<0 || fromStock<0 || fromStock>quantity) throw new IllegalArgumentException("invalid replacement quote");
        }
    }
    /** A price commitment over captured facts, not a claim that its ingredients
     * remain free. Admission rechecks resources independently of this price. */
    public record DatedQuote(Quote quote,long asOfTick,long validUntilTick) {
        public DatedQuote {
            Objects.requireNonNull(quote);
            if(asOfTick<0 || validUntilTick<=asOfTick) throw new IllegalArgumentException("invalid batch quote interval");
        }
        public boolean current(long tick) { return asOfTick<=tick && tick<validUntilTick; }
    }
    /** Uses the existing bounded CP continuation; a caller yields its own task
     * when empty and resumes this same captured query on its next worker slice. */
    public static final class Preparation {
        private final Basis basis;private final String item;private final int quantity;private final boolean availableSupply;
        private final ProductionPlanningContinuation continuation=new ProductionPlanningContinuation();
        private Optional<Optional<Quote>> completed=Optional.empty();
        public Preparation(Basis basis,String item,int quantity) { this(basis,item,quantity,false); }
        private Preparation(Basis basis,String item,int quantity,boolean availableSupply) { this.basis=basis;this.item=item;this.quantity=quantity;this.availableSupply=availableSupply; }
        public static Preparation forSupply(Basis basis,String item,int quantity) { return new Preparation(basis,item,quantity,true); }
        public int quantity() { return quantity; }
        public String item() { return item; }
        public boolean completed() { return completed.isPresent(); }
        public boolean sameBasis(Basis current) { return basis.equals(current); }
        public Set<String> changedInputs(Basis current) {
            var result=new TreeSet<String>();
            if(!basis.processes().equals(current.processes())) result.add("PROCESSES");
            if(!basis.stock().equals(current.stock())) result.add("STOCK");
            if(!basis.prices().equals(current.prices())) result.add("PRICES");
            if(!basis.labour().equals(current.labour())) result.add("LABOUR");
            if(basis.horizon()!=current.horizon()) result.add("HORIZON");
            if(!basis.costing().equals(current.costing())) result.add("COSTING");
            return Set.copyOf(result);
        }
        public ProductionPlanningContinuation.Progress progress() { return continuation.progress(); }
        public Optional<Optional<Quote>> advance() {
            if(completed.isEmpty()) completed=continuation.advance(()->{
                try { return availableSupply ? basis.supplyQuote(item,quantity) : basis.quote(item,quantity); }
                catch(ProductionPlanningIncomplete unavailable) { return Optional.empty(); }
            });
            return completed;
        }
    }
}
