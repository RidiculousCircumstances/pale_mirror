package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.util.*;

/** Ruleset-owned policy, not inferred from recipe names or resource identifier prefixes. */
public record SupplyPlanningRules(Map<String, SupplyPolicy> commodities, int maximumOrderItems,
                                  int workCargoSlots, int personalFoodItems, int maximumTripCargoStacks,
                                  Optional<ReservePolicy> reserves, Optional<SourcingRules> sourcing,
                                  Optional<io.farfrontier.palemirror.frontier.v3.model.economy.EconomicPlanningRules> economics,
                                  Map<String, Integer> collectionLots, Map<String, Integer> fuelPerResident, long urgentFoodTicks, boolean renewsWornTools, long fuelOutlookTicks,
                                  boolean keepsStationOrders, int stationFuelLot, boolean fillsStations, long inputReserveLotTicks, long planSpacingTicks) {
    /** Without collection lots every finished item is fetched as soon as it is made. */
    public SupplyPlanningRules(Map<String, SupplyPolicy> commodities, int maximumOrderItems,
            int workCargoSlots, int personalFoodItems, int maximumTripCargoStacks, Optional<ReservePolicy> reserves,
            Optional<SourcingRules> sourcing, Optional<io.farfrontier.palemirror.frontier.v3.model.economy.EconomicPlanningRules> economics) {
        this(commodities, maximumOrderItems, workCargoSlots, personalFoodItems, maximumTripCargoStacks, reserves, sourcing, economics, Map.of(), Map.of(), 0, false, 0, false, 0, false, 0, 0);
    }
    public SupplyPlanningRules(Map<String, SupplyPolicy> commodities, int maximumOrderItems,
            int workCargoSlots, int personalFoodItems, int maximumTripCargoStacks, Optional<ReservePolicy> reserves,
            Optional<SourcingRules> sourcing) {
        this(commodities, maximumOrderItems, workCargoSlots, personalFoodItems, maximumTripCargoStacks, reserves, sourcing, Optional.empty());
    }
    public SupplyPlanningRules(Map<String, SupplyPolicy> commodities, int maximumOrderItems,
            int workCargoSlots, int personalFoodItems, int maximumTripCargoStacks, Optional<ReservePolicy> reserves) {
        this(commodities, maximumOrderItems, workCargoSlots, personalFoodItems, maximumTripCargoStacks, reserves, Optional.empty());
    }
    public SupplyPlanningRules(Map<String, SupplyPolicy> commodities, int maximumOrderItems,
            int workCargoSlots, int personalFoodItems, int maximumTripCargoStacks) {
        this(commodities, maximumOrderItems, workCargoSlots, personalFoodItems, maximumTripCargoStacks, Optional.empty());
    }
    public SupplyPlanningRules {
        reserves = Objects.requireNonNull(reserves);
        sourcing = Objects.requireNonNull(sourcing);
        economics = Objects.requireNonNull(economics);
        commodities = Map.copyOf(commodities);
        if (commodities.size() > 256 || maximumOrderItems < 1 || maximumOrderItems > 4096
                || workCargoSlots != 1 || personalFoodItems < 1 || personalFoodItems > 64
                || maximumTripCargoStacks < 1 || maximumTripCargoStacks > 32)
            throw new IllegalArgumentException("invalid bounded supply rules");
        collectionLots = Map.copyOf(collectionLots);
        if (collectionLots.values().stream().anyMatch(lot -> lot < 2 || lot > 64) || !commodities.keySet().containsAll(collectionLots.keySet()))
            throw new IllegalArgumentException("invalid finished goods collection lot");
        fuelPerResident = Map.copyOf(fuelPerResident);
        if (fuelPerResident.values().stream().anyMatch(count -> count < 1 || count > 64) || !commodities.keySet().containsAll(fuelPerResident.keySet()))
            throw new IllegalArgumentException("invalid fuel reserve");
        if (urgentFoodTicks < 0 || urgentFoodTicks > 1_728_000) throw new IllegalArgumentException("invalid urgent food period");
        if (fuelOutlookTicks < 0 || fuelOutlookTicks > 1_728_000) throw new IllegalArgumentException("invalid fuel source outlook");
        if (inputReserveLotTicks < 0 || inputReserveLotTicks > 1_728_000 || inputReserveLotTicks > 0 && reserves.isEmpty()) throw new IllegalArgumentException("invalid input reserve lot");
        if (planSpacingTicks < 0 || planSpacingTicks > 24_000) throw new IllegalArgumentException("invalid plan spacing");
        if (stationFuelLot < 0 || stationFuelLot > 64) throw new IllegalArgumentException("invalid station fuel lot");
        if (economics.isPresent() && (reserves.isEmpty() || sourcing.isEmpty()))
            throw new IllegalArgumentException("economic planning requires reserve and sourcing facts");
    }
    public SupplyPlanningRules collecting(Map<String, Integer> lots) {
        return new SupplyPlanningRules(commodities, maximumOrderItems, workCargoSlots, personalFoodItems, maximumTripCargoStacks,
                reserves, sourcing, economics, lots, fuelPerResident, urgentFoodTicks, renewsWornTools, fuelOutlookTicks, keepsStationOrders, stationFuelLot, fillsStations, inputReserveLotTicks, planSpacingTicks);
    }
    /** Fuel made ahead of the baking that will need it, in items for each resident. */
    public SupplyPlanningRules reservingFuel(Map<String, Integer> perResident) {
        return new SupplyPlanningRules(commodities, maximumOrderItems, workCargoSlots, personalFoodItems, maximumTripCargoStacks,
                reserves, sourcing, economics, collectionLots, perResident, urgentFoodTicks, renewsWornTools, fuelOutlookTicks, keepsStationOrders, stationFuelLot, fillsStations, inputReserveLotTicks, planSpacingTicks);
    }
    /** Only this much food comes before everything else; the rest is a reserve and is filled in step with the
     * other reserves. Zero keeps the whole food target first. */
    public SupplyPlanningRules stagingReserves(long urgentFoodTicks) {
        return new SupplyPlanningRules(commodities, maximumOrderItems, workCargoSlots, personalFoodItems, maximumTripCargoStacks,
                reserves, sourcing, economics, collectionLots, fuelPerResident, urgentFoodTicks, renewsWornTools, fuelOutlookTicks, keepsStationOrders, stationFuelLot, fillsStations, inputReserveLotTicks, planSpacingTicks);
    }
    /** A new tool is made only when no worn one of its kind waits for repair, so a store never fills with dead tools. */
    public SupplyPlanningRules renewingTools() {
        return new SupplyPlanningRules(commodities, maximumOrderItems, workCargoSlots, personalFoodItems, maximumTripCargoStacks,
                reserves, sourcing, economics, collectionLots, fuelPerResident, urgentFoodTicks, true, fuelOutlookTicks, keepsStationOrders, stationFuelLot, fillsStations, inputReserveLotTicks, planSpacingTicks);
    }
    /** New wood and coal are looked for while the known sources still feed the ovens this long. Zero waits until
     * the bread of the planning window itself is short of heat. */
    public SupplyPlanningRules lookingAheadForFuel(long ticks) {
        return new SupplyPlanningRules(commodities, maximumOrderItems, workCargoSlots, personalFoodItems, maximumTripCargoStacks,
                reserves, sourcing, economics, collectionLots, fuelPerResident, urgentFoodTicks, renewsWornTools, ticks, keepsStationOrders, stationFuelLot, fillsStations, inputReserveLotTicks, planSpacingTicks);
    }
    /** A station keeps the order it was given while the plan still wants that recipe. Otherwise every new plan that
     * books the batches as fresh ones takes the order back, turns the couriers round and gives it out again. */
    public SupplyPlanningRules keepingStationOrders() {
        return new SupplyPlanningRules(commodities, maximumOrderItems, workCargoSlots, personalFoodItems, maximumTripCargoStacks,
                reserves, sourcing, economics, collectionLots, fuelPerResident, urgentFoodTicks, renewsWornTools, fuelOutlookTicks, true, stationFuelLot, fillsStations, inputReserveLotTicks, planSpacingTicks);
    }
    /** A courier who has to bring fuel to a station anyway fills its slot up to this many items, as far as nobody
     * else has a claim on them. Zero brings only what the current order burns. */
    public SupplyPlanningRules fillingStationFuel(int items) {
        return new SupplyPlanningRules(commodities, maximumOrderItems, workCargoSlots, personalFoodItems, maximumTripCargoStacks,
                reserves, sourcing, economics, collectionLots, fuelPerResident, urgentFoodTicks, renewsWornTools, fuelOutlookTicks, keepsStationOrders, items, fillsStations, inputReserveLotTicks, planSpacingTicks);
    }
    /** A station that is set to work takes the whole run the plan gives it, up to one load, instead of only the part
     * that is due first. People then walk and light the fire once for the run, not once for each loaf. */
    public SupplyPlanningRules fillingStations() {
        return new SupplyPlanningRules(commodities, maximumOrderItems, workCargoSlots, personalFoodItems, maximumTripCargoStacks,
                reserves, sourcing, economics, collectionLots, fuelPerResident, urgentFoodTicks, renewsWornTools, fuelOutlookTicks, keepsStationOrders, stationFuelLot, true, inputReserveLotTicks, planSpacingTicks);
    }
    /** What production uses up is itself kept in store: use times the time to replace it and its safety share, plus one
     * lot of this many ticks. Zero orders an input only for the batches already in the plan, so the store runs empty
     * between two orders while the source stands full. */
    public SupplyPlanningRules reservingInputs(long lotTicks) {
        return new SupplyPlanningRules(commodities, maximumOrderItems, workCargoSlots, personalFoodItems, maximumTripCargoStacks,
                reserves, sourcing, economics, collectionLots, fuelPerResident, urgentFoodTicks, renewsWornTools, fuelOutlookTicks, keepsStationOrders, stationFuelLot, fillsStations, lotTicks, planSpacingTicks);
    }
    /** Every finished lot, meal and delivery changes the facts, but the accepted plan stays valid. An ordinary change is
     * therefore gathered with the others until this long after the last review began. Zero reviews each at once. */
    public SupplyPlanningRules spacingPlans(long ticks) {
        return new SupplyPlanningRules(commodities, maximumOrderItems, workCargoSlots, personalFoodItems, maximumTripCargoStacks,
                reserves, sourcing, economics, collectionLots, fuelPerResident, urgentFoodTicks, renewsWornTools, fuelOutlookTicks, keepsStationOrders, stationFuelLot, fillsStations, inputReserveLotTicks, ticks);
    }
    /** When a change that leaves the accepted plan valid may start the next review. A plan that is missing, refused or
     * lost its source does not ask this. */
    public long nextPlanAt(long lastReviewBegan, long now) {
        return planSpacingTicks == 0 ? now : Math.max(now, Math.addExact(lastReviewBegan, planSpacingTicks));
    }
    /** The settlement looks beyond the batches at hand: it keeps inputs in store and asks for a source it does not have yet. */
    public boolean plansAhead() { return inputReserveLotTicks > 0; }
    public ReservePolicy inputReserve() { return new ReservePolicy(inputReserveLotTicks, reserves.orElseThrow().safetyPermille()); }
    /** People need a working day to turn to a source again, even when the goods themselves come sooner. */
    public SupplyReservePlanner.Timing inputTiming(String item) {
        return new SupplyReservePlanner.Timing(Math.max(require(item).leadTicks(), inputReserveLotTicks), SupplyReservePlanner.TimingBasis.INITIAL_ESTIMATE);
    }
    public static SupplyPlanningRules disabled() { return new SupplyPlanningRules(Map.of(), 64, 1, 8, 1); }
    public boolean enabled() { return !commodities.isEmpty(); }
    public SupplyPolicy require(String item) { return Objects.requireNonNull(commodities.get(item), "undeclared supply commodity " + item); }
    public String canonicalText() {
        return reserves.map(value -> "reserves=" + value.canonicalText() + "|").orElse("")
                + sourcing.map(value -> "sourcing=" + value.canonicalText() + "|").orElse("")
                + economics.map(value -> "economics=" + value.canonicalText() + "|").orElse("")
                + maximumOrderItems + ":" + workCargoSlots + ":" + personalFoodItems + ":" + maximumTripCargoStacks + "|"
                + commodities.entrySet().stream().sorted(Map.Entry.comparingByKey())
                    .map(e -> e.getKey() + "=" + e.getValue().canonicalText()).collect(java.util.stream.Collectors.joining("|"))
                + (collectionLots.isEmpty() ? "" : "|collection=" + new TreeMap<>(collectionLots))
                + (fuelPerResident.isEmpty() ? "" : "|fuelReserve=" + new TreeMap<>(fuelPerResident))
                + (urgentFoodTicks == 0 ? "" : "|urgentFood=" + urgentFoodTicks)
                + (renewsWornTools ? "|renewsWornTools" : "")
                + (fuelOutlookTicks == 0 ? "" : "|fuelOutlook=" + fuelOutlookTicks)
                + (keepsStationOrders ? "|keepsStationOrders" : "")
                + (stationFuelLot == 0 ? "" : "|stationFuelLot=" + stationFuelLot)
                + (fillsStations ? "|fillsStations" : "")
                + (inputReserveLotTicks == 0 ? "" : "|inputReserveLot=" + inputReserveLotTicks)
                + (planSpacingTicks == 0 ? "" : "|planSpacing=" + planSpacingTicks);
    }
}
