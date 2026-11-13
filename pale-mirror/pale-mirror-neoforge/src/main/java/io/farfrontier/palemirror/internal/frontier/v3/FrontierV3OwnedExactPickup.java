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
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import org.apache.pekko.actor.typed.ActorSystem;
import org.apache.pekko.actor.typed.javadsl.AskPattern;

/** Bounded native continuations of exact item owners. No canonical state or polling of all equipment lives here. */
final class FrontierV3OwnedExactPickup {
    private static final class Channel {
        final FrontierV3SecurityOwners.EquipmentHandle owner;
        EquipmentGroundPickup.Prepared request;
        CompletableFuture<PersistentExactEquipment.Receipt> reply;
        ExactEquipmentChange sent;
        FrontierV3OperationReceipt.Declaration declaration;
        boolean denied;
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
    FrontierV3OwnedExactPickup(FrontierV3SecurityOwners.Bindings bindings,ActorSystem<?> system,Runnable wake) {
        this.bindings=bindings;this.system=system;this.wake=wake;
    }
    private void ready(SubjectId id){if(queued.add(id))ready.offer(id);wake.run();}
    void denied(ItemEntity entity,UUID player) {
        if(!FrontierV3OwnedExactAddress.declared(entity.getItem()))return;
        var owner=FrontierV3OwnedExactAddress.read(entity.getItem());var channel=channels.get(owner.subject());
        if(channel!=null && channel.request!=null && channel.request.carrier().equals(entity.getUUID()) && channel.request.player().equals(player)) {
            channel.denied=true;ready(owner.subject());
        }
    }
    boolean pickup(ServerLevel level,ItemEntity entity,Inventory inventory,ItemStack stack) {
        if(stack!=entity.getItem() || !(inventory.player instanceof ServerPlayer player))return false;
        var address=FrontierV3OwnedExactAddress.read(stack);var owner=bindings.equipment().get(address.subject());
        var loss=FrontierV3PersistentHosts.exactLoss(level);if(loss!=null && loss.blocks(address.subject()))return false;
        if(owner==null || !owner.owner.equals(address) || owner.failed())return false;
        var channel=channels.get(address.subject());
        if(channel==null) {
            if(channels.size()>=FrontierV3OperationLedger.maximumPendingOperations())return false;
            var state=owner.state().orElse(null);if(state==null || state.retired() || state.groundLoss().active() || state.containerMove().pending().isPresent())return false;
            if(state.groundPickup().pending().isPresent())channel=track(owner,state.groundPickup().pending().orElseThrow().request());
            else {
                int capacity=FrontierV3GroundPlayerPickup.capacity(inventory,stack);
                if(capacity<1 && !player.hasInfiniteMaterials() || playerItemCount(player,address.subject())!=0
                        || !FrontierV3ActorHandEvidence.capturable(stack))return false;
                var disposition=capacity<1?EquipmentGroundPickup.Disposition.CREATIVE_DISCARD:EquipmentGroundPickup.Disposition.INVENTORY;
                if(!state.item().custody().equals(new io.farfrontier.palemirror.frontier.v3.model.InventoryCustody.WorldCarrier(entity.getUUID()))
                        || !FrontierV3ExactItemPresentation.exactMatch(stack,state.item()))return false;
                var source=FrontierV3OperationEntityParticipant.nativeObject(entity);
                var column=FrontierV3OperationEntityColumns.current(level,entity.chunkPosition()).orElse(null);if(column==null)return false;
                var destination=FrontierV3OperationPlayers.current(player);var publisher=EquipmentGroundPickup.publisher(address);
                var request=new EquipmentGroundPickup.Prepared(address,new OwnerOperationId(publisher,OwnerOperationId.Kind.EQUIPMENT_PICKUP_PREPARE,state.revision()+1),
                        state.revision(),state.item(),source.identity().incarnation(),entity.chunkPosition().x,entity.chunkPosition().z,
                        column.identity().incarnation(),player.getUUID(),destination.identity().incarnation(),disposition);
                if(!request.matches(state))return false;
                channel=track(owner,request);send(level,channel,request);return false;
            }
        }
        if(!receive(level,channel) || channel.denied || !channel.request.player().equals(player.getUUID()) || !eligible(level,channel))return false;
        var pending=owner.state().flatMap(s->s.groundPickup().pending()).orElse(null);
        if(pending==null || !pending.request().equals(channel.request) || pending.observed().isPresent())return false;
        var column=FrontierV3OperationEntityColumns.current(level,entity.chunkPosition()).orElse(null);if(column==null)return false;
        var ports=List.of(column,FrontierV3OperationPlayers.current(player));
        if(!channel.declaration.participants().equals(ports.stream().map(FrontierV3MinecraftOperation.Participant::identity).collect(java.util.stream.Collectors.toSet()))) {
            channel.denied=true;ready(address.subject());return false;
        }
        var current=channel;var before=stack.copy();var result=new boolean[1];
        var operation=FrontierV3MinecraftOperation.applyDeferred(level,current.declaration,ports,
                ()->!current.denied && eligible(level,current) && current.owner.state().flatMap(s->s.groundPickup().pending())
                        .filter(p->p.request().equals(current.request) && p.observed().isEmpty()).isPresent() && ItemStack.matches(before,stack),
                FrontierV3NativeEffect.observed(()-> {
                    result[0]=inventory.add(stack);
                    if(!stack.isEmpty() || !destinationMatches(player,current.request))return false;
                    FrontierV3GroundItemDestruction.discardConsumed(entity);return true;
                }),()->stack.isEmpty() && entity.isRemoved() && destinationMatches(player,current.request));
        var journal=FrontierV3OperationLedger.get(level);journal.find(current.declaration).ifPresent(value->journal.notifyWhenDurable(value.ticket(),()->ready(address.subject())));
        ready(address.subject());return result[0];
    }
    private Channel track(FrontierV3SecurityOwners.EquipmentHandle owner,EquipmentGroundPickup.Prepared request) {
        var channel=channels.computeIfAbsent(owner.owner.subject(),ignored->new Channel(owner));
        if(channel.request!=null && !channel.request.equals(request))throw new IllegalStateException("exact pickup changed its retained request");
        channel.request=request;if(channel.declaration==null)channel.declaration=declaration(request);ready(owner.owner.subject());return channel;
    }
    void advance(ServerLevel level,FrontierV3PhysicalTransitionBudget budget,int maximum) {
        if(!level.getServer().isSameThread())throw new IllegalStateException("exact native pickup outside Minecraft thread");
        if(tick!=level.getGameTime()){tick=level.getGameTime();for(var id:waiting)ready(id);waiting.clear();}
        int used=0;SubjectId published;
        while(used<maximum && budget.tryStart() && (published=bindings.pollNativeExactReady())!=null) {
            used++;var owner=bindings.equipment().get(published);if(owner!=null)owner.state().flatMap(s->s.groundPickup().pending()).ifPresent(p->track(owner,p.request()));
        }
        SubjectId id;
        while(used<maximum && budget.tryStart() && (id=ready.poll())!=null) {
            used++;queued.remove(id);var channel=channels.get(id);if(channel!=null)advance(level,channel);
        }
    }
    private void advance(ServerLevel level,Channel channel) {
        if(!receive(level,channel))return;
        var state=channel.owner.state().orElse(null);if(state==null || channel.owner.failed())return;
        var pending=state.groundPickup().pending().orElse(null);
        if(pending==null) {channels.remove(channel.owner.owner.subject(),channel);return;}
        if(!pending.request().equals(channel.request))throw new IllegalStateException("foreign exact pickup continuation");
        if(pending.observed().filter(o->o.outcome()!=ExactEquipmentChange.Outcome.AMBIGUOUS).isPresent()) {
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
            if(operation.applied().equals(operation.declaration().participants())) {observe(level,channel,operation,ExactEquipmentChange.Outcome.APPLIED);return;}
        }
        if(!journal.unattempted(operation.ticket())) {
            if(journal.isDirty() || !journal.durableReady())journal.persistAsync(level).whenComplete((ignored,error)->ready(channel.owner.owner.subject()));
            // A partial/missing saved effect is not permission to invoke inventory.add again.
            return;
        }
        if(channel.denied || !eligible(level,channel)) {
            channel.denied=true;FrontierV3MinecraftOperation.cancelUnattemptedDeferred(level,channel.declaration);
            journal.notifyWhenDurable(operation.ticket(),()->ready(channel.owner.owner.subject()));waiting.add(channel.owner.owner.subject());return;
        }
        // Only the actual ItemEntity.playerTouch callback may perform the pickup.
        waiting.add(channel.owner.owner.subject());
    }
    private boolean receive(ServerLevel level,Channel channel) {
        if(channel.reply==null)return true;if(!channel.reply.isDone())return false;
        var completed=channel.reply;channel.reply=null;
        try {
            var receipt=completed.join();channel.owner.published(new PersistentExactEquipment.Projection(receipt.state().revision(),receipt.state()));
            if(receipt.status()!=PersistentExactEquipment.Status.COMPLETED) {
                if(channel.sent instanceof EquipmentGroundPickup.Prepared) {channels.remove(channel.owner.owner.subject(),channel);return false;}
                throw new IllegalStateException("exact pickup consequence refused");
            }
            channel.sent=null;return true;
        }catch(CompletionException unavailable){send(level,channel,channel.sent);return false;}
    }
    private void observe(ServerLevel level,Channel channel,FrontierV3OperationReceipt operation,ExactEquipmentChange.Outcome outcome) {
        send(level,channel,new EquipmentGroundPickup.Observed(channel.request,
                new OwnerOperationId(EquipmentGroundPickup.publisher(channel.owner.owner),OwnerOperationId.Kind.EQUIPMENT_PICKUP_OUTCOME,operation.sequence()),
                outcome,operation.ticket(),operation.declaration().fingerprint()));
    }
    private void close(ServerLevel level,Channel channel,EquipmentGroundPickup.Observed observed) {
        var journal=FrontierV3OperationLedger.get(level);var operation=journal.find(observed.nativeTicket()).orElse(null);
        if(operation==null) {
            if(!journal.retired(observed.nativeTicket(),observed.operation().sequence())) {
                if(journal.isDirty() || !journal.durableReady())journal.persistAsync(level).whenComplete((ignored,error)->ready(channel.owner.owner.subject()));
                return;
            }
        }else {
            if(!operation.declaration().equals(channel.declaration) || operation.sequence()!=observed.operation().sequence()
                    || !operation.declaration().fingerprint().equals(observed.nativeFingerprint())
                    || operation.cancelled()!=(observed.outcome()==ExactEquipmentChange.Outcome.UNUSED))throw new IllegalStateException("foreign exact pickup native receipt");
            if(!operation.cancelled() && !FrontierV3MinecraftOperation.recoverOutcome(level,operation.ticket()))return;
            journal.closeOwner(operation.ticket());if(journal.require(operation.ticket()).retirable())journal.retire(operation.ticket());
        }
        send(level,channel,new EquipmentGroundPickup.Closed(observed,new OwnerOperationId(observed.operation().producer(),OwnerOperationId.Kind.EQUIPMENT_PICKUP_CLOSED,observed.operation().sequence())));
    }
    private void send(ServerLevel level,Channel channel,ExactEquipmentChange change) {
        channel.sent=Objects.requireNonNull(change);
        var prerequisite=change instanceof EquipmentGroundPickup.Prepared?CompletableFuture.<Void>completedFuture(null):FrontierV3OperationLedger.get(level).persistAsync(level);
        channel.reply=prerequisite.thenCompose(ignored->AskPattern.<PersistentExactEquipment.Command,PersistentExactEquipment.Receipt>ask(channel.owner.actor,
                response->new PersistentExactEquipment.Change(change,response),Duration.ofSeconds(3),system.scheduler())).toCompletableFuture();
        channel.reply.whenComplete((ignored,error)->ready(channel.owner.owner.subject()));
    }
    private static boolean eligible(ServerLevel level,Channel channel) {
        var request=channel.request;var player=level.getServer().getPlayerList().getPlayer(request.player());var nativeEntity=level.getEntity(request.carrier());
        if(!(nativeEntity instanceof ItemEntity entity) || entity.isRemoved() || player==null || player.level()!=level || !player.isAlive() || player.isSpectator()
                || !entity.chunkPosition().equals(new ChunkPos(request.sourceChunkX(),request.sourceChunkZ()))
                || entity.getPersistentData().getLong(FrontierV3NativeOperationMarkers.LIFETIME)!=request.sourceIncarnation()
                || !FrontierV3OwnedExactAddress.declared(entity.getItem()) || !FrontierV3OwnedExactAddress.read(entity.getItem()).equals(request.target())
                || !FrontierV3ExactItemPresentation.exactMatch(entity.getItem(),request.expectedItem())
                || !player.getBoundingBox().inflate(1,.5,1).intersects(entity.getBoundingBox()))return false;
        int capacity=FrontierV3GroundPlayerPickup.capacity(player.getInventory(),entity.getItem());
        return FrontierV3OperationPlayers.current(player).identity().incarnation()==request.playerIncarnation()
                && playerItemCount(player,request.target().subject())==0 && FrontierV3ActorHandEvidence.capturable(entity.getItem())
                && switch(request.disposition()) {
                    case INVENTORY -> capacity>=1;
                    case CREATIVE_DISCARD -> capacity==0 && player.hasInfiniteMaterials();
                };
    }
    private static int playerItemCount(ServerPlayer player,SubjectId item) {
        int count=0;
        for(int slot=0;slot<player.getInventory().getContainerSize();slot++) {
            var stack=player.getInventory().getItem(slot);
            if(FrontierV3ExactItemPresentation.itemId(stack).filter(item::equals).isPresent())count+=stack.getCount();
        }
        var cursor=player.containerMenu.getCarried();
        if(FrontierV3ExactItemPresentation.itemId(cursor).filter(item::equals).isPresent())count+=cursor.getCount();
        return count;
    }
    /** Witness of this actual callback only. Recovery still consumes durable native receipts, never a count match. */
    private static boolean destinationMatches(ServerPlayer player,EquipmentGroundPickup.Prepared request) {
        if(request.disposition()==EquipmentGroundPickup.Disposition.CREATIVE_DISCARD)return playerItemCount(player,request.target().subject())==0;
        var expected=FrontierV3OwnedExactAddress.materializedStack(request.target(),request.expectedItem());
        if(playerItemCount(player,request.target().subject())!=1)return false;
        for(int slot=0;slot<player.getInventory().getContainerSize();slot++)
            if(FrontierV3ActorHandEvidence.matches(player.getInventory().getItem(slot),expected))return true;
        return false;
    }
    private static FrontierV3OperationReceipt.Declaration declaration(EquipmentGroundPickup.Prepared request) {
        String hash;
        try{hash=HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(ExactEquipmentCodec.event(request)));}
        catch(java.security.NoSuchAlgorithmException missing){throw new IllegalStateException(missing);}
        return new FrontierV3OperationReceipt.Declaration(FrontierV3OperationReceipt.Protocol.PLAYER_GROUND_PICKUP,request.target().subject(),
                "owned-exact-pickup:"+request.operation().sequence(),hash,Set.of(
                    new FrontierV3OperationReceipt.Participant(FrontierV3OperationReceipt.Medium.ENTITY_COLUMN,Long.toString(ChunkPos.asLong(request.sourceChunkX(),request.sourceChunkZ())),request.sourceColumnIncarnation()),
                    new FrontierV3OperationReceipt.Participant(FrontierV3OperationReceipt.Medium.PLAYER,request.player().toString(),request.playerIncarnation())));
    }
}
