package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import java.util.*;

/** One retained shot in the existing combat owner; peer waits hold no native execution permission. */
public final class OwnedRangedCombat {
    private OwnedRangedCombat() { }
    public enum Phase { AMMUNITION, WEAPON, READY, WEAPON_REFUSED }
    public record Pending(RangedEquipmentUse.Prepared request, Phase phase, Optional<RangedEquipmentUse.Observed> observed, boolean nativeClosed) {
        public Pending {
            Objects.requireNonNull(request); Objects.requireNonNull(phase); Objects.requireNonNull(observed);
            if (nativeClosed && observed.filter(value -> value.ammunition().outcome() != ResourceStockChange.Outcome.AMBIGUOUS).isEmpty()
                    || observed.filter(value -> !value.request().equals(request) || phase != Phase.READY && phase != Phase.WEAPON_REFUSED
                    || phase == Phase.WEAPON_REFUSED && value.ammunition().outcome() != ResourceStockChange.Outcome.UNUSED).isPresent())
                throw new IllegalArgumentException("ranged result lacks its prepared participants or positive withdrawal");
        }
        public Pending advance(Phase next) {
            if (observed.isPresent() || !(phase == Phase.AMMUNITION && next == Phase.WEAPON
                    || phase == Phase.WEAPON && (next == Phase.READY || next == Phase.WEAPON_REFUSED)))
                throw new IllegalArgumentException("foreign or repeated ranged preparation acknowledgement");
            return new Pending(request, next, observed, false);
        }
        public Pending observe(RangedEquipmentUse.Observed value) {
            if (observed.isPresent()) {
                if (!new RangedEquipmentUse.Pending(request, observed).accepts(value))
                    throw new IllegalArgumentException("ranged result replaced its native receipt or resolved outcome");
            }
            return new Pending(request, phase, Optional.of(value), nativeClosed);
        }
    }
    public record Completion(RangedEquipmentUse.Observed observed, ResourceStockChange.Closed ammunition,
            Optional<RangedEquipmentUse.Closed> weapon) {
        public Completion {
            Objects.requireNonNull(observed); Objects.requireNonNull(ammunition); Objects.requireNonNull(weapon);
            if (!ammunition.observed().equals(observed.ammunition())
                    || weapon.isEmpty() && observed.ammunition().outcome() != ResourceStockChange.Outcome.UNUSED
                    || weapon.filter(value -> !value.observed().equals(observed)).isPresent())
                throw new IllegalArgumentException("ranged peers closed different native outcomes");
        }
    }
    public record State(Optional<Pending> pending, Optional<Completion> lastClosed) {
        public State { Objects.requireNonNull(pending); Objects.requireNonNull(lastClosed); }
        public static State empty() { return new State(Optional.empty(), Optional.empty()); }
    }
    public static OwnedCombatState prepare(OwnedCombatState state, RangedEquipmentUse.Prepared request, long expectedRevision, RangedStance sight) {
        var shot = request.shot();
        if (state.busy() || state.revision() != expectedRevision || !request.operation().producer().equals(state.owner())
                || state.lastAttempt() == Long.MAX_VALUE || shot.attemptOrdinal() != state.lastAttempt() + 1 || shot.preparedAt() < state.atTick()
                || state.mechanics().recovering(state.owner().subject(), shot.preparedAt())
                || state.mechanics().maneuverOpen(state.owner().subject())
                || shot.preparedAt() < state.mechanics().ranged().nextAttack().getOrDefault(shot.owner(), 0L)
                || !sight.observer().equals(shot.attacker()) || !sight.target().equals(shot.target()) || sight.atTick() != shot.preparedAt())
            throw new IllegalArgumentException("ranged preparation is stale, competing or recovering");
        return next(state, shot.attemptOrdinal(), shot.preparedAt(), state.mechanics().withRanged(state.mechanics().ranged().observed(sight).prepared(shot)),
                new State(Optional.of(new Pending(request, Phase.AMMUNITION, Optional.empty(), false)), state.ranged().lastClosed()));
    }
    public static OwnedCombatState phase(OwnedCombatState state, RangedEquipmentUse.Prepared request, Phase phase) {
        var pending = current(state, request);
        if (pending.phase() == phase) return state;
        return next(state, state.lastAttempt(), state.atTick(), state.mechanics(), new State(Optional.of(pending.advance(phase)), state.ranged().lastClosed()));
    }
    public static OwnedCombatState observe(OwnedCombatState state, RangedEquipmentUse.Observed observed) {
        if (state.ranged().lastClosed().filter(value -> value.observed().equals(observed)).isPresent()) return state;
        var pending = current(state, observed.request());
        if (pending.observed().equals(Optional.of(observed))) return state;
        if (observed.atTick() < state.atTick()) throw new IllegalArgumentException("ranged result moved canonical time backwards");
        return next(state, state.lastAttempt(), observed.atTick(), state.mechanics(),
                new State(Optional.of(pending.observe(observed)), state.ranged().lastClosed()));
    }
    public static OwnedCombatState closed(OwnedCombatState state, Completion completion, RangedRules rules) {
        if (state.ranged().lastClosed().equals(Optional.of(completion))) return state;
        var pending = current(state, completion.observed().request());
        if (!pending.nativeClosed() || !pending.observed().equals(Optional.of(completion.observed()))
                || (pending.phase() == Phase.WEAPON_REFUSED) != completion.weapon().isEmpty())
            throw new IllegalArgumentException("ranged completion precedes both admitted participants' exact closures");
        boolean emitted = completion.observed().ammunition().outcome() == ResourceStockChange.Outcome.APPLIED;
        var mechanics = state.mechanics().withRanged(state.mechanics().ranged().completed(pending.request().shot(), state.atTick(), rules, emitted));
        return next(state, state.lastAttempt(), state.atTick(), mechanics, new State(Optional.empty(), Optional.of(completion)));
    }
    public static OwnedCombatState nativeClosed(OwnedCombatState state, RangedEquipmentUse.Observed observed) {
        if (state.ranged().lastClosed().filter(value -> value.observed().equals(observed)).isPresent()) return state;
        var pending = current(state, observed.request());
        if (!pending.observed().equals(Optional.of(observed)) || observed.ammunition().outcome() == ResourceStockChange.Outcome.AMBIGUOUS)
            throw new IllegalArgumentException("native closure lacks its exact durable resolved combat outcome");
        if (pending.nativeClosed()) return state;
        return next(state, state.lastAttempt(), state.atTick(), state.mechanics(),
                new State(Optional.of(new Pending(pending.request(), pending.phase(), pending.observed(), true)), state.ranged().lastClosed()));
    }
    public static OwnedCombatState refused(OwnedCombatState state, RangedEquipmentUse.Prepared request, RangedRules rules) {
        var pending = current(state, request);
        if (pending.phase() != Phase.AMMUNITION || pending.observed().isPresent())
            throw new IllegalArgumentException("accepted ranged participants require native withdrawal and closure");
        return next(state, state.lastAttempt(), state.atTick(), state.mechanics().withRanged(state.mechanics().ranged().completed(request.shot(), state.atTick(), rules, false)),
                new State(Optional.empty(), state.ranged().lastClosed()));
    }
    private static Pending current(OwnedCombatState state, RangedEquipmentUse.Prepared request) {
        return state.ranged().pending().filter(value -> value.request().equals(request))
                .orElseThrow(() -> new IllegalArgumentException("foreign or settled ranged intention"));
    }
    private static OwnedCombatState next(OwnedCombatState state, long attempt, long tick, CombatState mechanics, State ranged) {
        return new OwnedCombatState(state.owner(), Math.incrementExact(state.revision()), attempt, tick, mechanics,
                state.pending(), state.lastClosed(), state.coordination(), ranged);
    }
}
