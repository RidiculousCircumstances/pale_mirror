package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.ExactEquipmentCodec;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentExactEquipment;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import org.apache.pekko.actor.typed.ActorSystem;
import org.apache.pekko.actor.typed.javadsl.AskPattern;

/** Independent item confirmation around the existing native slot-to-drop operation. */
final class FrontierV3OwnedEquipmentDeath {
    private static final ActorItemSlot.Hand HAND = new ActorItemSlot.Hand(ActorContainerItemOrder.Hand.MAIN);
    private final FrontierV3SecurityOwners.EquipmentHandle resource;
    private final ActorSystem<?> system;
    private final Runnable ready;
    private CompletableFuture<PersistentExactEquipment.Receipt> reply;
    private ExactEquipmentChange sent;
    FrontierV3OwnedEquipmentDeath(FrontierV3SecurityOwners.EquipmentHandle resource, ActorSystem<?> system, Runnable ready) {
        this.resource = resource; this.system = system; this.ready = ready;
    }
    boolean advance(ServerLevel level, ActorBodyDied death, FrontierV3OperationReceipt fatality) {
        if (reply != null) {
            if (!reply.isDone()) return false;
            var completed = reply; reply = null;
            try {
                var receipt = completed.join();
                resource.published(new PersistentExactEquipment.Projection(receipt.state().revision(), receipt.state()));
                if (receipt.status() != PersistentExactEquipment.Status.COMPLETED) {
                    if (sent instanceof EquipmentDeath.Prepared) { sent = null; return false; } // A stale preparation produced no native effect.
                    throw new IllegalStateException("equipment death consequence refused: " + receipt.status());
                }
                sent = null;
            } catch (CompletionException unavailable) {
                // The peer may have accepted this intention before its reply was lost.
                // Retry its immutable birth/fatality envelope, never choose another carrier incarnation.
                send(level, sent); return false;
            }
        }
        var state = resource.state().orElse(null); if (state == null || resource.failed()) return false;
        var done = state.death().lastClosed().filter(value -> value.observed().request().death().equals(death)
                && value.observed().request().fatalityTicket().equals(fatality.ticket()));
        if (done.isPresent()) return true;
        var pending = state.death().pending().orElse(null);
        if (pending != null) {
            if (!pending.request().death().equals(death) || !pending.request().fatalityTicket().equals(fatality.ticket())) throw new IllegalStateException("another equipment death is pending");
            if (pending.observed().isPresent()) return close(level, pending.observed().orElseThrow());
            return apply(level, pending.request());
        }
        if (state.retired() || state.groundLoss().pending().isPresent() || state.transfer().isPresent() || state.combatPending()) return false;
        var entity = level.getEntity(ActorBodyId.entityId(resource.owner.world(), death.body().actorId()));
        if (!(entity instanceof Mob corpse) || corpse.isAlive() || !FrontierV3ExactItemPresentation.exactMatch(corpse.getMainHandItem(), state.item())) return false;
        var source = FrontierV3OperationEntityParticipant.current(corpse, death.body().physicalEpoch());
        if (!fatality.declaration().participants().equals(Set.of(source.identity()))
                || !FrontierV3NativeOperationMarkers.contains(corpse.getPersistentData(), fatality.nativeReceipt(source.identity()))) return false;
        // Retain the exact detached birth incarnation before the item intention is accepted.
        var carrier = UUID.nameUUIDFromBytes((resource.owner.world().value() + "/death/" + fatality.ticket() + "/" + state.item().id().value()).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        if (level.getEntity(carrier) != null) throw new IllegalStateException("unadmitted equipment death carrier already exists");
        var drop = new ItemEntity(level, corpse.getX(), corpse.getY() + .25, corpse.getZ(), corpse.getMainHandItem().copy()); drop.setUUID(carrier);
        var destination = FrontierV3OperationEntityParticipant.birth(drop);
        var publisher = new CanonicalOwnerId(resource.owner.world(), CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, death.body().actorId());
        send(level, new EquipmentDeath.Prepared(resource.owner, new OwnerOperationId(publisher, OwnerOperationId.Kind.EQUIPMENT_DEATH_PREPARE, fatality.sequence()),
                state.revision(), state.item(), state.reservation().orElseThrow().operation(), death, fatality.ticket(), source.identity().incarnation(), carrier,
                destination.identity().incarnation(), new BodyPosition(corpse.getBlockX(), corpse.getBlockY(), corpse.getBlockZ())));
        return false;
    }
    private boolean apply(ServerLevel level, EquipmentDeath.Prepared request) {
        var journal = FrontierV3OperationLedger.get(level); var declaration = declaration(request); var operation = journal.find(declaration).orElse(null);
        if (operation != null) {
            if (operation.cancelled()) return false; // A refusal is not a drop or permission to fabricate its replacement.
            if (FrontierV3MinecraftOperation.recoverOutcome(level, operation.ticket())) {
                operation = journal.require(operation.ticket());
                if (operation.applied().equals(declaration.participants())) { observe(level, request, operation); return false; }
            }
            if (!journal.unattempted(operation.ticket())) return false; // Ambiguous partial effects never replay.
        }
        var entity = level.getEntity(ActorBodyId.entityId(request.target().world(), request.death().body().actorId()));
        if (!(entity instanceof Mob corpse) || corpse.isAlive() || level.getEntity(request.carrier()) != null
                || !FrontierV3ExactItemPresentation.exactMatch(corpse.getMainHandItem(), request.expectedItem())) return false;
        var source = FrontierV3OperationEntityParticipant.current(corpse, request.death().body().physicalEpoch());
        if (source.identity().incarnation() != request.sourceIncarnation()) return false;
        var before = corpse.getMainHandItem().copy(); var stack = before.copy(); FrontierV3ExactItemPresentation.bindWorldCarrier(stack, request.carrier());
        FrontierV3OwnedExactAddress.bind(stack,request.target());
        var p = request.position(); var drop = new ItemEntity(level, p.x() + .5, p.y() + .25, p.z() + .5, stack); drop.setUUID(request.carrier()); drop.setDefaultPickUpDelay();
        drop.getPersistentData().putLong(FrontierV3NativeOperationMarkers.LIFETIME, request.carrierIncarnation());
        var destination = FrontierV3OperationEntityParticipant.birth(drop); var after = drop.getItem().copy();
        var result = FrontierV3MinecraftOperation.applyDeferred(level, declaration, List.of(source, destination),
                () -> current(request) && !corpse.isAlive() && ItemStack.matches(before, corpse.getMainHandItem()) && level.getEntity(request.carrier()) == null,
                FrontierV3EntityResourceDropOperation.effect(level, corpse, HAND, before, drop),
                () -> FrontierV3EntityResourceDropOperation.completed(level, corpse, HAND, drop, after));
        if (result.pending()) journal.find(declaration).ifPresent(value -> journal.notifyWhenDurable(value.ticket(), ready));
        if (result.complete() && FrontierV3MinecraftOperation.recoverOutcome(level, result.ticket())) observe(level, request, journal.require(result.ticket()));
        return false;
    }
    private boolean current(EquipmentDeath.Prepared request) {
        return resource.state().flatMap(value -> value.death().pending()).filter(value -> value.request().equals(request) && value.observed().isEmpty()).isPresent();
    }
    private void observe(ServerLevel level, EquipmentDeath.Prepared request, FrontierV3OperationReceipt operation) {
        send(level, new EquipmentDeath.Observed(request, new OwnerOperationId(request.operation().producer(), OwnerOperationId.Kind.EQUIPMENT_DEATH_OUTCOME, operation.sequence()),
                operation.ticket(), operation.declaration().fingerprint()));
    }
    private boolean close(ServerLevel level, EquipmentDeath.Observed observed) {
        var journal = FrontierV3OperationLedger.get(level); var operation = journal.find(observed.nativeTicket()).orElse(null);
        if (operation == null) {
            if (!journal.retired(observed.nativeTicket(), observed.operation().sequence())) {
                if (!journal.isDirty() && journal.durableReady()) throw new IllegalStateException("equipment death lost its durable native history");
                journal.persistAsync(level).whenComplete((ignored, error) -> ready.run()); return false;
            }
        } else {
            if (!operation.declaration().equals(declaration(observed.request())) || operation.sequence() != observed.operation().sequence()
                    || !operation.declaration().fingerprint().equals(observed.nativeFingerprint()) || operation.cancelled()) throw new IllegalStateException("equipment death lost its exact drop receipt");
            if (!FrontierV3MinecraftOperation.recoverOutcome(level, operation.ticket())) return false;
            journal.closeOwner(operation.ticket()); if (journal.require(operation.ticket()).retirable()) journal.retire(operation.ticket());
        }
        send(level, new EquipmentDeath.Closed(observed,
                new OwnerOperationId(observed.operation().producer(), OwnerOperationId.Kind.EQUIPMENT_DEATH_CLOSED, observed.operation().sequence())));
        return false;
    }
    private void send(ServerLevel level, ExactEquipmentChange change) {
        sent = Objects.requireNonNull(change);
        reply = change instanceof EquipmentDeath.Prepared ? ask(change).toCompletableFuture()
                : FrontierV3OperationLedger.get(level).persistAsync(level).thenCompose(ignored -> ask(change)).toCompletableFuture();
        reply.whenComplete((ignored, error) -> ready.run());
    }
    private CompletionStage<PersistentExactEquipment.Receipt> ask(ExactEquipmentChange change) {
        return AskPattern.ask(resource.actor, response -> new PersistentExactEquipment.Change(change, response), Duration.ofSeconds(3), system.scheduler());
    }
    private static FrontierV3OperationReceipt.Declaration declaration(EquipmentDeath.Prepared request) {
        String hash;
        try { hash = HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(ExactEquipmentCodec.event(request))); }
        catch (java.security.NoSuchAlgorithmException unavailable) { throw new IllegalStateException(unavailable); }
        return new FrontierV3OperationReceipt.Declaration(FrontierV3OperationReceipt.Protocol.ENTITY_RESOURCE_DROP, request.target().subject(),
                "owned-death:" + request.fatalityTicket(), hash, Set.of(
                    new FrontierV3OperationReceipt.Participant(FrontierV3OperationReceipt.Medium.ENTITIES, ActorBodyId.entityId(request.target().world(), request.death().body().actorId()).toString(), request.sourceIncarnation()),
                    new FrontierV3OperationReceipt.Participant(FrontierV3OperationReceipt.Medium.ENTITIES, request.carrier().toString(), request.carrierIncarnation())));
    }
}
