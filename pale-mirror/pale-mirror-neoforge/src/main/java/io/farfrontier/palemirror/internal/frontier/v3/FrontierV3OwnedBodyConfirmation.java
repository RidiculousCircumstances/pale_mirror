package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentBodyOwner;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import org.apache.pekko.actor.typed.ActorSystem;
import org.apache.pekko.actor.typed.javadsl.AskPattern;
import org.apache.pekko.pattern.Patterns;

/** Adapts the body's own durable receipt to the common physical coordinator.
 * No legacy transaction/receipt is fabricated or written. One retained request
 * and one pinned native consequence prevent a later inspection losing its ack.
 */
final class FrontierV3OwnedBodyConfirmation implements FrontierV3OperationConfirmation.ReceiptBoundary {
    private final FrontierV3ResidentOwners.ResidentHandle resident;
    private final ActorSystem<?> system;
    private final Runnable ready;
    private final Runnable observationReady;
    private final io.farfrontier.palemirror.frontier.v3.model.WorldBounds bounds;
    private final java.util.function.Predicate<ActorBodyOwnerState> supportAdmission;
    private ActorBodyOwnerEvent request;
    private CompletableFuture<PersistentBodyOwner.Receipt> reply;
    private ActorBodyOwnerState acknowledged;
    private CommandId pinned;
    private Throwable failure;
    private long retryAfter;

    FrontierV3OwnedBodyConfirmation(FrontierV3ResidentOwners.ResidentHandle resident, ActorSystem<?> system, Runnable ready, Runnable observationReady,
            io.farfrontier.palemirror.frontier.v3.model.WorldBounds bounds, java.util.function.Predicate<ActorBodyOwnerState> supportAdmission) {
        this.resident = Objects.requireNonNull(resident); this.system = Objects.requireNonNull(system); this.ready = Objects.requireNonNull(ready);
        this.observationReady = Objects.requireNonNull(observationReady);
        this.bounds = Objects.requireNonNull(bounds); this.supportAdmission = Objects.requireNonNull(supportAdmission);
    }
    Optional<ActorBodyOwnerState> current() {
        poll();
        return published();
    }
    Optional<ActorBodyOwnerState> published() {
        var published = resident.bodyView().map(PersistentBodyOwner.Projection::state).orElse(null);
        if (acknowledged == null) return Optional.ofNullable(published);
        if (published == null || acknowledged.sequence() > published.sequence()) return Optional.of(acknowledged);
        if (published.sequence() == acknowledged.sequence() && !published.equals(acknowledged))
            throw new IllegalStateException("same body sequence has conflicting durable publications");
        return Optional.of(published);
    }
    boolean retainsSupport(io.farfrontier.palemirror.frontier.v3.model.BlockPosition source, long tick) {
        var state = published().orElse(null);
        if (state == null || failure != null || state.retainsSupport(source, tick)) return true;
        if (request == null || state.lastAccepted().equals(Optional.of(request))) return false;
        if (state.sequence() != request.predecessorSequence()) return true;
        return state.apply(request, bounds).retainsSupport(source, tick);
    }
    Optional<Throwable> failure() { return Optional.ofNullable(failure); }
    boolean pending() { return request != null; }
    boolean waiting() { poll(); return request != null; }
    boolean pinned() { return pinned != null; }
    @Override public void pin(CommandId id) {
        if (pinned != null && !pinned.equals(id)) throw new IllegalStateException("body already retains another native consequence");
        pinned = Objects.requireNonNull(id);
    }
    @Override public void release(CommandId id) {
        if (pinned != null && !pinned.equals(id)) throw new IllegalArgumentException("foreign body receipt release");
        pinned = null;
    }
    @Override public boolean accepted(CommandId id) {
        return current().flatMap(ActorBodyOwnerState::lastAccepted).filter(event -> event.operation().equals(identity(id))).isPresent();
    }
    @Override public CommandResult submit(CommandId id, SubjectId owner, FrontierPayload consequence) {
        if (!resident.bodyId().subject().equals(owner)) throw new IllegalArgumentException("native consequence names another body owner");
        var state = current().orElseThrow();
        if (!accepted(id)) {
            var observed = consequence;
            if (consequence instanceof io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyDied died) {
                // Native fatality is a retained physical occurrence. An earlier
                // in-flight inspection may commit first; apply that same death
                // to this owner's latest baseline, never replay native death.
                state.body().require(died.body());
                observed = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyDied(died.body(),
                        state.body().location().body(), state.body().location().condition().health(),
                        died.observedBody(), died.expectedExecution(), died.cause());
            }
            change(id, new ActorBodyOwnerEvent.Observed(observed));
        }
        // The common coordinator re-reads accepted(id) on its continuation. An
        // actor ask is not a legacy Accepted transaction or an external effect.
        return new CommandResult.Pending(id, new Revision(state.sequence()), CommandResult.Pending.Reason.DURABILITY);
    }
    boolean change(CommandId id, ActorBodyOwnerEvent.Change change) {
        var state = current().orElseThrow();
        if (accepted(id)) return true;
        if (pinned != null && !pinned.equals(id) || request != null) return false;
        var proposed = new ActorBodyOwnerEvent(resident.bodyId(), identity(id), state.sequence(), change);
        // Physical observations are facts, not a request to move. Prospective
        // virtual transitions must precede or wait for the exact source cut.
        if (!(change instanceof ActorBodyOwnerEvent.Observed) && !supportAdmission.test(state.apply(proposed, bounds))) return false;
        request = proposed;
        send(); return false;
    }
    private UUID identity(CommandId id) {
        return io.farfrontier.palemirror.frontier.v3.model.ownership.BodyOperationIdentity.of(resident.bodyId(), id);
    }
    private void send() {
        var retained = request;
        reply = Patterns.retry(() -> AskPattern.<PersistentBodyOwner.Command, PersistentBodyOwner.Receipt>ask(resident.body(),
                response -> new PersistentBodyOwner.Change(retained, response), Duration.ofSeconds(3), system.scheduler()),
                2, Duration.ofMillis(100), system).toCompletableFuture();
        // A finite transition resumes its exact body. Passive HOT position
        // observations retain the ordinary audit cadence: an acknowledgement
        // must not immediately inspect and write the next moving position.
        var notify = retained.change() instanceof ActorBodyOwnerEvent.Observed observed
                && observed.observation() instanceof io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyInspected inspected
                && inspected.source() == io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyInspected.Source.INDEXED_LIVING
                ? observationReady : ready;
        reply.whenComplete((ignored, error) -> notify.run());
    }
    private void poll() {
        if (request == null) return;
        if (reply == null) {
            if (System.nanoTime() >= retryAfter) send();
            return;
        }
        if (!reply.isDone()) return;
        try {
            var receipt = reply.join();
            if (!receipt.state().body().owner().equals(resident.bodyId())) throw new IllegalStateException("foreign body actor receipt");
            if (receipt.status() != PersistentBodyOwner.Status.COMPLETED || !receipt.state().lastAccepted().equals(Optional.of(request)))
                throw new IllegalStateException("body consequence was not durably accepted: " + receipt.status());
            acknowledged = receipt.state(); request = null; reply = null; failure = null;
        } catch (CompletionException unavailable) {
            // A lost reply never creates a new operation identity or native retry.
            failure = unavailable.getCause(); reply = null; retryAfter = System.nanoTime() + Duration.ofMillis(200).toNanos();
        }
    }
}
