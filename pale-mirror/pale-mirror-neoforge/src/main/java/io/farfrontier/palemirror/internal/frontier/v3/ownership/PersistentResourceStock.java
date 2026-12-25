package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTraceOwners;
import io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.persistence.ResourceStockCodec;
import java.time.Duration;
import java.util.*;
import org.apache.pekko.actor.typed.*;
import org.apache.pekko.actor.typed.javadsl.*;
import org.apache.pekko.persistence.typed.*;
import org.apache.pekko.persistence.typed.javadsl.*;

/** One local stock authority. Durable client effects sleep independently; there is no legacy ledger publication. */
public final class PersistentResourceStock extends EventSourcedBehavior<PersistentResourceStock.Command,ResourceStockChange,ResourceStockState> {
    public sealed interface Command permits OwnerStop, Change,Read,OperatorWithdraw,ObserveLayout,AdmitNative,CancelBeforeNative,BeginSourceLoad,ReleaseColdSource { }
    public record Change(ResourceStockChange request,ActorRef<Receipt> reply) implements Command { public Change{Objects.requireNonNull(request);Objects.requireNonNull(reply);} }
    public record OperatorWithdraw(SubjectId container,String item,int count,ActorRef<Receipt> reply) implements Command {
        public OperatorWithdraw { Objects.requireNonNull(container); Objects.requireNonNull(item); Objects.requireNonNull(reply); if(count<1||count>4096)throw new IllegalArgumentException("operator quantity bound"); }
    }
    public record Read(ActorRef<Receipt> reply) implements Command { public Read{Objects.requireNonNull(reply);} }
    public record ObserveLayout(ResourceStockLayout layout,ActorRef<Receipt> reply) implements Command { public ObserveLayout{Objects.requireNonNull(layout);Objects.requireNonNull(reply);} }
    /** expectedAdmission is a proposal basis, not an allocated operation ID. The
     * owner alone allocates/persists its next ID after admitting the proposal. */
    public record AdmitNative(UUID intentId,ResourceStockNativeEffect effect,long expectedAdmission,ActorRef<Receipt> reply) implements Command {
        public AdmitNative {Objects.requireNonNull(intentId);Objects.requireNonNull(effect);Objects.requireNonNull(reply);if(expectedAdmission<0)throw new IllegalArgumentException("invalid native admission basis");}
    }
    public record CancelBeforeNative(ResourceStockNativeChange.Prepared request,CanonicalOwnerId publisher,ActorRef<Receipt> reply) implements Command {
        public CancelBeforeNative {
            Objects.requireNonNull(request);Objects.requireNonNull(publisher);Objects.requireNonNull(reply);
            if(!publisher.equals(new CanonicalOwnerId(request.target().world(),CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION,request.target().subject())))
                throw new IllegalArgumentException("unused native preparation lacks its exact physical publisher");
        }
    }
    public record BeginSourceLoad(ResourceStockSource expected, CanonicalOwnerId publisher, ContainerExactImage hotExactImage, ActorRef<Receipt> reply) implements Command {
        public BeginSourceLoad {
            Objects.requireNonNull(expected); Objects.requireNonNull(publisher); Objects.requireNonNull(hotExactImage); Objects.requireNonNull(reply);
            if (!publisher.equals(new CanonicalOwnerId(expected.owner().world(), CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, expected.owner().subject())))
                throw new IllegalArgumentException("source load has another physical publisher");
        }
    }
    public record ReleaseColdSource(ContainerColdLease lease, ActorRef<Receipt> reply) implements Command {
        public ReleaseColdSource { Objects.requireNonNull(lease); Objects.requireNonNull(reply); }
    }
    public enum Status { CURRENT,REFUSED }
    public record Receipt(Status status, ResourceStockState state, String reason) {
        public Receipt(Status status, ResourceStockState state) { this(status, state, ""); }
    }
    public record Layout(long epoch,Map<PhysicalStackAddress,FungiblePhysicalObservation.Stack> stacks) {
        public boolean matches(ResourceStockLayout actual) {
            return epoch==actual.source().epoch() && stacks.size()==actual.observed().size()
                    && actual.observed().stream().allMatch(value->value.equals(stacks.get(value.address())));
        }
    }
    public record LotIdentity(SubjectId title,String kind) { }
    public record SupplyAccount(CustodyAccount account,Map<SubjectId,LotIdentity> lots,Map<SubjectId,ClaimAllocation> claims,
            List<PhysicalStackBinding> bindings) { }
    public record SupplyView(Map<SubjectId,SupplyAccount> accounts,Set<SubjectId> busy) { }
    public record Indexed(ResourceStockState state,List<CustodyAccount> accounts,Map<SubjectId,List<PhysicalStackBinding>> bindings,
            Map<SubjectId,Layout> layouts,Set<SubjectId> busyAccounts,Set<SubjectId> busyActors,Map<SubjectId,List<CustodyAccount>> actors,SupplyView supply,
            List<ResourceStockNativeChange.Prepared> nativeIntentions) {
        public Indexed { busyActors = Set.copyOf(busyActors); }
    }
    public record Projection(long sequence,Indexed read,Set<CanonicalOwnerId> changedClients,boolean sharedStockChanged) {
        public Projection(long sequence, Indexed read, Set<CanonicalOwnerId> changedClients) {
            this(sequence, read, changedClients, true);
        }
        public Projection {changedClients=Set.copyOf(changedClients);}
        public ResourceStockState state(){return read.state();}
        public boolean concerns(CanonicalOwnerId client) { return sharedStockChanged || changedClients.contains(client); }
    }
    private final ActorContext<Command> context;
    private final ResourceStockState initial;
    private final ResourceStockGenesis genesis;
    private final ResourceStockRules rules;
    private final ProductionCatalog production;
    private final WorkCatalog work;
    private final ActorRef<Projection> publications;
    private Indexed lastPublished;
    public static Behavior<Command> create(UUID incarnation,ResourceStockGenesis genesis,io.farfrontier.palemirror.frontier.v3.api.WorldId world,ResourceStockRules rules,
            ProductionCatalog production,WorkCatalog work,ActorRef<Projection> publications) {
        var initial=genesis.initial(world);
        Objects.requireNonNull(incarnation);Objects.requireNonNull(initial);Objects.requireNonNull(rules);Objects.requireNonNull(publications);
        if(initial.revision()!=0 || !initial.access().isEmpty() || !initial.accessSequences().isEmpty() || !initial.operationSequences().isEmpty() || !initial.pending().isEmpty() || !initial.closed().isEmpty()
                || !initial.nativeEffects().equals(ResourceStockNativeState.fresh()))
            throw new IllegalArgumentException("resource stock requires its exact fresh genesis");
        return Behaviors.setup(context->new PersistentResourceStock(context,incarnation,initial,genesis,rules,production,work,publications));
    }
    private final ActivityTrace.Scope traceScope;
    private PersistentResourceStock(ActorContext<Command> context,UUID incarnation,ResourceStockState initial,ResourceStockGenesis genesis,ResourceStockRules rules,ProductionCatalog production,WorkCatalog work,ActorRef<Projection> publications) {
        super(OwnerPersistenceIds.id(incarnation,initial.owner(),OwnerPersistenceIds.Record.RESOURCES),SupervisorStrategy.restartWithBackoff(Duration.ofMillis(200),Duration.ofSeconds(5),0.2));
        this.traceScope=new ActivityTrace.Scope(incarnation,initial.owner().world(),initial.owner().subject());
        this.context=context;this.initial=initial;this.genesis=genesis;this.rules=rules;this.production=Objects.requireNonNull(production);this.work=Objects.requireNonNull(work);this.publications=publications;
    }
    @Override public ResourceStockState emptyState(){return initial;}
    @Override public CommandHandler<Command,ResourceStockChange,ResourceStockState> commandHandler() {
        return newCommandHandlerBuilder().forAnyState()
                .onCommand(OwnerStop.class, (state, command) -> Effect().stop()).onCommand(Read.class,(state,command)->Effect().reply(command.reply(),new Receipt(Status.CURRENT,state)))
                .onCommand(OperatorWithdraw.class,(state,command)-> {
                    var event=ResourceStockOperatorWithdrawal.prepare(state,command.container(),command.item(),command.count());
                    return event.isEmpty()?Effect().reply(command.reply(),new Receipt(Status.REFUSED,state))
                            : change(state,new Change(event.orElseThrow(),command.reply()));
                })
                .onCommand(Change.class,(state,command)->command.request() instanceof ResourceStockNativeChange.Prepared
                    || command.request() instanceof ResourceStockNativeChange.UnusedBeforeNative || command.request() instanceof ResourceStockSourceChange.BeginLoad
                    ?Effect().reply(command.reply(),new Receipt(Status.REFUSED,state)):change(state,command))
                .onCommand(ReleaseColdSource.class, (state, command) -> {
                    var claim = command.lease().claim(); var current = state.sources().containers().get(claim.source().container());
                    if (!state.owner().equals(claim.source().owner()) || current == null || current.leaseSequence() < command.lease().sequence())
                        return Effect().reply(command.reply(), new Receipt(Status.REFUSED, state));
                    if (!current.coldLease().equals(Optional.of(command.lease())))
                        return Effect().reply(command.reply(), new Receipt(Status.CURRENT, state)); // Only that historical lease is absent.
                    var operation = new OwnerOperationId(claim.operation().producer(), OwnerOperationId.Kind.CONTAINER_COLD_RELEASE, claim.operation().sequence());
                    return change(state, new Change(new ResourceStockSourceChange.ColdReleased(current, operation, command.lease()), command.reply()));
                }).onCommand(BeginSourceLoad.class, (state, command) -> {
                    var receipt = state.sources().receipts().get(command.expected().container());
                    if (receipt instanceof ResourceStockSourceChange.BeginLoad load && load.expected().equals(command.expected())
                            && load.operation().producer().equals(command.publisher()))
                        return Effect().reply(command.reply(), new Receipt(Status.CURRENT, state));
                    var load = new ResourceStockSourceChange.BeginLoad(command.expected(), new OwnerOperationId(command.publisher(),
                            OwnerOperationId.Kind.RESOURCE_SOURCE_LOAD, Math.incrementExact(state.revision())), command.hotExactImage());
                    return change(state, new Change(load, command.reply()));
                })
                .onCommand(AdmitNative.class,this::admitNative).onCommand(CancelBeforeNative.class,(state,command)-> {
                    var event=new ResourceStockNativeChange.UnusedBeforeNative(command.request(),new OwnerOperationId(state.owner(),OwnerOperationId.Kind.RESOURCE_NATIVE_UNUSED,command.request().operation().sequence()));
                    return change(state,new Change(event,command.reply()));
                }).onCommand(ObserveLayout.class,(state,command)-> {
                    if(state.revision()==Long.MAX_VALUE)return Effect().reply(command.reply(),new Receipt(Status.REFUSED,state));
                    var event=new ResourceStockChange.LayoutObserved(state.owner(),new OwnerOperationId(state.owner(),OwnerOperationId.Kind.RESOURCE_LAYOUT_OBSERVED,state.revision()+1),command.layout());
                    return change(state,new Change(event,command.reply()));
                }).build();
    }
    private Effect<ResourceStockChange,ResourceStockState> admitNative(ResourceStockState state,AdmitNative command) {
        String fingerprint;
        try {fingerprint=HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(ResourceStockCodec.nativeEffect(command.effect())));}
        catch(java.security.NoSuchAlgorithmException missing){throw new IllegalStateException(missing);}
        try {
            var event=state.prepareNative(command.intentId(),command.effect(),fingerprint,command.expectedAdmission());
            return change(state,new Change(event,command.reply()));
        } catch(IllegalArgumentException invalid){return Effect().reply(command.reply(),new Receipt(Status.REFUSED,state));}
    }
    private Effect<ResourceStockChange,ResourceStockState> change(ResourceStockState state,Change command) {
        if (command.request() instanceof ResourceCargoChange.Admit admission && !genesis.admits(admission, state.owner().world()))
            return Effect().reply(command.reply(), new Receipt(Status.REFUSED, state, "CARGO_GENESIS_SCOPE"));
        if (command.request() instanceof ResourceCargoChange.Retarget receiver && !genesis.admits(new ResourceCargoChange.Admit(receiver.target(),
                new OwnerOperationId(receiver.operation().producer(), OwnerOperationId.Kind.CARGO_ADMIT, receiver.operation().sequence()), receiver.permit(), receiver.role()), state.owner().world()))
            return Effect().reply(command.reply(), new Receipt(Status.REFUSED, state));
        if(command.request() instanceof ResourceStockChange.LayoutObserved observed && !genesis.admits(observed.layout(),state.owner().world()))
            return Effect().reply(command.reply(),new Receipt(Status.REFUSED,state));
        if(command.request() instanceof ResourceStockNativeChange.Prepared prepared && !genesis.admits(prepared.effect(),state.owner().world()))
            return Effect().reply(command.reply(),new Receipt(Status.REFUSED,state));
        if (command.request() instanceof ResourceStockColdChange cold && !genesis.admits(cold, state.owner().world()))
            return Effect().reply(command.reply(), new Receipt(Status.REFUSED, state));
        if (command.request() instanceof ResourceStockSourceChange source && !genesis.admits(source, state.owner().world()))
            return Effect().reply(command.reply(), new Receipt(Status.REFUSED, state));
        if (command.request() instanceof ResourceStockChange.Transfer transfer && transfer.order() instanceof ActorContainerItemOrder
                && !genesis.admits(transfer, state.owner().world())) return Effect().reply(command.reply(), new Receipt(Status.REFUSED, state));
        if (!stationScope(command.request(), state)) return Effect().reply(command.reply(), new Receipt(Status.REFUSED, state, "STATION_SCOPE"));
        if(state.accepted(command.request()))return Effect().reply(command.reply(),new Receipt(Status.CURRENT,state));
        if (command.request() instanceof ResourceStockChange.Prepared transfer && ResourceAllocationState.transfer(transfer) != null
                && withdrawnDelivery(state, transfer.access())
                || command.request() instanceof ResourceStockColdChange.Transfer cold && withdrawnDelivery(state, cold.access()))
            return Effect().reply(command.reply(), new Receipt(Status.REFUSED, state, "ECONOMIC_DELIVERY_WITHDRAWN"));
        if(!rules.admits(state,command.request()))return Effect().reply(command.reply(),new Receipt(Status.REFUSED,state,"RESOURCE_RULE_ADMISSION"));
        try {state.apply(command.request());}
        catch(IllegalArgumentException unavailable){
            String reason = Objects.toString(unavailable.getMessage(), "UNAVAILABLE");
            if (reason.startsWith("ECONOMIC_ALLOCATION_REQUIRED") && io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.enabled(traceScope))
                io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.record(traceScope, null, "economic-allocation", io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.Kind.DECISION,
                        "WAITING", reason, command.request().operation().toString(), -1, state.revision(), "BOOKKEEPING", Map.of("request", command.request().getClass().getSimpleName()));
            return Effect().reply(command.reply(),new Receipt(Status.REFUSED,state,reason));
        }
        return Effect().persist(command.request()).thenRun(next->{
            ActivityTraceOwners.stock(traceScope,command.request(),next.revision());
            io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTraceConsumption.stock(traceScope, command.request(), next.revision());
            ActivityTraceOwners.consumptions(traceScope, state, next);
            io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTraceReplanEvents.stock(traceScope, command.request(), state, next);
            boolean accessOnly = command.request() instanceof ResourceStockChange.Borrow || command.request() instanceof ResourceStockChange.Release;
            publish(next,clients(command.request()),!accessOnly);
            if (command.request() instanceof ResourceAllocationChanged) ActivityTraceOwners.allocation(traceScope, next);
            io.farfrontier.palemirror.internal.frontier.v3.FrontierV3Observatory.stock(traceScope.incarnation(), command.request(), state, next);
        }).thenReply(command.reply(),next->new Receipt(Status.CURRENT,next));
    }
    private static boolean withdrawnDelivery(ResourceStockState state, ResourceStockChange.Borrow access) {
        return access.economicUse().filter(use -> !state.allocations().retainsDelivery(use)).isPresent();
    }
    private boolean stationScope(ResourceStockChange change, ResourceStockState state) {
        if (change instanceof ResourceAllocationChanged allocation) {
            try {
                for (var step : allocation.plan().steps()) {
                    production.require(step.recipe());
                    for (var fuel : step.fuels().entrySet()) if (production.requireFuel(fuel.getKey()).burnTicks() != fuel.getValue()) return false;
                    if (!state.sources().containers().containsKey(step.input().containerId())) return false;
                }
                for (var consumer : allocation.plan().consumptions()) {
                    if (!state.controllers().containsKey(consumer.consumer())) return false;
                    for (var source : consumer.sources()) {
                        var declared = state.sources().containers().get(source.containerId());
                        if (declared == null) return false;
                    }
                }
                return allocation.plan().stores().stream().allMatch(state.sources().containers()::containsKey);
            } catch (IllegalArgumentException invalid) { return false; }
        }
        var use = change instanceof StationStockCold cold ? cold.use()
                : change instanceof ResourceStockNativeChange.Prepared prepared && prepared.effect() instanceof StationStockNative nativeUse ? nativeUse.use() : null;
        if (use == null) return true;
        if (!genesis.admits(use, state.owner().world())) return false;
        if (state.accepted(change)) return true; // A positive retained result may have consumed its own inputs.
        try { use.validate(production, work, state.resources()); return true; }
        catch (IllegalArgumentException invalid) { return false; }
    }
    @Override public EventHandler<ResourceStockState,ResourceStockChange> eventHandler(){return(state,event)-> {
        if(event instanceof ResourceStockChange.LayoutObserved observed && !genesis.admits(observed.layout(),state.owner().world()))throw new IllegalStateException("resource event changed its declared physical source");
        if(event instanceof ResourceStockNativeChange.Prepared prepared && !genesis.admits(prepared.effect(),state.owner().world()))throw new IllegalStateException("native resource event changed its declared physical destination");
        if (event instanceof ResourceStockColdChange cold && !genesis.admits(cold, state.owner().world()))
            throw new IllegalStateException("COLD stock event changed its declared resource scope");
        if (event instanceof ResourceStockSourceChange source && !genesis.admits(source, state.owner().world()))
            throw new IllegalStateException("source handoff changed its declared container");
        if (event instanceof ResourceStockChange.Transfer transfer && transfer.order() instanceof ActorContainerItemOrder
                && !genesis.admits(transfer, state.owner().world())) throw new IllegalStateException("stock transfer changed its declared container port");
        if (!stationScope(event, state)) throw new IllegalStateException("station effect changed its registered source or recipe");
        return state.apply(event);
    };}
    @Override public SignalHandler<ResourceStockState> signalHandler(){return newSignalHandlerBuilder().onSignal(RecoveryCompleted.class,(state,signal)->publish(state)).build();}
    private void publish(ResourceStockState state) {
        var clients=new HashSet<>(state.access().keySet());clients.addAll(state.pending().keySet());clients.addAll(state.closed().keySet());publish(state,clients,true);
    }
    private static Set<CanonicalOwnerId> clients(ResourceStockChange change) {
        return switch(change) {
            case ResourceAllocationChanged value -> Set.of(value.operation().producer());
            case ResourceStockChange.Borrow value -> Set.of(value.client());
            case ResourceStockChange.Release value -> Set.of(value.access().client());
            case ResourceStockChange.Prepared value -> Set.of(value.access().client());
            case ResourceStockChange.Observed value -> Set.of(value.request().access().client());
            case ResourceStockChange.Unattempted value -> Set.of(value.request().access().client());
            case ResourceStockChange.Closed value -> Set.of(value.observed().request().access().client());
            case ResourceStockChange.LayoutObserved ignored -> Set.of();
            case ResourceStockOperatorWithdrawal ignored -> Set.of();
            case ResourceStockColdChange value -> Set.of(value.access().client());
            case ResourceStockSourceChange ignored -> Set.of();
            case StationStockCold value -> Set.of(value.use().producer());
            case ResourceExtractionAccrued value -> Set.of(value.access().client());
            case ResourceCargoChange value -> Set.of(value.operation().producer());
            case ResourceStockNativeChange ignored -> Set.of();
        };
    }
    private void publish(ResourceStockState state,Set<CanonicalOwnerId> clients,boolean sharedStockChanged) {
        if(lastSequenceNumber(context)!=state.revision())throw new IllegalStateException("resource journal diverged from local revision");
        // A borrow/release changes a client's permission to propose an effect.
        // Stock, pending effects, source fences and custody indexes stay equal.
        if (!sharedStockChanged && lastPublished != null) {
            var prior = lastPublished;
            lastPublished = new Indexed(state, prior.accounts(), prior.bindings(), prior.layouts(), prior.busyAccounts(),
                    prior.busyActors(), prior.actors(), prior.supply(), prior.nativeIntentions());
            publications.tell(new Projection(state.revision(), lastPublished, clients, false));
            return;
        }
        // Prepare each owner's immutable native view locally. The shared
        // directory only routes it and never serializes stock scans of towns.
        var effectBusy=java.util.stream.Stream.concat(state.pending().values().stream().flatMap(value->value.request().accounts().stream()),
                state.nativeEffects().pending().values().stream().flatMap(value->value.request().effect().accounts().stream())).collect(java.util.stream.Collectors.toUnmodifiableSet());
        var busy = new HashSet<>(effectBusy);
        state.resources().accounts().values().stream().filter(account -> account.custody() instanceof ResourceCustody.Container container
                && Optional.ofNullable(state.sources().containers().get(container.containerId())).filter(source -> source.phase() == ResourceStockSource.Phase.LOADING
                    || source.phase() == ResourceStockSource.Phase.CONFLICT || source.coldLease().isPresent()).isPresent()).map(CustodyAccount::id).forEach(busy::add);
        var busyActors=new java.util.HashSet<>(java.util.stream.Stream.concat(state.sources().containers().values().stream().flatMap(source -> source.coldLease().stream()).map(lease -> lease.claim().actor()),
                java.util.stream.Stream.concat(state.pending().values().stream().map(value->value.request().actorId()),
                state.nativeEffects().pending().values().stream().flatMap(value->value.request().effect().actor().stream()))).collect(java.util.stream.Collectors.toUnmodifiableSet()));
        state.pending().values().forEach(value -> {
            if (value.request() instanceof ResourceStockChange.Transfer transfer) transfer.mobile().ifPresent(source -> busyActors.add(source.donor().execution().actorId()));
        });
        busyActors.addAll(state.cargo().pinnedActors());
        var nativeIntentions=lastPublished!=null && lastPublished.state().nativeEffects()==state.nativeEffects()?lastPublished.nativeIntentions():
                java.util.stream.Stream.concat(state.nativeEffects().pending().values().stream().map(ResourceStockNativeState.Pending::request),
                    state.nativeEffects().closed().values().stream().map(ResourceStockNativeChange.Terminal::request))
                    .sorted(Comparator.comparingLong(value->value.operation().sequence())).toList();
        if(lastPublished!=null && lastPublished.state().resources()==state.resources())
            lastPublished=new Indexed(state,lastPublished.accounts(),lastPublished.bindings(),lastPublished.layouts(),busy,busyActors,lastPublished.actors(),
                    supply(state,lastPublished.accounts(),lastPublished.bindings(),busy,lastPublished),nativeIntentions);
        else {
            var accounts=state.resources().accounts().values().stream().sorted(Comparator.comparing(CustodyAccount::id)).toList();
            var bindings=state.resources().bindings().values().stream().collect(java.util.stream.Collectors.groupingBy(
                    PhysicalStackBinding::accountId,java.util.stream.Collectors.toUnmodifiableList()));
            var actors=accounts.stream().filter(value->value.custody() instanceof ResourceCustody.Actor).collect(java.util.stream.Collectors.groupingBy(
                    value->((ResourceCustody.Actor)value.custody()).actorId(),java.util.stream.Collectors.toUnmodifiableList()));
            var layouts=new HashMap<SubjectId,Layout>();
            bindings.forEach((account,rows)-> {
                long epoch=rows.getFirst().authorityEpoch();
                var stacks=rows.stream().map(row->new FungiblePhysicalObservation.Stack(row.address(),row.itemKind(),row.quantity())).toList();
                if(FungiblePhysicalObservation.matchesCurrentLayout(state.resources(),account,epoch,stacks))
                    layouts.put(account,new Layout(epoch,stacks.stream().collect(java.util.stream.Collectors.toUnmodifiableMap(FungiblePhysicalObservation.Stack::address,value->value))));
            });
            lastPublished=new Indexed(state,accounts,Map.copyOf(bindings),Map.copyOf(layouts),busy,busyActors,Map.copyOf(actors),supply(state,accounts,bindings,busy,lastPublished),nativeIntentions);
        }
        publications.tell(new Projection(state.revision(),lastPublished,clients));
    }
    /** Stock source preparation depends on local store contents and pinned
     * portions, never on the remaining global quantity of a lot another actor
     * is consuming. Build this read view on the owner, not the Minecraft thread. */
    static SupplyView supply(ResourceStockState state,List<CustodyAccount> accounts,Map<SubjectId,List<PhysicalStackBinding>> bindings,Set<SubjectId> busy,Indexed prior) {
        var previous=prior==null?null:prior.supply();
        if(prior!=null && prior.state().resources()==state.resources()) {
            var blocked=busy.stream().filter(previous.accounts()::containsKey).collect(java.util.stream.Collectors.toUnmodifiableSet());
            return blocked.equals(previous.busy())?previous:new SupplyView(previous.accounts(),blocked);
        }
        var sources=new HashMap<SubjectId,SupplyAccount>();
        for(var account:accounts)if(account.custody() instanceof ResourceCustody.Container) {
            var lots=new HashMap<SubjectId,LotIdentity>();
            account.lotQuantities().keySet().forEach(id->{var lot=state.resources().lots().get(id);lots.put(id,new LotIdentity(lot.economicOwnerId(),lot.itemKind()));});
            var claims=new HashMap<SubjectId,ClaimAllocation>();account.claimQuantities().keySet().forEach(id->claims.put(id,state.resources().claims().get(id)));
            sources.put(account.id(),new SupplyAccount(account,Map.copyOf(lots),Map.copyOf(claims),bindings.getOrDefault(account.id(),List.of()).stream().sorted(Comparator.comparing(PhysicalStackBinding::id)).toList()));
        }
        var current=new SupplyView(Map.copyOf(sources),busy.stream().filter(sources::containsKey).collect(java.util.stream.Collectors.toUnmodifiableSet()));
        return current.equals(previous)?previous:current;
    }
    @Override public RetentionCriteria retentionCriteria(){return OwnerJournalRetention.every(64);}
    @Override public EventAdapter<ResourceStockChange,byte[]> eventAdapter(){return new EventAdapter<>() {
        @Override public byte[] toJournal(ResourceStockChange event){return ResourceStockCodec.event(event);}
        // The pinned R2DBC journal replays an empty adapter manifest. The binary
        // ResourceStockCodec header owns schema validation, as for the other owners.
        @Override public String manifest(ResourceStockChange event){return "";}
        @Override public EventSeq<ResourceStockChange> fromJournal(byte[] event,String manifest){
            if(!manifest.isEmpty())throw new IllegalArgumentException("unsupported resource event manifest");
            return EventSeq.single(ResourceStockCodec.event(event));
        }
    };}
    @Override public SnapshotAdapter<ResourceStockState> snapshotAdapter(){return new SnapshotAdapter<>() {
        @Override public Object toJournal(ResourceStockState state){return ResourceStockCodec.snapshot(state);}
        @Override public ResourceStockState fromJournal(Object value){
            if(!(value instanceof byte[] bytes))throw new IllegalArgumentException("unsupported resource snapshot representation");
            var state=ResourceStockCodec.snapshot(bytes);
            if(!state.owner().equals(initial.owner()) || !state.controllers().equals(initial.controllers()))throw new IllegalArgumentException("resource snapshot changed owner/controllers");
            return state;
        }
    };}
}
