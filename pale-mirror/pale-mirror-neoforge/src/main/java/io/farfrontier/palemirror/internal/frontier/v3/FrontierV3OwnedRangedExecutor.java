package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.ExactEquipmentCodec;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentCombat;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.*;
import org.apache.pekko.actor.typed.*;
import org.apache.pekko.actor.typed.javadsl.AskPattern;
import org.apache.pekko.pattern.Patterns;

/** The existing native shot boundary under independent owners. It does not select
 * targets, move bodies or mutate canonical weapon/ammunition facts.
 */
final class FrontierV3OwnedRangedExecutor {
    record Access(OwnedCombatState combat, Optional<ExactEquipmentState> equipment, Optional<ResourceStockState> stock,
            Optional<ActorActuationFacts> actor, Optional<CombatOrder> permission, boolean stationary, RangedRules rules, long tick) {
        Access {
            Objects.requireNonNull(combat); Objects.requireNonNull(equipment); Objects.requireNonNull(stock);
            Objects.requireNonNull(actor); Objects.requireNonNull(permission); Objects.requireNonNull(rules);
            if (tick < 0) throw new IllegalArgumentException("negative ranged execution time");
        }
        boolean admits(RangedEquipmentUse.Prepared request, Mob fighter, LivingEntity target) {
            return combat.ranged().pending().filter(value -> value.request().equals(request) && value.phase() == OwnedRangedCombat.Phase.READY
                        && value.observed().isEmpty()).isPresent()
                    && peersPrepared(request)
                    && actor.filter(value -> FrontierV3ActorActuation.current(value, request.shot().attacker(), fighter)).isPresent()
                    && fighter.isAlive() && target.isAlive() && !(target instanceof ServerPlayer player && (player.isCreative() || player.isSpectator()))
                    && FrontierV3OperationEntityParticipant.nativeObject(fighter).identity().incarnation() == request.attackerIncarnation()
                    && FrontierV3CombatExecutor.targetPort(target).identity().incarnation() == request.shot().targetIncarnation()
                    && FrontierV3ExactItemPresentation.exactMatch(fighter.getMainHandItem(), request.expectedItem())
                    && stationary && FrontierV3RangedCombatExecutor.ammunitionBefore(fighter, request.shot())
                    // Shared prepare owns the bounded wait for a clear firing lane;
                    // emit rechecks the actual lane immediately before launch.
                    && FrontierV3RangedCombatExecutor.inRange(fighter, target, rules)
                    && permission.filter(order -> order.current(tick) && order.method() == CombatMethod.CROSSBOW
                        && order.execution().equals(request.shot().attacker().execution()) && order.revision() == request.shot().ownerRevision()
                        && order.weapon().equals(request.shot().weapon()) && order.target().equals(request.shot().target())
                        && order.profile().equals(request.shot().actorProfile())
                        && order.engagement().contains(FrontierV3SurfaceObservation.observedBody(fighter).supportingSurface())).isPresent();
        }
        boolean peersPrepared(RangedEquipmentUse.Prepared request) {
            return equipment.filter(value -> value.owner().equals(request.target()) && value.rangedUse().pending()
                        .filter(pending -> pending.request().equals(request) && pending.observed().isEmpty()).isPresent()).isPresent()
                    && stock.filter(value -> value.owner().equals(request.ammunition().target())
                        && Optional.ofNullable(value.pending().get(request.ammunition().access().client()))
                            .filter(pending -> pending.request().equals(request.ammunition()) && pending.observed().isEmpty()).isPresent()).isPresent();
        }
    }
    interface Source {
        Optional<Access> current();
        void published(PersistentCombat.Receipt receipt);
    }
    enum Step { IDLE, WAITING_FACTS, WAITING_PEERS, WAITING_NATIVE, WAITING_CANONICAL, AMBIGUOUS, CONFLICT }
    private final CanonicalOwnerId owner;
    private final ActorRef<PersistentCombat.Command> combat;
    private final ActorSystem<?> system;
    private final Source source;
    private final Runnable ready;
    private CompletableFuture<PersistentCombat.Receipt> reply;
    private RangedEquipmentUse.Observed sent;
    private boolean sentNativeClosure;
    private Throwable failure;

    FrontierV3OwnedRangedExecutor(CanonicalOwnerId owner, ActorRef<PersistentCombat.Command> combat, ActorSystem<?> system, Source source, Runnable ready) {
        this.owner = Objects.requireNonNull(owner); this.combat = Objects.requireNonNull(combat); this.system = Objects.requireNonNull(system);
        this.source = Objects.requireNonNull(source); this.ready = Objects.requireNonNull(ready);
        if (owner.kind() != CanonicalOwnerId.Kind.COMBAT) throw new IllegalArgumentException("ranged executor requires its mechanical combat owner");
    }
    Step advance(ServerLevel level) {
        if (!level.getServer().isSameThread()) throw new IllegalStateException("owned ranged execution outside server thread");
        if (reply != null) {
            if (!reply.isDone()) return Step.WAITING_CANONICAL;
            try {
                var receipt = reply.join();
                if (receipt.status() == PersistentCombat.Status.REFUSED || !receipt.state().owner().equals(owner))
                    throw new IllegalStateException("ranged owner refused its retained native observation or closure");
                source.published(receipt);
                if (sentNativeClosure && sent.ammunition().outcome() == ResourceStockChange.Outcome.APPLIED) {
                    var shot = sent.request().shot();
                    var scope = FrontierV3ActivityTrace.scope(level, sent.request().ammunition().target().subject());
                    io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.record(scope, shot.attacker().execution(), "ammunition",
                            io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.Kind.EVENT, "SHOT_APPLIED", "OWNER_APPLIED",
                            sent.request().operation().toString(), sent.atTick(), receipt.state().revision(), "HOT",
                            Map.of("lot", shot.ammunitionLot().value(), "account", shot.ammunitionAccount().value(), "weapon", shot.weapon().value(),
                                    "weaponDamageBefore", shot.before().damage(), "attempt", shot.attemptOrdinal(), "projectile", shot.projectileId().toString()));
                }
                failure = null; reply = null; sent = null;
            } catch (CompletionException unavailable) {
                failure = unavailable.getCause(); reply = null; send(level, sent, sentNativeClosure); return Step.WAITING_CANONICAL;
            }
        }
        var access = source.current().orElse(null); if (access == null) return Step.WAITING_FACTS;
        if (!access.combat().owner().equals(owner)) throw new IllegalArgumentException("foreign ranged combat publication");
        var journal=FrontierV3OperationLedger.get(level);
        access.combat().ranged().lastClosed().ifPresent(closed->journal.forgetCheckpoint(closed.observed().ammunition().nativeTicket()));
        var pending = access.combat().ranged().pending().orElse(null);
        if (pending == null) return Step.IDLE;
        if (pending.observed().isPresent() && pending.observed().orElseThrow().ammunition().outcome() != ResourceStockChange.Outcome.AMBIGUOUS) {
            if (pending.nativeClosed()) return Step.WAITING_PEERS;
            return closeNative(level, pending.observed().orElseThrow());
        }
        if (pending.phase() == OwnedRangedCombat.Phase.AMMUNITION || pending.phase() == OwnedRangedCombat.Phase.WEAPON) return Step.WAITING_PEERS;
        var request = pending.request(); var shot = request.shot(); var declaration = declaration(request);
        var retained = journal.find(declaration).orElse(null);
        if (retained != null && !retained.declaration().equals(declaration)) return Step.CONFLICT;
        if (retained != null && retained.cancelled()) return report(level, request, retained, ResourceStockChange.Outcome.UNUSED);
        if (retained != null && retained.applied().equals(declaration.participants()))
            // The joint point retained the emission and its outcome together.
            // A later target death or revoked duty cannot permit another launch.
            return report(level, request, journal.require(retained.ticket()), ResourceStockChange.Outcome.APPLIED);
        var entity = level.getEntity(ActorBodyId.entityId(owner.world(), shot.attacker().body().actorId()));
        var opponent = level.getEntity(shot.target().entity());
        if (pending.phase() == OwnedRangedCombat.Phase.WEAPON_REFUSED || !(entity instanceof Mob fighter) || !(opponent instanceof LivingEntity target))
            return withdraw(level, request, retained);
        // A cross-mailbox publication may arrive after the durable combat ACK.
        // Missing peer/body facts are a wait, not proof that the shot was revoked.
        if (!access.peersPrepared(request)) return Step.WAITING_PEERS;
        if (access.actor().isEmpty()) return Step.WAITING_FACTS;
        var carrier = FrontierV3ActorCarrierComposition.declaredBy(fighter).orElse(null);
        if (carrier == null || carrier.epoch() != shot.attacker().body().physicalEpoch()
                || FrontierV3OperationEntityParticipant.nativeObject(fighter).identity().incarnation() != request.attackerIncarnation())
            return withdraw(level, request, retained);
        var ports = List.of(FrontierV3OperationEntityParticipant.current(fighter, carrier.epoch()));
        if (!ports.stream().map(FrontierV3MinecraftOperation.Participant::identity).collect(java.util.stream.Collectors.toSet()).equals(declaration.participants()))
            return withdraw(level, request, retained);
        var result = FrontierV3MinecraftOperation.apply(level, declaration, ports,
                () -> source.current().filter(current -> current.admits(request, fighter, target)).isPresent(),
                new FrontierV3NativeEffect(() -> FrontierV3RangedCombatExecutor.prepare(level, fighter, target, shot, access.rules()),
                    () -> FrontierV3RangedCombatExecutor.emit(level, fighter, target, shot, access.rules(), FrontierV3RangedCombatExecutor.slot(shot.binding().address()))),
                () -> FrontierV3RangedCombatExecutor.emitted(fighter, shot)
                    && FrontierV3RangedCombatExecutor.ammunitionCount(fighter, shot, shot.binding().quantity() - 1)
                    && FrontierV3ExactItemPresentation.exactMatch(fighter.getMainHandItem(), request.expectedItem().withCondition(request.conditionAfter(ResourceStockChange.Outcome.APPLIED))));
        if (result.pending()) return Step.WAITING_NATIVE;
        var operation = journal.require(result.ticket());
        if (!operation.declaration().equals(declaration)) return Step.CONFLICT;
        if (result.complete()) return report(level, request, operation, ResourceStockChange.Outcome.APPLIED);
        if (operation.cancelled()) { clearOwnPreparation(fighter, request); return report(level, request, operation, ResourceStockChange.Outcome.UNUSED); }
        return report(level, request, operation, ResourceStockChange.Outcome.AMBIGUOUS);
    }
    private Step withdraw(ServerLevel level, RangedEquipmentUse.Prepared request, FrontierV3OperationReceipt retained) {
        var journal=FrontierV3OperationLedger.get(level);var declaration=retained==null?declaration(request):retained.declaration();
        if(!journal.canPrepare(declaration))return Step.WAITING_NATIVE;
        var operation=journal.prepare(declaration);
        if(journal.sealUnattemptedCancellation(operation.ticket())) {
            var entity = level.getEntity(ActorBodyId.entityId(owner.world(), request.shot().attacker().body().actorId()));
            if (entity instanceof Mob fighter) clearOwnPreparation(fighter, request);
            return report(level, request, journal.require(operation.ticket()), ResourceStockChange.Outcome.UNUSED);
        }
        return report(level, request, operation, ResourceStockChange.Outcome.AMBIGUOUS);
    }
    private static void clearOwnPreparation(Mob fighter, RangedEquipmentUse.Prepared request) {
        if (FrontierV3OperationEntityParticipant.nativeObject(fighter).identity().incarnation() == request.attackerIncarnation()
                && FrontierV3RangedCombatExecutor.preparationRetained(fighter, request.shot()))
            FrontierV3RangedCombatExecutor.clearUnlaunchedCharge(fighter, request.shot().weapon());
    }
    private Step report(ServerLevel level, RangedEquipmentUse.Prepared request, FrontierV3OperationReceipt operation, ResourceStockChange.Outcome outcome) {
        var journal=FrontierV3OperationLedger.get(level);var retained=journal.checkpointResult(operation.ticket()).orElse(null);
        if(outcome!=ResourceStockChange.Outcome.AMBIGUOUS) {
            int code=outcome==ResourceStockChange.Outcome.APPLIED?1:2;
            if(retained==null) {
                retained=new FrontierV3OperationLedger.CheckpointResult(code,level.getGameTime());journal.retainCheckpointResult(operation.ticket(),retained);
            } else if(retained.code()!=code)throw new IllegalStateException("ranged outcome changed under the same launch");
        }
        var current = source.current().flatMap(value -> value.combat().ranged().pending()).flatMap(OwnedRangedCombat.Pending::observed);
        if (current.filter(value -> value.ammunition().outcome() == outcome && value.ammunition().nativeTicket().equals(operation.ticket())
                && value.ammunition().nativeFingerprint().equals(operation.declaration().fingerprint())).isPresent())
            return outcome == ResourceStockChange.Outcome.AMBIGUOUS ? Step.AMBIGUOUS : Step.WAITING_CANONICAL;
        var publisher = new CanonicalOwnerId(owner.world(), CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, request.shot().attacker().body().actorId());
        var ammunition = new ResourceStockChange.Observed(request.ammunition(), new OwnerOperationId(publisher, OwnerOperationId.Kind.RESOURCE_OUTCOME, operation.sequence()),
                outcome, outcome == ResourceStockChange.Outcome.APPLIED ? request.ammunition().remaining() : List.of(), List.of(), operation.ticket(), operation.declaration().fingerprint());
        var observed = new RangedEquipmentUse.Observed(request, new OwnerOperationId(publisher, OwnerOperationId.Kind.RANGED_EQUIPMENT_OUTCOME, operation.sequence()),
                ammunition, retained==null?level.getGameTime():retained.atTick());
        if(FrontierV3OwnedResultControl.combatHeld(level.getServer()))return Step.WAITING_CANONICAL;
        send(level, observed, false); return outcome == ResourceStockChange.Outcome.AMBIGUOUS ? Step.AMBIGUOUS : Step.WAITING_CANONICAL;
    }
    private Step closeNative(ServerLevel level, RangedEquipmentUse.Observed observed) {
        var journal = FrontierV3OperationLedger.get(level); var operation = journal.find(observed.ammunition().nativeTicket()).orElse(null);
        if (operation == null) return Step.CONFLICT;
        if (!operation.declaration().equals(declaration(observed.request())) || operation.sequence() != observed.operation().sequence()
                    || !operation.declaration().fingerprint().equals(observed.ammunition().nativeFingerprint())
                    || (observed.ammunition().outcome() == ResourceStockChange.Outcome.UNUSED) != operation.cancelled()) return Step.CONFLICT;
        var expected=new FrontierV3OperationLedger.CheckpointResult(observed.ammunition().outcome()==ResourceStockChange.Outcome.APPLIED?1:2,observed.atTick());
        if(!journal.checkpointResult(operation.ticket()).equals(Optional.of(expected)))return Step.CONFLICT;
        if (!FrontierV3MinecraftOperation.recoverOutcome(level, operation.ticket())) return Step.WAITING_NATIVE;
        journal.closeOwner(operation.ticket());
        send(level, observed, true); return Step.WAITING_CANONICAL;
    }
    private void send(ServerLevel level, RangedEquipmentUse.Observed observed, boolean nativeClosure) {
        sent = Objects.requireNonNull(observed); sentNativeClosure = nativeClosure;
        reply = Patterns.retry(
                () -> AskPattern.<PersistentCombat.Command, PersistentCombat.Receipt>ask(combat,
                    response -> nativeClosure ? new PersistentCombat.RangedNativeClosed(observed, response) : new PersistentCombat.RangedOutcome(observed, response),
                    Duration.ofSeconds(3), system.scheduler()), 2, Duration.ofMillis(50), system).toCompletableFuture();
        reply.whenComplete((ignored, error) -> ready.run());
    }
    static FrontierV3OperationReceipt.Declaration declaration(RangedEquipmentUse.Prepared request) {
        String fingerprint;
        try { fingerprint = HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(ExactEquipmentCodec.event(request))); }
        catch (java.security.NoSuchAlgorithmException unavailable) { throw new IllegalStateException("SHA-256 unavailable", unavailable); }
        var participant = new FrontierV3OperationReceipt.Participant(FrontierV3OperationReceipt.Medium.ENTITIES,
                ActorBodyId.entityId(request.target().world(), request.shot().attacker().body().actorId()).toString(), request.attackerIncarnation());
        return new FrontierV3OperationReceipt.Declaration(FrontierV3OperationReceipt.Protocol.OWNED_RANGED_SHOT, request.shot().owner(),
                "owned-shot-" + request.shot().attemptOrdinal(), fingerprint, Set.of(participant));
    }
}
