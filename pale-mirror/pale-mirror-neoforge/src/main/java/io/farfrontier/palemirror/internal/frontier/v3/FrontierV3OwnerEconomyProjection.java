package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import static io.farfrontier.palemirror.internal.frontier.v3.FrontierV3EconomyProjection.row;

/** Off-thread analytical view of independent immutable publications. No global domain revision. */
final class FrontierV3OwnerEconomyProjection {
    record Home(SubjectId id, String name, int x, int y, int z, FrontierV3EconomyGraphSnapshot data,
            Optional<TransportJob> transport, Map<SubjectId, BodyPosition> positions, int hotResidents, long planSequence, Optional<OwnedProductionDemand.FoodOutlook> outlook) {
        Home { positions = Map.copyOf(positions); }
    }
    private record Key(SubjectId home, String item) { }
    private FrontierV3OwnerEconomyProjection() { }
    static Map<String, Object> snapshot(List<Home> homes, WorldBounds bounds, long sequence, long tick, String status) {
        var towns = new ArrayList<Map<String, Object>>(); var stocks = new HashMap<Key, long[]>();
        var orders = new ArrayList<Map<String, Object>>(); var jobs = new ArrayList<Map<String, Object>>();
        var missions = new ArrayList<Map<String, Object>>(); var spatial = new ArrayList<Map<String, Object>>();
        var publications = new ArrayList<Map<String, Object>>();
        for (var home : homes) {
            var cut = home.data(); var money = cut.deliveries().money().map(value -> FinancialAccountReport.read(value.ledger(), home.id())).orElse(null);
            var phases = new TreeMap<String, Integer>();
            cut.stock().ifPresent(value -> value.sources().containers().values().forEach(source -> phases.merge(source.phase().name(), 1, Integer::sum)));
            var progress = mealProgress(cut);
            towns.add(row("id", home.id(), "name", home.name(), "x", home.x(), "y", home.y(), "z", home.z(), "residents", cut.living().size(),
                    "hungry", cut.household().map(value -> value.people().values().stream().filter(p -> p.nutrition().status() != ResidentNutritionStatus.NOURISHED).count()).orElse(0L),
                    "mealProgress", progress, "restProgress", restProgress(cut), "equipmentWear", equipmentWear(cut),
                    "productionPlanSequence", home.planSequence(), "foodOutlook", home.outlook().orElse(null),
                    "hotResidents", home.hotResidents(), "sourcePhases", phases, "asOfTick", cut.tick(),
                    "guards", cut.security().map(value -> value.appointments().size()).orElse(0),
                    "balanceRaw", money == null ? null : money.balance().raw(), "reservedRaw", money == null ? null : money.reservedPayments().raw(),
                    "budgetsRaw", money == null ? null : money.unusedBudgets().raw(), "availableRaw", money == null ? null : money.availableToCommit().raw(),
                    "receivedRaw", money == null ? null : money.turnover().received().raw(), "paidRaw", money == null ? null : money.turnover().paid().raw()));
            for (var publication : cut.publications()) publications.add(row("owner", publication.owner().toString(), "revision", publication.revision(), "status", publication.status(), "asOfTick", cut.tick()));
            cut.stock().ifPresent(value -> stocks(value, cut.stores(), stocks));
            for (var equipment : cut.equipment()) if (!equipment.retired()) {
                var item = equipment.item(); var values = stocks.computeIfAbsent(new Key(item.economicOwnerId(), item.itemKind()), ignored -> new long[6]); values[0] += item.count();
                boolean mobile = item.custody() instanceof InventoryCustody.ContainerSlot slot && cut.stock().filter(s -> s.mobile().containsKey(slot.containerId())).isPresent();
                values[mobile || item.custody() instanceof InventoryCustody.Actor ? 2 : item.custody() instanceof InventoryCustody.ContainerSlot ? 1 : 3] += item.count();
            }
            cut.deliveries().trade().ifPresent(trade -> {
                if (trade.quoteExpires() > tick) for (var intent : trade.intents()) orders.add(row("id", trade.owner() + "/" + intent.side() + "/" + intent.itemKind(),
                        "town", home.id(), "scope", "KNOWN_MARKET", "side", intent.side().name(), "item", intent.itemKind(), "quantity", intent.quantity(),
                        "priceRaw", intent.limit().raw(), "expires", trade.quoteExpires()));
            });
            for (var station : cut.stations()) station.machine().operation().ifPresent(operation -> jobs.add(row("id", operation.id().toString(), "town", home.id(),
                    "kind", "PRODUCTION", "item", cut.rules().production().require(operation.recipeId()).product().itemKind(),
                    "phase", operation.complete() ? "COMPLETE" : station.worker().isEmpty()
                        && cut.rules().production().require(operation.recipeId()).processingMode() == ProductionRecipe.ProcessingMode.ATTENDED ? "PARKED" : "WORK", "actor", station.worker().map(g -> g.execution().actorId().value()).orElse(""))));
            cut.fields().ifPresent(value -> value.jobs().forEach((actor, job) -> jobs.add(job(home.id(), actor, "CULTIVATION", job.phase().name()))));
            cut.forest().ifPresent(value -> value.jobs().forEach((actor, job) -> jobs.add(job(home.id(), actor, "FORESTRY", job.phase().name()))));
            cut.mining().ifPresent(value -> value.jobs().forEach((actor, job) -> jobs.add(job(home.id(), actor, "EXTRACTION", job.phase().name()))));
            home.transport().filter(value -> value.phase() != TransportJob.Phase.COMPLETE && value.phase() != TransportJob.Phase.LOST).ifPresent(value -> {
                var members = new ArrayList<Map<String, Object>>();
                for (var member : value.group().members()) {
                    var position = home.positions().get(member.actorId());
                    if (position != null) members.add(row("actor", member.actorId(), "role", member.role().name(), "x", position.x(), "y", position.y(), "z", position.z()));
                }
                var route = value.group().journey().map(j -> j.corridor().map(corridor -> corridor.points().stream().limit(128)
                        .map(point -> Map.<String,Object>of("x", point.x(), "y", point.y(), "z", point.z())).toList())
                        .orElseGet(() -> FrontierV3EconomyMapProjection.route(j.route()))).orElse(List.of());
                var cargo = value.cargo().stream().map(p -> row("item", p.claim().itemKind(), "quantity", p.claim().quantity(), "status", value.phase().name())).toList();
                missions.add(row("id", value.id(), "town", home.id(), "source", value.cargo().stream().map(p -> p.source().subject().value()).findFirst().orElse(""),
                        "destination", value.cargo().stream().map(p -> p.destination().subject().value()).findFirst().orElse(""), "stage", value.phase().name(), "members", value.group().members().size(),
                        "positionsMissing", value.group().members().size() - members.size(),
                        "shipments", value.cargo().size(), "items", value.cargo().stream().map(p -> p.claim().itemKind()).distinct().toList(), "asset", value.asset().map(a -> a.actorId().value()).orElse(""),
                        "request", value.requestId(), "roster", value.group().members().stream().map(member -> row("actor", member.actorId(),
                                "role", member.role().name(), "generation", value.grant(member.actorId()).execution().generation(),
                                "releaseRequested", value.releases().containsKey(member.actorId()))).toList(),
                        "manifest", value.cargo().stream().map(permit -> row("delivery", permit.delivery(), "actor", permit.actor(),
                                "item", permit.claim().itemKind(), "quantity", permit.claim().quantity(), "source", permit.source().subject(),
                                "destination", permit.destination().subject(), "cargoAccount", permit.cargoAccount())).toList(),
                        "provisionItems", value.provisions().foodToLoad(), "plannedDurationTicks", value.provisions().durationTicks()));
                spatial.add(row("id", value.id(), "members", members, "route", route, "routeSampled", value.group().journey().map(j -> j.waypointCount() > 128).orElse(false), "cargo", cargo));
            });
        }
        var stockRows = stocks.entrySet().stream().sorted(Comparator.comparing((Map.Entry<Key, long[]> e) -> e.getKey().home()).thenComparing(e -> e.getKey().item()))
                .map(e -> row("town", e.getKey().home(), "item", e.getKey().item(), "total", e.getValue()[0], "stored", e.getValue()[1], "carried", e.getValue()[2],
                        "other", e.getValue()[3], "claimed", e.getValue()[4], "unclaimedWarehouse", e.getValue()[5])).toList();
        return row("id", "snapshot:" + sequence, "kind", "snapshot", "tick", tick, "revision", sequence, "revisionKind", "OBSERVATION_SEQUENCE", "status", status, "sampleCadence", Math.max(100, homes.size()),
                "settlements", towns, "stocks", stockRows, "orders", orders, "contracts", List.of(), "missions", missions, "jobs", jobs, "publications", publications,
                "map", row("schema", 1, "bounds", row("minX", bounds.minX(), "minZ", bounds.minZ(), "width", bounds.width(), "depth", bounds.depth()),
                    "missions", spatial, "activeCount", spatial.size(), "shownCount", spatial.size()),
                "coverage", "Independent owner publications; each owner revision and settlement capture tick are retained. Flow history starts with this observer session.");
    }
    private static List<Map<String, Object>> equipmentWear(FrontierV3EconomyGraphSnapshot cut) {
        var counts = new TreeMap<String, long[]>();
        for (var state : cut.equipment()) {
            if (state.retired() || !state.item().condition().durable()) continue;
            var item = state.item();
            var totals = counts.computeIfAbsent(item.itemKind(), ignored -> new long[4]);
            if (item.condition().usable()) totals[0]++;
            totals[1] += item.condition().remaining();
            if (item.custody() instanceof InventoryCustody.Actor) totals[2]++;
            if (state.reservation().isPresent()) totals[3]++;
        }
        return counts.entrySet().stream().map(entry -> row("item", entry.getKey(), "usable", entry.getValue()[0],
                "remaining", entry.getValue()[1], "carried", entry.getValue()[2], "reserved", entry.getValue()[3])).toList();
    }
    /** Who sleeps, who has time off and who works tired. Empty where the rules know no tiredness. */
    static Map<String, Object> restProgress(FrontierV3EconomyGraphSnapshot cut) {
        var household = cut.household().orElse(null); var rules = cut.rules().residentLife().rest().orElse(null);
        if (household == null || rules == null) return Map.of("observed", false);
        var living = cut.living().stream().map(ResidentProfile::id).collect(java.util.stream.Collectors.toSet());
        var levels = new TreeMap<String, Integer>(); long asleep = 0, floor = 0, leisure = 0, seated = 0, onTheWay = 0, wantsLeisure = 0;
        for (var entry : household.people().entrySet()) {
            var person = entry.getValue(); if (!living.contains(entry.getKey())) continue;
            person.fatigue().ifPresent(value -> levels.merge(value.through(Math.max(cut.tick(), value.evaluatedTick()), rules).level(rules).name(), 1, Integer::sum));
            if (person.recreation().filter(value -> value.through(Math.max(cut.tick(), value.evaluatedTick()), rules.leisure()).units() < rules.leisure().neededBelowUnits()).isPresent()) wantsLeisure++;
            var rest = person.rest().orElse(null); if (rest == null) continue;
            if (rest.asleep()) { asleep++; if (rest.seat().isEmpty()) floor++; }
            else if (rest.atLeisure()) { leisure++; if (rest.seat().isPresent()) seated++; }
            else onTheWay++;
        }
        return row("observed", true, "asleep", asleep, "asleepOnFloor", floor, "atLeisure", leisure, "seated", seated, "onTheWay", onTheWay,
                "wantsLeisure", wantsLeisure, "tiredness", levels);
    }
    static Map<String, Object> mealProgress(FrontierV3EconomyGraphSnapshot cut) {
        var household = cut.household().orElse(null);
        if (household == null) return Map.of("observed", false);
        var profiles = new HashMap<SubjectId, ResidentProfile>(); cut.living().forEach(profile -> profiles.put(profile.id(), profile));
        var phases = new TreeMap<String, Integer>(); var diners = new HashSet<SubjectId>();
        long wants = 0, empty = 0, consumed = 0, consumers = 0, oldestMove = 0;
        for (var entry : household.people().entrySet()) {
            var profile = profiles.get(entry.getKey()); if (profile == null) continue;
            var person = entry.getValue();
            var nutrition = person.nutrition().accrueThrough(cut.tick(), cut.rules().residentLife(), profile.characteristics().effectiveMetabolismPermille(cut.tick()));
            if (nutrition.wantsFood(cut.rules().residentLife())) wants++;
            if (nutrition.satietyUnits() == 0) empty++;
            consumed += person.mealsConsumed();
            if (person.mealsConsumed() > 0) consumers++;
            var meal = person.meal().orElse(null); if (meal == null) continue;
            diners.add(entry.getKey()); phases.merge(meal.stage().name() + "/" + meal.activity().phase().name(), 1, Integer::sum);
            if (meal.stage() == SettlementActivityState.Stage.ACTIVE && meal.activity().phase() == ResidentMeal.Phase.MOVE)
                oldestMove = Math.max(oldestMove, cut.tick() - meal.phaseAt());
        }
        long promised = cut.stock().map(value -> SettlementMealReview.pendingStoragePortions(household, value.resources()).values().stream()
                .flatMap(lots -> lots.values().stream()).mapToLong(Integer::longValue).sum()).orElse(-1L);
        long toolsWithMeal = cut.equipment().stream().filter(value -> !value.retired() && value.item().custody() instanceof InventoryCustody.Actor actor
                && diners.contains(actor.actorId())).count();
        long suspended = cut.fields().map(value -> value.jobs().keySet().stream().filter(diners::contains).count()).orElse(0L)
                + cut.forest().map(value -> value.jobs().keySet().stream().filter(diners::contains).count()).orElse(0L)
                + cut.mining().map(value -> value.jobs().keySet().stream().filter(diners::contains).count()).orElse(0L);
        return row("observed", true, "wantsFood", wants, "zeroSatiety", empty, "mealsConsumed", consumed, "uniqueConsumers", consumers,
                "phases", phases, "oldestMoveTicks", oldestMove, "pendingStoragePortions", promised,
                "equipmentHeldDuringMeal", toolsWithMeal, "sourceJobsSuspendedForMeal", suspended);
    }
    private static Map<String, Object> job(SubjectId home, SubjectId actor, String kind, String phase) {
        return row("id", kind + "/" + actor, "town", home, "kind", kind, "item", "", "phase", phase, "actor", actor);
    }
    private static void stocks(ResourceStockState stock, List<ContainerRecord> stores, Map<Key, long[]> totals) {
        var ledger = stock.resources(); var measured = new HashSet<String>();
        var warehouse = stores.stream().filter(c -> ResourceStorageSelection.permitsWithdrawal(c, stock.owner().subject(), Set.of(ResourceStorageRole.WAREHOUSE)))
                .map(ContainerRecord::id).collect(java.util.stream.Collectors.toSet());
        for (var account : ledger.accounts().values()) for (var entry : account.lotQuantities().entrySet()) {
            var lot = ledger.lots().get(entry.getKey()); var key = new Key(lot.economicOwnerId(), lot.itemKind());
            var values = totals.computeIfAbsent(key, ignored -> new long[6]); values[0] += entry.getValue();
            boolean mobile = account.custody() instanceof ResourceCustody.Container container && stock.mobile().containsKey(container.containerId());
            values[mobile || account.custody() instanceof ResourceCustody.Actor || account.custody() instanceof ResourceCustody.Cargo ? 2 : account.custody() instanceof ResourceCustody.Container ? 1 : 3] += entry.getValue();
            if (account.custody() instanceof ResourceCustody.Container container && warehouse.contains(container.containerId())
                    && measured.add(account.id() + "/" + key)) values[5] += ledger.unclaimedQuantity(account.id(), key.home(), key.item());
        }
        for (var claim : ledger.claims().values()) totals.computeIfAbsent(new Key(claim.economicOwnerId(), claim.itemKind()), ignored -> new long[6])[4] += claim.quantity();
    }
}
