package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentResidentAuthority;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import org.apache.pekko.actor.typed.ActorRef;
import org.apache.pekko.actor.typed.ActorSystem;
import org.apache.pekko.actor.typed.javadsl.AskPattern;
import org.apache.pekko.pattern.Patterns;

/** Physical half of a retained authority handoff. No business completion, body replacement or legacy canonical state. */
final class FrontierV3OwnedActorHandoff {
    record Access(ResidentAuthorityState authority, ActorBodyOwnerState body) {
        Access {
            Objects.requireNonNull(authority); Objects.requireNonNull(body);
            if (body.body().owner().kind() != CanonicalOwnerId.Kind.PHYSICAL_EXECUTION
                    || !authority.owner().world().equals(body.body().owner().world()) || !authority.owner().subject().equals(body.body().owner().subject()))
                throw new IllegalArgumentException("handoff requires this resident's exact activity and body owners");
        }
        ActorActuationFacts facts() {
            var physical = body.body(); var person = physical.owner().subject();
            return ActorActuationFacts.owned(physical.owner(), physical.location(),
                    Optional.ofNullable(physical.recovery().current().get(ActorBodyId.recoveryBindingId(person))), authority);
        }
    }
    interface Source {
        Optional<Access> current();
        default Optional<ActorColdTravel.Vacancy> cold(ServerLevel level, Access access) { return Optional.empty(); }
    }
    enum Step { IDLE, WAITING_FACTS, WAITING_ACTIVITY, WAITING_EFFECTS, WAITING_NATIVE, WAITING_CANONICAL, PROGRESSED, SUPERSEDED, FAILED }
    private final CanonicalOwnerId owner;
    private final ActorRef<PersistentResidentAuthority.Command> authority;
    private final ActorSystem<?> system;
    private final Source source;
    private final Runnable ready;
    private final Duration timeout;
    private ResidentAuthorityChange.Checkpoint checkpoint;
    private CompletableFuture<Long> durable;
    private CompletableFuture<PersistentResidentAuthority.Receipt> reply;
    private Throwable failure;
    Optional<Throwable> failure() { return Optional.ofNullable(failure); }
    FrontierV3OwnedActorHandoff(CanonicalOwnerId physicalOwner, ActorRef<PersistentResidentAuthority.Command> authority,
            ActorSystem<?> system, Source source, Runnable ready, Duration timeout) {
        owner = Objects.requireNonNull(physicalOwner); this.authority = Objects.requireNonNull(authority); this.system = Objects.requireNonNull(system);
        this.source = Objects.requireNonNull(source); this.ready = Objects.requireNonNull(ready); this.timeout = Objects.requireNonNull(timeout);
        if (owner.kind() != CanonicalOwnerId.Kind.PHYSICAL_EXECUTION || timeout.isZero() || timeout.isNegative() || timeout.compareTo(Duration.ofSeconds(10)) > 0)
            throw new IllegalArgumentException("physical handoff requires its owner and bounded peer timeout");
    }
    Step advance(ServerLevel level) {
        if (!level.getServer().isSameThread()) throw new IllegalStateException("physical handoff outside Minecraft thread");
        if (reply != null) {
            if (!reply.isDone()) return Step.WAITING_CANONICAL;
            PersistentResidentAuthority.Receipt result;
            try { result = reply.join(); failure = null; }
            catch (java.util.concurrent.CompletionException unavailable) { failure = unavailable.getCause(); return Step.FAILED; }
            finally { reply = null; checkpoint = null; }
            if (!result.state().owner().world().equals(owner.world()) || !result.state().owner().subject().equals(owner.subject()))
                throw new IllegalStateException("physical checkpoint replied for another resident");
            return result.status() == PersistentResidentAuthority.Status.REJECTED ? Step.SUPERSEDED : Step.PROGRESSED;
        }
        var access = source.current().orElse(null);
        if (access == null) return Step.WAITING_FACTS;
        if (!access.body().body().owner().equals(owner)) throw new IllegalArgumentException("foreign physical handoff source");
        var pending = access.authority().pending().orElse(null);
        if (pending == null || pending.physicalReady()) { checkpoint = null; durable = null; return Step.IDLE; }
        if (!pending.activityReady()) return Step.WAITING_ACTIVITY;
        var facts = access.facts(); var binding = facts.body().orElse(null);
        if (access.body().travel().isPresent()) return Step.WAITING_FACTS;
        var entity = level.getEntity(ActorBodyId.entityId(owner.world(), owner.subject()));
        var journal = FrontierV3OperationLedger.get(level);
        Mob body = null; ActorBodyId bodyId = null;
        if (binding == null) {
            var proof = source.cold(level, access);
            if (entity != null || proof.isEmpty()) return Step.WAITING_FACTS;
            proof.orElseThrow().require(access.body().body());
            if (!FrontierV3AmbientCarrierLedger.get(level, owner.world()).prepareActorDurable(level, owner.world(), owner.subject())) return Step.WAITING_NATIVE;
        } else {
            bodyId = new ActorBodyId(owner.subject(), binding.authorityEpoch());
            if (!(entity instanceof Mob nativeBody) || !FrontierV3ActorActuation.currentBody(facts, bodyId, nativeBody)) return Step.WAITING_FACTS;
            body = nativeBody;
        }
        if (journal.hasOpenEntity(ActorBodyId.entityId(owner.world(), owner.subject()))) return Step.WAITING_EFFECTS;
        var expected = new ResidentAuthorityChange.Checkpoint(pending.change(), ResidentAuthorityChange.Party.PHYSICAL, owner);
        if (!expected.equals(checkpoint)) { checkpoint = expected; durable = null; }
        if (durable == null) {
            if (body != null && !FrontierV3GoalNavigation.retireIncarnation(body, bodyId)) return Step.WAITING_FACTS;
            durable = journal.persistAsync(level); durable.whenComplete((ignored, failure) -> ready.run());
            return Step.WAITING_NATIVE;
        }
        if (!durable.isDone()) return Step.WAITING_NATIVE;
        try { durable.join(); failure = null; }
        catch (java.util.concurrent.CompletionException unavailable) { failure = unavailable.getCause(); return Step.FAILED; }
        finally { durable = null; }
        // All owner/body/effect checks above are repeated on the Minecraft thread
        // after the native force. The receiver independently checks the same pending handoff.
        var acknowledgement = checkpoint;
        reply = Patterns.retry(() -> AskPattern.<PersistentResidentAuthority.Command, PersistentResidentAuthority.Receipt>ask(authority,
                response -> new PersistentResidentAuthority.Checkpoint(acknowledgement, response), timeout, system.scheduler()),
                2, Duration.ofMillis(50), system).toCompletableFuture();
        reply.whenComplete((ignored, failure) -> ready.run()); return Step.WAITING_CANONICAL;
    }
}
