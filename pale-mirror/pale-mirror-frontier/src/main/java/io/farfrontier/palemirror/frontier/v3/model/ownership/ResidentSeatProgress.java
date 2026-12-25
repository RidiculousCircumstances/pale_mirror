package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.seating.SeatUse;
import java.util.*;

/** A seat owner's proposal, correlated with independently published body facts. It never writes the body. */
public record ResidentSeatProgress(SeatUse expected, SeatUse next, Optional<ActorHotObservation> hot,
        Pose pose) {
    public enum Pose { SEATED, STANDING, UNKNOWN }
    public ResidentSeatProgress { Objects.requireNonNull(expected); Objects.requireNonNull(next); Objects.requireNonNull(hot); Objects.requireNonNull(pose); }
    public boolean accepted(ResidentAuthorityState authority, ActorBodyOwnerState body, Optional<ActorBodyTravel.Vacancy> vacancy,
            ResidentAuthorityState.Grant grant, SeatUse retained, Optional<SeatUse.Action> requested, long tick) {
        if (!retained.equals(expected) || !authority.current().equals(Optional.of(grant))
                || !grant.execution().equals(expected.execution()) || body.travel().isPresent()) return false;
        var surface = body.body().location().supportingSurface();
        boolean nativeProof = hot.filter(value -> value.scopeRevision() == body.sequence()
                && value.actuation().execution().equals(expected.execution())
                && body.body().recovery().current().values().stream().anyMatch(binding -> binding.phase() == FencedRecoveryPhase.RUNNING
                    && binding.authorityEpoch() == value.actuation().body().physicalEpoch())
                && value.actuation().body().actorId().equals(expected.execution().actorId())).isPresent();
        if (expected.pendingBody().isEmpty() && next.pendingBody().isPresent()) {
            var action = next.pendingAction().orElseThrow();
            return nativeProof && pose != Pose.UNKNOWN && next.pendingBody().equals(hot.map(ActorHotObservation::actuation))
                    && next.equals(expected.prepared(next.pendingBody().orElseThrow(), action, SeatUse.ExecutionMode.LOCAL))
                    && (action == SeatUse.Action.EXIT ? requested.equals(Optional.of(SeatUse.Action.EXIT))
                        : action == SeatUse.Action.ENTER && requested.equals(Optional.of(SeatUse.Action.ENTER))
                            && pose == Pose.STANDING && authority.permitsActuation(expected.execution()) && surface.equals(expected.place().approach()));
        }
        if (expected.pendingBody().isPresent()) {
            boolean savedProof = vacancy.filter(v -> v.kind() == ActorBodyTravel.Vacancy.Kind.FENCED_SAVED
                    && v.physicalEpoch() == expected.pendingBody().orElseThrow().body().physicalEpoch()).isPresent();
            if (!nativeProof && !savedProof || nativeProof && !hot.map(ActorHotObservation::actuation).equals(expected.pendingBody())) return false;
            if (nativeProof && pose == Pose.UNKNOWN) return false;
            var action = expected.pendingAction().orElseThrow();
            boolean seated = nativeProof ? pose == Pose.SEATED : surface.equals(expected.place().contact());
            boolean applied = action == SeatUse.Action.EXIT
                    ? nativeProof && pose == Pose.STANDING || !seated && !surface.equals(expected.place().contact())
                    : seated && surface.equals(expected.place().contact());
            // An ambiguous intermediate pose keeps the exact pending operation.
            if (!applied && (seated || surface.equals(expected.place().contact()))
                    && !(action == SeatUse.Action.ENTER && nativeProof && pose == Pose.STANDING)) return false;
            return next.equals(expected.changed(action, applied, tick));
        }
        if (nativeProof && expected.phase() == SeatUse.Phase.SEATED && pose == Pose.SEATED && next.equals(expected)) return true;
        // A positively observed external dismount is not another native invocation.
        if (nativeProof && expected.phase() == SeatUse.Phase.SEATED && pose == Pose.STANDING)
            return next.equals(expected.changed(SeatUse.Action.EXIT, true, tick));
        return vacancy.isPresent() && body.lastAccepted().map(ActorBodyOwnerEvent::change)
                .filter(value -> value instanceof ActorBodyOwnerEvent.SeatExited exited && exited.contact().seat().equals(expected)
                    && exited.contact().grant().equals(grant) && exited.contact().destination().equals(surface)).isPresent()
                && next.equals(expected.changed(SeatUse.Action.EXIT, true, tick));
    }
}
