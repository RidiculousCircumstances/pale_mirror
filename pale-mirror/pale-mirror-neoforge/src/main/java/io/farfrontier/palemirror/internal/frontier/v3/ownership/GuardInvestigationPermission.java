package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationFacts;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.security.*;
import java.util.*;

/** Local admission of last-seen search. Selection never grants movement or physical arrival. */
public record GuardInvestigationPermission(GuardRecruitmentState home, GuardRecruitmentEvent.MissionChanged selected,
        ActorActuationFacts body, boolean arrived, long observationRevision, Optional<SecurityState.Contact> sighting,
        SecurityRules rules, boolean exhausted, long approachTravelTicks) {
    boolean permits() {
        var appointment = home.appointments().get(selected.duty());
        if (appointment == null || home.revision() == Long.MAX_VALUE || appointment.duty().revision() == Long.MAX_VALUE
                || appointment.duty().revision() != selected.expectedRevision() || appointment.duty().phase() != GuardDuty.Phase.ON_DUTY
                || appointment.equipmentTransfer().isPresent() || appointment.retirement().isPresent() || appointment.storedRecall().isPresent()
                || appointment.storedDeath().isPresent() || !home.owner().world().equals(body.world()) || !body.executionAdmitted()
                || !body.execution().equals(Optional.of(appointment.duty().execution())) || body.location().condition().status() != ActorLifeStatus.ALIVE
                || selected.tick() < 0 || home.security().observationRevision() != observationRevision) return false;
        var duty = appointment.duty(); var old = duty.mission().orElseGet(() -> new GuardMission(ProtectedTarget.Kind.SETTLEMENT,
                duty.home(), body.location().supportingSurface(), 0, 0, GuardMission.Stage.PATROL)); var next = selected.mission();
        var response = home.security().response(duty.id());
        var target = response.map(value -> value.contact().target()).or(old::response);
        if (target.isEmpty() || !old.post().equals(next.post())) return false;
        var current = Optional.ofNullable(home.security().contact(duty.home(), target.orElseThrow()));
        if (!current.equals(sighting)) return false;
        boolean retained = response.filter(value -> value.contact().home().equals(duty.home())
                && value.contact().target().equals(target.orElseThrow())
                && current.filter(contact -> value.retains(contact, selected.tick(), rules.investigationTicks())
                    && value.engagement().contains(new SurfaceAnchor(contact.position()))).isPresent()).isPresent();
        // A fresh observation must be considered by tactics, never silently converted to a search probe.
        if (current.filter(contact -> contact.current(selected.tick(), rules.contactLifetime())).isPresent()) return false;
        if (next.stage() == GuardMission.Stage.RETURN) {
            if (!next.equals(old.post().mission()) || selected.response().isPresent()) return false;
            return !retained || exhausted && (old.search().isEmpty() || old.search().orElseThrow().pauseUntil() > 0
                    && arrived && duty.missionOrder().arrivedAt(body.location().supportingSurface())
                    && selected.tick() >= old.search().orElseThrow().pauseUntil());
        }
        if (!retained || next.stage() != GuardMission.Stage.SEARCH
                || !next.response().equals(target) || !response.orElseThrow().engagement().contains(next.station())) return false;
        var after = next.search().orElseThrow(); var contact = current.orElseThrow();
        if (after.sightingRevision() != contact.revision() || after.probe() > rules.searchProbes()
                || SecurityCoverage.distance(next.station(), new SurfaceAnchor(contact.position()))
                    > (after.probe() == 0 ? GuardResponse.MAX_CONTACT_STATION_DISTANCE : rules.searchRadius())) return false;
        var before = old.response().equals(target) ? old.search().filter(value -> value.sightingRevision() == contact.revision()) : Optional.<GuardMission.Search>empty();
        if (before.isEmpty()) return approachTravelTicks >= 0 && after.probe() == 0 && after.pauseUntil() == 0
                && after.visited().equals(List.of(next.station()))
                && selected.response().equals(Optional.of(response.orElseThrow().approaching(contact, selected.tick(), approachTravelTicks, rules.investigationTicks())));
        var search = before.orElseThrow();
        if (!arrived || !duty.missionOrder().arrivedAt(body.location().supportingSurface())) return false;
        if (search.pauseUntil() == 0) return selected.tick() <= Long.MAX_VALUE - rules.searchPauseTicks()
                && selected.response().equals(Optional.of(response.orElseThrow().searching(contact, selected.tick(), rules.investigationTicks())))
                && next.equals(old.searching(old.station(), search.probe(), selected.tick() + rules.searchPauseTicks(), search.sightingRevision()));
        return selected.response().equals(response) && selected.tick() >= search.pauseUntil() && search.probe() < rules.searchProbes()
                && !search.visited().contains(next.station())
                && next.equals(old.searching(next.station(), search.probe() + 1, 0, search.sightingRevision()));
    }
}
