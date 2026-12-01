package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.BodyJourney;
import java.util.Objects;

/** A retained body trajectory under one exact activity grant. It settles no work, inventory or service arrival. */
public record ActorColdTravel(ResidentAuthorityState.Grant grant, BodyJourney journey, Vacancy vacancy) {
    /** Leave room in the bounded owner envelope for the preimage and next piece.
     * At this bound the motor takes an ordinary confirmed-contact handoff. */
    public static final int MAX_GEOGRAPHIC_HISTORY_POINTS =
            io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor.MAX_POINTS / 16;
    /** Positive native custody evidence, supplied by the existing physical body owner. */
    public record Vacancy(CanonicalOwnerId owner, Kind kind, long physicalEpoch, long admissionGeneration, long residenceGeneration) {
        public enum Kind {
            NEVER_CREATED(1), FENCED_SAVED(2);
            private final int wireTag;
            Kind(int wireTag) { this.wireTag = wireTag; }
            public int wireTag() { return wireTag; }
            public static Kind require(int tag) {
                return switch (tag) { case 1 -> NEVER_CREATED; case 2 -> FENCED_SAVED; default -> throw new IllegalArgumentException("unknown body vacancy kind"); };
            }
        }
        public Vacancy {
            Objects.requireNonNull(owner); Objects.requireNonNull(kind);
            if (owner.kind() != CanonicalOwnerId.Kind.PHYSICAL_EXECUTION || admissionGeneration < 0
                    || kind == Kind.NEVER_CREATED && (physicalEpoch != 0 || residenceGeneration != 0)
                    || kind == Kind.FENCED_SAVED && (physicalEpoch < 1 || residenceGeneration < 1))
                throw new IllegalArgumentException("COLD custody lacks its complete native absence declaration");
        }
        public void require(ActorBodyState body) {
            if (!owner.equals(body.owner()) || !body.recovery().current().isEmpty()
                    || body.location().condition().status() != ActorLifeStatus.ALIVE)
                throw new IllegalArgumentException("COLD custody has an active, dead or foreign body");
            var retired = body.recovery().tombstones().get(io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId.recoveryBindingId(owner.subject()));
            if (kind == Kind.NEVER_CREATED ? retired != null : retired == null || retired.retiredEpoch() != physicalEpoch
                    || retired.disposition() != FencedRecoveryDisposition.RESUME_COLD)
                throw new IllegalArgumentException("COLD custody disagrees with canonical physical history");
        }
    }
    public ActorColdTravel {
        Objects.requireNonNull(grant); Objects.requireNonNull(journey); Objects.requireNonNull(vacancy);
        var execution = grant.execution();
        if (!execution.actorId().equals(vacancy.owner().subject()) || !grant.controller().world().equals(vacancy.owner().world())
                || !grant.request().target().equals(new CanonicalOwnerId(vacancy.owner().world(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, vacancy.owner().subject()))
                || !journey.order().actorId().equals(execution.actorId()) || !journey.order().ownerId().equals(execution.activityOwnerId())
                || journey.authorityEpoch() != execution.generation())
            throw new IllegalArgumentException("COLD route lost its exact controller, activity, body or movement authority");
    }
}
