package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.model.GuardDuty;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.security.*;
import java.util.*;

/** A prepared intercept depends on its target pose/grant, not unrelated home observations. */
public record GuardInterceptPermission(GuardRecruitmentState home, GuardRecruitmentEvent.MissionChanged selected,
        Optional<SecurityState.Contact> expected, Optional<SecurityState.Response> expectedResponse, SecurityRules rules, long atTick) {
    boolean permits() {
        var appointment = home.appointments().get(selected.duty());
        if (appointment == null || appointment.duty().phase() != GuardDuty.Phase.ON_DUTY || appointment.duty().revision() != selected.expectedRevision()
                || appointment.equipmentTransfer().isPresent() || appointment.retirement().isPresent() || appointment.storedDeath().isPresent()
                || appointment.storedRecall().isPresent() || selected.mission().stage() != GuardMission.Stage.INTERCEPT
                || atTick < selected.tick() || !home.security().response(selected.duty()).equals(expectedResponse) || expected.isEmpty()) return false;
        var before = expected.orElseThrow(); var target = selected.mission().response();
        var current = Optional.ofNullable(home.security().contact(home.owner().subject(), before.target()));
        return before.home().equals(home.owner().subject()) && target.equals(Optional.of(before.target()))
                && before.current(selected.tick(), rules.contactLifetime())
                && current.filter(value -> value.current(atTick, rules.contactLifetime()) && value.position().equals(before.position())).isPresent()
                && selected.response().filter(value -> value.duty().equals(selected.duty()) && value.contact().home().equals(home.owner().subject())
                    && value.contact().target().equals(before.target()) && value.engagement().contains(selected.mission().station())).isPresent()
                && GuardCombatStations.available(home, appointment.duty().execution(), selected.mission().station());
    }
}
