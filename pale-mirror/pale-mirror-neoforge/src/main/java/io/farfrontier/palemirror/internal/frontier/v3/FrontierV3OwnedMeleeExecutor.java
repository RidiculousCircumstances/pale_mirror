package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentExactEquipment;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.*;
import org.apache.pekko.actor.typed.*;
import org.apache.pekko.actor.typed.javadsl.AskPattern;
import org.apache.pekko.pattern.Patterns;

/** Adapts a persistent borrowed weapon's melee intention to the sole native operation executor.
 * Combat permission, activity and body remain facts from their independent owners.
 */
final class FrontierV3OwnedMeleeExecutor {
    record Access(ExactEquipmentState equipment, ActorActuationFacts actor, Optional<CombatOrder> permission, Set<CombatTarget> areaTargets, MeleeRules rules, long tick) {
        Access {
            Objects.requireNonNull(equipment); Objects.requireNonNull(actor); Objects.requireNonNull(permission); areaTargets = Set.copyOf(areaTargets); Objects.requireNonNull(rules);
            if (tick < 0 || !actor.world().equals(equipment.owner().world())) throw new IllegalArgumentException("foreign melee actuation facts");
        }
        boolean admits(MeleeEquipmentUse.Prepared request, Mob fighter, LivingEntity target) {
            var strike = request.strike();
            return equipment.meleeUse().pending().filter(value -> value.request().equals(request) && !value.resolved()).isPresent()
                    && FrontierV3ActorActuation.current(actor, strike.attacker(), fighter)
                    && fighter.isAlive() && target.isAlive() && fighter.hasLineOfSight(target)
                    && FrontierV3OperationEntityParticipant.nativeObject(fighter).identity().incarnation() == request.attackerIncarnation()
                    && FrontierV3CombatExecutor.targetPort(target).identity().incarnation() == strike.targetIncarnation()
                    && FrontierV3ExactItemPresentation.exactMatch(fighter.getMainHandItem(), request.expectedItem())
                    && FrontierV3CombatPresentation.preparationAvailable((ServerLevel) fighter.level(), fighter, strike)
                    && permission.filter(order -> order.current(tick) && order.execution().equals(strike.attacker().execution())
                        && order.revision() == strike.ownerRevision() && order.target().equals(strike.target())
                        && order.weapon().equals(strike.weapon()) && order.profile().equals(strike.actorProfile())
                        && order.permitsStrike(strike.attack())
                        && strike.additional().stream().allMatch(victim -> areaTargets.contains(victim.target()))).isPresent();
        }
    }
    interface Source {
        Optional<Access> current();
        void published(PersistentExactEquipment.Receipt receipt);
        /** Existing navigation/presentation owner supplies guidance; never performs damage here. */
        void guidance(Mob fighter, LivingEntity target, MeleeStrike strike);
        void targetEnded(CombatTarget target);
    }
    enum Step { IDLE, WAITING_FACTS, WAITING_NATIVE, WAITING_CANONICAL, CONFLICT }
    private final CanonicalOwnerId owner;
    private final ActorRef<PersistentExactEquipment.Command> equipment;
    private final ActorSystem<?> system;
    private final Source source;
    private final Runnable ready;
    private final Duration timeout;
    private CompletableFuture<PersistentExactEquipment.Receipt> reply;
    private Throwable failure;

    FrontierV3OwnedMeleeExecutor(CanonicalOwnerId owner, ActorRef<PersistentExactEquipment.Command> equipment,
            ActorSystem<?> system, Source source, Runnable ready, Duration timeout) {
        this.owner = Objects.requireNonNull(owner); this.equipment = Objects.requireNonNull(equipment); this.system = Objects.requireNonNull(system);
        this.source = Objects.requireNonNull(source); this.ready = Objects.requireNonNull(ready); this.timeout = Objects.requireNonNull(timeout);
        if (owner.kind() != CanonicalOwnerId.Kind.EXACT_CUSTODY || timeout.isZero() || timeout.isNegative() || timeout.compareTo(Duration.ofSeconds(10)) > 0)
            throw new IllegalArgumentException("melee executor requires exact resource owner and bounded peer timeout");
    }
    Optional<Throwable> failure() { return Optional.ofNullable(failure); }
    Step advance(ServerLevel level) {
        if (!level.getServer().isSameThread()) throw new IllegalStateException("native melee outside server thread");
        if (reply != null) {
            if (!reply.isDone()) return Step.WAITING_CANONICAL;
            try {
                var receipt = reply.join();
                if (receipt.status() != PersistentExactEquipment.Status.COMPLETED || !receipt.state().owner().equals(owner))
                    throw new IllegalStateException("melee consequence was rejected or replied by another resource owner");
                source.published(receipt); failure = null;
            } catch (CompletionException unavailable) { failure = unavailable.getCause(); return Step.WAITING_CANONICAL; }
            finally { reply = null; }
        }
        var access = source.current().orElse(null);
        if (access == null) return Step.WAITING_FACTS;
        if (!access.equipment().owner().equals(owner)) throw new IllegalArgumentException("foreign melee resource publication");
        var pending = access.equipment().meleeUse().pending().orElse(null);
        if (pending == null) return Step.IDLE;
        if (pending.resolved()) return close(level, pending.observed().orElseThrow());
        var request = pending.request(); var strike = request.strike(); var journal = FrontierV3OperationLedger.get(level);
        var retained = journal.find(FrontierV3OperationReceipt.Protocol.MELEE_ATTACK, strike.owner(), key(request)).orElse(null);
        if (retained != null && !valid(request, retained)) return Step.CONFLICT;
        var actor = level.getEntity(ActorBodyId.entityId(owner.world(), strike.attacker().body().actorId()));
        var opponent = level.getEntity(strike.target().entity());
        if (retained != null && retained.cancelled()) return report(level, request, retained, Optional.of(MeleeOutcome.CANCELLED));
        if (retained != null && retained.applied().equals(retained.declaration().participants())) {
            // A departed/killed target does not invalidate an already witnessed
            // outcome on this exact native source. Current permission is irrelevant
            // to observing history; neither a replacement nor absence supplies it.
            var impact = FrontierV3MinecraftOperation.recoverOutcome(level, retained.ticket())
                    && actor instanceof Mob fighter
                    && FrontierV3OperationEntityParticipant.nativeObject(fighter).identity().incarnation() == request.attackerIncarnation()
                    ? FrontierV3CombatExecutor.observedOutcome((Mob) actor, strike) : Optional.<MeleeOutcome>empty();
            return report(level, request, retained, impact);
        }
        if (!(actor instanceof Mob fighter) || !(opponent instanceof LivingEntity target)) {
            return withdraw(level, request, retained);
        }
        List<FrontierV3MinecraftOperation.Participant> ports;
        FrontierV3OperationReceipt.Declaration declaration;
        if (retained != null) {
            declaration = retained.declaration(); ports = FrontierV3OperationParticipantLookup.current(level, declaration.participants());
            if (ports.isEmpty()) return withdraw(level, request, retained);
        } else {
            // A replacement native body cannot become an old intent's mutation participant.
            var declared = FrontierV3ActorCarrierComposition.declaredBy(fighter).orElse(null);
            if (declared == null || declared.epoch() != strike.attacker().body().physicalEpoch()) return withdraw(level, request, null);
            var participants = new ArrayList<FrontierV3MinecraftOperation.Participant>();
            participants.add(FrontierV3OperationEntityParticipant.current(fighter, declared.epoch()));
            participants.add(FrontierV3CombatExecutor.targetPort(target));
            for (var victim : strike.additional()) {
                var entity = level.getEntity(victim.target().entity());
                if (!(entity instanceof LivingEntity living) || FrontierV3CombatExecutor.targetPort(living).identity().incarnation() != victim.incarnation())
                    return withdraw(level, request, null);
                participants.add(FrontierV3CombatExecutor.targetPort(living));
            }
            ports = List.copyOf(participants);
            declaration = declaration(request);
            if (!ports.stream().map(FrontierV3MinecraftOperation.Participant::identity).collect(java.util.stream.Collectors.toSet()).equals(declaration.participants())) {
                return withdraw(level, request, null);
            }
        }
        FrontierV3CombatTrace.strike(level, fighter, target, strike, "CANONICAL_READY", "PERSISTENT_OWNERS");
        var result = FrontierV3MinecraftOperation.applyDeferred(level, declaration, ports,
                () -> source.current().filter(current -> current.admits(request, fighter, target)).isPresent(),
                FrontierV3CombatExecutor.nativeEffect(level, fighter, target, strike, () -> {
                    var current = source.current().orElseThrow();
                    var admission = FrontierV3CombatExecutor.prepareImpact(level, fighter, target, strike, current.rules(), current.tick());
                    if (FrontierV3CombatPresentation.preparationRetained(level, fighter, strike)) source.guidance(fighter, target, strike);
                    return admission;
                }, () -> source.current().orElseThrow().rules(), () -> source.current().orElseThrow().areaTargets(), source::targetEnded),
                () -> FrontierV3CombatExecutor.observedOutcome(fighter, strike).isPresent());
        FrontierV3CombatTrace.strike(level, fighter, target, strike, "OPERATION", result.status().name());
        if (result.pending()) {
            journal.find(declaration).ifPresent(operation -> journal.notifyWhenDurable(operation.ticket(), ready)); return Step.WAITING_NATIVE;
        }
        var operation = journal.require(result.ticket());
        if (!valid(request, operation)) return Step.CONFLICT;
        if (result.complete()) return report(level, request, operation, FrontierV3CombatExecutor.observedOutcome(fighter, strike));
        if (operation.cancelled()) {
            FrontierV3CombatPresentation.cancel(level, fighter, strike);
            return report(level, request, operation, Optional.of(MeleeOutcome.CANCELLED));
        }
        return report(level, request, operation, Optional.empty());
    }
    private Step withdraw(ServerLevel level, MeleeEquipmentUse.Prepared request, FrontierV3OperationReceipt retained) {
        // The exact original participants survive disappearance/replacement. The
        // common executor durably fences unused authority; an actual/ambiguous
        // attempt still requires its native receipts and is never replayed.
        var cancelled = FrontierV3MinecraftOperation.cancelUnattemptedDeferred(level,
                retained == null ? declaration(request) : retained.declaration());
        if (cancelled.isPresent()) return report(level, request, cancelled.orElseThrow(), Optional.of(MeleeOutcome.CANCELLED));
        return retained == null ? Step.WAITING_NATIVE : report(level, request, retained, Optional.empty());
    }
    private Step report(ServerLevel level, MeleeEquipmentUse.Prepared request, FrontierV3OperationReceipt operation, Optional<MeleeOutcome> outcome) {
        var publisher = new CanonicalOwnerId(owner.world(), CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, request.strike().attacker().body().actorId());
        var status = outcome.isEmpty() ? ExactEquipmentChange.Outcome.AMBIGUOUS
                : outcome.orElseThrow() == MeleeOutcome.CANCELLED ? ExactEquipmentChange.Outcome.UNUSED : ExactEquipmentChange.Outcome.APPLIED;
        var observation = new MeleeEquipmentUse.Observed(request,
                new OwnerOperationId(publisher, OwnerOperationId.Kind.MELEE_EQUIPMENT_OUTCOME, operation.sequence()), status, outcome,
                outcome.map(request::conditionAfter), source.current().orElseThrow().tick(), operation.ticket(), operation.declaration().fingerprint());
        if (source.current().flatMap(value -> value.equipment().meleeUse().pending()).flatMap(MeleeEquipmentUse.Pending::observed)
                .filter(previous -> previous.outcome() == observation.outcome() && previous.impact().equals(observation.impact())
                    && previous.nativeTicket().equals(observation.nativeTicket()) && previous.nativeFingerprint().equals(observation.nativeFingerprint()))
                .isPresent()) return Step.CONFLICT;
        send(level, observation); return status == ExactEquipmentChange.Outcome.AMBIGUOUS ? Step.CONFLICT : Step.WAITING_CANONICAL;
    }
    private Step close(ServerLevel level, MeleeEquipmentUse.Observed observed) {
        var journal = FrontierV3OperationLedger.get(level); var operation = journal.find(observed.nativeTicket()).orElse(null);
        if (operation == null) {
            if (!journal.retired(observed.nativeTicket(), observed.operation().sequence())) {
                if (journal.isDirty() || !journal.durableReady()) {
                    journal.persistAsync(level).whenComplete((ignored, error) -> ready.run()); return Step.WAITING_NATIVE;
                }
                return Step.CONFLICT;
            }
        } else {
            if (!valid(observed.request(), operation) || operation.sequence() != observed.operation().sequence()
                    || !operation.declaration().fingerprint().equals(observed.nativeFingerprint())
                    || (observed.outcome() == ExactEquipmentChange.Outcome.UNUSED) != operation.cancelled()) return Step.CONFLICT;
            if (!FrontierV3MinecraftOperation.recoverOutcome(level, operation.ticket())) return Step.WAITING_NATIVE;
            journal.closeOwner(operation.ticket());
            if (journal.require(operation.ticket()).retirable()) journal.retire(operation.ticket());
        }
        send(level, new MeleeEquipmentUse.Closed(observed, new OwnerOperationId(observed.operation().producer(),
                OwnerOperationId.Kind.MELEE_EQUIPMENT_CLOSED, observed.operation().sequence())));
        return Step.WAITING_CANONICAL;
    }
    private void send(ServerLevel level, ExactEquipmentChange change) {
        reply = FrontierV3OperationLedger.get(level).persistAsync(level).thenCompose(ignored -> Patterns.retry(
                () -> AskPattern.<PersistentExactEquipment.Command, PersistentExactEquipment.Receipt>ask(equipment,
                        response -> new PersistentExactEquipment.Change(change, response), timeout, system.scheduler()),
                2, Duration.ofMillis(50), system)).toCompletableFuture();
        reply.whenComplete((ignored, error) -> ready.run());
    }
    /** Complete immutable native identity captured before the canonical intention.
     * Cancellation uses this same envelope even after either participant disappears.
     */
    static FrontierV3OperationReceipt.Declaration declaration(MeleeEquipmentUse.Prepared request) {
        var strike = request.strike(); var participants = new HashSet<FrontierV3OperationReceipt.Participant>();
        participants.add(new FrontierV3OperationReceipt.Participant(FrontierV3OperationReceipt.Medium.ENTITIES,
                ActorBodyId.entityId(request.target().world(), strike.attacker().body().actorId()).toString(), request.attackerIncarnation()));
        participants.add(targetIdentity(strike.target(), strike.targetIncarnation()));
        strike.additional().forEach(victim -> participants.add(targetIdentity(victim.target(), victim.incarnation())));
        return new FrontierV3OperationReceipt.Declaration(FrontierV3OperationReceipt.Protocol.MELEE_ATTACK,
                strike.owner(), key(request), fingerprint(request), participants);
    }
    private static FrontierV3OperationReceipt.Participant targetIdentity(CombatTarget target, long incarnation) {
        return new FrontierV3OperationReceipt.Participant(switch (target.kind()) {
            case PLAYER -> FrontierV3OperationReceipt.Medium.PLAYER_HEALTH;
            case HOSTILE_MOB -> FrontierV3OperationReceipt.Medium.ENTITIES;
        }, target.entity().toString(), incarnation);
    }
    private static String key(MeleeEquipmentUse.Prepared request) { return "owned-strike-" + request.strike().attemptOrdinal(); }
    private static boolean valid(MeleeEquipmentUse.Prepared request, FrontierV3OperationReceipt operation) {
        return operation.declaration().equals(declaration(request));
    }
    private static String fingerprint(MeleeEquipmentUse.Prepared request) {
        try {
            return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(io.farfrontier.palemirror.frontier.v3.persistence.ExactEquipmentCodec.event(request)));
        } catch (java.security.NoSuchAlgorithmException unavailable) { throw new IllegalStateException("SHA-256 unavailable", unavailable); }
    }
}
