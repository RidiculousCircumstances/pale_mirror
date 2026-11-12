package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.GuardRecruitmentState;
import io.farfrontier.palemirror.frontier.v3.model.security.SecurityEvent;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentSettlementSecurity;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.LongSupplier;
import org.apache.pekko.actor.typed.ActorSystem;
import org.apache.pekko.actor.typed.javadsl.AskPattern;
import org.apache.pekko.pattern.Patterns;

/** The common native coordinator closes against the security owner's actual durable acknowledgement. */
final class FrontierV3OwnedSecurityConfirmation implements FrontierV3OperationConfirmation.ReceiptBoundary {
    private final FrontierV3SecurityOwners.Handle home;
    private final ActorSystem<?> system;
    private final LongSupplier tick;
    private final Runnable ready;
    private GuardRecruitmentState.NativeFact request;
    private CompletableFuture<PersistentSettlementSecurity.Receipt> reply;
    private GuardRecruitmentState acknowledged;
    private CommandId pinned;
    private Throwable failure;
    private long retryAfter;
    FrontierV3OwnedSecurityConfirmation(FrontierV3SecurityOwners.Handle home, ActorSystem<?> system, LongSupplier tick, Runnable ready) {
        this.home = Objects.requireNonNull(home); this.system = Objects.requireNonNull(system); this.tick = Objects.requireNonNull(tick); this.ready = Objects.requireNonNull(ready);
    }
    Optional<Throwable> failure() { return Optional.ofNullable(failure); }
    private Optional<GuardRecruitmentState> current() {
        poll(); var published = home.view().map(PersistentSettlementSecurity.Projection::state).orElse(null);
        if (acknowledged == null) return Optional.ofNullable(published);
        if (published == null || acknowledged.revision() > published.revision()) return Optional.of(acknowledged);
        if (acknowledged.revision() == published.revision() && !acknowledged.equals(published)) throw new IllegalStateException("conflicting security receipt and publication");
        return Optional.of(published);
    }
    boolean available(CommandId id) { return pinned == null || pinned.equals(id); }
    @Override public void pin(CommandId id) {
        if (!available(id)) throw new IllegalStateException("security already retains another physical consequence"); pinned = Objects.requireNonNull(id);
    }
    @Override public void release(CommandId id) {
        if (pinned != null && !pinned.equals(id)) throw new IllegalArgumentException("foreign security receipt release"); pinned = null;
    }
    @Override public boolean accepted(CommandId id) {
        return current().flatMap(GuardRecruitmentState::lastNative).filter(value -> value.id().equals(id)).isPresent();
    }
    @Override public CommandResult submit(CommandId id, SubjectId owner, FrontierPayload consequence) {
        if (!home.owner().subject().equals(owner) || !(consequence instanceof SecurityEvent fact)) throw new IllegalArgumentException("foreign native security consequence");
        var state = current().orElse(null);
        if (state != null && !accepted(id) && request == null) {
            request = new GuardRecruitmentState.NativeFact(id, fact, tick.getAsLong()); send();
        }
        return new CommandResult.Pending(id, new Revision(state == null ? 0 : state.revision()), CommandResult.Pending.Reason.DURABILITY);
    }
    private void send() {
        var retained = request;
        reply = Patterns.retry(() -> AskPattern.<PersistentSettlementSecurity.Command, PersistentSettlementSecurity.Receipt>ask(home.actor(),
                response -> new PersistentSettlementSecurity.ObserveNative(retained, response), Duration.ofSeconds(3), system.scheduler()),
                2, Duration.ofMillis(100), system).toCompletableFuture();
        reply.whenComplete((ignored, error) -> ready.run());
    }
    private void poll() {
        if (request == null) return;
        if (reply == null) { if (System.nanoTime() >= retryAfter) send(); return; }
        if (!reply.isDone()) return;
        try {
            var receipt = reply.join();
            if (receipt.status() != PersistentSettlementSecurity.Status.CURRENT || !receipt.state().owner().equals(home.owner())
                    || !receipt.state().lastNative().equals(Optional.of(request))) throw new IllegalStateException("native security fact was not durably accepted: " + receipt.status());
            acknowledged = receipt.state(); request = null; reply = null; failure = null;
        } catch (CompletionException unavailable) {
            failure = unavailable.getCause(); reply = null; retryAfter = System.nanoTime() + Duration.ofMillis(200).toNanos();
        }
    }
}
