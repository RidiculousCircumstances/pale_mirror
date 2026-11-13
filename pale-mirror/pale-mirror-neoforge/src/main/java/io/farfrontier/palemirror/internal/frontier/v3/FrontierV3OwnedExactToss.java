package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.ExactEquipmentCodec;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentExactEquipment;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import org.apache.pekko.actor.typed.ActorSystem;
import org.apache.pekko.actor.typed.javadsl.AskPattern;

/** Retains one actual drop input while its item owner and native column become ready. */
final class FrontierV3OwnedExactToss {
    private record Input(ServerPlayer player,EquipmentPlayerToss.Source source,long playerIncarnation,ItemStack stack) { }
    private static final class Channel {
        final FrontierV3SecurityOwners.EquipmentHandle owner;
        Input input;
        EquipmentPlayerToss.Prepared request;
        ExactEquipmentChange sent;
        CompletableFuture<PersistentExactEquipment.Receipt> reply;
        FrontierV3OperationReceipt.Declaration declaration;
        boolean denied;
        Channel(FrontierV3SecurityOwners.EquipmentHandle owner){this.owner=owner;}
    }
    private static final class Invocation {
        final ServerPlayer player;
        final EquipmentPlayerToss.Prepared request;
        ItemEntity carrier;
        Invocation(ServerPlayer player,EquipmentPlayerToss.Prepared request){this.player=player;this.request=request;}
    }
    private static final ThreadLocal<Invocation> INVOCATION=new ThreadLocal<>();
    private final FrontierV3SecurityOwners.Bindings bindings;
    private final ActorSystem<?> system;
    private final Runnable wake;
    private final Map<SubjectId,Channel> channels=new HashMap<>();
    private final ConcurrentLinkedQueue<SubjectId> ready=new ConcurrentLinkedQueue<>();
    private final Set<SubjectId> queued=ConcurrentHashMap.newKeySet();
    private final Set<SubjectId> waiting=new HashSet<>();
    private long tick=Long.MIN_VALUE;
    FrontierV3OwnedExactToss(FrontierV3SecurityOwners.Bindings bindings,ActorSystem<?> system,Runnable wake) {
        this.bindings=bindings;this.system=system;this.wake=wake;
    }
    static boolean performing(ServerPlayer player) {
        var current=INVOCATION.get();if(current==null || current.player!=player)return false;
        var request=current.request;
        if(!(request.source() instanceof EquipmentPlayerToss.SelectedSlot))return false;
        var stack=FrontierV3ExactTossSource.stack(player,request.source());
        return FrontierV3ExactTossSource.current(player,request.source()) && FrontierV3OwnedExactAddress.declared(stack)
                && FrontierV3OwnedExactAddress.read(stack).equals(request.target()) && FrontierV3ExactItemPresentation.exactMatch(stack,request.expectedItem());
    }
    static boolean performing(ServerPlayer player,net.minecraft.world.inventory.AbstractContainerMenu menu,int slot,int button,
            net.minecraft.world.inventory.ClickType kind) {
        var current=INVOCATION.get();
        return current!=null && current.player==player && player.containerMenu==menu
                && FrontierV3ExactTossSource.matchesClick(current.request.source(),menu,slot,button,kind)
                && FrontierV3ExactTossSource.present(player,current.request.source())
                && FrontierV3ExactItemPresentation.exactMatch(FrontierV3ExactTossSource.stack(player,current.request.source()),current.request.expectedItem());
    }
    /** CommonHooks has constructed but has not spawned this ordinary toss entity yet. */
    static boolean observe(ServerPlayer player,ItemEntity entity) {
        var current=INVOCATION.get();if(current==null)return false;var request=current.request;
        if(current.player!=player || current.carrier!=null || !FrontierV3OwnedExactAddress.read(entity.getItem()).equals(request.target())
                || !FrontierV3ExactItemPresentation.exactMatch(entity.getItem(),request.expectedItem())
                || !FrontierV3ExactTossSource.atTossEvent(player,request)
                || !entity.chunkPosition().equals(new ChunkPos(request.destinationChunkX(),request.destinationChunkZ())))
            throw new IllegalStateException("ordinary exact toss changed its admitted source or birth column");
        entity.setUUID(request.carrier());entity.getPersistentData().putLong(FrontierV3NativeOperationMarkers.LIFETIME,request.carrierIncarnation());
        FrontierV3ExactItemPresentation.bindWorldCarrier(entity.getItem(),request.carrier());
        FrontierV3OwnedExactAddress.bind(entity.getItem(),request.target());current.carrier=entity;return true;
    }
    private void ready(SubjectId id){if(queued.add(id))ready.offer(id);wake.run();}
    void request(ServerPlayer player) {
        request(player,new EquipmentPlayerToss.SelectedSlot(player.getInventory().selected));
    }
    void request(ServerPlayer player,net.minecraft.world.inventory.AbstractContainerMenu menu,int slot,int button,
            net.minecraft.world.inventory.ClickType kind) {
        var source=FrontierV3ExactTossSource.capture(player,menu,slot,button,kind);
        if(source!=null)request(player,source);
    }
    private void request(ServerPlayer player,EquipmentPlayerToss.Source source) {
        if(!player.getServer().isSameThread())throw new IllegalStateException("player toss outside Minecraft thread");
        var stack=FrontierV3ExactTossSource.stack(player,source);
        if(!FrontierV3OwnedExactAddress.declared(stack))return;
        var address=FrontierV3OwnedExactAddress.read(stack);
        var owner=bindings.equipment().get(address.subject());if(owner==null || !owner.owner.equals(address) || owner.failed())return;
        var active=channels.get(address.subject());
        if(active!=null) {
            if(!finished(active,owner.state().orElse(null)))return;
            channels.remove(address.subject(),active); // The durable publication supersedes a delayed ask reply.
        }
        if(channels.size()>=FrontierV3OperationLedger.maximumPendingOperations())return;
        var channel=new Channel(owner);channel.input=new Input(player,source,
                FrontierV3OperationPlayers.current(player).identity().incarnation(),stack.copy());
        channels.put(address.subject(),channel);ready(address.subject());
    }
    private Channel track(FrontierV3SecurityOwners.EquipmentHandle owner,EquipmentPlayerToss.Prepared request) {
        var channel=channels.computeIfAbsent(owner.owner.subject(),ignored->new Channel(owner));
        if(channel.request!=null && !channel.request.equals(request))throw new IllegalStateException("exact toss changed its retained intention");
        channel.input=null;channel.request=request;if(channel.declaration==null)channel.declaration=declaration(request);ready(owner.owner.subject());return channel;
    }
    void advance(ServerLevel level,FrontierV3PhysicalTransitionBudget budget,int maximum) {
        if(!level.getServer().isSameThread())throw new IllegalStateException("exact toss continuation outside Minecraft thread");
        if(tick!=level.getGameTime()){tick=level.getGameTime();for(var id:waiting)ready(id);waiting.clear();}
        int used=0;SubjectId published;
        while(used<maximum && budget.tryStart() && (published=bindings.pollNativeTossReady())!=null) {
            used++;var owner=bindings.equipment().get(published);
            if(owner!=null)owner.state().flatMap(state->state.playerToss().pending()).ifPresent(pending->track(owner,pending.request()));
        }
        int available=queued.size();
        while(used<maximum && available-->0 && budget.tryStart()) {
            var id=ready.poll();if(id==null)break;queued.remove(id);used++;
            var channel=channels.get(id);if(channel!=null)advance(level,channel);
        }
    }
    private static boolean finished(Channel channel,ExactEquipmentState state) {
        return channel.request!=null && state!=null && state.playerToss().pending().isEmpty()
                && state.playerToss().lastClosed().filter(closed->closed.observed().request().equals(channel.request)).isPresent();
    }
    private void advance(ServerLevel level,Channel channel) {
        if(finished(channel,channel.owner.state().orElse(null))){channels.remove(channel.owner.owner.subject(),channel);return;}
        if(!receive(level,channel))return;
        var state=channel.owner.state().orElse(null);if(channel.owner.failed())return;
        if(channel.request==null) {prepare(level,channel,state);return;}
        if(state==null)return;
        var pending=state.playerToss().pending().orElse(null);
        if(pending==null){channels.remove(channel.owner.owner.subject(),channel);return;}
        if(!pending.request().equals(channel.request))throw new IllegalStateException("foreign exact toss continuation");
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
            return; // Missing/partial native evidence cannot replay the input.
        }
        if(channel.denied || !eligible(level,channel)) {
            channel.denied=true;FrontierV3MinecraftOperation.cancelUnattemptedDeferred(level,channel.declaration);
            journal.notifyWhenDurable(operation.ticket(),()->ready(channel.owner.owner.subject()));waiting.add(channel.owner.owner.subject());return;
        }
        apply(level,channel);
    }
    private void prepare(ServerLevel level,Channel channel,ExactEquipmentState state) {
        var input=channel.input;var player=input.player();
        if(player.level()!=level || level.getServer().getPlayerList().getPlayer(player.getUUID())!=player || !player.isAlive()
                || player.isSpectator() || !FrontierV3ExactTossSource.present(player,input.source())
                || !ItemStack.matches(input.stack(),FrontierV3ExactTossSource.stack(player,input.source()))
                || FrontierV3OperationPlayers.current(player).identity().incarnation()!=input.playerIncarnation()) {
            channels.remove(channel.owner.owner.subject(),channel);return;
        }
        if(state==null){waiting.add(channel.owner.owner.subject());return;}
        if(state.retired()){channels.remove(channel.owner.owner.subject(),channel);return;}
        if(state.playerToss().pending().isPresent()){track(channel.owner,state.playerToss().pending().orElseThrow().request());return;}
        if(state.groundLoss().active() || state.containerMove().pending().isPresent() || state.groundPickup().pending().isPresent() || state.transfer().isPresent() || state.death().pending().isPresent() || state.combatPending()) {
            waiting.add(channel.owner.owner.subject());return;
        }
        if(!FrontierV3ExactItemPresentation.exactMatch(input.stack(),state.item())
                || !state.item().custody().equals(new io.farfrontier.palemirror.frontier.v3.model.InventoryCustody.Player(player.getUUID()))) {
            channels.remove(channel.owner.owner.subject(),channel);return;
        }
        var column=FrontierV3OperationEntityColumns.current(level,player.chunkPosition()).orElse(null);
        if(column==null){waiting.add(channel.owner.owner.subject());return;}
        var carrier=UUID.nameUUIDFromBytes((channel.owner.owner.world().value()+"/exact-player-toss/"+channel.owner.owner.subject().value()+"/"+state.revision()).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var birthIncarnation=FrontierV3NativeOperationMarkers.lifetime(new net.minecraft.nbt.CompoundTag());
        var publisher=EquipmentPlayerToss.publisher(channel.owner.owner);
        var request=new EquipmentPlayerToss.Prepared(channel.owner.owner,new OwnerOperationId(publisher,OwnerOperationId.Kind.EQUIPMENT_TOSS_PREPARE,state.revision()+1),
                state.revision(),state.item(),player.getUUID(),input.playerIncarnation(),input.source(),carrier,birthIncarnation,
                player.chunkPosition().x,player.chunkPosition().z,column.identity().incarnation());
        if(!request.matches(state)){channels.remove(channel.owner.owner.subject(),channel);return;}
        track(channel.owner,request);send(level,channel,request);
    }
    private void apply(ServerLevel level,Channel channel) {
        var request=channel.request;var player=level.getServer().getPlayerList().getPlayer(request.player());
        var column=FrontierV3OperationEntityColumns.current(level,new ChunkPos(request.destinationChunkX(),request.destinationChunkZ())).orElseThrow();
        var ports=List.of(FrontierV3OperationPlayers.current(player),column);
        if(!channel.declaration.participants().equals(ports.stream().map(FrontierV3MinecraftOperation.Participant::identity).collect(java.util.stream.Collectors.toSet()))) {
            channel.denied=true;ready(channel.owner.owner.subject());return;
        }
        var frame=new Invocation(player,request);
        var result=FrontierV3MinecraftOperation.applyDeferred(level,channel.declaration,ports,()->!channel.denied && eligible(level,channel),
                FrontierV3NativeEffect.observed(()-> {
                    if(INVOCATION.get()!=null)throw new IllegalStateException("nested exact player toss");
                    INVOCATION.set(frame);
                    try {return FrontierV3ExactTossSource.perform(player,request.source()) && frame.carrier!=null && level.getEntity(request.carrier())==frame.carrier
                            && FrontierV3ExactTossSource.cleared(player,request.source());}
                    finally {INVOCATION.remove();}
                }),()->level.getEntity(request.carrier()) instanceof ItemEntity entity
                        && entity.getPersistentData().getLong(FrontierV3NativeOperationMarkers.LIFETIME)==request.carrierIncarnation()
                        && FrontierV3ExactItemPresentation.exactMatch(entity.getItem(),request.successor())
                        && FrontierV3ExactTossSource.cleared(player,request.source()));
        var journal=FrontierV3OperationLedger.get(level);
        journal.find(channel.declaration).ifPresent(operation->journal.notifyWhenDurable(operation.ticket(),()->ready(channel.owner.owner.subject())));
        if(result.complete())ready(channel.owner.owner.subject());
    }
    private static boolean eligible(ServerLevel level,Channel channel) {
        var request=channel.request;var player=level.getServer().getPlayerList().getPlayer(request.player());
        if(player==null || player.level()!=level || !player.isAlive() || player.isSpectator() || !FrontierV3ExactTossSource.present(player,request.source())
                || !player.chunkPosition().equals(new ChunkPos(request.destinationChunkX(),request.destinationChunkZ()))
                || level.getEntity(request.carrier())!=null || FrontierV3OperationPlayers.current(player).identity().incarnation()!=request.playerIncarnation())return false;
        var stack=FrontierV3ExactTossSource.stack(player,request.source());
        if(!FrontierV3OwnedExactAddress.declared(stack) || !FrontierV3OwnedExactAddress.read(stack).equals(request.target())
                || !FrontierV3ExactItemPresentation.exactMatch(stack,request.expectedItem()))return false;
        var column=FrontierV3OperationEntityColumns.current(level,player.chunkPosition()).orElse(null);
        return column!=null && column.identity().incarnation()==request.destinationColumnIncarnation()
                && channel.owner.state().flatMap(state->state.playerToss().pending()).filter(pending->pending.request().equals(request)
                    && pending.observed().isEmpty()).isPresent();
    }
    private boolean receive(ServerLevel level,Channel channel) {
        if(channel.reply==null)return true;if(!channel.reply.isDone())return false;
        var completed=channel.reply;channel.reply=null;
        try {
            var receipt=completed.join();channel.owner.published(new PersistentExactEquipment.Projection(receipt.state().revision(),receipt.state()));
            if(receipt.status()!=PersistentExactEquipment.Status.COMPLETED) {
                if(channel.sent instanceof EquipmentPlayerToss.Prepared){channels.remove(channel.owner.owner.subject(),channel);return false;}
                throw new IllegalStateException("exact toss consequence refused");
            }
            channel.sent=null;return true;
        }catch(CompletionException unavailable){send(level,channel,channel.sent);return false;}
    }
    private void send(ServerLevel level,Channel channel,ExactEquipmentChange change) {
        channel.sent=Objects.requireNonNull(change);
        var prerequisite=change instanceof EquipmentPlayerToss.Prepared?CompletableFuture.<Void>completedFuture(null):FrontierV3OperationLedger.get(level).persistAsync(level);
        channel.reply=prerequisite.thenCompose(ignored->AskPattern.<PersistentExactEquipment.Command,PersistentExactEquipment.Receipt>ask(channel.owner.actor,
                response->new PersistentExactEquipment.Change(change,response),Duration.ofSeconds(3),system.scheduler())).toCompletableFuture();
        channel.reply.whenComplete((ignored,error)->ready(channel.owner.owner.subject()));
    }
    private void observe(ServerLevel level,Channel channel,FrontierV3OperationReceipt operation,ExactEquipmentChange.Outcome outcome) {
        send(level,channel,new EquipmentPlayerToss.Observed(channel.request,new OwnerOperationId(EquipmentPlayerToss.publisher(channel.owner.owner),
                OwnerOperationId.Kind.EQUIPMENT_TOSS_OUTCOME,operation.sequence()),outcome,operation.ticket(),operation.declaration().fingerprint()));
    }
    private void close(ServerLevel level,Channel channel,EquipmentPlayerToss.Observed observed) {
        var journal=FrontierV3OperationLedger.get(level);var operation=journal.find(observed.nativeTicket()).orElse(null);
        if(operation==null) {
            if(!journal.retired(observed.nativeTicket(),observed.operation().sequence())) {
                if(journal.isDirty() || !journal.durableReady())journal.persistAsync(level).whenComplete((ignored,error)->ready(channel.owner.owner.subject()));
                return;
            }
        }else {
            if(!operation.declaration().equals(channel.declaration) || operation.sequence()!=observed.operation().sequence()
                    || !operation.declaration().fingerprint().equals(observed.nativeFingerprint())
                    || operation.cancelled()!=(observed.outcome()==ExactEquipmentChange.Outcome.UNUSED))throw new IllegalStateException("foreign exact toss native receipt");
            if(!operation.cancelled() && !FrontierV3MinecraftOperation.recoverOutcome(level,operation.ticket()))return;
            journal.closeOwner(operation.ticket());if(journal.require(operation.ticket()).retirable())journal.retire(operation.ticket());
        }
        send(level,channel,new EquipmentPlayerToss.Closed(observed,new OwnerOperationId(observed.operation().producer(),OwnerOperationId.Kind.EQUIPMENT_TOSS_CLOSED,observed.operation().sequence())));
    }
    private static FrontierV3OperationReceipt.Declaration declaration(EquipmentPlayerToss.Prepared request) {
        String hash;
        try{hash=HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(ExactEquipmentCodec.event(request)));}
        catch(java.security.NoSuchAlgorithmException missing){throw new IllegalStateException(missing);}
        return new FrontierV3OperationReceipt.Declaration(FrontierV3OperationReceipt.Protocol.PLAYER_GROUND_DROP,request.target().subject(),
                "owned-exact-toss:"+request.operation().sequence(),hash,Set.of(
                    new FrontierV3OperationReceipt.Participant(FrontierV3OperationReceipt.Medium.PLAYER,request.player().toString(),request.playerIncarnation()),
                    new FrontierV3OperationReceipt.Participant(FrontierV3OperationReceipt.Medium.ENTITY_COLUMN,Long.toString(ChunkPos.asLong(request.destinationChunkX(),request.destinationChunkZ())),request.destinationColumnIncarnation())));
    }
}
