package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import java.util.*;

/** One mechanical combat owner. Role permission, item and body are external; retained requests are obligations, not peer authority. */
public record OwnedCombatState(CanonicalOwnerId owner, long revision, long lastAttempt, long atTick,
        CombatState mechanics, Optional<MeleeEquipmentUse.Prepared> pending, Optional<MeleeEquipmentUse.Closed> lastClosed) {
    public OwnedCombatState {
        Objects.requireNonNull(owner); Objects.requireNonNull(mechanics); Objects.requireNonNull(pending); Objects.requireNonNull(lastClosed);
        if (owner.kind() != CanonicalOwnerId.Kind.COMBAT || revision < 0 || lastAttempt < 0 || atTick < 0
                || mechanics.pending().size() != (pending.isPresent() ? 1 : 0)) throw new IllegalArgumentException("invalid local combat owner");
        pending.ifPresent(request -> {
            if (!request.operation().producer().equals(owner) || request.strike().attemptOrdinal() != lastAttempt
                    || !request.strike().equals(mechanics.pending().get(owner.subject())) || request.strike().preparedAt() > atTick)
                throw new IllegalArgumentException("combat intention lost its mechanical attempt or addressed item obligation");
        });
        lastClosed.ifPresent(value -> {
            if (!value.observed().request().operation().producer().equals(owner) || value.observed().request().strike().attemptOrdinal() > lastAttempt)
                throw new IllegalArgumentException("foreign or future combat terminal receipt");
        });
    }
    public static OwnedCombatState fresh(CanonicalOwnerId owner) {
        return new OwnedCombatState(owner, 0, 0, 0, CombatState.empty(), Optional.empty(), Optional.empty());
    }
    public OwnedCombatState prepared(MeleeEquipmentUse.Prepared request, long expectedRevision, MeleeRules rules) {
        var strike = request.strike();
        if (!request.operation().producer().equals(owner) || revision != expectedRevision || pending.isPresent()
                || lastAttempt == Long.MAX_VALUE || strike.attemptOrdinal() != lastAttempt + 1 || strike.preparedAt() < atTick
                || mechanics.recovering(owner.subject(), strike.preparedAt())
                || !mechanics.affords(owner.subject(), strike.preparedAt(), CombatMechanics.cost(strike.actorProfile(), rules.readiness().cost(strike.attack())), rules))
            throw new IllegalArgumentException("combat preparation is stale, competing, recovering or exhausted");
        var next = mechanics.prepared(strike).spent(owner.subject(), strike.preparedAt(),
                CombatMechanics.cost(strike.actorProfile(), rules.readiness().cost(strike.attack())), rules);
        return new OwnedCombatState(owner, Math.incrementExact(revision), strike.attemptOrdinal(), strike.preparedAt(), next, Optional.of(request), lastClosed);
    }
    public OwnedCombatState closed(MeleeEquipmentUse.Closed closed, long tick, MeleeRules rules) {
        if (lastClosed.equals(Optional.of(closed))) return this;
        var request = pending.orElseThrow(() -> new IllegalArgumentException("combat outcome lacks its retained item request"));
        if (!closed.observed().request().equals(request) || tick < atTick)
            throw new IllegalArgumentException("combat outcome changed its item, strike or canonical time");
        return new OwnedCombatState(owner, Math.incrementExact(revision), lastAttempt, tick,
                mechanics.completed(request.strike(), tick, rules, closed.observed().impact().orElseThrow()), Optional.empty(), Optional.of(closed));
    }
    /** A positive peer refusal before native admission ends only this request, with no invented physical receipt. */
    public OwnedCombatState refused(MeleeEquipmentUse.Prepared request, long tick, MeleeRules rules) {
        if (!pending.equals(Optional.of(request)) || tick < atTick) throw new IllegalArgumentException("foreign combat preparation refusal");
        return new OwnedCombatState(owner, Math.incrementExact(revision), lastAttempt, tick,
                mechanics.completed(request.strike(), tick, rules, MeleeOutcome.CANCELLED), Optional.empty(), lastClosed);
    }
}
