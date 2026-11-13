package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.ExactEquipmentCodec;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentExactEquipment;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.*;
import net.minecraft.world.inventory.*;
import org.apache.pekko.actor.typed.ActorSystem;
import org.apache.pekko.actor.typed.javadsl.AskPattern;

/** Native continuation of a retained exact shift-click. Item custody belongs only to its Pekko owner. */
final class FrontierV3OwnedExactMenuMove {
    private record Invocation(ServerPlayer player,AbstractContainerMenu menu,EquipmentContainerMove.Prepared request) { }
    private static final ThreadLocal<Invocation> INVOCATION=new ThreadLocal<>();
    private static final class Channel {
        final FrontierV3SecurityOwners.EquipmentHandle owner;
        FrontierV3ExactMenuMoveSource.Input input;
        EquipmentContainerMove.Prepared request;
        FrontierV3OperationReceipt.Declaration declaration;
        ExactEquipmentChange sent;
        CompletableFuture<PersistentExactEquipment.Receipt> reply;
        UUID player;
        SubjectId storage;
        BlockPos block;
        Channel(FrontierV3SecurityOwners.EquipmentHandle owner){this.owner=owner;}
    }
    private final FrontierV3SecurityOwners.Bindings bindings;
    private final ActorSystem<?> system;
    private final Runnable wake;
    private final Map<SubjectId,Channel> channels=new HashMap<>();
    private final Map<UUID,SubjectId> players=new HashMap<>();
    private final Map<SubjectId,SubjectId> storages=new HashMap<>();
    private final Map<BlockPos,SubjectId> blocks=new HashMap<>();
    private final ConcurrentLinkedQueue<SubjectId> ready=new ConcurrentLinkedQueue<>();
    private final Set<SubjectId> queued=ConcurrentHashMap.newKeySet(),waiting=new HashSet<>();
    private long tick=Long.MIN_VALUE;
    FrontierV3OwnedExactMenuMove(FrontierV3SecurityOwners.Bindings bindings,ActorSystem<?> system,Runnable wake) {
        this.bindings=bindings;this.system=system;this.wake=wake;
    }
    private void ready(SubjectId id){if(queued.add(id))ready.offer(id);wake.run();}
    static boolean performing(ServerPlayer player,AbstractContainerMenu menu,int slot,int button,ClickType kind) {
        var value=INVOCATION.get();
        return value!=null && value.player()==player && value.menu()==menu && player.containerMenu==menu
                && kind==ClickType.QUICK_MOVE && slot==value.request().sourceMenuSlot() && button==value.request().button()
                && menu instanceof FrontierV3MenuIdentity identity && identity.frontierV3$menuIncarnation()==value.request().menuIncarnation();
    }
    boolean blocks(BlockPos block){return blocks.containsKey(block);}
    boolean hold(ServerPlayer player,AbstractContainerMenu menu,int slot,int button,ClickType kind) {
        if(players.containsKey(player.getUUID()))return true;
        if(menu==player.inventoryMenu || !FrontierV3ExactMenuMoveSource.affects(player,menu,slot,button,kind))return false;
        FrontierV3ExactMenuMoveSource.Input input;
        try { input=FrontierV3ExactMenuMoveSource.capture(player,menu,slot,button,kind,bindings); }
        catch(IllegalArgumentException malformed) {
            io.farfrontier.palemirror.PaleMirrorMod.LOGGER.warn("PMV3_EXACT_MENU_REJECTED player={} slot={} kind={} reason=INVALID_NATIVE_DECLARATION",player.getUUID(),slot,kind);
            return true;
        }
        if(input==null || storages.containsKey(input.storage().container().id()) || channels.size()>=FrontierV3OperationLedger.maximumPendingOperations())return true;
        var state=input.owner().state().orElse(null);
        if(state==null || state.retired() || state.reservation().isPresent() || channels.containsKey(input.owner().owner.subject()))return true;
        var channel=new Channel(input.owner());channel.input=input;
        channels.put(channel.owner.owner.subject(),channel);bind(channel,player.getUUID(),input.storage());ready(channel.owner.owner.subject());return true;
    }
    private void bind(Channel channel,UUID player,EquipmentContainerMove.Storage storage) {
        var id=channel.owner.owner.subject();var position=storage.surface().position();var block=new BlockPos(position.x(),position.y(),position.z());
        if(players.containsKey(player) && !players.get(player).equals(id) || storages.containsKey(storage.container().id()) && !storages.get(storage.container().id()).equals(id))
            throw new IllegalStateException("competing exact menu move native continuations");
        channel.player=player;channel.storage=storage.container().id();channel.block=block;
        players.put(player,id);storages.put(channel.storage,id);blocks.put(block,id);
    }
    private void remove(Channel channel) {
        var id=channel.owner.owner.subject();channels.remove(id,channel);players.remove(channel.player,id);storages.remove(channel.storage,id);blocks.remove(channel.block,id);waiting.remove(id);
    }
    private void track(FrontierV3SecurityOwners.EquipmentHandle owner,EquipmentContainerMove.Prepared request) {
        var channel=channels.computeIfAbsent(owner.owner.subject(),ignored->new Channel(owner));
        if(channel.request!=null && !channel.request.equals(request))throw new IllegalStateException("exact menu move replaced its retained input");
        channel.input=null;channel.request=request;bind(channel,request.player(),request.storage());
        if(channel.declaration==null)channel.declaration=declaration(request);ready(owner.owner.subject());
    }
    void advance(ServerLevel level,FrontierV3PhysicalTransitionBudget budget,int maximum) {
        if(!level.getServer().isSameThread())throw new IllegalStateException("exact menu move outside Minecraft thread");
        if(tick!=level.getGameTime()){tick=level.getGameTime();for(var id:waiting)ready(id);waiting.clear();}
        int used=0;SubjectId published;
        while(used<maximum && budget.tryStart() && (published=bindings.pollNativeMenuMoveReady())!=null) {
            used++;var owner=bindings.equipment().get(published);
            if(owner!=null)owner.state().ifPresent(state->{
                if(state.containerMove().pending().isPresent())track(owner,state.containerMove().pending().orElseThrow().request());
                else if(channels.containsKey(owner.owner.subject()))ready(owner.owner.subject());
            });
        }
        int available=queued.size();
        while(used<maximum && available-->0 && budget.tryStart()) {
            var id=ready.poll();if(id==null)break;queued.remove(id);used++;var channel=channels.get(id);if(channel!=null)advance(level,channel);
        }
    }
    private void advance(ServerLevel level,Channel channel) {
        var published=channel.owner.state().orElse(null);
        if(channel.request!=null && published!=null && published.containerMove().pending().isEmpty()
                && published.containerMove().lastClosed().filter(value->value.observed().request().equals(channel.request)).isPresent()){remove(channel);return;}
        if(!receive(level,channel) || channel.owner.failed())return;
        var state=channel.owner.state().orElse(null);
        if(channel.request==null){prepare(level,channel,state);return;}
        if(state==null)return;
        var pending=state.containerMove().pending().orElse(null);
        if(pending==null){remove(channel);return;}
        if(!pending.request().equals(channel.request))throw new IllegalStateException("foreign exact menu move continuation");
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
            return; // A matching inventory after an unknown attempt is never replay permission.
        }
        if(!eligible(level,channel)) {
            FrontierV3MinecraftOperation.cancelUnattemptedDeferred(level,channel.declaration);
            journal.notifyWhenDurable(operation.ticket(),()->ready(channel.owner.owner.subject()));waiting.add(channel.owner.owner.subject());return;
        }
        apply(level,channel);
    }
    private void prepare(ServerLevel level,Channel channel,ExactEquipmentState state) {
        if(state==null){waiting.add(channel.owner.owner.subject());return;}
        if(state.containerMove().pending().isPresent()){track(channel.owner,state.containerMove().pending().orElseThrow().request());return;}
        var input=channel.input;var player=input.player();
        if(state.retired() || state.reservation().isPresent() || player.level()!=level || level.getServer().getPlayerList().getPlayer(player.getUUID())!=player
                || player.containerMenu!=input.menu() || !player.isAlive()){remove(channel);return;}
        if(state.transfer().isPresent() || state.combatPending() || state.death().pending().isPresent()
                || state.groundPickup().pending().isPresent() || state.playerToss().pending().isPresent() || state.groundLoss().active()) {
            waiting.add(channel.owner.owner.subject());return;
        }
        var legacy=FrontierV3DepotClickLedger.get(level);
        if(legacy.transaction(input.storage().container().id())!=null || legacy.pending().stream().anyMatch(value->value.playerId().equals(player.getUUID()))) {
            waiting.add(channel.owner.owner.subject());return;
        }
        var operation=new OwnerOperationId(EquipmentGroundPickup.publisher(channel.owner.owner),OwnerOperationId.Kind.EQUIPMENT_MENU_MOVE_PREPARE,state.revision()+1);
        EquipmentContainerMove.Prepared request;
        try {
            request=new EquipmentContainerMove.Prepared(channel.owner.owner,operation,state.revision(),state.item(),input.direction(),input.storage(),input.storageIncarnation(),
                    player.getUUID(),input.playerIncarnation(),input.menu().containerId,input.menuIncarnation(),input.playerSlot(),input.containerSlot(),input.button());
        }catch(IllegalArgumentException changed){remove(channel);player.containerMenu.broadcastFullState();return;}
        if(!request.matches(state) || !FrontierV3ExactMenuMoveSource.eligible(player,request,bindings)){remove(channel);player.containerMenu.broadcastFullState();return;}
        track(channel.owner,request);send(level,channel,request);
    }
    private boolean eligible(ServerLevel level,Channel channel) {
        var request=channel.request;var player=level.getServer().getPlayerList().getPlayer(request.player());
        return player!=null && player.level()==level && FrontierV3ExactMenuMoveSource.eligible(player,request,bindings)
                && channel.owner.state().flatMap(state->state.containerMove().pending()).filter(pending->pending.request().equals(request) && pending.observed().isEmpty()).isPresent();
    }
    private void apply(ServerLevel level,Channel channel) {
        var request=channel.request;var player=level.getServer().getPlayerList().getPlayer(request.player());var menu=player.containerMenu;
        var storage=FrontierV3ExactMenuMoveSource.physical(player,request.storage()).orElseThrow();
        var ports=List.of(storage.persistence().get(),FrontierV3OperationPlayers.current(player));
        if(!channel.declaration.participants().equals(ports.stream().map(FrontierV3MinecraftOperation.Participant::identity).collect(java.util.stream.Collectors.toSet())))return;
        var result=FrontierV3MinecraftOperation.applyDeferred(level,channel.declaration,ports,()->eligible(level,channel),FrontierV3NativeEffect.observed(()-> {
            if(INVOCATION.get()!=null)throw new IllegalStateException("nested exact menu move invocation");
            INVOCATION.set(new Invocation(player,menu,request));
            try{menu.clicked(request.sourceMenuSlot(),request.button(),ClickType.QUICK_MOVE,player);}finally{INVOCATION.remove();}
            return postimage(menu,request);
        }),()->postimage(menu,request));
        menu.broadcastFullState();var journal=FrontierV3OperationLedger.get(level);
        journal.find(channel.declaration).ifPresent(operation->journal.notifyWhenDurable(operation.ticket(),()->ready(channel.owner.owner.subject())));
        if(result.complete())ready(channel.owner.owner.subject());
    }
    private static boolean postimage(AbstractContainerMenu menu,EquipmentContainerMove.Prepared request) {
        var destination=menu.getSlot(request.destinationMenuSlot()).getItem();
        return menu.getCarried().isEmpty() && menu.getSlot(request.sourceMenuSlot()).getItem().isEmpty()
                && FrontierV3OwnedExactAddress.declared(destination) && FrontierV3OwnedExactAddress.read(destination).equals(request.target())
                && FrontierV3ExactItemPresentation.exactMatch(destination,request.successor());
    }
    private boolean receive(ServerLevel level,Channel channel) {
        if(channel.reply==null)return true;
        if(!channel.reply.isDone()) {
            if(channel.owner.state().filter(state->state.containerMove().accepted(channel.sent)).isEmpty())return false;
            channel.reply=null;channel.sent=null;return true; // Same durable publication already acknowledges this exact request.
        }
        var reply=channel.reply;channel.reply=null;
        try {
            var receipt=reply.join();channel.owner.published(new PersistentExactEquipment.Projection(receipt.state().revision(),receipt.state()));
            if(receipt.status()!=PersistentExactEquipment.Status.COMPLETED) {
                if(channel.sent instanceof EquipmentContainerMove.Prepared){remove(channel);return false;}
                throw new IllegalStateException("exact menu move consequence refused");
            }
            channel.sent=null;return true;
        }catch(CompletionException unavailable){send(level,channel,channel.sent);return false;}
    }
    private void send(ServerLevel level,Channel channel,ExactEquipmentChange change) {
        channel.sent=Objects.requireNonNull(change);
        var prerequisite=change instanceof EquipmentContainerMove.Prepared?CompletableFuture.<Void>completedFuture(null):FrontierV3OperationLedger.get(level).persistAsync(level);
        channel.reply=prerequisite.thenCompose(ignored->AskPattern.<PersistentExactEquipment.Command,PersistentExactEquipment.Receipt>ask(channel.owner.actor,
                response->new PersistentExactEquipment.Change(change,response),Duration.ofSeconds(3),system.scheduler())).toCompletableFuture();
        channel.reply.whenComplete((ignored,error)->ready(channel.owner.owner.subject()));
    }
    private void observe(ServerLevel level,Channel channel,FrontierV3OperationReceipt operation,ExactEquipmentChange.Outcome outcome) {
        send(level,channel,new EquipmentContainerMove.Observed(channel.request,new OwnerOperationId(EquipmentGroundPickup.publisher(channel.owner.owner),
                OwnerOperationId.Kind.EQUIPMENT_MENU_MOVE_OUTCOME,operation.sequence()),outcome,operation.ticket(),operation.declaration().fingerprint()));
    }
    private void close(ServerLevel level,Channel channel,EquipmentContainerMove.Observed observed) {
        var journal=FrontierV3OperationLedger.get(level);var operation=journal.find(observed.nativeTicket()).orElse(null);
        if(operation==null) {
            if(!journal.retired(observed.nativeTicket(),observed.operation().sequence())) {
                if(journal.isDirty() || !journal.durableReady())journal.persistAsync(level).whenComplete((ignored,error)->ready(channel.owner.owner.subject()));return;
            }
        }else {
            if(!operation.declaration().equals(channel.declaration) || operation.sequence()!=observed.operation().sequence()
                    || !operation.declaration().fingerprint().equals(observed.nativeFingerprint())
                    || operation.cancelled()!=(observed.outcome()==ExactEquipmentChange.Outcome.UNUSED))throw new IllegalStateException("foreign exact menu move native receipt");
            if(!operation.cancelled() && !FrontierV3MinecraftOperation.recoverOutcome(level,operation.ticket()))return;
            journal.closeOwner(operation.ticket());if(journal.require(operation.ticket()).retirable())journal.retire(operation.ticket());
        }
        send(level,channel,new EquipmentContainerMove.Closed(observed,new OwnerOperationId(observed.operation().producer(),OwnerOperationId.Kind.EQUIPMENT_MENU_MOVE_CLOSED,observed.operation().sequence())));
    }
    private static FrontierV3OperationReceipt.Declaration declaration(EquipmentContainerMove.Prepared request) {
        String hash;
        try{hash=HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(ExactEquipmentCodec.event(request)));}
        catch(java.security.NoSuchAlgorithmException missing){throw new IllegalStateException(missing);}
        var at=request.storage().surface().position();
        return new FrontierV3OperationReceipt.Declaration(FrontierV3OperationReceipt.Protocol.PLAYER_CONTAINER_CLICK,request.target().subject(),
                "owned-exact-menu-move:"+request.operation().sequence(),hash,Set.of(
                    new FrontierV3OperationReceipt.Participant(FrontierV3OperationReceipt.Medium.PLAYER,request.player().toString(),request.playerIncarnation()),
                    new FrontierV3OperationReceipt.Participant(FrontierV3OperationReceipt.Medium.TERRAIN,Long.toString(BlockPos.asLong(at.x(),at.y(),at.z())),request.storageIncarnation())));
    }
}
