package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import net.minecraft.world.Container;
import net.minecraft.world.Containers;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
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

/** Native continuations across declared storage: menu moves, slot egress and provider removal.
 * Item/quantity custody belongs to its existing Pekko owner; input maps are not canonical state. */
final class FrontierV3OwnedExactMenuMove {
    private record Invocation(ServerPlayer player,AbstractContainerMenu menu,EquipmentContainerMove.Prepared request) { }
    private static final ThreadLocal<Invocation> INVOCATION=new ThreadLocal<>();
    private static final class Channel {
        final FrontierV3SecurityOwners.EquipmentHandle owner;
        FrontierV3ExactMenuMoveSource.Input input;
        EquipmentContainerMove.Request request;
        FrontierV3OperationReceipt.Declaration declaration;
        ExactEquipmentChange sent;
        CompletableFuture<PersistentExactEquipment.Receipt> reply;
        DropInput dropInput;
        boolean abandoned, outcomeHeld;
        UUID player;
        SubjectId storage;
        BlockPos block;
        Channel(FrontierV3SecurityOwners.EquipmentHandle owner){this.owner=owner;}
    }
    private record DropInput(FrontierV3PhysicalContainer source,ItemStack stack,ItemStack before,ItemEntity birth) { }
    private static final ThreadLocal<List<ItemEntity>> DROP_PLAN=new ThreadLocal<>();
    private final Map<BlockPos,Set<SubjectId>> drops=new HashMap<>();
    private final Map<BlockPos,Removal> removals=new HashMap<>();
    private final Map<BlockPos,List<StockDrop>> stockDrops=new HashMap<>();
    private record Removal(EquipmentContainerMove.Source storage,BlockState before,BlockState after,
            FrontierV3ContainerRemovalContext.Source destruction) { }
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
    boolean disrupting(SubjectId container){return removals.values().stream().anyMatch(value->value.storage().container().id().equals(container));}
    static boolean captureDrop(Level level,net.minecraft.world.entity.Entity entity) {
        var plan=DROP_PLAN.get();
        if(plan==null || !(entity instanceof ItemEntity item))return false;
        plan.add(item);return true;
    }
    boolean hold(ServerPlayer player,AbstractContainerMenu menu,int slot,int button,ClickType kind) {
        if(players.containsKey(player.getUUID()))return true;
        if(menu==player.inventoryMenu || !FrontierV3ExactMenuMoveSource.affects(player,menu,slot,button,kind))return false;
        FrontierV3ExactMenuMoveSource.Input input;
        try {
            FrontierV3ExactMenuMoveSource.admitInitialInteraction(player,menu);
            input=FrontierV3ExactMenuMoveSource.capture(player,menu,slot,button,kind,bindings);
        }
        catch(IllegalArgumentException malformed) {
            io.farfrontier.palemirror.PaleMirrorMod.LOGGER.warn("PMV3_EXACT_MENU_REJECTED player={} slot={} kind={} reason=INVALID_NATIVE_DECLARATION",player.getUUID(),slot,kind);
            return true;
        }
        if(input==null){menu.broadcastFullState();return true;}
        if(disrupting(input.storage().container().id()) || storages.containsKey(input.storage().container().id()) || channels.size()>=FrontierV3OperationLedger.maximumPendingOperations())return true;
        var state=input.owner().state().orElse(null);
        if(state==null || state.retired() || state.reservation().isPresent() || channels.containsKey(input.owner().owner.subject()))return true;
        var channel=new Channel(input.owner());channel.input=input;
        channels.put(channel.owner.owner.subject(),channel);bind(channel,player.getUUID(),input.storage());ready(channel.owner.owner.subject());return true;
    }
    private void bind(Channel channel,UUID player,EquipmentContainerMove.Source storage) {
        var id=channel.owner.owner.subject();var position=storage.surface().position();var block=new BlockPos(position.x(),position.y(),position.z());
        if(players.containsKey(player) && !players.get(player).equals(id) || storages.containsKey(storage.container().id()) && !storages.get(storage.container().id()).equals(id))
            throw new IllegalStateException("competing exact menu move native continuations");
        channel.player=player;channel.storage=storage.container().id();channel.block=block;
        players.put(player,id);storages.put(channel.storage,id);blocks.put(block,id);
    }
    private void remove(Channel channel) {
        var id=channel.owner.owner.subject();channels.remove(id,channel);players.remove(channel.player,id);storages.remove(channel.storage,id);blocks.remove(channel.block,id);waiting.remove(id);
        if(channel.block!=null)drops.computeIfPresent(channel.block,(ignored,items)->{items.remove(id);return items.isEmpty()?null:items;});
    }
    private void track(FrontierV3SecurityOwners.EquipmentHandle owner,EquipmentContainerMove.Request request) {
        var channel=channels.computeIfAbsent(owner.owner.subject(),ignored->new Channel(owner));
        if(channel.request!=null && !channel.request.equals(request))throw new IllegalStateException("exact menu move replaced its retained input");
        channel.input=null;channel.request=request;
        if(request instanceof EquipmentContainerMove.Prepared menu)bind(channel,menu.player(),request.storage());
        else {
            var p=request.storage().surface().position();channel.block=new BlockPos(p.x(),p.y(),p.z());channel.storage=request.storage().container().id();
            drops.computeIfAbsent(channel.block,ignored->new HashSet<>()).add(owner.owner.subject());
        }
        if(channel.declaration==null)channel.declaration=declaration(request);ready(owner.owner.subject());
    }
    void advance(ServerLevel level,FrontierV3PhysicalTransitionBudget budget,int maximum) {
        if(!level.getServer().isSameThread())throw new IllegalStateException("exact menu move outside Minecraft thread");
        if(tick!=level.getGameTime()){tick=level.getGameTime();for(var id:waiting)ready(id);waiting.clear();}
        var journal=FrontierV3OperationLedger.get(level);
        for(var operation:journal.probe(FrontierV3OperationReceipt.Protocol.OWNED_CONTAINER_REMOVAL,4)) {
            if(journal.recoveredUnused(operation.ticket())) {
                FrontierV3MinecraftOperation.cancelUnattemptedDeferred(level,operation.declaration());continue;
            }
            if(operation.cancelled() || FrontierV3MinecraftOperation.recoverOutcome(level,operation.ticket())
                    && journal.require(operation.ticket()).applied().equals(operation.declaration().participants())) {
                journal.closeOwner(operation.ticket());if(journal.require(operation.ticket()).retirable())journal.retire(operation.ticket());journal.persistAsync(level);
            }
        }
        int used=0;SubjectId published;
        while(used<maximum && budget.tryStart() && (published=bindings.pollNativeMenuMoveReady())!=null) {
            used++;var owner=bindings.equipment().get(published);
            if(owner!=null)owner.state().ifPresent(state->{
                state.containerMove().lastClosed().filter(closed->closed.observed().request() instanceof EquipmentContainerMove.Prepared)
                        .ifPresent(closed->journal.forgetCheckpoint(closed.observed().nativeTicket()));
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
                && published.containerMove().lastClosed().filter(value->value.observed().request().equals(channel.request)).isPresent()){
            if(channel.request instanceof EquipmentContainerMove.Prepared)published.containerMove().lastClosed().ifPresent(value->FrontierV3OperationLedger.get(level).forgetCheckpoint(value.observed().nativeTicket()));
            remove(channel);return;
        }
        if(!receive(level,channel) || channel.owner.failed())return;
        var state=channel.owner.state().orElse(null);
        if(channel.request==null){prepare(level,channel,state);return;}
        if(state==null)return;
        var pending=state.containerMove().pending().orElse(null);
        if(pending==null){
            state.containerMove().lastClosed().filter(closed->closed.observed().request() instanceof EquipmentContainerMove.Prepared)
                    .ifPresent(closed->FrontierV3OperationLedger.get(level).forgetCheckpoint(closed.observed().nativeTicket()));
            remove(channel);return;
        }
        if(!pending.request().equals(channel.request))throw new IllegalStateException("foreign exact menu move continuation");
        if(pending.observed().filter(value->value.outcome()!=ExactEquipmentChange.Outcome.AMBIGUOUS).isPresent()) {
            close(level,channel,pending.observed().orElseThrow());return;
        }
        if(!channel.abandoned && !delegateDestination(level,channel))return;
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
            if(channel.request instanceof EquipmentContainerMove.Prepared) {
                if(pending.observed().isEmpty())observe(level,channel,operation,ExactEquipmentChange.Outcome.AMBIGUOUS);
                return;
            }
            if(journal.isDirty() || !journal.durableReady())journal.persistAsync(level).whenComplete((ignored,error)->ready(channel.owner.owner.subject()));
            return; // A matching inventory after an unknown attempt is never replay permission.
        }
        if(channel.request instanceof EquipmentContainerMove.DropPrepared) {
            if(channel.abandoned || channel.dropInput==null || !dropEligible(level,channel)) {
                channel.abandoned=true;FrontierV3MinecraftOperation.cancelUnattemptedDeferred(level,channel.declaration);
                journal.notifyWhenDurable(operation.ticket(),()->ready(channel.owner.owner.subject()));waiting.add(channel.owner.owner.subject());
            }else if(!journal.durableOperation(operation.ticket()))journal.persistAsync(level).whenComplete((ignored,error)->ready(channel.owner.owner.subject()));
            return; // Only the retained original container callback may consume this prepared drop.
        }
        if(!eligible(level,channel)) {
            journal.sealUnattemptedCancellation(operation.ticket());ready(channel.owner.owner.subject());return;
        }
        apply(level,channel);
    }
    private void prepare(ServerLevel level,Channel channel,ExactEquipmentState state) {
        if(state==null){waiting.add(channel.owner.owner.subject());return;}
        if(state.containerMove().pending().isPresent()){track(channel.owner,state.containerMove().pending().orElseThrow().request());return;}
        if(channel.dropInput!=null){prepareDrop(level,channel,state);return;}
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
        var request=(EquipmentContainerMove.Prepared)channel.request;var player=level.getServer().getPlayerList().getPlayer(request.player());
        return !channel.abandoned && player!=null && player.level()==level && FrontierV3ExactMenuMoveSource.eligible(player,request,bindings)
                && destinationDelegated(level,request)
                && channel.owner.state().flatMap(state->state.containerMove().pending()).filter(pending->pending.request().equals(request) && pending.observed().isEmpty()).isPresent();
    }
    private void apply(ServerLevel level,Channel channel) {
        var request=(EquipmentContainerMove.Prepared)channel.request;var player=level.getServer().getPlayerList().getPlayer(request.player());var menu=player.containerMenu;
        var storage=FrontierV3ExactMenuMoveSource.physical(player,request.storage()).orElseThrow();
        var ports=List.of(storage.persistence().get(),FrontierV3OperationPlayers.current(player));
        if(!channel.declaration.participants().equals(ports.stream().map(FrontierV3MinecraftOperation.Participant::identity).collect(java.util.stream.Collectors.toSet())))return;
        var result=FrontierV3MinecraftOperation.applyCheckpoint(level,channel.declaration,ports,()->eligible(level,channel),FrontierV3NativeEffect.observed(()-> {
            if(INVOCATION.get()!=null)throw new IllegalStateException("nested exact menu move invocation");
            INVOCATION.set(new Invocation(player,menu,request));
            try{menu.clicked(request.sourceMenuSlot(),request.button(),ClickType.QUICK_MOVE,player);}finally{INVOCATION.remove();}
            return postimage(menu,request);
        }),()->postimage(menu,request));
        menu.broadcastFullState();var journal=FrontierV3OperationLedger.get(level);
        if(!result.pending())ready(channel.owner.owner.subject());else waiting.add(channel.owner.owner.subject());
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
                if(channel.sent instanceof EquipmentContainerMove.Request){remove(channel);return false;}
                throw new IllegalStateException("exact menu move consequence refused");
            }
            channel.sent=null;return true;
        }catch(CompletionException unavailable){send(level,channel,channel.sent);return false;}
    }
    private void send(ServerLevel level,Channel channel,ExactEquipmentChange change) {
        channel.sent=Objects.requireNonNull(change);
        if(change instanceof EquipmentContainerMove.Observed observed && observed.request() instanceof EquipmentContainerMove.Prepared
                && FrontierV3OwnedMenuResultControl.held(level.getServer())) {
            if(!channel.outcomeHeld)io.farfrontier.palemirror.PaleMirrorMod.LOGGER.info("PMV3_MENU_RESULT_HELD owner={} ticket={} outcome={}",
                    channel.owner.owner.subject(),observed.nativeTicket(),observed.outcome());
            channel.outcomeHeld=true;waiting.add(channel.owner.owner.subject());return;
        }
        var prerequisite=change instanceof EquipmentContainerMove.Request || channel.request instanceof EquipmentContainerMove.Prepared
                ?CompletableFuture.<Void>completedFuture(null):FrontierV3OperationLedger.get(level).persistAsync(level);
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
            if(channel.request instanceof EquipmentContainerMove.Prepared)throw new IllegalStateException("exact menu continuation lost its retained native result");
            if(!journal.retired(observed.nativeTicket(),observed.operation().sequence())) {
                if(journal.isDirty() || !journal.durableReady())journal.persistAsync(level).whenComplete((ignored,error)->ready(channel.owner.owner.subject()));return;
            }
        }else {
            if(!operation.declaration().equals(channel.declaration) || operation.sequence()!=observed.operation().sequence()
                    || !operation.declaration().fingerprint().equals(observed.nativeFingerprint())
                    || operation.cancelled()!=(observed.outcome()==ExactEquipmentChange.Outcome.UNUSED))throw new IllegalStateException("foreign exact menu move native receipt");
            if(!operation.cancelled() && !FrontierV3MinecraftOperation.recoverOutcome(level,operation.ticket()))return;
        }
        if(!releaseDepartedSlot(level,channel,observed))return;
        if(operation!=null){journal.closeOwner(operation.ticket());if(!(channel.request instanceof EquipmentContainerMove.Prepared) && journal.require(operation.ticket()).retirable())journal.retire(operation.ticket());}
        send(level,channel,new EquipmentContainerMove.Closed(observed,new OwnerOperationId(observed.operation().producer(),OwnerOperationId.Kind.EQUIPMENT_MENU_MOVE_CLOSED,observed.operation().sequence())));
    }
    /** Child intent is durable before allocation; it remains pending until unused/departed capacity is released. */
    private boolean delegateDestination(ServerLevel level,Channel channel) {
        if(!(channel.request instanceof EquipmentContainerMove.Prepared request) || request.direction()!=EquipmentContainerMove.Direction.RETURN)return true;
        var allocation=FrontierV3IndependentContainerSlots.delegate(level,request.storage(),IndependentContainerSlot.returned(request));
        if(allocation==FrontierV3IndependentContainerSlots.Allocation.REFUSED){channel.abandoned=true;return true;}
        if(allocation==FrontierV3IndependentContainerSlots.Allocation.READY)return true;
        waiting.add(channel.owner.owner.subject());return false;
    }
    private static boolean destinationDelegated(ServerLevel level,EquipmentContainerMove.Prepared request) {
        return request.direction()!=EquipmentContainerMove.Direction.RETURN || FrontierV3IndependentContainerSlots.holds(level,request.storage(),
                (InventoryCustody.ContainerSlot)request.successor().custody(),request.target());
    }
    private boolean releaseDepartedSlot(ServerLevel level,Channel channel,EquipmentContainerMove.Observed observed) {
        boolean release=observed.request() instanceof EquipmentContainerMove.Prepared request
                ? request.direction()==EquipmentContainerMove.Direction.RETURN
                    ? observed.outcome()==ExactEquipmentChange.Outcome.UNUSED:observed.outcome()==ExactEquipmentChange.Outcome.APPLIED
                : observed.outcome()==ExactEquipmentChange.Outcome.APPLIED;
        if(!release)return true;
        int slot=observed.request() instanceof EquipmentContainerMove.Prepared request?request.containerSlot().inventorySlot()
                :((InventoryCustody.ContainerSlot)observed.request().expectedItem().custody()).slot();
        if(FrontierV3IndependentContainerSlots.release(level,observed.request().storage(),slot,channel.owner.owner,new IndependentContainerSlotChanged.MenuRelease(observed)))return true;
        waiting.add(channel.owner.owner.subject());return false;
    }
    /** Explicit declaration selects the provider. Neither item kind nor nearby blocks adopt storage. */
    private EquipmentContainerMove.Source storage(ServerLevel level,BlockPos position) {
        var entity=level.getBlockEntity(position);if(entity==null)return null;
        var id=entity.getPersistentData().getString(FrontierV3ExactItemPresentation.CONTAINER_ID_KEY);
        if(id.isBlank())return null;
        var storage=FrontierV3ExactContainerSources.resolve(level,bindings,new SubjectId(id));if(storage==null)return null;
        var p=storage.surface().position();
        if(!position.equals(new BlockPos(p.x(),p.y(),p.z())))throw new IllegalArgumentException("adopted storage changed its declared position");
        return storage;
    }
    private static FrontierV3PhysicalContainer physical(ServerLevel level,EquipmentContainerMove.Source storage) {
        var p=storage.surface().position();
        return FrontierV3FixedContainerProviders.inspect(level,new BlockPos(p.x(),p.y(),p.z()),storage.container())
                .filter(FrontierV3PhysicalContainer::declared).orElse(null);
    }
    boolean owns(ServerLevel level,BlockPos position) {
        if(storage(level,position)!=null)return true;
        var entity=level.getBlockEntity(position);if(entity==null)return false;
        var id=entity.getPersistentData().getString(FrontierV3ExactItemPresentation.CONTAINER_ID_KEY);if(id.isBlank())return false;
        var runtime=FrontierV3ServerLifecycle.runtimeFor(level.getServer());var state=runtime==null?null:runtime.decodedState().orElse(null);
        var provider=state==null?null:state.inventory().containers().get(new SubjectId(id));if(provider==null)return false;
        var surface=state.inventory().surfaces().get(provider.id());var p=surface.position();
        return surface.fixed() && position.equals(new BlockPos(p.x(),p.y(),p.z())) && switch(provider.purpose()) {
            case RESOURCE_STORAGE,PRODUCTION_STATION->true;
            default->false;
        };
    }
    boolean defers(ServerLevel level,List<FrontierV3ManagedBlockWrites.PlannedWrite> writes) {
        return writes.stream().anyMatch(write->!level.getBlockState(write.position()).is(write.replacement().getBlock()) && owns(level,write.position()));
    }
    boolean prepareWrites(ServerLevel level,List<FrontierV3ManagedBlockWrites.PlannedWrite> writes) {
        boolean ready=true;
        for(var write:writes) {
            var before=level.getBlockState(write.position());
            if(before.is(write.replacement().getBlock()))continue;
            var storage=storage(level,write.position());if(storage==null){if(owns(level,write.position()))ready=false;continue;}
            var source=physical(level,storage);if(source==null || blocks(write.position())){ready=false;continue;}
            var removal=removals.get(write.position());
            if(removal==null) {
                FrontierV3ContainerRemovalContext.Source parent;
                if(storage.capacityAuthority()==EquipmentContainerMove.CapacityAuthority.KERNEL_PROVIDER) {
                    var runtime=FrontierV3ServerLifecycle.runtimeFor(level.getServer());
                    if(runtime==null){ready=false;continue;}
                    var prepared=FrontierV3ContainerBlockOperation.prepare(level,runtime,source,before,write.replacement());
                    if(prepared==null){ready=false;continue;}
                    parent=FrontierV3ContainerRemovalContext.source(storage.container().id(),storage.capacityAuthority(),prepared.witness().operation(),prepared.port());
                }else {
                    var port=FrontierV3OperationChunks.current(level,write.position());var intent=new net.minecraft.nbt.CompoundTag();
                    intent.putString("container",storage.container().id().value());intent.putLong("lease",storage.custody().authorityEpoch());
                    intent.putLong("provider",source.persistence().get().identity().incarnation());
                    intent.put("before",net.minecraft.nbt.NbtUtils.writeBlockState(before));intent.put("after",net.minecraft.nbt.NbtUtils.writeBlockState(write.replacement()));
                    String hash=FrontierV3OperationFingerprint.of(intent);
                    var declaration=new FrontierV3OperationReceipt.Declaration(FrontierV3OperationReceipt.Protocol.OWNED_CONTAINER_REMOVAL,
                            storage.container().id(),"owned-storage-removal:"+hash,hash,Set.of(port.identity()));
                    var journal=FrontierV3OperationLedger.get(level);if(!journal.canPrepare(declaration)){ready=false;continue;}
                    parent=FrontierV3ContainerRemovalContext.source(storage.container().id(),storage.capacityAuthority(),journal.prepare(declaration),port);
                }
                removal=new Removal(storage,before,write.replacement(),parent);removals.put(write.position(),removal);
            }
            var parentJournal=FrontierV3OperationLedger.get(level);var parentOperation=parentJournal.require(removal.destruction().parent().ticket());
            if(parentOperation.cancelled() || !parentJournal.unattempted(parentOperation.ticket())){ready=false;continue;}
            if(!parentJournal.durableOperation(parentOperation.ticket())){parentJournal.persistAsync(level).whenComplete((ignored,error)->wake.run());ready=false;continue;}
            if(!removal.before().equals(before) || !removal.after().equals(write.replacement())){ready=false;continue;}
            // Existing native transfers can now reach an explicit unused-effect outcome
            // while their provider still exists. Completion/recovery is never blocked.
            boolean slotsReady=prepareStockDrops(level,storage,source);
            for(int slot=0;slot<source.inventory().getContainerSize();slot++) {
                var stack=source.inventory().getItem(slot);if(stack.isEmpty())continue;
                if(!FrontierV3OwnedExactAddress.declared(stack)) {
                    if(storage.capacityAuthority()!=EquipmentContainerMove.CapacityAuthority.KERNEL_PROVIDER && FrontierV3ExactItemPresentation.itemId(stack).isPresent())slotsReady=false;
                    continue;
                }
                var address=FrontierV3OwnedExactAddress.read(stack);var owner=bindings.equipment().get(address.subject());
                if(owner==null || !owner.owner.equals(address) || owner.failed()){slotsReady=false;continue;}
                var state=owner.state().orElse(null);var channel=channels.get(address.subject());
                if(channel==null) {
                    if(state==null || state.retired() || state.transfer().isPresent() || state.combatPending() || state.death().pending().isPresent()
                            || state.groundPickup().pending().isPresent() || state.playerToss().pending().isPresent() || state.groundLoss().active()
                            || state.containerMove().pending().isPresent()){slotsReady=false;continue;}
                    if(!state.item().custody().equals(new InventoryCustody.ContainerSlot(storage.container().id(),slot))
                            || !FrontierV3ExactItemPresentation.exactMatch(stack,state.item())){slotsReady=false;continue;}
                    if(channels.size()>=FrontierV3OperationLedger.maximumPendingOperations()){slotsReady=false;continue;}
                    var plan=new ArrayList<ItemEntity>();if(DROP_PLAN.get()!=null)throw new IllegalStateException("nested storage drop planning");
                    DROP_PLAN.set(plan);
                    try{Containers.dropItemStack(level,write.position().getX(),write.position().getY(),write.position().getZ(),stack.copy());}
                    finally{DROP_PLAN.remove();}
                    if(plan.size()!=1 || !FrontierV3ExactItemPresentation.exactMatch(plan.getFirst().getItem(),state.item()))
                        throw new IllegalStateException("native exact storage drop changed its single item");
                    channel=new Channel(owner);channel.dropInput=new DropInput(source,stack,stack.copy(),plan.getFirst());
                    channels.put(address.subject(),channel);prepareDrop(level,channel,state);slotsReady=false;continue;
                }
                if(!(channel.request instanceof EquipmentContainerMove.DropPrepared request) || channel.abandoned
                        || !request.storage().equals(storage) || !dropEligible(level,channel)) {slotsReady=false;continue;}
                var operation=FrontierV3OperationLedger.get(level).find(channel.declaration).orElse(null);
                if(operation==null || operation.cancelled() || !FrontierV3OperationLedger.get(level).durableOperation(operation.ticket()))slotsReady=false;
            }
            if(storage.capacityAuthority()==EquipmentContainerMove.CapacityAuthority.KERNEL_PROVIDER) {
                var runtime=FrontierV3ServerLifecycle.runtimeFor(level.getServer());var provider=runtime.decodedState().orElseThrow().inventory().containers().get(storage.container().id());
                for(var slot:provider.independentSlots().keySet())if(source.inventory().getItem(slot).isEmpty())slotsReady=false;
            }
            if(!slotsReady || !receiptCapacity(level,source,write.position()))ready=false;
        }
        return ready;
    }
    private static final class StockDrop {
        final FrontierV3OwnedStockNative.Channel channel;
        final FrontierV3PhysicalContainer source;
        final ResourceStockNativeEffect.ContainerDrop effect;
        final FrontierV3ContainerRemovalContext.Source removal;
        final Map<Integer,ItemStack> before;
        final List<ItemEntity> births;
        StockDrop(FrontierV3OwnedStockNative.Channel channel,FrontierV3PhysicalContainer source,ResourceStockNativeEffect.ContainerDrop effect,
                Map<Integer,ItemStack> before,List<ItemEntity> births,FrontierV3ContainerRemovalContext.Source removal) {
            this.removal=removal;this.channel=channel;this.source=source;this.effect=effect;this.before=Map.copyOf(before);this.births=List.copyOf(births);
        }
        List<FrontierV3MinecraftOperation.Participant> ports() {
            var ports=new ArrayList<FrontierV3MinecraftOperation.Participant>();ports.add(removal.port());
            births.forEach(item->ports.add(FrontierV3OperationEntityParticipant.birth(item)));return List.copyOf(ports);
        }
    }
    private boolean prepareStockDrops(ServerLevel level,EquipmentContainerMove.Source storage,FrontierV3PhysicalContainer source) {
        if(storage.capacityAuthority()==EquipmentContainerMove.CapacityAuthority.KERNEL_PROVIDER)return bindings.containerStocks(storage.container().id()).isEmpty();
        if(!(storage instanceof EquipmentContainerMove.Storage warehouse))return bindings.containerStocks(storage.container().id()).isEmpty();
        var service=FrontierV3PersistentHosts.stockNative(level);if(service==null)return false;
        var at=source.position();var active=stockDrops.computeIfAbsent(at,ignored->new ArrayList<>());boolean ready=true;
        for(var owner:bindings.containerStocks(storage.container().id())) {
            var read=owner.read().orElse(null);if(read==null || owner.failed()){ready=false;continue;}
            var accounts=read.accounts().stream().filter(account->account.custody() instanceof ResourceCustody.Container container && container.containerId().equals(storage.container().id())).toList();
            for(var account:accounts) {
                var bindings=read.bindings().getOrDefault(account.id(),List.of());
                if(bindings.isEmpty()){ready=false;continue;} // Canonical stock without an observed layout is not unmanaged inventory.
                var drop=active.stream().filter(value->value.channel.owner==owner && value.effect.expected().id().equals(account.id())).findFirst().orElse(null);
                if(drop==null) {
                    if(!read.state().nativeEffects().available(Set.of(account.id()))
                            || read.state().pending().values().stream().anyMatch(pending->pending.request().accounts().contains(account.id()))) {ready=false;continue;}
                    var births=new ArrayList<ItemEntity>();var portions=new ArrayList<ResourceStockNativeEffect.DropPortion>();var before=new HashMap<Integer,ItemStack>();
                    boolean current=true;
                    for(var binding:bindings) {
                        if(!(binding.address() instanceof PhysicalStackAddress.ContainerSlot slot)
                                || !slot.slot().containerId().equals(storage.container().id()) || slot.slot().slot()>=source.inventory().getContainerSize()) {current=false;break;}
                        var stack=source.inventory().getItem(slot.slot().slot());
                        if(!FrontierV3OwnedStockNativeEffects.matches(stack,binding)){current=false;break;}
                        before.put(slot.slot().slot(),stack.copy());var plan=new ArrayList<ItemEntity>();
                        if(DROP_PLAN.get()!=null)throw new IllegalStateException("nested quantity drop planning");DROP_PLAN.set(plan);
                        try{Containers.dropItemStack(level,at.getX(),at.getY(),at.getZ(),stack.copy());}finally{DROP_PLAN.remove();}
                        for(var item:plan) {
                            var p=item.blockPosition();long incarnation=FrontierV3NativeOperationMarkers.lifetime(item.getPersistentData());
                            var portion=new ResourceStockNativeEffect.DropPortion(slot.slot().slot(),item.getItem().getCount(),item.getUUID(),incarnation,
                                    new BlockPosition(p.getX(),p.getY(),p.getZ()));
                            new FrontierV3OwnedGroundAddress(owner.owner,portion.account(),item.getUUID(),1,incarnation).bind(item);
                            births.add(item);portions.add(portion);
                        }
                    }
                    if(!current){ready=false;continue;}
                    var effect=new ResourceStockNativeEffect.ContainerDrop(account,bindings,warehouse,source.persistence().get().identity().incarnation(),portions,removals.get(at).destruction().parent());
                    var channel=service.begin(owner,effect);
                    if(channel==null || !channel.effect.equals(effect)){ready=false;continue;}
                    drop=new StockDrop(channel,source,effect,before,births,removals.get(at).destruction());active.add(drop);
                }
                var admitted=drop.channel;
                if(!service.ready(admitted) || !stockDropEligible(level,drop.effect)
                        || owner.state().map(state->state.nativeEffects().pending().get(admitted.request.operation().sequence()))
                            .filter(pending->pending.request().equals(admitted.request) && pending.observed().isEmpty()).isEmpty()) {ready=false;continue;}
                var declaration=FrontierV3OwnedStockNative.declaration(drop.channel.request,drop.ports());var journal=FrontierV3OperationLedger.get(level);
                if(!journal.canPrepare(declaration)){ready=false;continue;}
                var operation=journal.prepare(declaration);
                if(operation.cancelled() || !journal.unattempted(operation.ticket())){ready=false;continue;}
                if(!journal.durableOperation(operation.ticket())){journal.persistAsync(level).whenComplete((ignored,error)->wake.run());ready=false;}
            }
        }
        return ready;
    }
    boolean stockDropEligible(ServerLevel level,ResourceStockNativeEffect.ContainerDrop effect) {
        var p=effect.storage().surface().position();var at=new BlockPos(p.x(),p.y(),p.z());
        var removal=removals.get(at);if(removal==null || !removal.destruction().parent().equals(effect.removal()))return false;
        var drop=stockDrops.getOrDefault(at,List.of()).stream().filter(value->value.effect.equals(effect)).findFirst().orElse(null);
        if(drop==null || drop.channel.denied || drop.channel.cancelling)return false;
        var source=physical(level,effect.storage());
        return source!=null && FrontierV3ItemHandlerStorage.same(source.inventory(),drop.source.inventory())
                && source.persistence().get().identity().incarnation()==effect.sourceIncarnation()
                && drop.before.entrySet().stream().allMatch(entry->ItemStack.matches(source.inventory().getItem(entry.getKey()),entry.getValue()))
                && drop.births.stream().allMatch(item->!item.isRemoved() && level.getEntity(item.getUUID())==null);
    }
    private boolean dropStock(ServerLevel level,Container inventory,ItemStack stack,BlockPos at) {
        int slot=slotIndex(stack,inventory);
        var drop=stockDrops.getOrDefault(at,List.of()).stream().filter(value->value.before.containsKey(slot)).findFirst().orElse(null);
        if(drop==null)return false;
        if(!FrontierV3ItemHandlerStorage.same(inventory,drop.source.inventory()))throw new IllegalStateException("quantity drop changed its source provider");
        var service=FrontierV3PersistentHosts.stockNative(level);
        if(service==null || !service.ready(drop.channel))throw new IllegalStateException("native quantity drop lacks its durable owner preparation");
        var context=FrontierV3ContainerRemovalContext.current(drop.effect.storage().container().id()).orElseThrow();
        if(!context.parent().equals(drop.effect.removal()))throw new IllegalStateException("quantity drop changed its retained provider-removal parent");
        var ports=drop.ports();var declaration=FrontierV3OwnedStockNative.declaration(drop.channel.request,ports);
        var expected=drop.births.stream().map(item->item.getItem().copy()).toList();
        var attempt=new FrontierV3OwnedStockOperation.Attempt(ports,
                ()->!drop.channel.denied && !drop.channel.cancelling
                    && drop.before.entrySet().stream().allMatch(entry->ItemStack.matches(inventory.getItem(entry.getKey()),entry.getValue()))
                    && drop.births.stream().allMatch(item->!item.isRemoved() && level.getEntity(item.getUUID())==null),
                FrontierV3NativeEffect.observed(()-> {
                    for(int i=0;i<drop.births.size();i++) {
                        var item=drop.births.get(i);var portion=drop.effect.portions().get(i);var source=inventory.getItem(portion.slot());var before=source.copy();
                        if(!level.addFreshEntity(item))return false;
                        if(item.isRemoved() || level.getEntity(item.getUUID())!=item || !ItemStack.matches(item.getItem(),expected.get(i))
                                || !ItemStack.matches(source,before) || source.getCount()<portion.quantity())return false;
                        source.shrink(portion.quantity());inventory.setChanged();
                    }
                    return true;
                }),()->drop.before.keySet().stream().allMatch(index->inventory.getItem(index).isEmpty())
                    && java.util.stream.IntStream.range(0,drop.births.size()).allMatch(index-> {
                        var item=drop.births.get(index);return !item.isRemoved() && level.getEntity(item.getUUID())==item && ItemStack.matches(item.getItem(),expected.get(index));
                    }));
        var step=service.execute(level,drop.channel,declaration,Optional.of(attempt));
        var journal=FrontierV3OperationLedger.get(level);var operation=journal.find(declaration).orElse(null);
        if(operation==null || operation.cancelled() || !operation.applied().equals(declaration.participants()))
            throw new IllegalStateException("native quantity container drop did not complete: "+step);
        return true;
    }

    private boolean receiptCapacity(ServerLevel level,FrontierV3PhysicalContainer source,BlockPos at) {
        var additions=new IdentityHashMap<net.minecraft.nbt.CompoundTag,Integer>();
        var removal=removals.get(at);if(removal!=null)additions.merge(removal.destruction().port().persistent(),1,Integer::sum);
        if(removal!=null && removal.storage().capacityAuthority()==EquipmentContainerMove.CapacityAuthority.KERNEL_PROVIDER) {
            var state=FrontierV3ServerLifecycle.runtimeFor(level.getServer()).decodedState().orElseThrow();var id=removal.storage().container().id();
            int legacy=state.inventory().containerCapacity(id,Set.of()).boundFungibleSlots();
            for(int slot=0;slot<source.inventory().getContainerSize();slot++)if(state.inventory().itemAt(id,slot).isPresent())legacy++;
            additions.merge(removal.destruction().port().persistent(),legacy,Integer::sum);
        }
        for(var id:drops.getOrDefault(at,Set.of())) {
            var channel=channels.get(id);if(channel==null || channel.dropInput==null)return false;
            additions.merge(removal.destruction().port().persistent(),1,Integer::sum);
            additions.merge(channel.dropInput.birth().getPersistentData(),1,Integer::sum);
        }
        for(var drop:stockDrops.getOrDefault(at,List.of())) {
            additions.merge(drop.removal.port().persistent(),1,Integer::sum);
            drop.births.forEach(item->additions.merge(item.getPersistentData(),1,Integer::sum));
        }
        return additions.entrySet().stream().allMatch(entry->FrontierV3NativeOperationMarkers.canStamp(entry.getKey(),entry.getValue()));
    }
    private static int slotIndex(ItemStack stack,Container inventory) {
        for(int i=0;i<inventory.getContainerSize();i++)if(inventory.getItem(i)==stack)return i;
        throw new IllegalArgumentException("native storage stack lost its source slot");
    }
    private void prepareDrop(ServerLevel level,Channel channel,ExactEquipmentState state) {
        var input=channel.dropInput;var storage=storage(level,input.source().position());
        if(channel.abandoned || storage==null || !ItemStack.matches(input.before(),input.stack())){remove(channel);return;}
        if(state.transfer().isPresent() || state.combatPending() || state.death().pending().isPresent()) {waiting.add(channel.owner.owner.subject());return;}
        var birth=input.birth();long incarnation=FrontierV3NativeOperationMarkers.lifetime(birth.getPersistentData());
        var position=birth.blockPosition();
        var request=new EquipmentContainerMove.DropPrepared(channel.owner.owner,new OwnerOperationId(EquipmentGroundPickup.publisher(channel.owner.owner),
                OwnerOperationId.Kind.EQUIPMENT_CONTAINER_DROP_PREPARE,state.revision()+1),state.revision(),state.item(),storage,
                input.source().persistence().get().identity().incarnation(),state.reservation(),birth.getUUID(),incarnation,
                new BlockPosition(position.getX(),position.getY(),position.getZ()),removals.get(input.source().position()).destruction().parent());
        if(!request.matches(state)){waiting.add(channel.owner.owner.subject());return;}
        FrontierV3ExactItemPresentation.bindWorldCarrier(birth.getItem(),birth.getUUID());FrontierV3OwnedExactAddress.bind(birth.getItem(),channel.owner.owner);
        track(channel.owner,request);send(level,channel,request);
    }
    private boolean dropEligible(ServerLevel level,Channel channel) {
        if(!(channel.request instanceof EquipmentContainerMove.DropPrepared request) || channel.dropInput==null || channel.abandoned)return false;
        var input=channel.dropInput;var current=physical(level,request.storage());
        var parent=removals.get(input.source().position());
        if(parent==null || !parent.destruction().parent().equals(request.removal()))return false;
        var operation=FrontierV3OperationLedger.get(level).find(request.removal().ticket()).orElse(null);
        if(operation==null || operation.sequence()!=request.removal().sequence() || operation.cancelled())return false;
        return current!=null && FrontierV3ItemHandlerStorage.same(current.inventory(),input.source().inventory())
                && current.persistence().get().identity().incarnation()==request.storageIncarnation()
                && current.inventory().getItem(request.slot().slot())==input.stack() && ItemStack.matches(input.stack(),input.before())
                && level.getEntity(request.carrier())==null && !input.birth().isRemoved()
                && channel.owner.state().flatMap(state->state.containerMove().pending()).filter(pending->pending.request().equals(request) && pending.observed().isEmpty()).isPresent();
    }
    /** Only the actual onRemove slot callback consumes the already durable intention. */
    boolean drop(ServerLevel level,Container inventory,ItemStack stack) {
        var entity=FrontierV3ItemHandlerStorage.entity(inventory);if(entity==null)return false;
        var at=entity.getBlockPos();var removal=removals.get(at);if(removal==null)return false;
        if(!FrontierV3OwnedExactAddress.declared(stack)) {
            if(removal.storage().capacityAuthority()==EquipmentContainerMove.CapacityAuthority.KERNEL_PROVIDER)return false;
            if(dropStock(level,inventory,stack,at))return true;
            if(FrontierV3ExactItemPresentation.itemId(stack).isPresent())throw new IllegalStateException("unowned exact metadata in adopted storage");
            Containers.dropItemStack(level,at.getX(),at.getY(),at.getZ(),stack);return true;
        }
        var address=FrontierV3OwnedExactAddress.read(stack);var channel=channels.get(address.subject());
        if(channel==null || !(channel.request instanceof EquipmentContainerMove.DropPrepared request) || channel.dropInput==null || channel.abandoned
                || !FrontierV3ItemHandlerStorage.same(inventory,channel.dropInput.source().inventory()) || stack!=channel.dropInput.stack())
            throw new IllegalStateException("adopted exact drop lacks its admitted original slot");
        var input=channel.dropInput;var birth=input.birth();var after=birth.getItem().copy();
        var context=FrontierV3ContainerRemovalContext.current(request.storage().container().id()).orElseThrow();
        if(!context.parent().equals(request.removal()))throw new IllegalStateException("exact slot drop changed its retained provider-removal parent");
        var ports=List.of(context.port(),FrontierV3OperationEntityParticipant.birth(birth));
        var result=FrontierV3MinecraftOperation.applyDeferred(level,channel.declaration,ports,
                ()->!channel.abandoned && ItemStack.matches(stack,input.before()) && level.getEntity(birth.getUUID())==null
                    && channel.owner.state().flatMap(state->state.containerMove().pending()).filter(p->p.request().equals(request) && p.observed().isEmpty()).isPresent(),
                FrontierV3NativeEffect.observed(()-> {
                    if(!level.addFreshEntity(birth))return false;
                    if(birth.isRemoved() || level.getEntity(birth.getUUID())!=birth || !ItemStack.matches(birth.getItem(),after) || !ItemStack.matches(stack,input.before()))return false;
                    stack.shrink(1);inventory.setChanged();return true;
                }),()->stack.isEmpty() && !birth.isRemoved() && level.getEntity(birth.getUUID())==birth && ItemStack.matches(birth.getItem(),after));
        if(!result.complete())throw new IllegalStateException("adopted exact container drop did not complete: "+result.status());
        ready(address.subject());return true;
    }
    BlockState replace(ServerLevel level,LevelChunk chunk,BlockPos position,BlockState replacement,java.util.function.Supplier<BlockState> mutation) {
        var removal=removals.get(position);
        if(removal==null || !removal.after().equals(replacement))return null;
        var returned=new BlockState[1];
        var journal=FrontierV3OperationLedger.get(level);var parent=journal.require(removal.destruction().parent().ticket());
        var result=FrontierV3MinecraftOperation.applyDeferred(level,parent.declaration(),List.of(removal.destruction().port()),
                ()->chunk.getBlockState(position).equals(removal.before()) && owns(level,position),
                FrontierV3NativeEffect.observed(()->{returned[0]=FrontierV3ContainerRemovalContext.perform(removal.destruction(),mutation);return returned[0]!=null;}),
                ()->chunk.getBlockState(position).equals(replacement) && !owns(level,position));
        if(!result.complete())return null;
        journal.closeOwner(result.ticket());
        if(journal.require(result.ticket()).retirable())journal.retire(result.ticket());journal.persistAsync(level);return returned[0];
    }
    boolean allowsWrite(ServerLevel level,BlockPos at,BlockState replacement,boolean committed) {
        if(committed || level.getBlockState(at).is(replacement.getBlock()) || !owns(level,at))return true;
        var removal=removals.get(at);if(removal==null || !removal.after().equals(replacement))return false;
        var operation=FrontierV3OperationLedger.get(level).find(removal.destruction().parent().ticket()).orElse(null);
        return operation!=null && !operation.cancelled() && FrontierV3OperationLedger.get(level).durableOperation(operation.ticket());
    }
    void finishWrites(ServerLevel level,List<FrontierV3ManagedBlockWrites.PlannedWrite> writes) {
        for(var write:writes) {
            var removal=removals.remove(write.position());
            var quantities=stockDrops.remove(write.position());if(quantities!=null)quantities.forEach(drop->drop.channel.denied=true);
            if(removal!=null) {
                var journal=FrontierV3OperationLedger.get(level);var parent=journal.find(removal.destruction().parent().ticket()).orElse(null);
                if(parent!=null && journal.unattempted(parent.ticket())) {
                    var cancelled=FrontierV3MinecraftOperation.cancelUnattemptedDeferred(level,parent.declaration());
                    if(cancelled.isPresent() && removal.storage().capacityAuthority()==EquipmentContainerMove.CapacityAuthority.KERNEL_PROVIDER) {
                        var witness=FrontierV3ResourceHandoffLedger.get(level).removal(removal.storage().container().id()).orElseThrow();
                        FrontierV3ContainerRemovalExecutor.cancel(level,witness);
                    }
                }
            }
            for(var id:List.copyOf(drops.getOrDefault(write.position(),Set.of()))) {
                var channel=channels.get(id);if(channel!=null){channel.abandoned=true;ready(id);}
            }
        }
    }

    private static FrontierV3OperationReceipt.Declaration declaration(EquipmentContainerMove.Request request) {
        String hash;
        try{hash=HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(ExactEquipmentCodec.event(request)));}
        catch(java.security.NoSuchAlgorithmException missing){throw new IllegalStateException(missing);}
        var at=request.storage().surface().position();
        var source=request instanceof EquipmentContainerMove.DropPrepared drop
                ?new FrontierV3OperationReceipt.Participant(FrontierV3OperationReceipt.Medium.CHUNK_BLOCKS,Long.toString(BlockPos.asLong(at.x(),at.y(),at.z())),drop.removal().chunkIncarnation())
                :new FrontierV3OperationReceipt.Participant(FrontierV3OperationReceipt.Medium.TERRAIN,Long.toString(BlockPos.asLong(at.x(),at.y(),at.z())),request.storageIncarnation());
        return switch(request) {
            case EquipmentContainerMove.Prepared menu -> new FrontierV3OperationReceipt.Declaration(FrontierV3OperationReceipt.Protocol.OWNED_MENU_MOVE,request.target().subject(),
                    "owned-exact-menu-move:"+request.operation().sequence(),hash,Set.of(source,
                        new FrontierV3OperationReceipt.Participant(FrontierV3OperationReceipt.Medium.PLAYER,menu.player().toString(),menu.playerIncarnation())));
            case EquipmentContainerMove.DropPrepared drop -> new FrontierV3OperationReceipt.Declaration(FrontierV3OperationReceipt.Protocol.OWNED_CONTAINER_DROP,request.target().subject(),
                    "owned-exact-container-drop:"+request.operation().sequence(),hash,Set.of(source,
                        new FrontierV3OperationReceipt.Participant(FrontierV3OperationReceipt.Medium.ENTITIES,drop.carrier().toString(),drop.carrierIncarnation())));
        };
    }
}
