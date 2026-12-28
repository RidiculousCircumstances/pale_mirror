package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.util.*;

/** Household stores that are filled together: every one to half, and only then every one to the full
 * target. The urgent part of a store is a need with its own date and is not part of the reserve.
 * What production itself takes from the store is filled last: a full granary bakes no bread, so no hand is taken
 * from finished goods for it.
 * Quantities are household levels, so stock already credited to the household counts.
 * @param guarded a plan variant with one more tool may not give up the first halves another variant fills */
public record ReserveSteps(Map<String, Share> shares, long urgentWithin, boolean guarded) {
    public static final ReserveSteps NONE = new ReserveSteps(Map.of(), 0);
    public ReserveSteps(Map<String, Share> shares, long urgentWithin) { this(shares, urgentWithin, false); }
    /** @param input goods other goods are made of, stocked with whatever hands are left */
    public record Share(long urgent, long total, boolean input) {
        public Share(long urgent, long total) { this(urgent, total, false); }
        public Share { if (urgent < 0 || total <= urgent) throw new IllegalArgumentException("a reserve must exceed its urgent part"); }
        long half() { return total - (total - urgent) / 2; }
        /** Filled part of the reserve in thousandths. */
        long filled(long level) { return Math.multiplyExact(Math.clamp(level - urgent, 0L, total - urgent), 1000L) / (total - urgent); }
    }
    /** One quantity to reach for a request; {@code from} and {@code upTo} count units of that request. */
    record Step(int index, long from, long upTo, long deadline, int rank, boolean proportional) {
        long reached(long quantity) {
            long units = Math.clamp(quantity - from, 0L, Math.max(0, upTo - from));
            return proportional && upTo > from ? units * 1000 / (upTo - from) : units;
        }
    }
    public ReserveSteps {
        shares = Map.copyOf(shares);
        if (urgentWithin < 0 || !shares.isEmpty() && urgentWithin == 0) throw new IllegalArgumentException("invalid urgent period");
    }
    public boolean isEmpty() { return shares.isEmpty(); }

    /** The least filled half decides before any second half does. */
    long service(Map<String, Long> levels) {
        long halves = 0, whole = 0;
        for (var share : shares.entrySet()) {
            if (share.getValue().input()) continue; // never a reason to prefer a plan with less finished goods
            long filled = share.getValue().filled(levels.getOrDefault(share.getKey(), 0L));
            halves += Math.min(filled, 500);
            whole += filled;
        }
        return Math.addExact(Math.multiplyExact(halves, 1000L * shares.size() + 1), whole);
    }

    /** Filled first halves of all stores together, out of a published {@link #service} value. */
    long firstHalves(long service) { return isEmpty() ? 0 : service / (1000L * shares.size() + 1); }
    /** What a plan variant asks for when it leaves out everything that can wait. */
    long needed(String item, long urgent) {
        var share = guarded ? shares.get(item) : null;
        return share == null || share.input() ? urgent : Math.max(urgent, share.half());
    }

    /** @param credited household units of each item that are not part of these requests
     *  @param stock physical stock, which together with the prices only orders equal steps: the store that is
     *  cheapest to finish goes first, so one large store cannot take every hour before the small ones start */
    List<Step> steps(List<ProductionChainAllocation.Request> requests, Map<String, Long> credited, Map<String, Long> stock, Map<String, Long> prices) {
        if (isEmpty()) return List.of();
        int last = requests.stream().mapToInt(ProductionChainAllocation.Request::priority).max().orElse(0);
        var result = new ArrayList<Step>();
        var stores = new ArrayList<Integer>(); var inputs = new ArrayList<Integer>();
        for (int i = 0; i < requests.size(); i++) {
            var request = requests.get(i);
            var share = shares.get(request.item());
            if (share == null) { result.add(new Step(i, 0, request.maximum(), request.deadline(), request.priority(), false)); continue; }
            if (share.input()) inputs.add(i); else stores.add(i);
            long urgent = units(share.urgent(), request, credited);
            if (urgent > 0) result.add(new Step(i, 0, urgent, Math.min(request.deadline(), urgentWithin), request.priority(), false));
        }
        fill(result, stores, last + 1, requests, credited, stock, prices);
        fill(result, inputs, last + 3, requests, credited, stock, prices);
        return result;
    }
    /** Every store of the group to half, then every one to the full target, the cheapest to finish first. */
    private void fill(List<Step> result, List<Integer> group, int rank, List<ProductionChainAllocation.Request> requests,
            Map<String, Long> credited, Map<String, Long> stock, Map<String, Long> prices) {
        for (boolean second : new boolean[]{false, true}) {
            var costs = new HashMap<Integer, Long>();
            for (int i : group) {
                String item = requests.get(i).item();
                var share = shares.get(item);
                long level = Math.addExact(stock.getOrDefault(item, 0L), credited.getOrDefault(item, 0L));
                long missing = Math.max(0, (second ? share.total() : share.half()) - level);
                costs.put(i, Math.multiplyExact(missing, Math.max(1, prices.getOrDefault(item, 1L))));
            }
            group.stream().sorted(Comparator.<Integer>comparingLong(costs::get).thenComparingInt(i -> requests.get(i).priority())
                    .thenComparingInt(i -> i)).forEach(i -> {
                var request = requests.get(i);
                var share = shares.get(request.item());
                long half = units(share.half(), request, credited);
                result.add(second ? new Step(i, half, request.maximum(), request.deadline(), rank + 1, true)
                        : new Step(i, units(share.urgent(), request, credited), half, request.deadline(), rank, true));
            });
        }
    }
    private static long units(long level, ProductionChainAllocation.Request request, Map<String, Long> credited) {
        return Math.clamp(level - credited.getOrDefault(request.item(), 0L), 0L, request.maximum());
    }
}
