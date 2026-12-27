package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.util.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.*;

/** Registered crop shortfalls from the existing production plan plus the food reserve. */
public final class OwnedCropDemand {
    private OwnedCropDemand() { }
    public static Map<ResourceSiteKind, Long> read(FrontierRuleset rules, HouseholdFoodDemand.Demand food, Map<String, Long> raw) {
        var result = new EnumMap<ResourceSiteKind, Long>(ResourceSiteKind.class);
        for (var crop : rules.fields().cultivationCrops()) result.put(crop, raw.getOrDefault(crop.resourceKind(), 0L));
        result.merge(ResourceSiteKind.WHEAT_FIELD, food.wheatMissing(), Math::max);
        return Map.copyOf(result);
    }
    /** Selected imports change the local reserve/renewal intention, never
     * physical coverage. A merely quoted delivery cannot erase today's hunger. */
    public static Map<ResourceSiteKind, Long> read(FrontierRuleset rules, HouseholdFoodDemand.Demand food,
            Map<String, Long> raw, SupplyPlanner.Plan selected) {
        var result = new EnumMap<ResourceSiteKind, Long>(ResourceSiteKind.class);
        result.putAll(read(rules, food, raw));
        result.put(ResourceSiteKind.WHEAT_FIELD, Math.max(raw.getOrDefault("minecraft:wheat", 0L),
                Math.max(food.wheatSafety(), Math.max(0, food.wheatMissing() - importedWheat(rules, selected)))));
        return Map.copyOf(result);
    }
    private static long importedWheat(FrontierRuleset rules, SupplyPlanner.Plan plan) {
        var recipe = rules.production().require(BakeryRecipes.BREAD);
        return Math.addExact(plan.preferredPurchaseQuantities().getOrDefault("minecraft:wheat", 0L),
                Math.multiplyExact(Math.ceilDiv(plan.preferredPurchaseQuantities().getOrDefault(FoodCatalog.BREAD, 0L),
                        recipe.product().quantity()), recipe.inputUnitsPerBatch()));
    }
    public static Map<ResourceSiteKind, SupplyReservePlanner.Rate> consumption(FrontierRuleset rules,
            HouseholdFoodDemand.Demand food, SupplyPlanner.Plan selected) {
        var result = new EnumMap<ResourceSiteKind, SupplyReservePlanner.Rate>(ResourceSiteKind.class);
        result.putAll(consumption(rules, food));
        long horizon = Math.multiplyExact(rules.residentLife().dayTicks(), rules.goodsTrade().supplyPlanning().economics().orElseThrow().horizonDays());
        var total = food.wheatConsumption(); var period = java.math.BigInteger.valueOf(horizon);
        var own = total.numerator().multiply(period).subtract(java.math.BigInteger.valueOf(importedWheat(rules, selected)).multiply(total.denominator())).max(java.math.BigInteger.ZERO);
        result.put(ResourceSiteKind.WHEAT_FIELD, new SupplyReservePlanner.Rate(own, total.denominator().multiply(period)));
        return Map.copyOf(result);
    }
    /** The food owner already propagated its actual metabolic flow through
     * the selected bread recipe. Other current crop needs are finite restocks. */
    public static Map<ResourceSiteKind, io.farfrontier.palemirror.frontier.v3.model.supply.SupplyReservePlanner.Rate> consumption(
            FrontierRuleset rules, HouseholdFoodDemand.Demand food) {
        var result = new EnumMap<ResourceSiteKind, io.farfrontier.palemirror.frontier.v3.model.supply.SupplyReservePlanner.Rate>(ResourceSiteKind.class);
        for (var crop : rules.fields().cultivationCrops()) result.put(crop, io.farfrontier.palemirror.frontier.v3.model.supply.SupplyReservePlanner.Rate.ZERO);
        result.put(ResourceSiteKind.WHEAT_FIELD, food.wheatConsumption());
        return Map.copyOf(result);
    }
    /** Economic urgency survives raw-input expansion and unavailable capacity.
     * The food owner explicitly declares the current wheat-to-bread need. */
    public static Map<ResourceSiteKind, Long> deadlines(FrontierRuleset rules, HouseholdFoodDemand.Demand food, OwnedProductionDemand.Result production) {
        return deadlines(rules, food, production.supply());
    }
    public static Map<ResourceSiteKind, Long> deadlines(FrontierRuleset rules, HouseholdFoodDemand.Demand food, SupplyPlanner.Plan selected) {
        var result = new EnumMap<ResourceSiteKind, Long>(ResourceSiteKind.class);
        for (var crop : rules.fields().cultivationCrops()) result.put(crop, selected.require(crop.resourceKind()).deadlineTicks());
        if (food.wheatMissing() > 0) result.merge(ResourceSiteKind.WHEAT_FIELD, selected.require(FoodCatalog.BREAD).deadlineTicks(), Math::min);
        return Map.copyOf(result);
    }
    /** Stable sorting preserves the caller's admission rotation among equally
     * urgent work; quantities of unrelated recipe batches are not comparable. */
    public static Comparator<ResourceSiteKind> priority(Map<ResourceSiteKind, Long> missing, Map<ResourceSiteKind, Long> deadlines) {
        return Comparator.<ResourceSiteKind>comparingInt(crop -> missing.getOrDefault(crop, 0L) > 0 ? 0 : 1)
                .thenComparingLong(crop -> Objects.requireNonNull(deadlines.get(crop), "crop lacks its declared economic deadline"));
    }
    /** Dispatch against the consumer's current buffer, not whether this worker
     * delivered once earlier. Several producers may together complete a batch.
     * {@code load} is the least one farmer carries: a kitchen that has bread does not need its last item fetched. */
    public record DeliveryBatch(int minimum, int buffer, int load) {
        public DeliveryBatch(int minimum, int buffer) { this(minimum, buffer, 1); }
        public DeliveryBatch {
            if (minimum < 1 || minimum > 64 || buffer < minimum || load < 1 || load > minimum)
                throw new IllegalArgumentException("invalid crop replenishment batch");
        }
    }
    public record Dispatch(int consumerBatch, int desiredBuffer, int stored, int committed, int producerCargo, int downstream, int quantity) { }
    public static Dispatch dispatch(CultivationOwnerState field, ResourceStockState stock,
            Collection<ContainerRecord> containers, ResourceSiteKind crop, DeliveryBatch batch, SubjectId actor) {
        return dispatch(field, stock, containers, crop, batch, actor, Set.of());
    }
    /** Admitted macro departures count before the native walk starts; their
     * retained grant must close normally rather than being revoked as stale. */
    public static Dispatch dispatch(CultivationOwnerState field, ResourceStockState stock,
            Collection<ContainerRecord> containers, ResourceSiteKind crop, DeliveryBatch batch, SubjectId actor, Set<SubjectId> admittedDepartures) {
        return dispatch(field, stock, containers, crop, batch, actor, admittedDepartures, List.of());
    }
    public static Dispatch dispatch(CultivationOwnerState field, ResourceStockState stock,
            Collection<ContainerRecord> containers, ResourceSiteKind crop, DeliveryBatch batch, SubjectId actor,
            Set<SubjectId> admittedDepartures, Collection<LogisticsJob> deliveries) {
        if (!field.owner().world().equals(stock.owner().world()) || !field.owner().subject().equals(stock.owner().subject()))
            throw new IllegalArgumentException("crop dispatch lost its owner or consumer batch");
        int stored = OwnedStockAvailability.stored(stock, containers).getOrDefault(crop.resourceKind(), 0);
        int cargo = field.jobs().values().stream().map(CultivationJob::cargoAccount)
                .filter(account -> stock.resources().accounts().containsKey(account))
                .mapToInt(account -> stock.resources().unclaimedQuantity(account, field.owner().subject(), crop.resourceKind())).sum();
        int committed = 0, producers = 0; var ready = new TreeMap<SubjectId, Integer>();
        for (var job : field.jobs().values()) {
            if (field.fields().declarations().get(job.site()).kind() != crop) continue;
            var account = stock.resources().accounts().get(job.cargoAccount());
            int held = account == null ? 0 : stock.resources().unclaimedQuantity(account.id(), field.owner().subject(), crop.resourceKind());
            if (job.phase() == CultivationJob.Phase.SELECT_STORE || job.phase() == CultivationJob.Phase.TO_STORE || job.phase() == CultivationJob.Phase.DEPOSIT || admittedDepartures.contains(job.actor())) committed = Math.addExact(committed, held);
            else switch (job.phase()) {
                case ADMITTING, RESERVING_TOOL, TO_TOOL, TAKE_TOOL, SELECT_CELL, TO_CELL, WORK, EFFECT, ACKNOWLEDGE -> {
                    producers++;
                    if (job.phase() == CultivationJob.Phase.SELECT_CELL && held >= batch.load()) ready.put(job.actor(), held);
                }
                case SELECT_STORE, TO_STORE, DEPOSIT, TO_RETURN_TOOL, RETURN_TOOL, RELEASE_TOOL, CLEARING, RELEASING -> { }
            }
        }
        int downstream = downstreamCoverage(stock, containers, deliveries, crop.resourceKind());
        int staged = Math.addExact(stored, downstream);
        int covered = Math.addExact(staged, committed);
        int remaining = Math.max(0, batch.buffer() - covered);
        int restart = Math.max(0, batch.minimum() - covered);
        int full = 64 / batch.minimum() * batch.minimum();
        int replenishment = replenishmentLoad(batch, remaining, producers);
        var selected = dispatchProducers(batch, staged, committed, ready, replenishment);
        int quantity = admittedDepartures.contains(actor) || selected.contains(actor) ? 1
                : restart > 0 && selected.isEmpty() ? Math.max(restart, batch.load()) : full;
        return new Dispatch(batch.minimum(), batch.buffer(), stored, committed, cargo, downstream, quantity);
    }
    /** Physical crop already at a domestic consumer or in its loaded delivery.
     * This is coverage advice, never public stock or permission to withdraw.
     * Unloaded orders, producer pockets and foreign lots cannot restart a consumer. */
    public static int downstreamCoverage(ResourceStockState stock, Collection<ContainerRecord> containers,
            Collection<LogisticsJob> deliveries, String item) {
        var home = stock.owner().subject(); var ledger = stock.resources();
        var inputs = containers.stream().filter(container -> container.ownerId().equals(home)
                && container.productionStation().isPresent()
                && Optional.ofNullable(stock.sources().containers().get(container.id())).filter(ResourceStockSource::available).isPresent())
                .map(container -> container.productionStation().orElseThrow().custody(ActorContainerItemOrder.StationPort.INPUT))
                .collect(java.util.stream.Collectors.toSet());
        int staged = 0;
        for (var account : ledger.accounts().values()) if (inputs.contains(account.custody()))
            for (var entry : account.lotQuantities().entrySet()) {
                var lot = ledger.lots().get(entry.getKey());
                if (lot.economicOwnerId().equals(home) && lot.itemKind().equals(item)) staged = Math.addExact(staged, entry.getValue());
            }
        // A transfer and its job publication may arrive in either order. Count
        // the exact loaded account/lot once; after placement the input owns it.
        var counted = new HashMap<SubjectId, Map<SubjectId, Integer>>();
        for (var job : deliveries) {
            var target = job.assignedStationDelivery().orElse(null);
            if (target == null || target.port() != ActorContainerItemOrder.StationPort.INPUT
                    || !inputs.contains(target.spec().custody(target.port()))) continue;
            var material = (LogisticsJob.Materials) job.cargo();
            var portion = (ActorContainerItemOrder.Portion.Fungible) material.trip().place().portion();
            if (!portion.itemKind().equals(item)) continue;
            var held = ledger.accounts().get(portion.sourceAccountId());
            if (held == null || !held.custody().equals(portion.sourceCustody()) || !(held.custody() instanceof ResourceCustody.Actor actor)
                    || !actor.actorId().equals(job.actor())) continue;
            var seen = counted.computeIfAbsent(held.id(), ignored -> new HashMap<>());
            for (var entry : portion.lotQuantities().entrySet()) {
                var lot = ledger.lots().get(entry.getKey());
                if (lot == null || !lot.economicOwnerId().equals(home) || !lot.itemKind().equals(item)) continue;
                int quantity = Math.min(entry.getValue(), held.lotQuantities().getOrDefault(entry.getKey(), 0));
                int previous = seen.getOrDefault(entry.getKey(), 0);
                if (quantity > previous) { staged = Math.addExact(staged, quantity - previous); seen.put(entry.getKey(), quantity); }
            }
        }
        return staged;
    }
    /** Spread the replenishment over the producing cohort. Once the first
     * recipe is backed, a pocket smaller than its share keeps working. */
    static int replenishmentLoad(DeliveryBatch batch, int remaining, int producers) {
        int full = 64 / batch.minimum() * batch.minimum();
        return Math.min(full, Math.max(batch.minimum(), Math.ceilDiv(remaining, Math.max(1, producers))));
    }
    static Set<SubjectId> dispatchProducers(DeliveryBatch batch, int stored, int committed, Map<SubjectId, Integer> ready, int replenishment) {
        int restart = Math.max(0, batch.minimum() - stored - committed);
        if (restart > 0) return urgentProducers(restart, ready);
        int remaining = Math.max(0, batch.buffer() - stored - committed);
        // The immediate recipe is already covered. Keep gathering until at
        // least one indivisible consumer batch needs replenishment; the owner
        // still unloads actual cargo when its work or shift ends.
        if (remaining < batch.minimum()) return Set.of();
        var eligible = ready.entrySet().stream().filter(offer -> offer.getValue() >= replenishment)
                .collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
        // Below one normal load, useful ready pockets can refill in stages.
        // Peers reach SELECT_CELL independently; a replenishment target must
        // not require the whole cohort to be ready at the same instant.
        if (eligible.isEmpty() && stored + committed < replenishment) {
            int available = Math.toIntExact(Math.min(Math.min(remaining, replenishment), ready.values().stream().mapToLong(Integer::longValue).sum()));
            return available >= batch.minimum() ? urgentProducers(available, ready) : Set.of();
        }
        int available = Math.toIntExact(Math.min(remaining, eligible.values().stream().mapToLong(Integer::longValue).sum()));
        return urgentProducers(available, eligible);
    }
    /** Send only enough current pockets to cover the requested gap. A large
     * pocket is preferable to several trips; ties are stable, not blanket recall. */
    static Set<SubjectId> urgentProducers(int missing, Map<SubjectId, Integer> ready) {
        if (missing < 0 || ready.values().stream().anyMatch(count -> count < 1 || count > 64)) throw new IllegalArgumentException("invalid crop dispatch offers");
        int remaining = missing; var selected = new HashSet<SubjectId>();
        for (var offer : ready.entrySet().stream().sorted(Map.Entry.<SubjectId, Integer>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey())).toList()) {
            if (remaining <= 0) break;
            selected.add(offer.getKey()); remaining = Math.max(0, remaining - offer.getValue());
        }
        return remaining == 0 ? Set.copyOf(selected) : Set.of();
    }
    /** Keep recipe indivisibility separate from replenishment coverage. The
     * food owner's metabolic flow and registered lead time size its buffer;
     * neither this advice nor producer cargo makes manufacturing inputs ready. */
    public static Map<ResourceSiteKind, DeliveryBatch> deliveryBatches(FrontierRuleset rules, OwnedProductionDemand.Result production,
            HouseholdFoodDemand.Demand food) {
        return deliveryBatchesForRecipes(rules, production.requests().stream().map(OwnedProductionDemand.Request::recipe).toList(), food);
    }
    /** Consumers read the economic owner's selected recipes; reading demand is
     * not another portfolio search and cannot select an alternative chain. */
    public static Map<ResourceSiteKind, DeliveryBatch> deliveryBatches(FrontierRuleset rules, SettlementProductionPlan selected,
            HouseholdFoodDemand.Demand food) {
        var recipes = new HashSet<String>();
        selected.steps().forEach(step -> recipes.add(step.recipe().value()));
        selected.supply().demands().values().stream().filter(value -> value.production() > 0 || value.recoveryProduction() > 0)
                .flatMap(value -> value.process().stream()).forEach(recipes::add);
        return deliveryBatchesForRecipes(rules, rules.production().recipes().stream().filter(recipe -> recipes.contains(recipe.id().value())).toList(), food);
    }
    /** With a day of food in hand a farmer fills a lot of whole recipes before the walk to the store.
     * Below that the first recipe is still worth a trip of its own. */
    private static int harvestLot(FrontierRuleset rules, ResourceSiteKind crop, int recipe, HouseholdFoodDemand.Demand food) {
        var lot = rules.goodsTrade().supplyPlanning().collectionLots().get(crop.resourceKind());
        if (lot == null || lot <= recipe) return recipe;
        var bread = rules.production().require(BakeryRecipes.BREAD);
        long dayOfWheat = food.wheatConsumption().over(rules.residentLife().dayTicks());
        long held = Math.max(0, food.breadTarget() - food.breadMissing()) / bread.product().quantity() * bread.inputUnitsPerBatch();
        return held < dayOfWheat ? recipe : lot / recipe * recipe;
    }
    private static Map<ResourceSiteKind, DeliveryBatch> deliveryBatchesForRecipes(FrontierRuleset rules, Collection<ProductionRecipe> consumers,
            HouseholdFoodDemand.Demand food) {
        var result = new EnumMap<ResourceSiteKind, DeliveryBatch>(ResourceSiteKind.class);
        for (var crop : rules.fields().cultivationCrops()) {
            int quantity = 64;
            if (crop == ResourceSiteKind.WHEAT_FIELD && food.breadMissing() > 0)
                quantity = Math.min(quantity, rules.production().require(BakeryRecipes.BREAD).inputUnitsPerBatch());
            for (var recipe : consumers) {
                int input = recipe.ingredients().stream().filter(group -> group.acceptedItems().contains(crop.resourceKind()))
                        .mapToInt(group -> group.quantity()).sum();
                if (input > 0) quantity = Math.min(quantity, input);
            }
            int recipe = quantity;
            quantity = harvestLot(rules, crop, recipe, food);
            long target = quantity;
            if (crop == ResourceSiteKind.WHEAT_FIELD) {
                long lead = rules.goodsTrade().supplyPlanning().require(FoodCatalog.BREAD).leadTicks();
                target = Math.max(target, Math.min(food.wheatTarget(), food.wheatConsumption().over(lead)));
            }
            // This covers the home's replenishment lead, potentially several
            // pockets. Dispatch still bounds each producer's load separately.
            result.put(crop, new DeliveryBatch(quantity, Math.toIntExact(Math.min(Integer.MAX_VALUE, target)),
                    quantity > recipe && rules.labour().commonWork().isPresent() ? quantity : 1));
        }
        return Map.copyOf(result);
    }
}
