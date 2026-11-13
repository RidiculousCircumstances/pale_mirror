package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.ExactEquipmentCodec;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentExactEquipment;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.ChunkPos;
import org.apache.pekko.actor.typed.ActorSystem;
import org.apache.pekko.actor.typed.javadsl.AskPattern;

/** Retains the actual removal callback; no item resurrection, unchecked discard, or canonical copy. */
final class FrontierV3OwnedExactGroundLoss {
    private record Input(UUID carrier,long incarnation,EquipmentGroundLoss.Removal removal) { }
    private static final class Channel {
        final FrontierV3SecurityOwners.EquipmentHandle owner;
        Input input;
        EquipmentGroundLoss.Prepared request;
        ExactEquipmentChange sent;
        CompletableFuture<PersistentExactEquipment.Receipt> reply;
        FrontierV3OperationReceipt.Declaration declaration;
        Channel(FrontierV3SecurityOwners.EquipmentHandle owner){this.owner=owner;}
    }
    private final FrontierV3SecurityOwners.Bindings bindings;
    private final ActorSystem<?> system;
    private final Runnable wake;
    private final Map<SubjectId,Channel> channels=new HashMap<>();
    private final ConcurrentLinkedQueue<SubjectId> ready=new ConcurrentLinkedQueue<>();
    private final Set<SubjectId> queued=ConcurrentHashMap.newKeySet();
    private final Set<SubjectId> waiting=new HashSet<>();
    private long tick=Long.MIN_VALUE;
    FrontierV3OwnedExactGroundLoss(FrontierV3SecurityOwners.Bindings bindings,ActorSystem<?> system,Runnable wake) {
        this.bindings=bindings;this.system=system;this.wake=wake;
    }
    private void ready(SubjectId id){if(queued.add(id))ready.offer(id);wake.run();}
    boolean blocks(SubjectId item) {
        var channel=channels.get(item);return channel!=null;
    }
    void request(ItemEntity entity,Entity.RemovalReason reason) {
        if(!(entity.level() instanceof ServerLevel level) || !level.getServer().isSameThread())
            throw new IllegalStateException("exact removal outside its native server thread");
        var removal=switch(reason){case KILLED -> EquipmentGroundLoss.Removal.KILLED;case DISCARDED -> EquipmentGroundLoss.Removal.DISCARDED;
            default -> throw new IllegalArgumentException("not a destroying native removal");};
        var address=FrontierV3OwnedExactAddress.read(entity.getItem());var owner=bindings.equipment().get(address.subject());
        if(owner==null || !owner.owner.equals(address) || owner.failed())return;
        var state=owner.state().orElse(null);
        if(state!=null && state.groundLoss().active()){resume(owner,state);return;}
        var previous=channels.get(address.subject());
        if(previous!=null) {
            if(!finished(previous,owner.state().orElse(null)))return;
            channels.remove(address.subject(),previous);
        }
        if(channels.size()>=FrontierV3OperationLedger.maximumPendingOperations())return;
        var channel=new Channel(owner);channel.input=new Input(entity.getUUID(),
                FrontierV3OperationEntityParticipant.nativeObject(entity).identity().incarnation(),removal);
        channels.put(address.subject(),channel);ready(address.subject());
    }
    private void track(FrontierV3SecurityOwners.EquipmentHandle owner,EquipmentGroundLoss.Prepared request) {
        var channel=channels.computeIfAbsent(owner.owner.subject(),ignored->new Channel(owner));
        if(channel.request!=null && !channel.request.equals(request))throw new IllegalStateException("exact loss changed its retained intention");
        channel.input=new Input(request.carrier(),request.sourceIncarnation(),request.removal());channel.request=request;if(channel.declaration==null)channel.declaration=declaration(request);ready(owner.owner.subject());
    }
    private void resume(FrontierV3SecurityOwners.EquipmentHandle owner,ExactEquipmentState state) {
        if(state.groundLoss().pending().isPresent())track(owner,state.groundLoss().pending().orElseThrow().request());
        else state.groundLoss().continuation().ifPresent(request->{
            var channel=channels.computeIfAbsent(owner.owner.subject(),ignored->new Channel(owner));
            if(channel.input==null)channel.input=new Input(request.carrier(),request.sourceIncarnation(),request.removal());
            ready(owner.owner.subject());
        });
    }
    void advance(ServerLevel level,FrontierV3PhysicalTransitionBudget budget,int maximum) {
        if(!level.getServer().isSameThread())throw new IllegalStateException("exact loss continuation outside Minecraft thread");
        if(tick!=level.getGameTime()){tick=level.getGameTime();for(var id:waiting)ready(id);waiting.clear();}
        int used=0;SubjectId published;
        while(used<maximum && budget.tryStart() && (published=bindings.pollNativeLossReady())!=null) {
            used++;var owner=bindings.equipment().get(published);
            if(owner!=null)owner.state().ifPresent(state->resume(owner,state));
        }
        int available=queued.size();
        while(used<maximum && available-->0 && budget.tryStart()) {
            var id=ready.poll();if(id==null)break;queued.remove(id);used++;
            var channel=channels.get(id);if(channel!=null)advance(level,channel);
        }
    }
    private static boolean finished(Channel channel,ExactEquipmentState state) {
        return channel.request!=null && state!=null && state.groundLoss().pending().isEmpty()
                && state.groundLoss().lastClosed().filter(closed->closed.observed().request().equals(channel.request)).isPresent();
    }
    private void advance(ServerLevel level,Channel channel) {
        if(!receive(level,channel) || channel.owner.failed())return;
        var state=channel.owner.state().orElse(null);
        if(finished(channel,state)) {
            if(state.groundLoss().continuation().isEmpty()){channels.remove(channel.owner.owner.subject(),channel);return;}
            channel.request=null;channel.declaration=null; // The same durable removal now needs a fresh physical column binding.
        }
        if(channel.request==null){prepare(level,channel,state);return;}
        if(state==null)return;
        var pending=state.groundLoss().pending().orElse(null);
        if(pending==null){channels.remove(channel.owner.owner.subject(),channel);return;}
        if(!pending.request().equals(channel.request))throw new IllegalStateException("foreign exact loss continuation");
        if(pending.observed().filter(value->value.outcome()!=ExactEquipmentChange.Outcome.AMBIGUOUS).isPresent()) {
            close(level,channel,pending.observed().orElseThrow());return;
        }
        var journal=FrontierV3OperationLedger.get(level);var operation=journal.find(channel.declaration).orElse(null);
        if(operation==null) {
            if(!journal.canPrepare(channel.declaration)){waiting.add(channel.owner.owner.subject());return;}
            operation=journal.prepare(channel.declaration);
        }
        if(operation.cancelled()){observe(level,channel,operation,ExactEquipmentChange.Outcome.UNUSED);return;}
        if(FrontierV3MinecraftOperation.recoverOutcome(level,operation.ticket())) {
            operation=journal.require(operation.ticket());
            if(operation.applied().equals(operation.declaration().participants())){observe(level,channel,operation,ExactEquipmentChange.Outcome.APPLIED);return;}
        }
        if(!journal.unattempted(operation.ticket())) {
            if(journal.isDirty() || !journal.durableReady())journal.persistAsync(level).whenComplete((ignored,error)->ready(channel.owner.owner.subject()));
            return; // Missing/partial native evidence never permits another removal attempt.
        }
        if(!eligible(level,channel)) {
            // Positive movement of this exact source plus an unused callback permits rebinding.
            // An absent, unloaded or foreign source is deliberately insufficient.
            if(moved(level,channel))FrontierV3MinecraftOperation.cancelUnattemptedDeferred(level,channel.declaration)
                    .ifPresent(cancelled->observe(level,channel,cancelled,ExactEquipmentChange.Outcome.UNUSED));
            waiting.add(channel.owner.owner.subject());return;
        }
        apply(level,channel);
    }
    private void prepare(ServerLevel level,Channel channel,ExactEquipmentState state) {
        if(state==null){waiting.add(channel.owner.owner.subject());return;}
        if(state.groundLoss().pending().isPresent()){track(channel.owner,state.groundLoss().pending().orElseThrow().request());return;}
        if(state.retired()){channels.remove(channel.owner.owner.subject(),channel);return;}
        if(state.containerMove().pending().isPresent() || state.groundPickup().pending().isPresent() || state.playerToss().pending().isPresent() || state.transfer().isPresent()
                || state.death().pending().isPresent() || state.combatPending()){waiting.add(channel.owner.owner.subject());return;}
        var input=channel.input;
        if(!state.item().custody().equals(new io.farfrontier.palemirror.frontier.v3.model.InventoryCustody.WorldCarrier(input.carrier()))) {
            channels.remove(channel.owner.owner.subject(),channel);return;
        }
        var nativeEntity=level.getEntity(input.carrier());
        if(!(nativeEntity instanceof ItemEntity entity) || !current(entity,channel.owner.owner,input.incarnation(),state.item())) {
            waiting.add(channel.owner.owner.subject());return;
        }
        var column=FrontierV3OperationEntityColumns.current(level,entity.chunkPosition()).orElse(null);
        if(column==null){waiting.add(channel.owner.owner.subject());return;}
        var operation=new OwnerOperationId(EquipmentPlayerToss.publisher(channel.owner.owner),OwnerOperationId.Kind.EQUIPMENT_LOSS_PREPARE,state.revision()+1);
        var intention=state.groundLoss().continuation().map(EquipmentGroundLoss.Prepared::intention).orElse(operation);
        var request=new EquipmentGroundLoss.Prepared(channel.owner.owner,operation,state.revision(),state.item(),intention,input.incarnation(),
                entity.chunkPosition().x,entity.chunkPosition().z,column.identity().incarnation(),input.removal());
        if(!request.matches(state)){waiting.add(channel.owner.owner.subject());return;}
        track(channel.owner,request);send(level,channel,request);
    }
    private static boolean current(ItemEntity entity,CanonicalOwnerId owner,long incarnation,
            io.farfrontier.palemirror.frontier.v3.model.ExactItemStack image) {
        return !entity.isRemoved() && FrontierV3OwnedExactAddress.declared(entity.getItem())
                && FrontierV3OwnedExactAddress.read(entity.getItem()).equals(owner)
                && entity.getPersistentData().getLong(FrontierV3NativeOperationMarkers.LIFETIME)==incarnation
                && FrontierV3ExactItemPresentation.exactMatch(entity.getItem(),image);
    }
    private static boolean moved(ServerLevel level,Channel channel) {
        var request=channel.request;var nativeEntity=level.getEntity(request.carrier());
        if(!(nativeEntity instanceof ItemEntity entity) || !current(entity,request.target(),request.sourceIncarnation(),request.expectedItem()))return false;
        var column=FrontierV3OperationEntityColumns.current(level,entity.chunkPosition()).orElse(null);
        return column!=null && (!entity.chunkPosition().equals(new ChunkPos(request.chunkX(),request.chunkZ()))
                || column.identity().incarnation()!=request.columnIncarnation());
    }
    private static boolean eligible(ServerLevel level,Channel channel) {
        var request=channel.request;var nativeEntity=level.getEntity(request.carrier());
        if(!(nativeEntity instanceof ItemEntity entity) || !entity.chunkPosition().equals(new ChunkPos(request.chunkX(),request.chunkZ()))
                || !current(entity,request.target(),request.sourceIncarnation(),request.expectedItem()))return false;
        var column=FrontierV3OperationEntityColumns.current(level,entity.chunkPosition()).orElse(null);
        return column!=null && column.identity().incarnation()==request.columnIncarnation()
                && channel.owner.state().flatMap(state->state.groundLoss().pending()).filter(pending->pending.request().equals(request)
                    && pending.observed().isEmpty()).isPresent();
    }
    private void apply(ServerLevel level,Channel channel) {
        var request=channel.request;var entity=(ItemEntity)level.getEntity(request.carrier());
        var column=FrontierV3OperationEntityColumns.current(level,entity.chunkPosition()).orElseThrow();
        if(!channel.declaration.participants().equals(Set.of(column.identity())))return;
        var reason=switch(request.removal()){case KILLED->Entity.RemovalReason.KILLED;case DISCARDED->Entity.RemovalReason.DISCARDED;};
        var result=FrontierV3MinecraftOperation.applyDeferred(level,channel.declaration,List.of(column),()->eligible(level,channel),
                FrontierV3NativeEffect.observed(()-> {
                    FrontierV3GroundItemDestruction.nativeRemoval(entity,()->entity.setRemoved(reason));return entity.isRemoved();
                }),()->entity.isRemoved() && entity.getRemovalReason()==reason);
        var journal=FrontierV3OperationLedger.get(level);
        journal.find(channel.declaration).ifPresent(operation->journal.notifyWhenDurable(operation.ticket(),()->ready(channel.owner.owner.subject())));
        if(result.complete())ready(channel.owner.owner.subject());
    }
    private boolean receive(ServerLevel level,Channel channel) {
        if(channel.reply==null)return true;if(!channel.reply.isDone())return false;
        var completed=channel.reply;channel.reply=null;
        try {
            var receipt=completed.join();channel.owner.published(new PersistentExactEquipment.Projection(receipt.state().revision(),receipt.state()));
            if(receipt.status()!=PersistentExactEquipment.Status.COMPLETED) {
                if(channel.sent instanceof EquipmentGroundLoss.Prepared){channels.remove(channel.owner.owner.subject(),channel);return false;}
                throw new IllegalStateException("exact loss consequence refused");
            }
            channel.sent=null;return true;
        }catch(CompletionException unavailable){send(level,channel,channel.sent);return false;}
    }
    private void send(ServerLevel level,Channel channel,ExactEquipmentChange change) {
        channel.sent=Objects.requireNonNull(change);
        var prerequisite=change instanceof EquipmentGroundLoss.Prepared?CompletableFuture.<Void>completedFuture(null):FrontierV3OperationLedger.get(level).persistAsync(level);
        channel.reply=prerequisite.thenCompose(ignored->AskPattern.<PersistentExactEquipment.Command,PersistentExactEquipment.Receipt>ask(channel.owner.actor,
                response->new PersistentExactEquipment.Change(change,response),Duration.ofSeconds(3),system.scheduler())).toCompletableFuture();
        channel.reply.whenComplete((ignored,error)->ready(channel.owner.owner.subject()));
    }
    private void observe(ServerLevel level,Channel channel,FrontierV3OperationReceipt operation,ExactEquipmentChange.Outcome outcome) {
        send(level,channel,new EquipmentGroundLoss.Observed(channel.request,new OwnerOperationId(EquipmentPlayerToss.publisher(channel.owner.owner),
                OwnerOperationId.Kind.EQUIPMENT_LOSS_OUTCOME,operation.sequence()),outcome,operation.ticket(),operation.declaration().fingerprint()));
    }
    private void close(ServerLevel level,Channel channel,EquipmentGroundLoss.Observed observed) {
        var journal=FrontierV3OperationLedger.get(level);var operation=journal.find(observed.nativeTicket()).orElse(null);
        if(operation==null) {
            if(!journal.retired(observed.nativeTicket(),observed.operation().sequence())) {
                if(journal.isDirty() || !journal.durableReady())journal.persistAsync(level).whenComplete((ignored,error)->ready(channel.owner.owner.subject()));
                return;
            }
        }else {
            if(!operation.declaration().equals(channel.declaration) || operation.sequence()!=observed.operation().sequence()
                    || !operation.declaration().fingerprint().equals(observed.nativeFingerprint())
                    || operation.cancelled()!=(observed.outcome()==ExactEquipmentChange.Outcome.UNUSED))throw new IllegalStateException("foreign exact loss native receipt");
            if(!operation.cancelled() && !FrontierV3MinecraftOperation.recoverOutcome(level,operation.ticket()))return;
            journal.closeOwner(operation.ticket());if(journal.require(operation.ticket()).retirable())journal.retire(operation.ticket());
        }
        send(level,channel,new EquipmentGroundLoss.Closed(observed,new OwnerOperationId(observed.operation().producer(),OwnerOperationId.Kind.EQUIPMENT_LOSS_CLOSED,observed.operation().sequence())));
    }
    private static FrontierV3OperationReceipt.Declaration declaration(EquipmentGroundLoss.Prepared request) {
        String hash;
        try{hash=HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(ExactEquipmentCodec.event(request)));}
        catch(java.security.NoSuchAlgorithmException missing){throw new IllegalStateException(missing);}
        return new FrontierV3OperationReceipt.Declaration(FrontierV3OperationReceipt.Protocol.GROUND_DESTRUCTION,request.target().subject(),
                "owned-exact-loss:"+request.operation().sequence(),hash,Set.of(new FrontierV3OperationReceipt.Participant(
                    FrontierV3OperationReceipt.Medium.ENTITY_COLUMN,Long.toString(ChunkPos.asLong(request.chunkX(),request.chunkZ())),request.columnIncarnation())));
    }
}
