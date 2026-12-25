package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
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
    private final Runnable changed;
    private ResidentAuthorityRules policy;
    private boolean inspecting;
    private int peak;
    private long firstNeed = Long.MAX_VALUE;

    SettlementMeals(SettlementOpening opening, SettlementAdmission owners, TurnQueue queue, List<TurnQueue.Wake> turns, Runnable changed) {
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
        for (var id : opening.authorities.keySet()) schedule(id);
    }

    private long now() { return queue.dispatch().tick(); }

    private void schedule(SubjectId id) {
        var due = population.next(id);
        var prior = thresholds.put(id, due);
        if (Objects.equals(prior, due) || due == Long.MAX_VALUE) return;
        queue.post(due, TurnQueue.Lane.INPUT, "resident/nutrition/" + id.value(), () -> {
            turns.add(queue.dispatch());
            if (!thresholds.remove(id, due)) return;
            if (active.containsKey(id)) {
                advance(active.get(id));
                return;
            }
            queue.post(now(), TurnQueue.Lane.PUBLISH, "settlement/metabolism/" + id.value(), () -> {
                turns.add(queue.dispatch());
                if (population.next(id) != now()) {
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

    private void request() {
        if (inspecting || population.frontier().isEmpty() || population.view().stock().isPresent()) return;
        inspecting = true;
        queue.post(now(), TurnQueue.Lane.REVIEW, "settlement/meal-offers", () -> {
            turns.add(queue.dispatch());
            inspecting = false;
            if (population.view().stock().isPresent()) return;
            if (policy == null) policy = new ResidentAuthorityRules(1);
            var geography = KnownPedestrianRouteKnowledge.forPublicJourney(opening.state.geography(), opening.state.home, List.of());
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

    private void advance(MealVisit visit) {
        var id = visit.residentId();
        if (active.get(id) != visit) return;
        var geometry = KnownPedestrianRouteKnowledge.forPublicJourney(opening.state.geography(), opening.state.home, List.of());
        visit.observe(geometry);
        var prior = owners.stock().revision();
        var observation = visit.step(now());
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
        schedule(id);
        if (observation.closed()) {
            active.remove(id);
            request();
            return;
        }
        queue.post(observation.wake(), TurnQueue.Lane.RESUME, "meal/" + id.value(), () -> {
            turns.add(queue.dispatch());
            advance(visit);
        });
    }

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
