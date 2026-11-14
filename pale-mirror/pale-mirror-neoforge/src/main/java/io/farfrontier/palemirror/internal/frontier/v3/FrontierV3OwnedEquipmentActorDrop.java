package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.ExactEquipmentCodec;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentExactEquipment;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Predicate;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import org.apache.pekko.actor.typed.ActorSystem;
import org.apache.pekko.actor.typed.javadsl.AskPattern;

/** Native continuation of an already retained living borrower's return disposition. */
final class FrontierV3OwnedEquipmentActorDrop {
    private static final ActorItemSlot.Hand HAND=new ActorItemSlot.Hand(ActorContainerItemOrder.Hand.MAIN);
    private final FrontierV3SecurityOwners.EquipmentHandle resource;
    private final ActorSystem<?> system;
    private final Runnable ready;
    private final Predicate<EquipmentActorDrop.Prepared> permitted;
    private CompletableFuture<PersistentExactEquipment.Receipt> reply;
    private ExactEquipmentChange sent;
    FrontierV3OwnedEquipmentActorDrop(FrontierV3SecurityOwners.EquipmentHandle resource,ActorSystem<?> system,Runnable ready,Predicate<EquipmentActorDrop.Prepared> permitted) {
        this.resource=resource;this.system=system;this.ready=ready;this.permitted=permitted;
    }
    void advance(ServerLevel level) {
        if(reply!=null) {
            if(!reply.isDone())return;var completed=reply;reply=null;
            try {
                var receipt=completed.join();resource.published(new PersistentExactEquipment.Projection(receipt.state().revision(),receipt.state()));
                if(receipt.status()!=PersistentExactEquipment.Status.COMPLETED)throw new IllegalStateException("retained actor drop consequence refused");
                sent=null;
            }catch(CompletionException unavailable){send(level,sent);return;}
        }
        var state=resource.state().orElse(null);if(state==null || resource.failed())return;
        var pending=state.actorDrop().pending().orElse(null);if(pending==null)return;
        if(pending.observed().filter(value->value.outcome()!=ExactEquipmentChange.Outcome.AMBIGUOUS).isPresent()) {
            close(level,pending.observed().orElseThrow());return;
        }
        var request=pending.request();var declaration=declaration(request);var journal=FrontierV3OperationLedger.get(level);
        var operation=journal.find(declaration).orElse(null);
        if(operation==null) {
            if(!journal.canPrepare(declaration))return;
            operation=journal.prepare(declaration);
        }
        if(operation.cancelled()){observe(level,request,operation,ExactEquipmentChange.Outcome.UNUSED);return;}
        if(FrontierV3MinecraftOperation.recoverOutcome(level,operation.ticket())) {
            operation=journal.require(operation.ticket());
            if(operation.applied().equals(declaration.participants())){observe(level,request,operation,ExactEquipmentChange.Outcome.APPLIED);return;}
        }
        if(!journal.unattempted(operation.ticket())) {
            if(journal.isDirty() || !journal.durableReady())journal.persistAsync(level).whenComplete((ignored,error)->ready.run());
            return; // An uncertain attempt never authorizes a second carrier.
        }
        if(!eligible(level,request)) {
            FrontierV3MinecraftOperation.cancelUnattemptedDeferred(level,declaration)
                    .ifPresent(cancelled->observe(level,request,cancelled,ExactEquipmentChange.Outcome.UNUSED));
            return;
        }
        var actor=(Mob)level.getEntity(ActorBodyId.entityId(request.target().world(),request.actuation().body().actorId()));
        var source=FrontierV3OperationEntityParticipant.current(actor,request.actuation().body().physicalEpoch());
        var before=actor.getMainHandItem().copy();var stack=before.copy();FrontierV3ExactItemPresentation.bindWorldCarrier(stack,request.carrier());
        FrontierV3OwnedExactAddress.bind(stack,request.target());
        var p=request.position();var drop=new ItemEntity(level,p.x()+.5,p.y()+.25,p.z()+.5,stack);drop.setUUID(request.carrier());drop.setDefaultPickUpDelay();
        drop.getPersistentData().putLong(FrontierV3NativeOperationMarkers.LIFETIME,request.carrierIncarnation());
        var destination=FrontierV3OperationEntityParticipant.birth(drop);var after=drop.getItem().copy();
        var result=FrontierV3MinecraftOperation.applyDeferred(level,declaration,List.of(source,destination),
                ()->eligible(level,request) && ItemStack.matches(before,actor.getMainHandItem()),
                FrontierV3EntityResourceDropOperation.effect(level,actor,HAND,before,drop),
                ()->FrontierV3EntityResourceDropOperation.completed(level,actor,HAND,drop,after));
        journal.find(declaration).ifPresent(value->journal.notifyWhenDurable(value.ticket(),ready));
        if(result.complete())ready.run();
    }
    private boolean eligible(ServerLevel level,EquipmentActorDrop.Prepared request) {
        if(!permitted.test(request) || level.getEntity(request.carrier())!=null)return false;
        var entity=level.getEntity(ActorBodyId.entityId(request.target().world(),request.actuation().body().actorId()));
        if(!(entity instanceof Mob actor) || !actor.isAlive() || !FrontierV3ExactItemPresentation.exactMatch(actor.getMainHandItem(),request.expectedItem())
                || !request.position().equals(new BodyPosition(actor.getBlockX(),actor.getBlockY(),actor.getBlockZ()))
                || FrontierV3OperationEntityParticipant.current(actor,request.actuation().body().physicalEpoch()).identity().incarnation()!=request.sourceIncarnation())return false;
        return resource.state().flatMap(state->state.actorDrop().pending()).filter(pending->pending.request().equals(request)
                && pending.observed().isEmpty()).isPresent();
    }
    private void observe(ServerLevel level,EquipmentActorDrop.Prepared request,FrontierV3OperationReceipt operation,ExactEquipmentChange.Outcome outcome) {
        send(level,new EquipmentActorDrop.Observed(request,new OwnerOperationId(EquipmentGroundPickup.publisher(request.target()),
                OwnerOperationId.Kind.EQUIPMENT_ACTOR_DROP_OUTCOME,operation.sequence()),outcome,operation.ticket(),operation.declaration().fingerprint()));
    }
    private void close(ServerLevel level,EquipmentActorDrop.Observed observed) {
        var journal=FrontierV3OperationLedger.get(level);var operation=journal.find(observed.nativeTicket()).orElse(null);
        if(operation==null) {
            if(!journal.retired(observed.nativeTicket(),observed.operation().sequence())) {
                if(journal.isDirty() || !journal.durableReady())journal.persistAsync(level).whenComplete((ignored,error)->ready.run());
                return;
            }
        }else {
            if(!operation.declaration().equals(declaration(observed.request())) || operation.sequence()!=observed.operation().sequence()
                    || !operation.declaration().fingerprint().equals(observed.nativeFingerprint())
                    || operation.cancelled()!=(observed.outcome()==ExactEquipmentChange.Outcome.UNUSED))throw new IllegalStateException("foreign actor drop native receipt");
            if(!operation.cancelled() && !FrontierV3MinecraftOperation.recoverOutcome(level,operation.ticket()))return;
            journal.closeOwner(operation.ticket());if(journal.require(operation.ticket()).retirable())journal.retire(operation.ticket());
        }
        send(level,new EquipmentActorDrop.Closed(observed,new OwnerOperationId(observed.operation().producer(),OwnerOperationId.Kind.EQUIPMENT_ACTOR_DROP_CLOSED,observed.operation().sequence())));
    }
    private void send(ServerLevel level,ExactEquipmentChange change) {
        sent=Objects.requireNonNull(change);
        reply=FrontierV3OperationLedger.get(level).persistAsync(level).thenCompose(ignored->AskPattern.<PersistentExactEquipment.Command,PersistentExactEquipment.Receipt>ask(resource.actor,
                response->new PersistentExactEquipment.Change(change,response),Duration.ofSeconds(3),system.scheduler())).toCompletableFuture();
        reply.whenComplete((ignored,error)->ready.run());
    }
    private static FrontierV3OperationReceipt.Declaration declaration(EquipmentActorDrop.Prepared request) {
        String hash;
        try{hash=HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(ExactEquipmentCodec.event(request)));}
        catch(java.security.NoSuchAlgorithmException missing){throw new IllegalStateException(missing);}
        return new FrontierV3OperationReceipt.Declaration(FrontierV3OperationReceipt.Protocol.OWNED_ACTOR_EQUIPMENT_DROP,request.target().subject(),
                "owned-return-disposal:"+request.operation().sequence(),hash,Set.of(
                    new FrontierV3OperationReceipt.Participant(FrontierV3OperationReceipt.Medium.ENTITIES,ActorBodyId.entityId(request.target().world(),request.actuation().body().actorId()).toString(),request.sourceIncarnation()),
                    new FrontierV3OperationReceipt.Participant(FrontierV3OperationReceipt.Medium.ENTITIES,request.carrier().toString(),request.carrierIncarnation())));
    }
}
