package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationId;
import java.util.*;

/** Disposable read-model join. Only cooperative plans/commitments are retained by the encounter owner. */
public final class EncounterPlanning {
    public static CombatState observed(OwnedEncounterState state, Map<SubjectId, EncounterParticipant> participants,
            Map<SubjectId, OwnedCombatState> mechanical) {
        if (participants.size() > CombatEngagement.MAX_PARTICIPANTS || mechanical.size() > CombatEngagement.MAX_PARTICIPANTS)
            throw new IllegalArgumentException("encounter observation bound");
        var pending = new LinkedHashMap<SubjectId, MeleeStrike>(); var next = new LinkedHashMap<SubjectId, Long>();
        var armaments = new LinkedHashMap<SubjectId, CombatState.Armament>(); var stances = new LinkedHashMap<SubjectId, MeleeStance>();
        var readiness = new LinkedHashMap<SubjectId, CombatReadiness>(); var maneuvers = new LinkedHashMap<SubjectId, MeleeManeuver>();
        for (var entry : participants.entrySet()) {
            var id = entry.getKey(); var participant = entry.getValue(); var local = mechanical.get(id);
            if (!id.equals(participant.order().owner()) || local == null || !local.owner().subject().equals(id)
                    || !local.owner().world().equals(state.owner().world())) throw new IllegalArgumentException("encounter lost addressed mechanical owner");
            armaments.put(id, new CombatState.Armament(participant.order().execution(), participant.order().weapon(), participant.weapon()));
            stances.put(id, participant.stance());
            local.pending().ifPresent(request -> pending.put(id, request.strike()));
            if (local.mechanics().nextAttack().containsKey(id)) next.put(id, local.mechanics().nextAttack().get(id));
            if (local.mechanics().readiness().containsKey(id)) readiness.put(id, local.mechanics().readiness().get(id));
            if (local.mechanics().maneuvers().containsKey(id)) maneuvers.put(id, local.mechanics().maneuvers().get(id));
        }
        return new CombatState(pending, next, armaments, Map.of(), stances, Map.of(), Map.of(), maneuvers,
                state.plans(), Map.of(), readiness, Map.of());
    }
    public static Map<CombatEngagement.Key, CombatEngagement> plans(OwnedEncounterState state, Map<SubjectId, EncounterParticipant> participants,
            Map<SubjectId, OwnedCombatState> mechanical, long tick, MeleeRules rules) {
        var combat = observed(state, participants, mechanical); var orders = new LinkedHashMap<SubjectId, CombatOrder>();
        var bodies = new LinkedHashMap<SubjectId, ActorActuationId>();
        for (var entry : participants.entrySet().stream().sorted(Map.Entry.comparingByKey()).toList()) {
            var participant = entry.getValue(); var order = participant.order();
            if (!order.current(tick) || !participant.stance().current(order, tick, rules)) continue;
            orders.put(entry.getKey(), order); bodies.put(entry.getKey(), participant.body()); combat = combat.enlisted(order, tick, rules);
        }
        for (var key : List.copyOf(combat.engagements().keySet())) combat = CombatEngagementPlanner.reconcile(combat, key, tick, rules, orders, bodies);
        return combat.engagements();
    }
    private EncounterPlanning() { }
}
