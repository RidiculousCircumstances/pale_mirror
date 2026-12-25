package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;

/** Nutrition publications use the same settlement, bodies and resources as ordinary work. */
final class WorkshopHousehold {
    final FrontierBootstrap world;
    final SubjectId home;
    final List<ContainerRecord> stores;
    final FrontierRuleset rules;
    private final boolean physicalVisits;
    private final Map<SubjectId, ResidentAuthorityState> authorities;
    private final Map<SubjectId, ActorBodyOwnerState> bodies;
    private final OwnerMailbox<SettlementActivityState, SettlementActivityState.Changed> activity;
    final CustodyBook book;
    private long sequence;

    // One outstanding notification per resident. A publication for a different
    // resident must not reorder those who are still waiting for physical food.
    private final LinkedHashMap<SubjectId, Long> readiness = new LinkedHashMap<>();

    record Waiting(String resident, long since) { }

    List<Waiting> frontier() {
        return readiness.entrySet().stream().map(entry -> new Waiting(entry.getKey().value(), entry.getValue())).toList();
    }

    private void observe(SubjectId resident, long date) {
        var reading = view().people().get(resident);
        if (reading.meal().isPresent() || !reading.nutrition().wantsFood(rules.residentLife())) readiness.remove(resident);
        else readiness.putIfAbsent(resident, date);
    }

    SettlementMealReview.Offer readyVisit(long now, java.util.function.Function<SubjectId,
            Optional<SettlementMealReview.Offer>> propose) {
        return availableVisit(now, propose).orElseThrow(() -> new IllegalStateException(
                "no executable food signal among " + readiness.size() + " waiting residents"));
    }

    Optional<SettlementMealReview.Offer> availableVisit(long now, java.util.function.Function<SubjectId,
            Optional<SettlementMealReview.Offer>> propose) {
        for (var actor : List.copyOf(readiness.keySet())) {
            if (readiness.get(actor) > now) throw new IllegalStateException("meal signal arrived ahead of its owner");
            var request = propose.apply(actor);
            if (request.isPresent()) return request;
        }
        return Optional.empty();
    }

    WorkshopHousehold(WorkshopMap map, Map<SubjectId, ResidentAuthorityState> authorities,
            Map<SubjectId, ActorBodyOwnerState> bodies) {
        this(map.world, map.rules, map.home, map.stores, map.activity, authorities, bodies, new CustodyBook(map.stock), false);
    }

    WorkshopHousehold(FrontierBootstrap world, FrontierRuleset rules, SubjectId home, List<ContainerRecord> containers, SettlementActivityState initial,
            Map<SubjectId, ResidentAuthorityState> authorities, Map<SubjectId, ActorBodyOwnerState> bodies,
            CustodyBook book, boolean physicalVisits) {
        this.world = world;
        this.home = home;
        this.rules = rules;
        stores = List.copyOf(containers);
        this.physicalVisits = physicalVisits;
        this.book = book;
        this.authorities = authorities;
        this.bodies = bodies;
        activity = new OwnerMailbox<>(initial, SettlementActivityState::revision, (state, event) -> event.apply(state));
    }

    SettlementActivityState view() { return activity.view(); }
    ResidentAuthorityState authority(SubjectId member) { return authorities.get(member); }

    void settle(SettlementActivityState.Changed event) {
        var state = view();
        var receipt = activity.decide(new OwnerMailbox.Key(state.owner(), ++sequence), state.revision(),
                captured -> Optional.of(event));
        if (receipt.outcome() != OwnerMailbox.Outcome.APPLIED) throw new IllegalStateException("stale activity transition");
        activity.publish(receipt);
        activity.acknowledge(receipt);
        observe(event.resident(), event.person().nutrition().lastEvaluatedTick());
    }

    long next(SubjectId worker) {
        var nutrition = view().people().get(worker).nutrition();
        var human = authorities.get(worker).profile().orElseThrow();
        return nutrition.nextThresholdTick(rules.residentLife(),
                human.characteristics().effectiveMetabolismPermille(nutrition.lastEvaluatedTick()));
    }

    /** An admission or unpublished nutrition change can become visible
     * between the last census and a skip without posting a clock deadline. */
    boolean requiresTick() {
        if (activity.pending().isPresent()) return true;
        for (var resident : authorities.values()) {
            if (!resident.alive() || resident.current().isPresent() || resident.pending().isPresent()) return true;
        }
        return bodies.values().stream().anyMatch(body -> body.travel().isPresent());
    }

    long due() {
        return view().people().keySet().stream().mapToLong(this::next).min().orElseThrow();
    }

    record Boundary(long tick, String resident, long revision, ResidentNutrition nutrition, ResidentStarvation starvation,
            long meals, long nextThreshold) { }

    OwnerMailbox.Receipt<SettlementActivityState.Changed> propose(ResourceStockState stock, long now) {
        var snapshot = view();
        var worker = snapshot.people().keySet().stream().sorted().filter(id -> next(id) == now).findFirst().orElseThrow();
        return propose(stock, now, worker);
    }

    OwnerMailbox.Receipt<SettlementActivityState.Changed> propose(ResourceStockState stock, long now, SubjectId worker) {
        var snapshot = view();
        var body = bodies.get(worker);
        var person = snapshot.people().get(worker);
        var rules = this.rules.residentLife();
        var authority = authorities.get(worker);
        var contact = body.body().location().supportingSurface();
        var nutrition = person.nutrition().accrueThrough(now, rules,
                authority.profile().orElseThrow().characteristics().effectiveMetabolismPermille(now));
        var offer = physicalVisits ? Optional.<SettlementMealReview.Offer>empty()
                : SettlementMealReview.personal(snapshot.owner(), authority, stock, contact, nutrition, rules, now);
        if (!physicalVisits && offer.isEmpty() && nutrition.wantsFood(rules) && !ResidentMealOpportunity.foodStockAbsent(
                stock.resources(), home, worker, rules.foods(), stores))
            throw new UnsupportedOperationException("meal requires a warehouse visit");
        var input = new SettlementMealReview.Input(snapshot.revision(), person, authority, body, stock,
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), offer, Optional.empty(),
                false, now, Optional.empty(), Optional.empty());
        return activity.decide(new OwnerMailbox.Key(snapshot.owner(), ++sequence), snapshot.revision(),
                before -> SettlementMealReview.review(before, input, rules, Set.of()));
    }

    void publish(OwnerMailbox.Receipt<SettlementActivityState.Changed> receipt) { activity.publish(receipt); }

    Boundary confirm(OwnerMailbox.Receipt<SettlementActivityState.Changed> receipt, long now) {
        activity.acknowledge(receipt);
        var event = receipt.event().orElseThrow(() -> new IllegalStateException("missed settlement nutrition deadline"));
        var person = view().people().get(event.resident());
        if (!physicalVisits && person.meal().isPresent()) throw new UnsupportedOperationException("meal continuation requires physical execution");
        observe(event.resident(), now);
        return new Boundary(now, event.resident().value(), receipt.after(), person.nutrition(), person.starvation(),
                person.mealsConsumed(), next(event.resident()));
    }
}
