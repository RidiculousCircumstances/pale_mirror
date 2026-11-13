package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import java.util.*;

/** Sole local owner of cooperative roles, waves and outstanding attack commitments.
 * Body, role, mechanical intent and item title remain with their addressed owners. */
public record OwnedEncounterState(CanonicalOwnerId owner, long revision, long atTick,
        Map<CombatEngagement.Key, CombatEngagement> plans, Map<SubjectId, MeleeEquipmentUse.Prepared> committed) {
    public OwnedEncounterState {
        Objects.requireNonNull(owner); plans = Map.copyOf(plans); committed = Map.copyOf(committed);
        if (owner.kind() != CanonicalOwnerId.Kind.COMBAT_COORDINATION || revision < 0 || atTick < 0
                || plans.size() > 16 || committed.size() > CombatEngagement.MAX_PARTICIPANTS)
            throw new IllegalArgumentException("invalid bounded encounter owner");
        var members = new HashSet<SubjectId>();
        for (var entry : plans.entrySet()) {
            if (!entry.getKey().equals(entry.getValue().key()) || !entry.getKey().party().value().equals(owner.subject()))
                throw new IllegalArgumentException("foreign cooperative encounter");
            for (var member : entry.getValue().participants().keySet())
                if (!members.add(member)) throw new IllegalArgumentException("participant belongs to competing encounters");
        }
        if (members.size() > CombatEngagement.MAX_PARTICIPANTS) throw new IllegalArgumentException("local participant bound");
        for (var entry : committed.entrySet()) {
            var request = entry.getValue();
            if (!entry.getKey().equals(request.operation().producer().subject()) || request.operation().producer().kind() != CanonicalOwnerId.Kind.COMBAT
                    || !request.operation().producer().world().equals(owner.world()))
                throw new IllegalArgumentException("foreign mechanical commitment");
        }
    }
    public static OwnedEncounterState fresh(CanonicalOwnerId owner) {
        return new OwnedEncounterState(owner, 0, 0, Map.of(), Map.of());
    }
    public OwnedEncounterState planned(Map<CombatEngagement.Key, CombatEngagement> selected, long tick) {
        if (tick < atTick) throw new IllegalArgumentException("encounter time moved backward");
        return new OwnedEncounterState(owner, Math.incrementExact(revision), tick, selected, committed);
    }
    /** Admission was checked against current role/body/stance/mechanical facts by this owner's rule. */
    public OwnedEncounterState granted(MeleeEquipmentUse.Prepared request, CombatEngagement.Key key, long tick, MeleeRules rules) {
        if (tick < atTick || committed.containsKey(request.strike().owner()) || !key.target().equals(request.strike().target())
                || committed.values().stream().filter(value -> value.strike().target().equals(key.target())).count() >= rules.engagements().maximumWaveSize())
            throw new IllegalArgumentException("stale or competing encounter commitment");
        var plan = plans.get(key);
        if (plan == null || plan.participants().get(request.strike().owner()) == null
                || !plan.participants().get(request.strike().owner()).execution().equals(request.strike().attacker().execution()))
            throw new IllegalArgumentException("commitment lost its exact cooperative participant");
        boolean reserved = plan.wave().stream().flatMap(value -> value.slots().stream())
                .anyMatch(slot -> slot.participant().equals(request.strike().attacker()) && !slot.committed());
        var nextPlans = new LinkedHashMap<>(plans);
        if (reserved) nextPlans.put(key, plan.committed(request.strike().attacker()));
        var next = new LinkedHashMap<>(committed); next.put(request.strike().owner(), request);
        return new OwnedEncounterState(owner, Math.incrementExact(revision), tick, nextPlans, next);
    }
    public OwnedEncounterState settled(OwnerOperationId operation, long tick) {
        var request = committed.get(operation.producer().subject());
        if (request == null || !request.operation().equals(operation) || tick < atTick)
            throw new IllegalArgumentException("encounter settlement lost its exact commitment");
        var next = new LinkedHashMap<>(committed); next.remove(operation.producer().subject());
        return new OwnedEncounterState(owner, Math.incrementExact(revision), tick, plans, next);
    }
}
