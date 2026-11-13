package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationFacts;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.security.*;
import java.util.*;

/** Dispatch ranks dated observed poses; current roles, life, body epochs and exact loans still fence admission. */
public record GuardResponseReviewPermission(GuardRecruitmentState home, SecurityAllocation allocation,
        Map<SubjectId, ActorActuationFacts> observed, Map<SubjectId, ActorActuationFacts> current,
        Map<SubjectId, ExactEquipmentState> equipment, ResidentWorkPermissions work, long tick) {
    public GuardResponseReviewPermission { observed = Map.copyOf(observed); current = Map.copyOf(current); equipment = Map.copyOf(equipment); }
    public static SecurityState knowledge(GuardRecruitmentState home) {
        var source = home.security(); var contacts = new LinkedHashMap<SecurityState.ContactKey, SecurityState.Contact>();
        source.contactsIn(home.owner().subject()).forEach(value -> contacts.put(new SecurityState.ContactKey(value.home(), value.target()), value));
        return new SecurityState(Map.of(), contacts, source.responsesIn(home.owner().subject()), source.observationRevision(), source.awareness().inScope(home.owner().subject()));
    }
    public static boolean eligible(GuardRecruitmentState.Appointment appointment, ActorActuationFacts body, ExactEquipmentState item, ResidentWorkPermissions work) {
        var duty = appointment.duty();
        return duty.phase() == GuardDuty.Phase.ON_DUTY && appointment.retirement().isEmpty() && appointment.storedRecall().isEmpty()
                && appointment.storedDeath().isEmpty() && appointment.equipmentTransfer().isEmpty()
                && body != null && body.location().condition().status() == ActorLifeStatus.ALIVE && body.executionAdmitted()
                && body.execution().equals(Optional.of(duty.execution())) && work.permits(ResidentWorkKind.GUARD, duty.execution().actorId())
                && item != null && !item.retired() && item.owner().equals(appointment.equipmentOwner()) && item.item().id().equals(duty.weapon())
                && item.item().custody().equals(new InventoryCustody.Actor(duty.execution().actorId())) && item.transfer().isEmpty()
                && item.death().pending().isEmpty() && item.reservation().filter(value -> value.operation().equals(appointment.reservation())).isPresent();
    }
    private static boolean bodyIdentity(ActorActuationFacts body) {
        return body.body().filter(value -> value.asset() != FencedRecoveryAsset.BODY || !value.ownerId().equals(body.actorId())
                || !value.bindingId().equals(io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId.recoveryBindingId(body.actorId()))
                || value.ownerRevision() != 0).isEmpty();
    }
    boolean permits() {
        var inputs = allocation.inputs();
        if (!inputs.home().equals(home.owner().subject()) || home.revision() == Long.MAX_VALUE || !allocation.timeValid(tick)
                || tick < allocation.evaluatedAt() || tick - allocation.evaluatedAt() > inputs.rules().contactRefreshTicks()
                || !inputs.knowledge().equals(knowledge(home))
                || home.appointments().values().stream().anyMatch(value -> !current.containsKey(value.duty().execution().actorId())
                    || !observed.containsKey(value.duty().execution().actorId()))) return false;
        return participantsCurrent();
    }
    /** Read-only cache validity; body motion is dated input, never authority to execute an effect. */
    public boolean participantsCurrent() {
        var inputs = allocation.inputs();
        if (home.appointments().values().stream().anyMatch(value -> !current.containsKey(value.duty().execution().actorId())
                || !observed.containsKey(value.duty().execution().actorId()))) return false;
        var living = home.appointments().values().stream().filter(value -> {
            var body = current.get(value.duty().execution().actorId());
            return body != null && body.location().condition().status() == ActorLifeStatus.ALIVE;
        }).map(value -> value.duty().id()).collect(java.util.stream.Collectors.toSet());
        if (inputs.defenders().size() != living.size() || !living.equals(inputs.defenders().stream().map(value -> value.duty().id()).collect(java.util.stream.Collectors.toSet()))) return false;
        for (var defender : inputs.defenders()) {
            var appointment = home.appointments().get(defender.duty().id()); if (appointment == null) return false;
            var duty = appointment.duty(); var before = defender.duty(); var actor = duty.execution().actorId();
            var original = observed.get(actor); var body = current.get(actor);
            boolean eligible = eligible(appointment, body, equipment.get(duty.weapon()), work);
            var awaiting = eligible ? home.security().response(duty.id()).filter(response ->
                    !duty.mission().flatMap(GuardMission::response).equals(Optional.of(response.contact().target()))) : Optional.<SecurityState.Response>empty();
            if (original == null || body == null || !body.actorId().equals(actor) || !original.actorId().equals(actor)
                    || !body.world().equals(home.owner().world()) || !original.world().equals(body.world())
                    || !bodyIdentity(original) || !bodyIdentity(body)
                    || !original.execution().equals(body.execution()) || original.executionAdmitted() != body.executionAdmitted()
                    || !original.body().map(FencedRecoveryBinding::authorityEpoch).equals(body.body().map(FencedRecoveryBinding::authorityEpoch))
                    || !duty.home().equals(before.home()) || !duty.execution().equals(before.execution()) || !duty.weapon().equals(before.weapon())
                    || duty.method() != before.method() || duty.phase() != before.phase()
                    || !duty.mission().flatMap(GuardMission::response).equals(before.mission().flatMap(GuardMission::response))
                    || !defender.position().equals(original.location().supportingSurface())
                    || defender.eligible() != eligible || !defender.awaitingMission().equals(awaiting)) return false;
        }
        return true;
    }
}
