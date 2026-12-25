package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.GuardDuty;
import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import java.util.*;

/** Exact addressed mechanical intent and latest local participant observations. No native effect authority. */
public record EncounterAdmission(OwnedEncounterState state, MeleeEquipmentUse.Prepared request, CombatEngagement.Key key,
        EncounterParticipant participant, OwnedCombatState mechanical, GuardRecruitmentState home, long tick, MeleeRules rules) {
    public boolean permits() {
        if (participant == null || mechanical == null || home == null || tick < state.atTick()
                || !state.owner().world().equals(home.owner().world()) || !state.owner().subject().equals(home.owner().subject())
                || !key.party().value().equals(state.owner().subject()) || !key.target().equals(request.strike().target())
                || !mechanical.owner().equals(request.operation().producer()) || !mechanical.pending().equals(Optional.of(request))
                || !mechanical.coordination().equals(Optional.of(key))) return false;
        var strike = request.strike(); var order = participant.order(); var stance = participant.stance();
        var appointment = home.appointments().get(order.owner()); var plan = state.plans().get(key);
        if (appointment == null || plan == null || appointment.retirement().isPresent() || appointment.storedDeath().isPresent()
                || appointment.storedRecall().isPresent() || appointment.equipmentTransfer().isPresent()) return false;
        var duty = appointment.duty(); var response = home.security().response(duty.id());
        var member = plan.participants().get(duty.id());
        if (duty.phase() != GuardDuty.Phase.ON_DUTY || !duty.execution().equals(order.execution()) || duty.revision() != order.revision()
                || !duty.weapon().equals(order.weapon()) || !appointment.reservation().equals(request.reservation())
                || !appointment.equipmentOwner().equals(request.target()) || member == null || !member.execution().equals(order.execution())
                || response.filter(value -> value.contact().target().equals(key.target())).isEmpty()
                || !duty.mission().flatMap(io.farfrontier.palemirror.frontier.v3.model.security.GuardMission::response).equals(Optional.of(key.target()))
                || !order.current(tick) || !stance.current(order, tick, rules) || !stance.attackReady()
                || !strike.attacker().equals(participant.body()) || strike.targetIncarnation() != participant.targetIncarnation()
                || strike.ownerRevision() != order.revision() || !strike.target().equals(order.target())) return false;
        if (state.committed().values().stream().filter(value -> value.strike().target().equals(key.target())).count() >= rules.engagements().maximumWaveSize()) return false;
        return plan.permits(order, participant.body(), tick, rules.engagements()) || strike.attack() != MeleeAttack.LUNGE;
    }
}
