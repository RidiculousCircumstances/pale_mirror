package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder;
import io.farfrontier.palemirror.frontier.v3.model.rest.*;
import io.farfrontier.palemirror.frontier.v3.model.seating.*;
import io.farfrontier.palemirror.frontier.v3.model.security.GuardShift;
import java.util.*;

/** One household decision about one person's sleep, near a player and far from any. No routes or Minecraft calls. */
public final class SettlementSleepReview {
    /** @param bed the person's own bed, when it stands and may be tried
     *  @param bedRefused the bed cannot be reached or used now, so this sleep happens on the floor
     *  @param called food waits, danger is near or something else must come before sleep */
    public record Input(long expectedRevision, SettlementActivityState.Person expectedPerson, ResidentBehaviourReview.Person person,
            Optional<SeatPlace> bed, boolean bedRefused, Optional<ResidentSeatProgress> seat, boolean called, Optional<GuardShift> shift, long tick) {
        public Input {
            Objects.requireNonNull(expectedPerson); Objects.requireNonNull(person); Objects.requireNonNull(bed); Objects.requireNonNull(seat); Objects.requireNonNull(shift);
            if (tick < 0) throw new IllegalArgumentException("sleep is reviewed in canonical time");
        }
    }
    /** Work that lasts for days keeps its worker's place and continues after the night. An errand is finished first. */
    private static final Set<ActorActivityKind> CONTINUES_AFTER_SLEEP = Set.of(ActorActivityKind.FORESTRY, ActorActivityKind.EXTRACTION, ActorActivityKind.FIELD_HARVEST, ActorActivityKind.GUARD);
    private SettlementSleepReview() { }

    public static Optional<SettlementActivityState.Changed> review(SettlementActivityState state, Input input, FrontierRuleset.ResidentLife life, Set<SeatPlace> beds) {
        var authority = input.person().authority(); var actor = authority.owner().subject(); var before = state.people().get(actor); long tick = input.tick();
        if (life.rest().isEmpty() || before == null || before.fatigue().isEmpty() || input.expectedRevision() > state.revision() || !before.equals(input.expectedPerson())
                || !authority.owner().world().equals(state.owner().world()) || before.meal().isPresent() || before.production().isPresent()
                || tick < before.fatigue().orElseThrow().evaluatedTick()) return Optional.empty();
        var rules = life.rest().orElseThrow(); var hours = RestTimetable.of(actor, input.shift(), life.dayTicks(), rules);
        var sleep = before.sleep().orElse(null); var fatigue = before.fatigue().orElseThrow();
        var here = input.person().body().body().location().supportingSurface();
        if (sleep == null) {
            if (!input.person().alive() || input.called() || !hours.sleepy(fatigue, rules, tick) || input.person().body().travel().isPresent()
                    || state.stock().filter(use -> use.resident().equals(actor)).isPresent()) return Optional.empty();
            var bed = input.bedRefused() ? Optional.<SeatPlace>empty() : input.bed().filter(beds::contains).filter(place -> free(state, place));
            return admission(state, authority).map(request -> next(state, actor, before, Optional.of(HouseholdSleep.admitting(request, bed, here, tick)), tick, rules));
        }
        if (!input.person().alive()) return ended(state, actor, before, tick, rules);
        var grant = new ResidentAuthorityState.Grant(sleep.admission(), sleep.admission().successor());
        boolean owned = authority.current().equals(Optional.of(grant));
        if (sleep.stage() == SettlementActivityState.Stage.ADMITTING) {
            if (owned) return Optional.of(next(state, actor, before, Optional.of(authority.pending().isPresent() ? sleep.rising(tick) : sleep.active(tick)), tick, rules));
            boolean refused = authority.acceptedSequences().getOrDefault(state.owner(), 0L) > sleep.admission().operation().sequence() && authority.pending().isEmpty();
            return refused ? ended(state, actor, before, tick, rules) : Optional.empty();
        }
        // Another owner took the person over, or the release was accepted. Nothing of this sleep remains theirs.
        if (!owned || sleep.release().filter(authority::released).isPresent()) return ended(state, actor, before, tick, rules);
        if (sleep.stage() == SettlementActivityState.Stage.RELEASING) return Optional.empty();
        var progress = input.seat().filter(value -> !value.expected().equals(value.next())).orElse(null);
        if (progress != null && sleep.bed().isPresent() && progress.accepted(authority, input.person().body(), input.person().vacancy(), grant,
                sleep.bed().orElseThrow(), bedAction(sleep, authority, input.person().vacancy().isPresent()), tick)) {
            var next = sleep.lying(progress.next(), tick);
            boolean refused = progress.expected().pendingAction().equals(Optional.of(SeatUse.Action.ENTER)) && next.bedSettled();
            if (refused && next.stage() == SettlementActivityState.Stage.ACTIVE) next = next.onFloor(here, tick);
            return Optional.of(next(state, actor, before, Optional.of(next), tick, rules));
        }
        if (sleep.stage() == SettlementActivityState.Stage.CLEARING) {
            if (!sleep.bedSettled() || input.person().body().travel().isPresent() || authority.pending().isPresent()) return Optional.empty();
            var release = new ResidentAuthorityChange.Release(authority.owner(), new OwnerOperationId(state.owner(), OwnerOperationId.Kind.ACTIVITY_RELEASE,
                    Math.incrementExact(authority.acceptedSequences().getOrDefault(state.owner(), 0L))), authority.generation(), grant.execution());
            return Optional.of(next(state, actor, before, Optional.of(sleep.releasing(release, tick)), tick, rules));
        }
        if (authority.pending().isPresent() || input.called() || sleep.asleep() && hours.wakes(fatigue, rules, tick))
            return Optional.of(next(state, actor, before, Optional.of(sleep.rising(tick)), tick, rules));
        if (sleep.bed().isPresent() && sleep.bedSettled() && input.bedRefused() && input.person().body().travel().isEmpty())
            return Optional.of(next(state, actor, before, Optional.of(sleep.onFloor(here, tick)), tick, rules));
        // Far from players nobody is there to be seen lying down: reaching the bedside is enough. The floor needs no pose at all.
        if (!sleep.asleep() && arrived(input, sleep) && (sleep.bed().isEmpty() || input.person().vacancy().isPresent()))
            return Optional.of(next(state, actor, before, Optional.of(sleep.fellAsleep(tick)), tick, rules));
        return Optional.empty();
    }
    /** What the body should do about the bed right now. A body that left the loaded world has left the bed too, still asleep. */
    public static Optional<SeatUse.Action> bedAction(HouseholdSleep sleep, ResidentAuthorityState authority, boolean vacant) {
        if (sleep.bed().isEmpty()) return Optional.empty();
        if (!sleep.bedSettled() && (sleep.stage() == SettlementActivityState.Stage.CLEARING || authority.pending().isPresent() || vacant)) return Optional.of(SeatUse.Action.EXIT);
        return sleep.stage() == SettlementActivityState.Stage.ACTIVE && !vacant && authority.permitsActuation(sleep.admission().successor())
                ? Optional.of(SeatUse.Action.ENTER) : Optional.empty();
    }
    /** The walk to the bedside, or nothing once there or when sleeping on the spot. */
    public static Optional<MovementOrder> movement(HouseholdSleep sleep) {
        return sleep.stage() != SettlementActivityState.Stage.ACTIVE || sleep.bed().isEmpty() || !sleep.bedSettled() ? Optional.empty()
                : Optional.of(new MovementOrder(sleep.admission().successor().activityOwnerId(), sleep.admission().target().subject(), 1, sleep.routeRevision(),
                        List.of(sleep.place()), TraversalCapability.PEDESTRIAN, MovementOrder.ArrivalPolicy.EXACT_STATION));
    }
    /** When this person must be looked at again even if nobody disturbs them. */
    public static OptionalLong nextReview(SubjectId actor, SettlementActivityState.Person person, Optional<GuardShift> shift, FrontierRuleset.ResidentLife life, long tick) {
        return life.rest().isEmpty() || person.fatigue().isEmpty() || tick < person.fatigue().orElseThrow().evaluatedTick() ? OptionalLong.empty()
                : OptionalLong.of(RestTimetable.of(actor, shift, life.dayTicks(), life.rest().orElseThrow()).nextChange(person.fatigue().orElseThrow(), life.rest().orElseThrow(), tick));
    }
    private static boolean arrived(Input input, HouseholdSleep sleep) {
        var person = input.person();
        return person.authority().permitsActuation(sleep.admission().successor()) && person.body().travel().isEmpty()
                && (sleep.bed().isEmpty() || person.body().body().location().supportingSurface().equals(sleep.place()));
    }
    private static boolean free(SettlementActivityState state, SeatPlace place) {
        return state.people().values().stream().flatMap(person -> person.sleep().stream()).flatMap(sleep -> sleep.bed().stream()).noneMatch(use -> use.place().id().equals(place.id()));
    }
    /** Sleep replaces idleness and leisure and pauses long work at its next safe step. Other work ends by itself, because its worker is no longer fit for it. */
    private static Optional<ResidentAuthorityChange.Acquire> admission(SettlementActivityState state, ResidentAuthorityState authority) {
        if (authority.pending().isPresent() || !authority.continuations().isEmpty()
                || !authority.permittedActivities().getOrDefault(state.owner(), Set.of()).contains(ActorActivityKind.REST)) return Optional.empty();
        var current = authority.current().map(ResidentAuthorityState.Grant::execution);
        boolean paused = current.filter(value -> CONTINUES_AFTER_SLEEP.contains(value.activityKind())).isPresent();
        if (!paused && current.filter(value -> value.activityKind() != ActorActivityKind.PRESENCE && value.activityKind() != ActorActivityKind.LEISURE).isPresent()) return Optional.empty();
        return Optional.of(new ResidentAuthorityChange.Acquire(authority.owner(), new OwnerOperationId(state.owner(), OwnerOperationId.Kind.ACTIVITY_ACQUIRE,
                Math.incrementExact(authority.acceptedSequences().getOrDefault(state.owner(), 0L))), authority.generation(), current,
                new ResidentAuthorityChange.Activity(ActorActivityKind.REST, authority.owner().subject(), ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.REST).interruption()),
                current.isEmpty() ? ResidentAuthorityChange.Admission.VACANT
                        : paused ? ResidentAuthorityChange.Admission.SUSPEND : ResidentAuthorityChange.Admission.REPLACE, Optional.empty()));
    }
    private static Optional<SettlementActivityState.Changed> ended(SettlementActivityState state, SubjectId actor, SettlementActivityState.Person before, long tick, RestRules rules) {
        return Optional.of(next(state, actor, before, Optional.empty(), tick, rules));
    }
    private static SettlementActivityState.Changed next(SettlementActivityState state, SubjectId actor, SettlementActivityState.Person before,
            Optional<HouseholdSleep> sleep, long tick, RestRules rules) {
        return new SettlementActivityState.Changed(state.revision(), actor, before.withSleep(sleep, tick, rules), state.stock());
    }
}
