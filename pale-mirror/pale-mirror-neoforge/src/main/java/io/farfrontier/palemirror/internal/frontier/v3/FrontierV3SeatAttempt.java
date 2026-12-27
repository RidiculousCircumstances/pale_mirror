package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.seating.SeatUse;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.Objects;
import java.util.Map;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import java.util.Optional;
import java.util.function.Supplier;

/** One live invocation after this producer's positively acknowledged preparation.
 * A recovered pending reservation is observation evidence, never a new mutation permit. */
final class FrontierV3SeatAttempt {
    private final SeatUse before, prepared;
    private boolean attempted;
    private FrontierV3NativeEffect.Outcome outcome;

    private FrontierV3SeatAttempt(SeatUse before, SeatUse prepared) {
        this.before = before; this.prepared = prepared;
    }

    static Optional<FrontierV3SeatAttempt> accepted(SeatUse before, SeatUse prepared, boolean accepted, Optional<SeatUse> retained) {
        if (!accepted || before.pendingBody().isPresent() || prepared.pendingBody().isEmpty()
                || !before.execution().equals(prepared.execution()) || before.phase() != prepared.phase()
                || prepared.pendingAction().filter(action -> action == SeatUse.Action.RESTORE).isPresent()
                || !retained.equals(Optional.of(prepared))
                || !prepared.equals(before.prepared(prepared.pendingBody().orElseThrow(),
                        prepared.pendingAction().orElseThrow(), SeatUse.ExecutionMode.LOCAL))) return Optional.empty();
        return Optional.of(new FrontierV3SeatAttempt(before, prepared));
    }

    boolean awaitingPublication(SeatUse current) { return before.equals(current); }
    boolean addresses(SeatUse current) { return prepared.equals(current); }
    Optional<FrontierV3NativeEffect.Outcome> outcome() { return Optional.ofNullable(outcome); }

    Optional<FrontierV3NativeEffect.Outcome> invoke(SeatUse current, Supplier<FrontierV3NativeEffect.Outcome> mutation) {
        Objects.requireNonNull(mutation);
        if (!addresses(current) || attempted) return Optional.empty();
        // Consume before calling third-party code, including exceptions and an unknown result.
        attempted = true; outcome = FrontierV3NativeEffect.Outcome.UNKNOWN;
        outcome = Objects.requireNonNull(mutation.get());
        return Optional.of(outcome);
    }
    /** Shared physical contact protocol; the caller owns purpose, reservation and requested action. */
    static Optional<ResidentSeatProgress> progress(ServerLevel level, WorldId world, Mob actor, Supplier<Optional<ActorActuationFacts>> source,
            ResidentAuthorityState authority, ActorBodyOwnerState body, Optional<ActorBodyTravel.Vacancy> vacancy,
            SeatUse use, Optional<SeatUse.Action> requested, Map<SubjectId, FrontierV3SeatAttempt> attempts) {
        var facts = source.get().orElse(null); if (facts == null) return Optional.empty();
        var actuation = authority.current().filter(grant -> grant.execution().equals(use.execution()))
                .flatMap(grant -> facts.body().filter(binding -> binding.phase() == FencedRecoveryPhase.RUNNING)
                    .map(binding -> new ActorActuationId(new ActorBodyId(use.execution().actorId(), binding.authorityEpoch()), use.execution())))
                .filter(value -> FrontierV3ActorActuation.currentBody(facts, value.body(), actor));
        var provider = FrontierV3SeatProvider.find(use.place().kind()).orElse(null); if (provider == null) return Optional.empty();
        var proof = actuation.filter(value -> FrontierV3SupportedBodyCapture.observe(level, actor)
                .filter(body.body().location().body()::equals).isPresent()).map(value -> new ActorHotObservation(value, body.sequence()));
        var pose = proof.isEmpty() ? ResidentSeatProgress.Pose.UNKNOWN : provider.seated(use, actor)
                ? ResidentSeatProgress.Pose.SEATED : !actor.isPassenger() && !actor.isSleeping() ? ResidentSeatProgress.Pose.STANDING : ResidentSeatProgress.Pose.UNKNOWN;
        if (use.pendingBody().isEmpty()) {
            var acknowledged = attempts.get(use.execution().actorId());
            if (acknowledged != null && acknowledged.awaitingPublication(use)) return Optional.empty();
            attempts.remove(use.execution().actorId());
            if (vacancy.isPresent() && body.lastAccepted().map(ActorBodyOwnerEvent::change)
                    .filter(value -> value instanceof ActorBodyOwnerEvent.SeatExited exited && exited.contact().seat().equals(use)).isPresent())
                return Optional.of(new ResidentSeatProgress(use, use.changed(SeatUse.Action.EXIT, true, level.getGameTime()), Optional.empty(), ResidentSeatProgress.Pose.UNKNOWN));
            if (actuation.isEmpty() || proof.isEmpty()) return Optional.empty();
            if (use.phase() == SeatUse.Phase.SEATED && pose == ResidentSeatProgress.Pose.STANDING)
                return Optional.of(new ResidentSeatProgress(use, use.changed(SeatUse.Action.EXIT, true, level.getGameTime()), proof, pose));
            if (use.phase() == SeatUse.Phase.SEATED && pose == ResidentSeatProgress.Pose.SEATED && !requested.equals(Optional.of(SeatUse.Action.EXIT)))
                return Optional.of(new ResidentSeatProgress(use, use, proof, pose));
            var action = requested.filter(value -> value == SeatUse.Action.ENTER ? use.phase() == SeatUse.Phase.RESERVED
                    : value == SeatUse.Action.EXIT && use.phase() == SeatUse.Phase.SEATED).orElse(null);
            if (action == null || action == SeatUse.Action.ENTER && !authority.permitsActuation(use.execution())) return Optional.empty();
            return Optional.of(new ResidentSeatProgress(use, use.prepared(actuation.orElseThrow(), action, SeatUse.ExecutionMode.LOCAL), proof, pose));
        }
        var action = use.pendingAction().orElseThrow(); var surface = body.body().location().supportingSurface();
        boolean seated = actuation.isPresent() ? provider.seated(use, actor) : vacancy.isPresent() && surface.equals(use.place().contact());
        boolean applied = action == SeatUse.Action.EXIT
                ? pose == ResidentSeatProgress.Pose.STANDING || !seated && !surface.equals(use.place().contact())
                : seated && surface.equals(use.place().contact());
        var attempted = attempts.get(use.execution().actorId());
        if (applied || vacancy.isPresent() || attempted != null && attempted.addresses(use) && attempted.outcome().isPresent()
                && (attempted.outcome().filter(value -> value == FrontierV3NativeEffect.Outcome.REFUSED_WITHOUT_EFFECT).isPresent()
                    || pose == ResidentSeatProgress.Pose.STANDING))
            return Optional.of(new ResidentSeatProgress(use, use.changed(action, applied, level.getGameTime()), proof, pose));
        if (actuation.isEmpty() || proof.isEmpty() || !use.pendingBody().equals(actuation)) return Optional.empty();
        if (attempted == null || !attempted.addresses(use)) {
            // A joint checkpoint can retain ENTER after mounting and subsequent displacement.
            // Positive standing evidence abandons that intent; it never grants another ENTER.
            if (pose == ResidentSeatProgress.Pose.STANDING && (action == SeatUse.Action.ENTER || !surface.equals(use.place().contact())))
                return Optional.of(new ResidentSeatProgress(use, use.changed(action, false, level.getGameTime()), proof, pose));
            return Optional.empty();
        }
        if (attempted.outcome().isPresent()) return Optional.empty();
        // An ENTER prepared just before another owner requested the body is cancelled without insertion.
        if (action == SeatUse.Action.ENTER && (!requested.equals(Optional.of(SeatUse.Action.ENTER)) || !authority.permitsActuation(use.execution()))) {
            attempted.invoke(use, () -> FrontierV3NativeEffect.Outcome.REFUSED_WITHOUT_EFFECT); return Optional.empty();
        }
        var contact = provider.contact(level, world, use, actor, actuation.orElseThrow(), action).orElse(null);
        if (contact == null || !contact.ready().getAsBoolean()) {
            // This fresh local permission has not invoked any native effect. Do not
            // pin a food carrier forever behind unavailable furniture/entity columns.
            attempted.invoke(use, () -> FrontierV3NativeEffect.Outcome.REFUSED_WITHOUT_EFFECT);
            return Optional.empty();
        }
        attempted.invoke(use, () -> {
            var current = source.get().orElse(null); var captured = use.pendingBody().orElseThrow();
            if (current == null || (action == SeatUse.Action.ENTER ? !FrontierV3ActorActuation.current(current, captured, actor)
                    : !current.execution().equals(Optional.of(use.execution())) || !FrontierV3ActorActuation.currentBody(current, captured.body(), actor)))
                return FrontierV3NativeEffect.Outcome.REFUSED_WITHOUT_EFFECT;
            return contact.change().get();
        });
        return Optional.empty();
    }

}
