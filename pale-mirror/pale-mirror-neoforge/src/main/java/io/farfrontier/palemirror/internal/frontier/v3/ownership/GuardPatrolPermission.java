package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationFacts;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.security.*;
import java.util.Optional;

/** Explicit local facts for a peaceful coverage transition; never a body or route authority. */
public record GuardPatrolPermission(GuardRecruitmentState home, GuardRecruitmentEvent.MissionChanged selected,
        ActorActuationFacts body, boolean arrived, boolean blocked, Optional<ProtectedTarget> target, long watchTicks) {
    boolean permits() {
        var appointed = home.appointments().get(selected.duty());
        if (appointed != null && home.routePatrols().controls(appointed.duty().execution())) return false;
        var appointment = home.appointments().get(selected.duty());
        if (appointment == null || home.revision() == Long.MAX_VALUE || appointment.duty().revision() == Long.MAX_VALUE
                || appointment.duty().revision() != selected.expectedRevision() || appointment.duty().phase() != GuardDuty.Phase.ON_DUTY
                || appointment.equipmentTransfer().isPresent() || appointment.retirement().isPresent() || appointment.storedRecall().isPresent()
                || appointment.storedDeath().isPresent() || home.security().response(selected.duty()).isPresent()
                || !home.owner().world().equals(body.world()) || !body.executionAdmitted()
                || !body.execution().equals(Optional.of(appointment.duty().execution())) || body.location().condition().status() != ActorLifeStatus.ALIVE
                || selected.response().isPresent() || selected.mission().response().isPresent() || selected.tick() < 0) return false;
        var old = appointment.duty().mission(); var next = selected.mission();
        if (old.flatMap(GuardMission::response).isPresent()) return false;
        if (next.stage() == GuardMission.Stage.WATCH) {
            return watchTicks > 0 && selected.tick() <= Long.MAX_VALUE - watchTicks && next.watchUntil() == selected.tick() + watchTicks
                    && old.filter(value -> value.watchUntil() == 0 && value.post().equals(next.post())).isPresent()
                    && arrived && appointment.duty().missionOrder().arrivedAt(body.location().supportingSurface());
        }
        if (next.stage() != GuardMission.Stage.PATROL || old.filter(value -> value.visitOrdinal() == Long.MAX_VALUE).isPresent()) return false;
        if (old.isPresent() && !blocked && !old.orElseThrow().target().equals(home.owner().subject())
                && (!arrived || old.orElseThrow().watchUntil() == 0 || selected.tick() < old.orElseThrow().watchUntil())) return false;
        long ordinal = old.map(value -> value.visitOrdinal() + 1).orElse(0L);
        return next.visitOrdinal() == ordinal && home.appointments().values().stream().filter(value -> !value.duty().id().equals(selected.duty()))
                .flatMap(value -> value.duty().mission().stream()).noneMatch(value -> value.station().equals(next.station())) && target.filter(value -> value.home().equals(home.owner().subject()) && value.kind() == next.targetKind()
                && value.id().equals(next.target()) && SecurityCoverage.permitsPost(value, next.station())).isPresent();
    }
}
