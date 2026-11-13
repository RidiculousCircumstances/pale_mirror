package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import java.util.*;

/** One mechanical combat owner. Role permission, item and body are external; retained requests are obligations, not peer authority. */
public record OwnedCombatState(CanonicalOwnerId owner, long revision, long lastAttempt, long atTick,
        CombatState mechanics, Optional<MeleeEquipmentUse.Prepared> pending, Optional<MeleeEquipmentUse.Closed> lastClosed, Optional<CombatEngagement.Key> coordination, OwnedRangedCombat.State ranged) {
    public OwnedCombatState(CanonicalOwnerId owner, long revision, long lastAttempt, long atTick, CombatState mechanics,
            Optional<MeleeEquipmentUse.Prepared> pending, Optional<MeleeEquipmentUse.Closed> lastClosed) {
        this(owner, revision, lastAttempt, atTick, mechanics, pending, lastClosed, Optional.empty(), OwnedRangedCombat.State.empty());
    }
    public OwnedCombatState {
        Objects.requireNonNull(ranged); Objects.requireNonNull(owner); Objects.requireNonNull(mechanics); Objects.requireNonNull(pending); Objects.requireNonNull(lastClosed); Objects.requireNonNull(coordination);
        if (owner.kind() != CanonicalOwnerId.Kind.COMBAT || revision < 0 || lastAttempt < 0 || atTick < 0
                || mechanics.pending().size() != (pending.isPresent() ? 1 : 0)) throw new IllegalArgumentException("invalid local combat owner");
        if (mechanics.ranged().pending().size() != (ranged.pending().isPresent() ? 1 : 0)
                || pending.isPresent() && ranged.pending().isPresent()) throw new IllegalArgumentException("competing local combat effects");
        ranged.pending().ifPresent(value -> {
            var request = value.request();
            if (!request.operation().producer().equals(owner) || request.shot().attemptOrdinal() != lastAttempt
                    || !request.shot().equals(mechanics.ranged().pending().get(owner.subject())) || request.shot().preparedAt() > atTick
                    || value.observed().filter(result -> result.atTick() > atTick).isPresent()
                    || ranged.lastClosed().filter(result -> result.observed().request().shot().attemptOrdinal() >= request.shot().attemptOrdinal()).isPresent())
                throw new IllegalArgumentException("ranged intention lost its mechanical attempt");
        });
        ranged.lastClosed().ifPresent(value -> {
            if (!value.observed().request().operation().producer().equals(owner)
                    || value.observed().request().shot().attemptOrdinal() > lastAttempt || value.observed().atTick() > atTick)
                throw new IllegalArgumentException("foreign or future ranged terminal receipt");
        });
        pending.ifPresent(request -> {
            if (!request.operation().producer().equals(owner) || request.strike().attemptOrdinal() != lastAttempt
                    || !request.strike().equals(mechanics.pending().get(owner.subject())) || request.strike().preparedAt() > atTick)
                throw new IllegalArgumentException("combat intention lost its mechanical attempt or addressed item obligation");
        });
        if (coordination.isPresent() && (pending.isEmpty() || !coordination.orElseThrow().target().equals(pending.orElseThrow().strike().target())))
            throw new IllegalArgumentException("coordination wait lost its exact pending target");
        lastClosed.ifPresent(value -> {
            if (!value.observed().request().operation().producer().equals(owner) || value.observed().request().strike().attemptOrdinal() > lastAttempt)
                throw new IllegalArgumentException("foreign or future combat terminal receipt");
        });
    }
    public static OwnedCombatState fresh(CanonicalOwnerId owner) {
        return new OwnedCombatState(owner, 0, 0, 0, CombatState.empty(), Optional.empty(), Optional.empty());
    }
    public boolean busy() { return pending.isPresent() || ranged.pending().isPresent(); }
    public OwnedCombatState prepared(MeleeEquipmentUse.Prepared request, long expectedRevision, MeleeRules rules) {
        var strike = request.strike();
        if (!request.operation().producer().equals(owner) || revision != expectedRevision || busy()
                || lastAttempt == Long.MAX_VALUE || strike.attemptOrdinal() != lastAttempt + 1 || strike.preparedAt() < atTick
                || mechanics.recovering(owner.subject(), strike.preparedAt())
                || strike.preparedAt() < mechanics.ranged().nextAttack().getOrDefault(owner.subject(), 0L)
                || !mechanics.affords(owner.subject(), strike.preparedAt(), CombatMechanics.cost(strike.actorProfile(), rules.readiness().cost(strike.attack())), rules))
            throw new IllegalArgumentException("combat preparation is stale, competing, recovering or exhausted");
        var next = mechanics.prepared(strike).spent(owner.subject(), strike.preparedAt(),
                CombatMechanics.cost(strike.actorProfile(), rules.readiness().cost(strike.attack())), rules);
        return new OwnedCombatState(owner, Math.incrementExact(revision), strike.attemptOrdinal(), strike.preparedAt(), next, Optional.of(request), lastClosed, Optional.empty(), ranged);
    }
    public OwnedCombatState coordinationRequested(MeleeEquipmentUse.Prepared request, long expectedRevision, CombatEngagement.Key key, MeleeRules rules) {
        var next = prepared(request, expectedRevision, rules);
        return new OwnedCombatState(next.owner(), next.revision(), next.lastAttempt(), next.atTick(), next.mechanics(), next.pending(), next.lastClosed(), Optional.of(key), next.ranged());
    }
    public OwnedCombatState coordinated(MeleeEquipmentUse.Prepared request) {
        if (coordination.isEmpty() || !pending.equals(Optional.of(request))) throw new IllegalArgumentException("foreign or settled coordination reply");
        return new OwnedCombatState(owner, Math.incrementExact(revision), lastAttempt, atTick, mechanics, pending, lastClosed, Optional.empty(), ranged);
    }
    public OwnedCombatState closed(MeleeEquipmentUse.Closed closed, long tick, MeleeRules rules) {
        if (lastClosed.equals(Optional.of(closed))) return this;
        if (coordination.isPresent()) throw new IllegalArgumentException("native result precedes coordination admission");
        var request = pending.orElseThrow(() -> new IllegalArgumentException("combat outcome lacks its retained item request"));
        if (!closed.observed().request().equals(request) || tick < atTick)
            throw new IllegalArgumentException("combat outcome changed its item, strike or canonical time");
        return new OwnedCombatState(owner, Math.incrementExact(revision), lastAttempt, tick,
                mechanics.completed(request.strike(), tick, rules, closed.observed().impact().orElseThrow()), Optional.empty(), Optional.of(closed), Optional.empty(), ranged);
    }
    /** A positive peer refusal before native admission ends only this request, with no invented physical receipt. */
    public OwnedCombatState refused(MeleeEquipmentUse.Prepared request, long tick, MeleeRules rules) {
        if (!pending.equals(Optional.of(request)) || tick < atTick) throw new IllegalArgumentException("foreign combat preparation refusal");
        return new OwnedCombatState(owner, Math.incrementExact(revision), lastAttempt, tick,
                mechanics.completed(request.strike(), tick, rules, MeleeOutcome.CANCELLED), Optional.empty(), lastClosed, Optional.empty(), ranged);
    }
}
