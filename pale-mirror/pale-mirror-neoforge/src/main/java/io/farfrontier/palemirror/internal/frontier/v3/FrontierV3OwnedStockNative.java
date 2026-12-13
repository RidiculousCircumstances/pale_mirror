package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentResourceStock;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import org.apache.pekko.actor.typed.ActorSystem;
import org.apache.pekko.actor.typed.javadsl.AskPattern;

/** Native resource-family ingress and continuations. Canonical state remains
 * solely in ResourceStock; queues contain only addresses, futures and cursors. */
final class FrontierV3OwnedStockNative {
    record Source(FrontierV3SecurityOwners.ResourceHandle owner,CustodyAccount account,PhysicalStackBinding binding,long incarnation) { }
    private record SourceKey(CanonicalOwnerId owner,SubjectId account) { }
    static final class Channel {
        final FrontierV3SecurityOwners.ResourceHandle owner;
        final UUID intent;
        final ResourceStockNativeEffect effect;
        final long basis;
        final FrontierV3OwnedStockOperation execution;
        final FrontierV3NativeSourceLease sourceLease;
        CompletableFuture<PersistentResourceStock.Receipt> admission;
        ResourceStockNativeChange.Prepared request;
        boolean cancelling;
        boolean denied;
        CompletableFuture<PersistentResourceStock.Receipt> cancellation;
        Channel(FrontierV3SecurityOwners.ResourceHandle owner,UUID intent,ResourceStockNativeEffect effect,long basis,ActorSystem<?> system,Runnable ready) {
            this.owner=owner;this.intent=intent;this.effect=effect;this.basis=basis;execution=new FrontierV3OwnedStockOperation(owner,system,ready);sourceLease=new FrontierV3NativeSourceLease(owner.owner,ready);
        }
    }
    private final FrontierV3SecurityOwners.Bindings owners;
    private final ActorSystem<?> system;
    private final Runnable ready;
    private final Map<UUID,Channel> channels=new HashMap<>();
    private final Map<SourceKey,Channel> sources=new HashMap<>();
    private final Map<SourceKey,Set<UUID>> footprints=new HashMap<>();
    private static final class Removal {
        final FrontierV3OwnedGroundAddress address;final ResourceStockNativeEffect.Removal reason;long attempted=Long.MIN_VALUE;
        Removal(FrontierV3OwnedGroundAddress address,ResourceStockNativeEffect.Removal reason){this.address=address;this.reason=reason;}
    }
    // Requests are not accepted effects: the ordinary native callback is held
    // until the stock owner can persist a current destruction preimage.
    private final Map<UUID,Removal> removals=new HashMap<>();
    private final ArrayDeque<UUID> removalQueue=new ArrayDeque<>();
    private final Map<SubjectId,Integer> cursors=new HashMap<>();
    private final ConcurrentLinkedQueue<UUID> queued=new ConcurrentLinkedQueue<>();
    private final Set<UUID> enqueued=ConcurrentHashMap.newKeySet();
    private final Set<UUID> nextTick=new HashSet<>();
    private long tick=Long.MIN_VALUE;
    FrontierV3OwnedStockNative(FrontierV3SecurityOwners.Bindings owners,ActorSystem<?> system,Runnable ready) {
        this.owners=Objects.requireNonNull(owners);this.system=Objects.requireNonNull(system);this.ready=Objects.requireNonNull(ready);
        owners.resources().keySet().forEach(owners::nativeStockReady);
    }
    void releaseNativeSources(ServerLevel level) {
        channels.values().forEach(channel -> channel.sourceLease.retain(level,Set.of()));
    }
    private void wake(UUID id){if(enqueued.add(id))queued.offer(id);ready.run();}
    FrontierV3SecurityOwners.ResourceHandle owner(CanonicalOwnerId address) {
        var handle=owners.resources().get(address.subject());
        return handle!=null && handle.owner.equals(address) && !handle.failed()?handle:null;
    }
    Source source(ItemEntity entity) {
        final FrontierV3OwnedGroundAddress address;
        try {address=FrontierV3OwnedGroundAddress.read(entity);}
        catch(IllegalArgumentException invalid){return null;}
        var handle=owner(address.stock());var read=handle==null?null:handle.read().orElse(null);if(read==null)return null;
        var account=read.state().resources().accounts().get(address.account());
        var bindings=read.bindings().getOrDefault(address.account(),List.of());
        if(account==null || !(account.custody() instanceof ResourceCustody.Ground ground) || !ground.entityId().equals(entity.getUUID())
                || !account.claimQuantities().isEmpty() || bindings.size()!=1 || bindings.getFirst().authorityEpoch()!=address.epoch()
                || !bindings.getFirst().address().equals(new PhysicalStackAddress.WorldEntity(entity.getUUID())))return null;
        return new Source(handle,account,bindings.getFirst(),address.incarnation());
    }
    boolean playerMenuPending(UUID player) {
        return channels.values().stream().anyMatch(channel -> channel.effect instanceof PlayerStockContainerMove move && move.player().equals(player));
    }
    boolean holdPlayerMenu(net.minecraft.server.level.ServerPlayer player,net.minecraft.world.inventory.AbstractContainerMenu menu,
            int slot,int button,net.minecraft.world.inventory.ClickType kind) {
        return FrontierV3PlayerStockMenu.hold(player,menu,slot,button,kind,this,owners);
    }
    Channel begin(FrontierV3SecurityOwners.ResourceHandle owner,ResourceStockNativeEffect effect) {
        var key=new SourceKey(owner.owner,effect.sourceAccount());var existing=sources.get(key);
        if(existing!=null)return existing;
        var read=owner.state().orElse(null);if(read==null || channels.size()>=FrontierV3OperationLedger.maximumPendingOperations())return null;
        var id=UUID.randomUUID();var channel=new Channel(owner,id,effect,read.nativeEffects().admitted(),system,()->wake(id));
        channels.put(id,channel);sources.put(key,channel);pin(channel);admit(channel);return channel;
    }
    private void admit(Channel channel) {
        channel.admission=AskPattern.<PersistentResourceStock.Command,PersistentResourceStock.Receipt>ask(channel.owner.actor,
                reply->new PersistentResourceStock.AdmitNative(channel.intent,channel.effect,channel.basis,reply),Duration.ofSeconds(3),system.scheduler()).toCompletableFuture();
        channel.admission.whenComplete((ignored,error)->wake(channel.intent));
    }
    private boolean prepared(Channel channel) {
        if(channel.request!=null)return true;
        if(channel.admission==null || !channel.admission.isDone())return false;
        try {
            var reply=channel.admission.join();
            if(reply.status()!=PersistentResourceStock.Status.CURRENT) {forget(channel);return false;}
            channel.request=reply.state().nativeEffects().intention(channel.intent).orElseThrow();channel.admission=null;return true;
        } catch(CompletionException unavailable){admit(channel);return false;}
    }
    FrontierV3OwnedStockOperation.Step execute(ServerLevel level,Channel channel,FrontierV3OperationReceipt.Declaration declaration,
            Optional<FrontierV3OwnedStockOperation.Attempt> attempt) {
        if(!prepared(channel))return FrontierV3OwnedStockOperation.Step.WAITING_CANONICAL;
        var step=channel.execution.advance(level,channel.request,declaration,attempt);
        switch(step) {
            case CLOSED -> {
                channel.sourceLease.retain(level,Set.of());
                sources.remove(new SourceKey(channel.owner.owner,channel.effect.sourceAccount()),channel);
                unpin(channel);
                var closed=channel.owner.state().orElseThrow().nativeEffects().closed().get(channel.request.operation().sequence());
                if(channel.effect instanceof ResourceStockNativeEffect.BodyDrop corpse) {
                    var journal=FrontierV3OperationLedger.get(level);
                    boolean parent=journal.find(corpse.fatalityTicket()).map(FrontierV3OperationReceipt::ownerClosed)
                            .orElseThrow(()->new IllegalStateException("corpse resource lost its retained parent result"));
                    if(!parent){nextTick.add(channel.intent);break;}
                }
                if (!stationAdopted(channel)) { nextTick.add(channel.intent); break; }
                if(channel.execution.acknowledge(level,closed)==FrontierV3OwnedStockOperation.Step.ACKNOWLEDGED)forget(level,channel);
            }
            case ACKNOWLEDGED -> forget(level,channel);
            case WAITING_FACTS,AWAITING_CALLBACK,WAITING_NATIVE -> nextTick.add(channel.intent);
            case CONFLICT -> nextTick.add(channel.intent); // Retain exact evidence, never replay an uncertain effect.
            case REFUSED -> throw new IllegalStateException("accepted native resource intention disappeared before consumer closure");
            case WAITING_CANONICAL -> { }
        }
        return step;
    }
    void advance(ServerLevel level,FrontierV3PhysicalTransitionBudget budget,int maximum) {
        if(tick!=level.getGameTime()) {tick=level.getGameTime();nextTick.forEach(this::wake);nextTick.clear();}
        for(int i=0;i<maximum && budget.tryStart();i++) {
            removal(level);
            var home=owners.pollNativeStockReady();
            if(home!=null) {
                var handle=owners.resources().get(home);var read=handle==null?null:handle.read().orElse(null);
                if(read!=null && !read.nativeIntentions().isEmpty()) {
                    int cursor=cursors.getOrDefault(home,0);var request=read.nativeIntentions().get(Math.floorMod(cursor,read.nativeIntentions().size()));
                    cursors.put(home,cursor+1);track(handle,request);if(read.nativeIntentions().size()>1)owners.nativeStockReady(home);
                }
            }
            var id=queued.poll();if(id==null) {if(home==null)break;continue;}enqueued.remove(id);
            var channel=channels.get(id);if(channel==null || !prepared(channel))continue;
            // A completed ACK may already have removed both the canonical
            // terminal and its native declaration. Drain it before looking for
            // a live station/source; unloading cannot strand a finished channel.
            var received = channel.execution.receive(level, channel.request);
            if (received.isPresent()) {
                if (received.orElseThrow() == FrontierV3OwnedStockOperation.Step.CLOSED)
                    channel.sourceLease.retain(level,Set.of());
                if (received.orElseThrow() == FrontierV3OwnedStockOperation.Step.ACKNOWLEDGED) forget(level,channel);
                else nextTick.add(id);
                continue;
            }
            var terminal=channel.owner.state().orElseThrow().nativeEffects().closed().get(channel.request.operation().sequence());
            if(terminal!=null) {
                channel.sourceLease.retain(level,Set.of());
                unpin(channel);
                if(channel.effect instanceof ResourceStockNativeEffect.BodyDrop corpse) {
                    var journal=FrontierV3OperationLedger.get(level);
                    if(!journal.find(corpse.fatalityTicket()).map(FrontierV3OperationReceipt::ownerClosed)
                            .orElseThrow(()->new IllegalStateException("corpse resource lost its retained parent result"))) {nextTick.add(id);continue;}
                }
                sources.remove(new SourceKey(channel.owner.owner,channel.effect.sourceAccount()),channel);
                if (!stationAdopted(channel)) { nextTick.add(channel.intent); continue; }
                if(channel.execution.acknowledge(level,terminal)==FrontierV3OwnedStockOperation.Step.ACKNOWLEDGED)forget(level,channel);
                continue;
            }
            var retained=FrontierV3OperationLedger.get(level).find(FrontierV3OwnedStockNativeEffects.protocol(channel.effect),channel.owner.owner.subject(),channel.intent.toString());
            if(channel.cancellation!=null) {
                if(channel.cancellation.isDone()) {
                    try {
                        var receipt=channel.cancellation.join();
                        if(receipt.status()!=PersistentResourceStock.Status.CURRENT)throw new IllegalStateException("resource owner refused an exact unregistered cancellation");
                        nextTick.add(id);
                    }catch(CompletionException unavailable){cancelAbsent(channel);}
                }
                continue;
            }
            var pending = channel.owner.state().orElseThrow().nativeEffects().pending().get(channel.request.operation().sequence());
            boolean resolved = pending != null && pending.observed().filter(value -> value.outcome() != ResourceStockChange.Outcome.AMBIGUOUS).isPresent();
            if(!resolved && !channel.cancelling && (channel.denied || !FrontierV3OwnedGroundCallbacks.eligible(level,channel.effect))) {
                channel.cancelling=true;
                if(retained.isEmpty()){cancelAbsent(channel);continue;}
                FrontierV3MinecraftOperation.cancelUnattempted(level,retained.orElseThrow().declaration());
            }
            boolean nativeTerminal = retained.filter(operation -> operation.cancelled()
                    || operation.applied().equals(operation.declaration().participants())
                        && FrontierV3MinecraftOperation.recoverOutcome(level, operation.ticket())).isPresent();
            if (!resolved && !channel.cancelling && !nativeTerminal && channel.effect instanceof StationStockNative station) {
                var footprint = FrontierV3StationStockOperation.sourceFootprint(channel.owner, station);
                if (footprint.isEmpty() || !channel.sourceLease.request(level,channel.intent,List.of(footprint.orElseThrow()))) {
                    nextTick.add(id); continue;
                }
            }
            // APPLIED already debited canonical materials. Close its retained
            // native receipt; rebuilding a preimage could re-read a spent lot.
            var attempt = resolved ? Optional.<FrontierV3OwnedStockOperation.Attempt>empty()
                    : FrontierV3OwnedStockNativeEffects.autonomous(level,channel.owner,channel.request);
            var declaration=retained.map(FrontierV3OperationReceipt::declaration).orElseGet(()->attempt.map(value->declaration(channel.request,value.participants())).orElse(null));
            if(declaration==null){nextTick.add(id);continue;}
            execute(level,channel,declaration,attempt);
        }
    }
    private boolean stationAdopted(Channel channel) {
        return !(channel.effect instanceof StationStockNative station) || owners.stationAdopted(channel.intent, station);
    }
    private void track(FrontierV3SecurityOwners.ResourceHandle owner,ResourceStockNativeChange.Prepared request) {
        var channel=channels.computeIfAbsent(request.intentId(),id->new Channel(owner,id,request.effect(),request.operation().sequence()-1,system,()->wake(id)));
        if(!channel.effect.equals(request.effect()) || !channel.owner.owner.equals(request.target()))throw new IllegalStateException("resource intention address changed");
        channel.request=request;
        if(owner.state().orElseThrow().nativeEffects().pending().containsKey(request.operation().sequence())) {
            sources.put(new SourceKey(owner.owner,request.effect().sourceAccount()),channel);pin(channel);
        }
        wake(channel.intent);
    }
    private void forget(ServerLevel level,Channel channel) {
        channel.sourceLease.retain(level,Set.of());
        forget(channel);
    }
    // An admission refusal has no request and could never acquire a source lease.
    private void forget(Channel channel) {
        channels.remove(channel.intent,channel);sources.remove(new SourceKey(channel.owner.owner,channel.effect.sourceAccount()),channel);unpin(channel);nextTick.remove(channel.intent);
    }
    private void cancelAbsent(Channel channel) {
        var publisher=new CanonicalOwnerId(channel.owner.owner.world(),CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION,channel.owner.owner.subject());
        channel.cancellation=AskPattern.<PersistentResourceStock.Command,PersistentResourceStock.Receipt>ask(channel.owner.actor,
                reply->new PersistentResourceStock.CancelBeforeNative(channel.request,publisher,reply),Duration.ofSeconds(3),system.scheduler()).toCompletableFuture();
        channel.cancellation.whenComplete((ignored,error)->wake(channel.intent));
    }
    static FrontierV3OperationReceipt.Declaration declaration(ResourceStockNativeChange.Prepared request,List<FrontierV3MinecraftOperation.Participant> participants) {
        return new FrontierV3OperationReceipt.Declaration(FrontierV3OwnedStockNativeEffects.protocol(request.effect()),request.target().subject(),request.intentId().toString(),request.fingerprint(),
                participants.stream().map(FrontierV3MinecraftOperation.Participant::identity).collect(java.util.stream.Collectors.toSet()));
    }
    boolean ready(Channel channel){return channel!=null && prepared(channel);}
    String diagnostic(ServerLevel level,SubjectId home) {
        var owner=owners.resources().get(home);var read=owner==null?null:owner.read().orElse(null);
        if(read==null)return ",\"homeStockReady\":false";
        var json=new com.google.gson.JsonObject();int owned=0,ground=0,nativeQuantity=0,nativeCount=0;boolean loaded=true;
        var carriers=new HashSet<UUID>();var canonicalGround=new HashSet<UUID>();net.minecraft.world.phys.Vec3 sole=null;
        for(var account:read.accounts()) {
            owned+=account.lotQuantities().entrySet().stream().filter(e->read.state().resources().lots().get(e.getKey()).itemKind().equals("minecraft:arrow")).mapToInt(Map.Entry::getValue).sum();
            if(account.custody() instanceof ResourceCustody.Ground location) {
                var rows=read.bindings().getOrDefault(account.id(),List.of());
                for(var row:rows)if(row.itemKind().equals("minecraft:arrow")){ground+=row.quantity();carriers.add(location.entityId());canonicalGround.add(location.entityId());}
            }
        }
        for(var request:read.nativeIntentions())if(request.effect() instanceof ResourceStockNativeEffect.CorpseDrop drop && drop.binding().itemKind().equals("minecraft:arrow"))
            carriers.add(drop.destination().entityId());
        for(var id:carriers) {
            var entity=level.getEntity(id);
            if(entity instanceof ItemEntity item && !item.isRemoved() && FrontierV3OwnedGroundAddress.declared(item)) {
                nativeQuantity+=item.getItem().getCount();nativeCount++;sole=item.position();
            }else if(canonicalGround.contains(id))loaded=false;
        }
        json.addProperty("homeStockReady",true);json.addProperty("homeManagedArrows",owned);json.addProperty("homeGroundArrows",ground);
        json.addProperty("homeNativeGroundArrows",loaded?nativeQuantity:-1);json.addProperty("homeNativeGroundArrowEntities",nativeCount);
        json.addProperty("homeStockNativePending",read.state().nativeEffects().pending().size());json.addProperty("homeStockNativeClosed",read.state().nativeEffects().closed().size());
        if(nativeCount==1 && sole!=null){var p=new com.google.gson.JsonObject();p.addProperty("x",sole.x);p.addProperty("y",sole.y);p.addProperty("z",sole.z);json.add("homeGroundPosition",p);}
        else json.add("homeGroundPosition",com.google.gson.JsonNull.INSTANCE);
        var value=json.toString();return ","+value.substring(1,value.length()-1);
    }
    void nativePickupDenied(ItemEntity entity,UUID player) {
        final FrontierV3OwnedGroundAddress address;
        try {address=FrontierV3OwnedGroundAddress.read(entity);}catch(IllegalArgumentException invalid){return;}
        var channel=sources.get(new SourceKey(address.stock(),address.account()));
        if(channel!=null && channel.effect instanceof ResourceStockNativeEffect.GroundExit exit
                && exit.exit()==ResourceStockNativeEffect.Exit.PLAYER_PICKUP && exit.player().equals(Optional.of(player))) {
            channel.denied=true;wake(channel.intent);
        }
    }
    void removal(ItemEntity entity,net.minecraft.world.entity.Entity.RemovalReason reason) {
        final FrontierV3OwnedGroundAddress address;
        try {address=FrontierV3OwnedGroundAddress.read(entity);}catch(IllegalArgumentException invalid){return;}
        var kind=switch(reason){case KILLED->ResourceStockNativeEffect.Removal.KILLED;case DISCARDED->ResourceStockNativeEffect.Removal.DISCARDED;
            default->throw new IllegalArgumentException("not a native ground destruction");};
        if(!removals.containsKey(entity.getUUID()) && removals.size()<FrontierV3OperationLedger.maximumPendingOperations()) {
            removals.put(entity.getUUID(),new Removal(address,kind));removalQueue.addLast(entity.getUUID());
        }
        for(var id:List.copyOf(footprints.getOrDefault(new SourceKey(address.stock(),address.account()),Set.of()))) {
            var channel=channels.get(id);
            if(channel!=null && !(channel.effect instanceof ResourceStockNativeEffect.GroundExit exit && exit.exit()==ResourceStockNativeEffect.Exit.DESTROYED)) {
                channel.denied=true;wake(id);
            }
        }
    }
    private void pin(Channel channel) {
        for(var account:channel.effect.accounts())footprints.computeIfAbsent(new SourceKey(channel.owner.owner,account),ignored->new HashSet<>()).add(channel.intent);
    }
    private void unpin(Channel channel) {
        for(var account:channel.effect.accounts()) {
            var key=new SourceKey(channel.owner.owner,account);var ids=footprints.get(key);
            if(ids!=null){ids.remove(channel.intent);if(ids.isEmpty())footprints.remove(key);}
        }
    }
    private void removal(ServerLevel level) {
        var id=removalQueue.pollFirst();if(id==null)return;var request=removals.get(id);if(request==null)return;
        boolean retained=true;
        try {
            if(request.attempted==level.getGameTime())return;request.attempted=level.getGameTime();
            var owner=owner(request.address.stock());var read=owner==null?null:owner.read().orElse(null);if(read==null)return;
            var accepted=sources.get(new SourceKey(request.address.stock(),request.address.account()));
            if(accepted!=null && accepted.request!=null && accepted.effect instanceof ResourceStockNativeEffect.GroundExit exit
                    && exit.exit()==ResourceStockNativeEffect.Exit.DESTROYED) {retained=false;return;}
            if(read.busyAccounts().contains(request.address.account()) || footprints.containsKey(new SourceKey(request.address.stock(),request.address.account())))return;
            if(!read.state().resources().accounts().containsKey(request.address.account())){retained=false;return;}
            var nativeEntity=level.getEntity(request.address.entity());if(!(nativeEntity instanceof ItemEntity entity))return;
            final FrontierV3OwnedGroundAddress actual;
            try {actual=FrontierV3OwnedGroundAddress.read(entity);}catch(IllegalArgumentException invalid){return;}
            if(!request.address.equals(actual)){retained=false;return;}
            var source=source(entity);if(source==null || !FrontierV3OwnedStockNativeEffects.matches(entity.getItem(),source.binding()))return;
            var channel=begin(source.owner(),new ResourceStockNativeEffect.GroundExit(source.account(),source.binding(),source.incarnation(),ResourceStockNativeEffect.Exit.DESTROYED,
                    Optional.empty(),source.binding().lotQuantities(),Optional.of(request.reason)));
            if(channel!=null && channel.request!=null)retained=false;
        }finally {if(retained)removalQueue.addLast(id);else removals.remove(id);}
    }
    boolean settledBody(ServerLevel level,CanonicalOwnerId address,io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyDied death,
            FrontierV3OperationReceipt fatality,FrontierV3BodyResourceSnapshot snapshot,Set<ActorItemSlot> accounted) {
        var owner=owner(address);var read=owner==null?null:owner.read().orElse(null);if(read==null)return false;
        var state=read.state();var actor=death.body().actorId();
        if(state.pending().values().stream().anyMatch(p->p.request().actorId().equals(actor)))return false;
        var slots=snapshot.slots(level);var completed=new HashSet<ActorItemSlot>();
        for(var request:read.nativeIntentions())if(request.effect() instanceof ResourceStockNativeEffect.CorpseDrop drop
                && drop.death().equals(death) && drop.fatalityTicket().equals(fatality.ticket()) && drop.fatalitySequence()==fatality.sequence()) {
            var terminal=state.nativeEffects().closed().get(request.operation().sequence());
            if(terminal instanceof ResourceStockNativeChange.Closed closed && closed.observed().outcome()==ResourceStockChange.Outcome.APPLIED) {
                var slot=FrontierV3ActorResourceSlots.slot(drop.binding().address());
                if(!FrontierV3OwnedStockNativeEffects.matches(slots.getOrDefault(slot,net.minecraft.world.item.ItemStack.EMPTY),drop.binding()))return false;
                completed.add(slot);
            }else {
                track(owner,request);return false;
            }
        }
        for(var account:read.actors().getOrDefault(actor,List.of())) {
            var rows=read.bindings().getOrDefault(account.id(),List.of());if(rows.size()!=1 || !account.claimQuantities().isEmpty())return false;
            var binding=rows.getFirst();if(binding.authorityEpoch()!=death.body().physicalEpoch())return false;
            var slot=FrontierV3ActorResourceSlots.slot(binding.address());
            if(!FrontierV3OwnedStockNativeEffects.matches(slots.getOrDefault(slot,net.minecraft.world.item.ItemStack.EMPTY),binding))return false;
            if(completed.contains(slot))return false;
            var entity=level.getEntity(io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId.entityId(address.world(),actor));
            if(!(entity instanceof net.minecraft.world.entity.Mob corpse) || corpse.isAlive())return false;
            var source=FrontierV3OperationEntityParticipant.current(corpse,death.body().physicalEpoch());
            if(!fatality.declaration().participants().equals(Set.of(source.identity()))
                    || !fatality.applied().equals(fatality.declaration().participants()))return false;
            var carrier=UUID.nameUUIDFromBytes((address.world().value()+"/stock-death/"+fatality.ticket()+"/"+account.id().value()).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            var detached=new ItemEntity(level,corpse.getX(),corpse.getY()+.25,corpse.getZ(),FrontierV3ActorResourceSlots.get(corpse,slot).copy());detached.setUUID(carrier);
            long incarnation=FrontierV3OperationEntityParticipant.birth(detached).identity().incarnation();
            var effect=new ResourceStockNativeEffect.CorpseDrop(account,binding,death,fatality.ticket(),fatality.sequence(),source.identity().incarnation(),
                    new ResourceCustody.Ground(carrier,new BlockPosition(corpse.getBlockX(),corpse.getBlockY(),corpse.getBlockZ())),incarnation);
            begin(owner,effect);return false;
        }
        for(var slot:completed)if(!accounted.add(slot))throw new IllegalStateException("competing stock owners settled the same native corpse slot");
        return true;
    }
}
