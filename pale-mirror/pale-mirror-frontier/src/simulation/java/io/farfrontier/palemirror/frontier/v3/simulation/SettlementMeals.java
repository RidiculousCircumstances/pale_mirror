package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.ResidentAuthorityRules;
import java.util.*;

/** Resident metabolism owns a calendar wake for each member. Visits may travel
 * independently. Only one owner command can hold the common activity receipt. */
final class SettlementMeals implements AutoCloseable {
    private final SettlementOpening opening;
    private final WorkshopHousehold population;
    private final SettlementAdmission owners;
    private final TurnQueue queue;
    private final List<TurnQueue.Wake> turns;
    private final Map<SubjectId, MealVisit> active = new TreeMap<>();
    private final Map<SubjectId, Long> thresholds = new TreeMap<>();
    private final List<Map<String, Object>> ledger = new ArrayList<>();
    private final TurnQueue.Delivery changed;
    private ResidentAuthorityRules policy;
    private boolean inspecting;
    private int peak;
    private long firstNeed = Long.MAX_VALUE;

    SettlementMeals(SettlementOpening opening, SettlementAdmission owners, TurnQueue queue, List<TurnQueue.Wake> turns, TurnQueue.Delivery changed) {
        this.opening = opening;
        this.population = opening.population;
        this.owners = owners;
        this.queue = queue;
        this.turns = turns;
        this.changed = changed;
    }

    @Override public void close() {
        if (policy != null) policy.close();
    }

    void activate() {
        for (var id : opening.authorities.keySet()) schedule(id, 0);
    }

    private long now() { return queue.dispatch().tick(); }

    /** A craft appointment owns the resident's household record until it closes. The threshold it held back is due again now. */
    void resume(SubjectId id) {
        if (!active.containsKey(id)) schedule(id);
    }

    private void schedule(SubjectId id) { schedule(id, now()); }
    /** An open visit integrates satiety and starvation exactly at its own next step, so it needs no second clock. */
    private void schedule(SubjectId id, long earliest) {
        if (active.containsKey(id)) return;
        var due = Math.max(population.next(id), earliest);
        var prior = thresholds.put(id, due);
        if (Objects.equals(prior, due) || due == Long.MAX_VALUE) return;
        queue.post(due, TurnQueue.Lane.INPUT, "resident/nutrition/" + id.value(), () -> {
            turns.add(queue.dispatch());
            if (!thresholds.remove(id, due)) return;
            if (active.containsKey(id)) return;
            if (population.view().people().get(id).production().isPresent()) {
                // Its own review reads hunger and parks attended work at the next boundary.
                ledger.add(Map.of("tick", now(), "actor", id.value(), "event", "NUTRITION_WITH_APPOINTMENT"));
                opening.released.run();
                return;
            }
            queue.post(now(), TurnQueue.Lane.PUBLISH, "settlement/metabolism/" + id.value(), () -> {
                turns.add(queue.dispatch());
                if (population.next(id) > now() || population.view().people().get(id).production().isPresent()) {
                    schedule(id);
                    return;
                }
                var before = population.view().people().get(id);
                var receipt = population.propose(owners.stock(), now(), id);
                population.publish(receipt);
                var result = population.confirm(receipt, now());
                ledger.add(Map.of("tick", now(), "actor", id.value(), "revision", result.revision(),
                        "start", before.nutrition().satietyUnits(), "stop", result.nutrition().satietyUnits(),
                        "event", "NUTRITION_PUBLICATION", "due", result.nextThreshold()));
                count();
                schedule(id);
                var resting = opening.resting.remove(id);
                if (resting != null) queue.post(now(), TurnQueue.Lane.REVIEW, "resident/hungry/" + id.value(), resting);
                request();
            });
        });
    }

    private void count() {
        int waiting = 0;
        for (var member : population.view().people().values()) {
            if (member.nutrition().wantsFood(population.rules.residentLife())) waiting++;
        }
        if (waiting > 0) firstNeed = Math.min(firstNeed, now());
        peak = Math.max(peak, waiting);
    }

    /** The same visit a free resident makes, but the current job stays with the resident and continues afterwards. */
    boolean interrupts(SubjectId id, TurnQueue.Delivery resume) {
        if (active.containsKey(id) || population.view().stock().isPresent() || !ready(id)) return false;
        var visit = MealVisit.interrupting(population, owners, opening.authorities, opening.bodies, policy, access(), now(), id);
        active.put(id, visit);
        paused.put(id, resume);
        advance(visit);
        return true;
    }
    private final Map<SubjectId, TurnQueue.Delivery> paused = new TreeMap<>();

    /** A hungry resident with an accessible portion may leave attended work at its next boundary. */
    boolean ready(SubjectId id) {
        var person = population.view().people().get(id);
        if (person.meal().isPresent()) return false;
        if (!person.nutrition().accrueThrough(now(), population.rules.residentLife(), opening.authorities.get(id).profile().orElseThrow()
                .characteristics().effectiveMetabolismPermille(now())).wantsFood(population.rules.residentLife())) return false;
        if (policy == null) policy = new ResidentAuthorityRules(1);
        return MealVisit.reachable(population, owners, opening.authorities, opening.bodies, policy, access(), now(), id);
    }

    /** Released residents and arriving food can both make a waiting visit executable. */
    void request() {
        admitWaiting();
        if (inspecting || population.frontier().isEmpty() || population.view().stock().isPresent()) return;
        inspecting = true;
        queue.post(now(), TurnQueue.Lane.REVIEW, "settlement/meal-offers", () -> {
            turns.add(queue.dispatch());
            inspecting = false;
            if (population.view().stock().isPresent()) return;
            if (policy == null) policy = new ResidentAuthorityRules(1);
            var geography = access();
            var next = MealVisit.ready(population, owners, opening.authorities, opening.bodies, policy, geography, now());
            if (next.isEmpty()) {
                ledger.add(Map.of("tick", now(), "event", "WAITING_FOR_FOOD_OR_ADMISSION", "queued", population.frontier().size()));
                return;
            }
            var visit = next.orElseThrow();
            if (active.putIfAbsent(visit.residentId(), visit) != null) throw new IllegalStateException("meal offer duplicated a visit");
            // The next resident may prepare only after this activity has published
            // its own exact account and portion.
            advance(visit);
            request();
        });
    }

    /** One geography publication. The visit keeps it to notice that the world changed under a walking resident. */
    private MealVisit.Access access() {
        var geography = opening.state.geography();
        if (seen == null || seen.geography() != geography) seen = new Reading(geography);
        return seen;
    }
    private Reading seen;
    /** The server offers a refused resident the same food again every few ticks. The answer depends only on
     * the accepted plan and its free food, so here the resident waits for either to change. */
    private final Map<SubjectId, Food> refused = new HashMap<>();
    private record Food(long plan, long free) {
        static Food of(SettlementAdmission owners) {
            var allocations = owners.stock().allocations();
            return new Food(allocations.sequence(), allocations.available(FoodCatalog.BREAD, Optional.empty()));
        }
    }
    private final class Reading implements MealVisit.Access {
        private final FrontierWorldState geography;
        private Reading(FrontierWorldState geography) { this.geography = geography; }
        FrontierWorldState geography() { return geography; }
        @Override public boolean barred(io.farfrontier.palemirror.frontier.v3.model.navigation.TimedKnownRoute route) {
            return io.farfrontier.palemirror.frontier.v3.model.navigation.ActorMovementProjection.firstKnownBarrier(geography, route) >= 0;
        }
        @Override public List<KnownPedestrianRouteKnowledge.SettlementPassage> passages() {
            return SupplySourceAccess.passages(geography, opening.state.home, owners.stock().resources(),
                    id -> Optional.ofNullable(opening.sources().get(id)).map(ResourceStockGenesis.Source::container));
        }
        @Override public KnownPedestrianRouteKnowledge knowledge(SubjectId resident,
                List<KnownPedestrianRouteKnowledge.SettlementPassage> passages) {
            return PedestrianLocalDeparture.forOwnedResident(geography, opening.authorities.get(resident).profile().orElseThrow(),
                    opening.facts(resident), passages);
        }
        @Override public List<SurfaceAnchor> contacts(ShipmentEndpoint source, io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile profile) {
            return source instanceof ShipmentEndpoint.ProductionPort station ? ProductionInteractionStations.potential(station.spec(), profile)
                    : StorageInteractionStations.potential(opening.port(source.containerId()).surface().position(), source.station());
        }
        @Override public boolean finishedOutput() { return true; }
        @Override public boolean reconsiders(SubjectId resident) { return !Food.of(owners).equals(refused.get(resident)); }
    }

    private void advance(MealVisit visit) {
        var id = visit.residentId();
        if (active.get(id) != visit) return;
        visit.observe(access());
        var prior = owners.stock().revision();
        var observation = visit.step(now());
        if (observation.event().equals(MealVisit.WITHDRAWAL_REFUSED)) refused.put(id, Food.of(owners));
        var entry = new TreeMap<String, Object>();
        entry.put("tick", now());
        entry.put("actor", id.value());
        entry.put("event", observation.event());
        entry.put("next", observation.wake());
        entry.put("phase", observation.stage());
        entry.put("stock", observation.stockRevision());
        entry.put("mealCount", observation.meals());
        entry.put("breadAtStore", observation.breadInStore());
        entry.put("breadCarried", observation.carriedBread());
        entry.put("satiety", observation.reading().satietyUnits());
        ledger.add(entry);
        if (prior != owners.stock().revision()) changed.run();
        count();
        if (observation.closed()) {
            active.remove(id);
            schedule(id);
            opening.vacated.accept(id);
            var work = paused.remove(id);
            if (work != null) queue.post(now(), TurnQueue.Lane.RESUME, "meal/closed/" + id.value(), work);
            request();
            admitWaiting();
            return;
        }
        if (observation.event().equals(MealVisit.STOCK_IN_USE)) waiting.add(id);
        else resume(visit, observation.wake());
        admitWaiting();
    }

    private void resume(MealVisit visit, long at) {
        queue.post(at, TurnQueue.Lane.RESUME, "meal/" + visit.residentId().value(), () -> {
            turns.add(queue.dispatch());
            advance(visit);
        });
    }

    /** The next visitor proceeds when the previous one has returned the household's stock access. */
    private void admitWaiting() {
        if (waiting.isEmpty() || population.view().stock().isPresent()) return;
        var next = waiting.removeFirst();
        if (active.containsKey(next)) resume(active.get(next), now());
        else admitWaiting();
    }
    private final ArrayDeque<SubjectId> waiting = new ArrayDeque<>();

    Map<String, Object> report() {
        var out = new TreeMap<String, Object>();
        out.put("members", population.view().people().size());
        out.put("peakWaiting", peak);
        out.put("firstHunger", firstNeed == Long.MAX_VALUE ? -1L : firstNeed);
        out.put("active", active.keySet().stream().map(SubjectId::value).toList());
        out.put("totals", population.view().people().values().stream().mapToLong(member -> member.mealsConsumed()).sum());
        out.put("served", population.view().people().values().stream().filter(member -> member.mealsConsumed() > 0).count());
        out.put("waiting", population.frontier());
        out.put("events", ledger);
        out.put("deadlines", thresholds.size());
        return out;
    }
}
