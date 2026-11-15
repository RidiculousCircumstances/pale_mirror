package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationId;
import java.util.*;

/** Identity of an already completed owner-admitted operation. The producer
 * retains its work/physical receipt until every resource consequence adopts it.
 * No resource owner interprets the producing domain's job or selects its work. */
public record OwnedWorkEffect(UUID intent, ResidentAuthorityState.Grant activity, Optional<NativeResult> nativeResult, Optional<ColdResult> coldResult) {
    public record NativeResult(UUID ticket, String fingerprint, long sequence, ActorActuationId actuation) {
        public NativeResult {
            Objects.requireNonNull(ticket); Objects.requireNonNull(fingerprint); Objects.requireNonNull(actuation);
            if (sequence < 1 || !fingerprint.matches("[a-f0-9]{64}")) throw new IllegalArgumentException("work effect lost its native receipt identity");
        }
    }
    public record ColdResult(ActorBodyOwnerState actor, ActorColdTravel.Vacancy vacancy) {
        public ColdResult {
            Objects.requireNonNull(actor); Objects.requireNonNull(vacancy); vacancy.require(actor.body());
            if (actor.travel().isPresent()) throw new IllegalArgumentException("COLD work cannot complete in transit");
        }
    }
    public OwnedWorkEffect {
        Objects.requireNonNull(intent); Objects.requireNonNull(activity); Objects.requireNonNull(nativeResult); Objects.requireNonNull(coldResult);
        if (nativeResult.isPresent() == coldResult.isPresent()
                || coldResult.filter(value -> !value.actor().body().owner().subject().equals(activity.execution().actorId())
                    || !value.actor().body().owner().world().equals(activity.controller().world())).isPresent()
                || nativeResult.filter(value -> !value.actuation().execution().equals(activity.execution())).isPresent())
            throw new IllegalArgumentException("work effect belongs to another admitted execution");
    }
}
