package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationId;
import java.util.*;

/** A completed operation identifies its actor independently of how its source
 * was changed. A loaded source does not imply a materialized actor inventory. */
public record OwnedWorkEffect(UUID intent, ResidentAuthorityState.Grant activity,
        ActorWitness actor, SourceResult source) {
    public sealed interface ActorWitness permits NativeActor, ColdResult { }
    public record NativeActor(ActorActuationId actuation) implements ActorWitness {
        public NativeActor { Objects.requireNonNull(actuation); }
    }
    public record ColdResult(ActorBodyOwnerState actor, ActorColdTravel.Vacancy vacancy) implements ActorWitness {
        public ColdResult {
            Objects.requireNonNull(actor); Objects.requireNonNull(vacancy); vacancy.require(actor.body());
            if (actor.travel().isPresent()) throw new IllegalArgumentException("absent work actor cannot complete in transit");
        }
    }
    public sealed interface SourceResult permits CanonicalResult, NativeResult {
        CanonicalOwnerId producer();
    }
    public record CanonicalResult(CanonicalOwnerId producer) implements SourceResult {
        public CanonicalResult { Objects.requireNonNull(producer); }
    }
    /** The source receipt belongs to the producer, not to an invented body. */
    public record NativeResult(CanonicalOwnerId producer, UUID ticket, String fingerprint, long sequence) implements SourceResult {
        public NativeResult {
            Objects.requireNonNull(producer); Objects.requireNonNull(ticket); Objects.requireNonNull(fingerprint);
            if (sequence < 1 || !fingerprint.matches("[a-f0-9]{64}"))
                throw new IllegalArgumentException("work source lost its native receipt identity");
        }
    }
    public OwnedWorkEffect {
        Objects.requireNonNull(intent); Objects.requireNonNull(activity); Objects.requireNonNull(actor); Objects.requireNonNull(source);
        if (!source.producer().equals(activity.controller())) throw new IllegalArgumentException("work source belongs to another producer");
        requireActor(activity,actor);
    }
    public static void requireActor(ResidentAuthorityState.Grant activity,ActorWitness actor) {
        Objects.requireNonNull(activity);Objects.requireNonNull(actor);
        switch (actor) {
            case NativeActor nativeActor -> {
                if (!nativeActor.actuation().execution().equals(activity.execution()))
                    throw new IllegalArgumentException("native actor belongs to another admitted execution");
            }
            case ColdResult absent -> {
                if (!absent.actor().body().owner().subject().equals(activity.execution().actorId())
                        || !absent.actor().body().owner().world().equals(activity.controller().world()))
                    throw new IllegalArgumentException("absent actor belongs to another admitted execution");
            }
        }
    }
    public Optional<ActorActuationId> hotActor() {
        return actor instanceof NativeActor value ? Optional.of(value.actuation()) : Optional.empty();
    }
    public Optional<ColdResult> coldResult() {
        return actor instanceof ColdResult value ? Optional.of(value) : Optional.empty();
    }
    public Optional<NativeResult> nativeResult() {
        return source instanceof NativeResult value ? Optional.of(value) : Optional.empty();
    }
    /** Combines the mutually exclusive positive actor witnesses already retained
     * by a job; it grants no source access or native execution. */
    public static ActorWitness actorWitness(Optional<ActorActuationId> nativeActor, Optional<ColdResult> absent) {
        Objects.requireNonNull(nativeActor); Objects.requireNonNull(absent);
        if (nativeActor.isPresent() == absent.isPresent()) throw new IllegalArgumentException("work requires one exact actor witness");
        return nativeActor.<ActorWitness>map(NativeActor::new).orElseGet(absent::orElseThrow);
    }
}
