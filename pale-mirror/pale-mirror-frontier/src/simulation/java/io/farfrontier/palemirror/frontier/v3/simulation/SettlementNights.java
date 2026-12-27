package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.seating.*;
import java.util.*;

/** Calls the household's decision about sleep and free time when a person tires, becomes free or has rested enough. It decides nothing itself. */
final class SettlementNights {
    private static final long RETRY_TICKS = 100;
    private final TurnQueue queue;
    private final SettlementOpening opening;
    private final SettlementAdmission owners;
    private final List<TurnQueue.Wake> turns;
    private final Set<SeatPlace> places;
    private final Map<SubjectId, Long> vacantSince = new TreeMap<>();
    private final Map<SubjectId, SeatPlace> own;
    private final Map<SubjectId, Night> active = new TreeMap<>();
    /** Tired people still held by work or a meal. */
    private final Set<SubjectId> waiting = new TreeSet<>();
    private final Map<SubjectId, Long> due = new TreeMap<>();
    private final List<Map<String, Object>> audit = new ArrayList<>();
    /** The food that waited may be eaten now. */
    private final TurnQueue.Delivery awake;

    SettlementNights(TurnQueue queue, SettlementOpening opening, SettlementAdmission owners, List<TurnQueue.Wake> turns, TurnQueue.Delivery awake) {
        this.queue = queue; this.opening = opening; this.owners = owners; this.turns = turns; this.awake = awake;
        var beds = rules().rest().isEmpty() ? List.<SeatPlace>of() : BedPlaces.of(opening.state.world, opening.state.home);
        places = LeisurePlaces.resting(opening.state.world, opening.state.home); own = BedPlaces.assigned(beds, opening.authorities.keySet());
    }
    List<Map<String, Object>> audit() { return audit; }
    private FrontierRuleset.ResidentLife rules() { return opening.state.world.ruleset().residentLife(); }
    private long now() { return queue.dispatch().tick(); }

    void activate() { if (rules().rest().isPresent()) opening.authorities.keySet().forEach(id -> post(id, 0)); }

    /** Work or a meal has just let this person go. */
    void vacated(SubjectId id) { vacantSince.put(id, now()); if (waiting.remove(id)) post(id, now()); }

    /** Long work asks this at a settled step. True when its worker goes to bed; the delivery runs once they are up. */
    boolean interrupts(SubjectId id, TurnQueue.Delivery resume) {
        if (rules().rest().isEmpty() || active.containsKey(id)
                || !SettlementRestReview.tired(id, opening.population.view().people().get(id), Optional.empty(), rules(), now())
                    && !SettlementRestReview.wantsLeisure(id, opening.population.view().people().get(id), Optional.empty(), rules(), false, now())) return false;
        var night = new Night(id);
        if (!night.review()) return false;
        waiting.remove(id); active.put(id, night); paused.put(id, resume); night.advance();
        return true;
    }
    private final Map<SubjectId, TurnQueue.Delivery> paused = new TreeMap<>();
    private void post(SubjectId id, long at) {
        if (Objects.equals(due.put(id, at), at)) return;
        queue.post(at, TurnQueue.Lane.REVIEW, "resident/rest/" + id.value(), () -> {
            if (!due.remove(id, at)) return;
            turns.add(queue.dispatch());
            consider(id);
        });
    }
    private void consider(SubjectId id) {
        var night = active.get(id);
        if (night != null) { night.advance(); return; }
        var household = opening.population.view(); var person = household.people().get(id); var authority = opening.authorities.get(id);
        if (!authority.alive()) return;
        boolean needed = OrdinaryWorkReadiness.needsRest(opening.state.world.ruleset(), household, authority.profile().orElseThrow(), now());
        boolean welcome = SettlementRestReview.wantsLeisure(id, person, Optional.empty(), rules(), true, now());
        var next = SettlementRestReview.nextReview(id, person, Optional.empty(), rules(), now());
        if (!needed && !welcome) { next.ifPresent(at -> post(id, Math.max(at, now() + 1))); return; }
        if (authority.current().isPresent() || authority.pending().isPresent() || !authority.continuations().isEmpty()
                || person.meal().isPresent() || person.production().isPresent()) {
            waiting.add(id);
            if (!needed) { next.ifPresent(at -> post(id, Math.max(at, now() + 1))); return; }
            var resting = opening.resting.remove(id);
            if (resting != null) queue.post(now(), TurnQueue.Lane.REVIEW, "resident/tired/" + id.value(), resting);
            return;
        }
        // Somebody free takes time off sooner, but only after a while without work.
        long idle = vacantSince.getOrDefault(id, 0L) + rules().rest().orElseThrow().leisure().idleTicks();
        if (!needed && now() < idle) { post(id, idle); return; }
        var rest = new Night(id);
        if (rest.review()) { active.put(id, rest); rest.wake("rest/admission"); }
        else post(id, now() + RETRY_TICKS);
    }

    private final class Night extends SettlementWork {
        private boolean posted, unreachable;
        Night(SubjectId id) { super(SettlementNights.this.queue, SettlementNights.this.opening, SettlementNights.this.owners, SettlementNights.this.turns, SettlementNights.this.audit); actor = id; }
        private Optional<HouseholdRest> sleep() { return opening.population.view().people().get(actor).rest(); }
        @Override String scope() { return "rest/" + actor.value(); }
        @Override CanonicalOwnerId controller() { return opening.population.view().owner(); }
        @Override Optional<MovementOrder> movementOrder() { return sleep().flatMap(SettlementRestReview::movement); }
        @Override Optional<SurfaceAnchor> goal() { return movementOrder().map(order -> order.legalStations().getFirst()); }
        @Override Optional<ShipmentEndpoint> toolSource() { return Optional.empty(); }
        @Override Optional<ResidentAuthorityState.Grant> grant() {
            return person().current().filter(held -> sleep().filter(value -> value.admission().successor().equals(held.execution())).isPresent()
                    && person().permitsActuation(held.execution()));
        }
        @Override boolean openStock() { return false; }
        @Override List<KnownPedestrianRouteKnowledge.SettlementPassage> passages(FrontierWorldState geometry) {
            return sleep().flatMap(HouseholdRest::seat).map(use -> SeatContacts.passages(geometry, use.place())).map(List::copyOf).orElse(List.of());
        }
        @Override protected boolean refused(SurfaceAnchor station) { unreachable = true; wake(scope() + "/unreachable"); return true; }
        @Override void wake(String reason) {
            if (posted) return;
            posted = true;
            queue.post(now(), TurnQueue.Lane.RESUME, reason, () -> { posted = false; turns.add(queue.dispatch()); advance(); });
        }
        /** One call of the shared decision. */
        boolean review() {
            var state = opening.population.view(); var mine = state.people().get(actor); var rules = opening.state.world.ruleset();
            boolean called = mine.rest().isEmpty() && OrdinaryWorkReadiness.mealBeforeRest(rules, state, person().profile().orElseThrow(),
                    owners.stock().resources(), opening.state.storage, now());
            var vacancy = body().travel().isPresent() ? Optional.<ActorBodyTravel.Vacancy>empty() : Optional.of(vacancy());
            boolean idle = mine.rest().isEmpty() && person().current().isEmpty() && now() >= vacantSince.getOrDefault(actor, 0L) + rules().rest().orElseThrow().leisure().idleTicks();
            var leisure = mine.rest().isEmpty() && !called && !SettlementRestReview.tired(actor, mine, Optional.empty(), rules(), now())
                    && SettlementRestReview.wantsLeisure(actor, mine, Optional.empty(), rules(), idle, now())
                    ? Optional.of(LeisurePlaces.choose(opening.state.geography(), state, actor, body().body().location().supportingSurface(), Set.of(), now())) : Optional.<LeisurePlaces.Choice>empty();
            var event = SettlementRestReview.review(state, new SettlementRestReview.Input(state.revision(), mine,
                    new ResidentBehaviourReview.Person(person(), body(), Optional.empty(), vacancy), Optional.ofNullable(own.get(actor)), leisure, unreachable, Optional.empty(), called, idle, Optional.empty(), now()), rules(), places);
            if (event.isEmpty()) return false;
            var before = mine.rest(); opening.population.settle(event.orElseThrow()); var after = sleep();
            audit.add(Map.of("tick", now(), "actor", actor.value(), "event", after.map(value -> (value.sleeping() ? "" : "LEISURE_") + (value.asleep() ? "ASLEEP" : value.atLeisure() ? "SETTLED" : value.stage().name())).orElse("UP"),
                    "place", after.or(() -> before).flatMap(HouseholdRest::seat).map(use -> use.place().id().toString()).orElseGet(() -> after.or(() -> before).map(value -> value.place().toString()).orElse("")),
                    "rest", opening.population.view().people().get(actor).fatigue().orElseThrow().restUnits(),
                    "leisure", opening.population.view().people().get(actor).recreation().orElseThrow().units()));
            return true;
        }
        void advance() {
            if (body().travel().isPresent()) return;
            var sleep = sleep().orElseThrow();
            if (sleep.stage() == SettlementActivityState.Stage.ADMITTING && person().current().filter(held -> held.execution().equals(sleep.admission().successor())).isEmpty()
                    && admits(sleep.admission())) {
                approve(sleep.admission()); wake(scope() + "/granted"); return;
            }
            if (sleep.release().filter(value -> person().current().filter(held -> held.execution().equals(value.execution())).isPresent()).isPresent()) {
                approve(sleep.release().orElseThrow()); wake(scope() + "/released"); return;
            }
            if (review()) {
                if (sleep().isPresent()) { wake(scope() + "/reviewed"); return; }
                active.remove(actor); vacantSince.put(actor, now()); post(actor, now() + 1);
                var work = paused.remove(actor);
                if (work != null) queue.post(now(), TurnQueue.Lane.RESUME, scope() + "/up", work);
                opening.released.run(); awake.run();
                return;
            }
            if (goal().filter(place -> !place.equals(body().body().location().supportingSurface())).isPresent()) { travel(); return; }
            post(actor, Math.max(now() + 1, SettlementRestReview.nextReview(actor, opening.population.view().people().get(actor), Optional.empty(), rules(), now())
                    .orElseThrow(() -> new IllegalStateException("sleeper has no waking hour " + actor.value()))));
        }
    }
}
