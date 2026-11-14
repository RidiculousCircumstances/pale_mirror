package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.security.*;
import java.util.*;

/** Admission of an advisory last-seen approach, never an arrival or permission for COLD damage. */
public record GuardColdResponsePermission(GuardRecruitmentState home, GuardRecruitmentEvent.MissionChanged selected,
        ActorBodyOwnerState physical, ActorColdTravel.Vacancy vacancy, ResidentAuthorityState authority,
        ExactEquipmentState equipment, long observationRevision, SecurityState.Contact sighting, SecurityRules policy, long approachTravelTicks) {
    boolean permits() {
        var appointment = home.appointments().get(selected.duty());
        if (appointment == null || home.revision() == Long.MAX_VALUE || appointment.duty().revision() == Long.MAX_VALUE
                || appointment.duty().revision() != selected.expectedRevision() || appointment.duty().phase() != GuardDuty.Phase.ON_DUTY
                || appointment.equipmentTransfer().isPresent() || appointment.retirement().isPresent()
                || appointment.storedRecall().isPresent() || appointment.storedDeath().isPresent()
                || equipment.retired() || equipment.transfer().isPresent() || equipment.death().pending().isPresent() || equipment.combatPending()
                || home.security().observationRevision() != observationRevision || selected.tick() < 0) return false;
        var duty = appointment.duty(); var body = physical.body(); var actor = duty.execution().actorId();
        try { vacancy.require(body); } catch (IllegalArgumentException stale) { return false; }
        if (!body.owner().equals(new CanonicalOwnerId(home.owner().world(), CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, actor))
                || !authority.owner().equals(new CanonicalOwnerId(home.owner().world(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, actor))
                || !authority.permitsActuation(duty.execution())
                || authority.current().filter(grant -> grant.controller().equals(home.owner())).isEmpty()
                || !equipment.owner().equals(appointment.equipmentOwner()) || !equipment.item().id().equals(duty.weapon())
                || !equipment.item().custody().equals(new InventoryCustody.Actor(actor))
                || equipment.reservation().filter(loan -> loan.operation().equals(appointment.reservation())
                    && loan.activity().successor().equals(duty.execution())).isEmpty()) return false;
        var response = home.security().response(duty.id());
        if (response.isEmpty() || approachTravelTicks < 0) return false;
        var assigned = response.orElseThrow(); var current = home.security().contacts().get(assigned.contact());
        if (!assigned.contact().home().equals(duty.home()) || !sighting.equals(current)
                || !assigned.retains(current, selected.tick(), policy.investigationTicks())
                || !assigned.engagement().contains(new SurfaceAnchor(current.position()))) return false;
        if (!selected.response().equals(Optional.of(assigned.approaching(current, selected.tick(), approachTravelTicks, policy.investigationTicks())))) return false;
        var next = selected.mission();
        var old = duty.mission().orElseGet(() -> new GuardMission(ProtectedTarget.Kind.SETTLEMENT, duty.home(),
                body.location().supportingSurface(), 0, 0, GuardMission.Stage.PATROL));
        var approach = old.responding(next.station(), current.target());
        var expected = current.current(selected.tick(), policy.contactLifetime()) ? approach : approach.searching(next.station(), 0, 0, current.revision());
        return next.equals(expected) && assigned.engagement().contains(next.station())
                && SecurityCoverage.distance(next.station(), new SurfaceAnchor(current.position())) <= GuardResponse.MAX_CONTACT_STATION_DISTANCE;
    }
}
