package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId;
import io.farfrontier.palemirror.frontier.v3.model.security.GuardMission;

/** Current role-owned intercept goals; common navigation still owns physical space and traffic. */
public final class GuardCombatStations {
    public static boolean available(GuardRecruitmentState home, ActorExecutionId actor, SurfaceAnchor station) {
        return home.appointments().values().stream().map(GuardRecruitmentState.Appointment::duty)
                .filter(duty -> !duty.execution().equals(actor) && duty.phase() == GuardDuty.Phase.ON_DUTY)
                .filter(duty -> home.security().response(duty.id()).isPresent())
                .flatMap(duty -> duty.mission().stream()).filter(mission -> mission.stage() == GuardMission.Stage.INTERCEPT)
                .noneMatch(mission -> mission.station().equals(station));
    }
    private GuardCombatStations() { }
}
