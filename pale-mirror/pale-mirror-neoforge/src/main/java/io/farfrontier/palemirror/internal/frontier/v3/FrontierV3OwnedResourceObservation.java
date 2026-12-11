package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentResourceStock;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import org.apache.pekko.actor.typed.ActorSystem;
import org.apache.pekko.actor.typed.javadsl.AskPattern;

/** Read-only native evidence, with at most one outstanding observation per stock owner.
 * Does not project stock, repair player edits or join an I/O future on the server thread. */
final class FrontierV3OwnedResourceObservation {
    private enum Problem { OWNER_UNAVAILABLE, SOURCE_UNAVAILABLE, BODY_UNAVAILABLE, FOREIGN_STACK, STOCK_MISMATCH, OBSERVATION_REFUSED, OBSERVATION_FAILED }
    private static final class Channel {
        final FrontierV3SecurityOwners.ResourceHandle handle;
        final LinkedHashMap<SubjectId,Problem> problems=new LinkedHashMap<>();
        int cursor;
        CompletableFuture<PersistentResourceStock.Receipt> pending;
        SubjectId pendingAccount;
        ResourceStockLayout pendingLayout;
        final LinkedHashMap<SubjectId,Refusal> refused=new LinkedHashMap<>();
        Channel(FrontierV3SecurityOwners.ResourceHandle handle){this.handle=handle;}
    }
    private record Refusal(long revision,ResourceStockLayout layout) { }
    private final List<Channel> channels;
    private final Map<SubjectId,FrontierV3ResidentOwners.ResidentHandle> people;
    private final FrontierV3SecurityOwners.Bindings owners;
    private final ActorSystem<?> system;
    private final Runnable ready;
    private final java.util.function.Predicate<SubjectId> sourceReady;
    private int cursor;

    FrontierV3OwnedResourceObservation(FrontierV3SecurityOwners.Bindings owners,
            Map<SubjectId,FrontierV3ResidentOwners.ResidentHandle> people,ActorSystem<?> system,Runnable ready,java.util.function.Predicate<SubjectId> sourceReady) {
        this.owners=Objects.requireNonNull(owners);this.people=Map.copyOf(people);
        this.system=Objects.requireNonNull(system);this.ready=Objects.requireNonNull(ready);this.sourceReady=Objects.requireNonNull(sourceReady);
        channels=owners.resources().values().stream().sorted(Comparator.comparing(value->value.owner.subject())).map(Channel::new).toList();
    }

    void advance(ServerLevel level,FrontierV3PhysicalTransitionBudget budget,int maximumAccounts) {
        if(maximumAccounts<1)throw new IllegalArgumentException("positive resource observation limit required");
        for(int attempted=0;attempted<maximumAccounts && !channels.isEmpty() && budget.tryStart();attempted++) {
            var channel=channels.get(Math.floorMod(cursor++,channels.size()));
            if(channel.pending!=null) {
                if(!channel.pending.isDone())continue;
                var account=channel.pendingAccount;
                if(channel.pending.isCompletedExceptionally())problem(channel,account,Problem.OBSERVATION_FAILED);
                else if(channel.pending.join().status()!=PersistentResourceStock.Status.CURRENT) {
                    channel.refused.put(account,new Refusal(channel.pending.join().state().revision(),channel.pendingLayout));
                    if(channel.refused.size()>FungibleResourceLedger.MAX_ACCOUNTS)channel.refused.remove(channel.refused.keySet().iterator().next());
                    problem(channel,account,Problem.OBSERVATION_REFUSED);
                }
                else healthy(channel,account);
                channel.pending=null;channel.pendingAccount=null;channel.pendingLayout=null;
            }
            if(channel.handle.failed()) { problem(channel,channel.handle.owner.subject(),Problem.OWNER_UNAVAILABLE);continue; }
            var read=channel.handle.read().orElse(null);
            if(read==null || read.accounts().isEmpty())continue;
            var account=read.accounts().get(Math.floorMod(channel.cursor++,read.accounts().size()));
            var stock=read.state();
            // An unresolved physical effect owns its full footprint. Its own
            // reconciliation, not a background layout observation, closes it.
            if(read.busyAccounts().contains(account.id()))continue;
            ResourceStockLayout layout;
            try {layout=observe(level,channel,account,read.bindings().getOrDefault(account.id(),List.of()));}
            catch(IllegalArgumentException mismatch) {problem(channel,account.id(),Problem.STOCK_MISMATCH);continue;}
            if(layout==null)continue;
            var expected=read.layouts().get(account.id());
            if(expected!=null && expected.matches(layout)) {
                healthy(channel,account.id());continue;
            }
            var refused=channel.refused.get(account.id());
            if(refused!=null && stock.revision()<=refused.revision() && refused.layout().equals(layout))continue;
            channel.pendingAccount=account.id();
            channel.pendingLayout=layout;
            channel.pending=AskPattern.<PersistentResourceStock.Command,PersistentResourceStock.Receipt>ask(channel.handle.actor,
                    reply->new PersistentResourceStock.ObserveLayout(layout,reply),Duration.ofSeconds(10),system.scheduler()).toCompletableFuture();
            channel.pending.whenComplete((receipt,failure)->ready.run());
        }
    }

    private ResourceStockLayout observe(ServerLevel level,Channel channel,CustodyAccount account,List<PhysicalStackBinding> before) {
        return switch(account.custody()) {
            case ResourceCustody.Container container -> {
                if (owners.attachedContainer(container.containerId()).isPresent())
                    yield FrontierV3OwnedAttachedStock.observe(level, owners, people, account, before);
                if (!sourceReady.test(container.containerId())) { problem(channel,account.id(),Problem.SOURCE_UNAVAILABLE); yield null; }
                var declared=channel.handle.sources.get(container.containerId());
                if(declared==null) {problem(channel,account.id(),Problem.SOURCE_UNAVAILABLE);yield null;}
                var p=declared.surface().position();var pos=new BlockPos(p.x(),p.y(),p.z());
                var physical=FrontierV3FixedContainerProviders.inspect(level,pos,declared.container())
                        .filter(FrontierV3PhysicalContainer::declared).orElse(null);
                if(physical==null) {problem(channel,account.id(),Problem.SOURCE_UNAVAILABLE);yield null;}
                var stacks=new ArrayList<FungiblePhysicalObservation.Stack>();boolean valid=true;
                for(int slot:declared.container().compartmentLayout().slots(container.section())) {
                    var actual=physical.inventory().getItem(slot);if(actual.isEmpty())continue;
                    var address=new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(container.containerId(),slot));
                    var exact=FrontierV3ExactItemPresentation.itemId(actual).orElse(null);
                    if(exact!=null) {
                        var item=owners.equipment().get(exact);var current=item==null || item.failed()?null:item.state().orElse(null);
                        if(current==null || current.retired() || !current.item().custody().equals(address.slot()) || !FrontierV3ExactItemPresentation.exactMatch(actual,current.item())) {valid=false;break;}
                    } else if(plain(actual))stacks.add(stack(address,actual));
                    else {valid=false;break;}
                }
                if(!valid) {problem(channel,account.id(),Problem.FOREIGN_STACK);yield null;}
                yield new ResourceStockLayout(account,before,new ResourceStockLayout.Container(channel.handle.owner,container,declared.custody()),stacks);
            }
            case ResourceCustody.Actor actor -> {
                var person=people.get(actor.actorId());
                var current=person==null || person.failed()?null:person.bodyView().map(value->value.state()).orElse(null);
                var entity=level.getEntity(ActorBodyId.entityId(channel.handle.owner.world(),actor.actorId()));
                if(current==null || !(entity instanceof Mob body) || !FrontierV3ActorBodyRecognition.recorded(level,current.body(),body)
                        || account.actorPresentation().isEmpty()) {problem(channel,account.id(),Problem.BODY_UNAVAILABLE);yield null;}
                var binding=current.body().recovery().current().get(ActorBodyId.recoveryBindingId(actor.actorId()));
                if(binding==null || binding.phase()!=FencedRecoveryPhase.RUNNING || current.travel().filter(value->value.coldAuthority().isPresent()).isPresent()) {
                    problem(channel,account.id(),Problem.BODY_UNAVAILABLE);yield null;
                }
                var slot=account.actorPresentation().orElseThrow();
                if(!FrontierV3ActorResourceSlots.supportedSlots(body).contains(slot)) {problem(channel,account.id(),Problem.BODY_UNAVAILABLE);yield null;}
                var actual=FrontierV3ActorResourceSlots.get(body,slot);
                if(!plain(actual)) {problem(channel,account.id(),Problem.FOREIGN_STACK);yield null;}
                yield new ResourceStockLayout(account,before,new ResourceStockLayout.Actor(new ActorBodyId(actor.actorId(),binding.authorityEpoch()),current),
                        actual.isEmpty()?List.of():List.of(stack(FrontierV3ActorResourceSlots.address(actor.actorId(),body,slot),actual)));
            }
            default -> {problem(channel,account.id(),Problem.SOURCE_UNAVAILABLE);yield null;}
        };
    }
    private static boolean plain(ItemStack stack){return stack.isEmpty() || ItemStack.isSameItemSameComponents(stack,new ItemStack(stack.getItem(),stack.getCount()));}
    private static FungiblePhysicalObservation.Stack stack(PhysicalStackAddress address,ItemStack actual) {
        return new FungiblePhysicalObservation.Stack(address,BuiltInRegistries.ITEM.getKey(actual.getItem()).toString(),actual.getCount());
    }
    private static void healthy(Channel channel,SubjectId account) {
        channel.refused.remove(account);
        if(channel.problems.remove(account)!=null)PaleMirrorMod.LOGGER.info("PMV3_OWNED_STOCK_OBSERVATION_RECOVERED owner={} account={}",channel.handle.owner,account);
    }
    private static void problem(Channel channel,SubjectId account,Problem problem) {
        var prior=channel.problems.put(account,problem);
        // Diagnostic retention is bounded independently of accounts that may be
        // emptied and removed; these labels never authorize a canonical change.
        if(channel.problems.size()>FungibleResourceLedger.MAX_ACCOUNTS)channel.problems.remove(channel.problems.keySet().iterator().next());
        if(prior!=problem)PaleMirrorMod.LOGGER.warn("PMV3_OWNED_STOCK_OBSERVATION_WAIT owner={} account={} reason={}",channel.handle.owner,account,problem);
    }
}
