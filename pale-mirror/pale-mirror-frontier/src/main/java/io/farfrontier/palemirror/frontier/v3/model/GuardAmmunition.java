package io.farfrontier.palemirror.frontier.v3.model;
import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import java.util.*;
/** Guard-owned acquisition decisions. Shared inventory validates and performs every transfer. */
public final class GuardAmmunition {
    public static final String ARROW="minecraft:arrow";
    private static final Set<ResourceStorageRole> ROLES=Set.of(ResourceStorageRole.WAREHOUSE,ResourceStorageRole.LOCAL_BUFFER);
    public static boolean needsSupply(FrontierWorldState state,GuardDuty duty) {
        return duty.method()==CombatMethod.CROSSBOW && duty.phase()==GuardDuty.Phase.ON_DUTY && GuardEquipment.held(state,duty)
                && !state.combat().ranged().unsettled(duty.id()) && Ammunition.available(state,duty.execution().actorId(),duty.home(),ARROW)==0;
    }
    public static Optional<GuardAmmunitionEvent.Selected> select(FrontierWorldState state,GuardDuty duty) {
        if(!needsSupply(state,duty))return Optional.empty();
        var search=new Search(state,duty);search.advance(io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget.inline());
        if(search.waiting())throw new io.farfrontier.palemirror.frontier.v3.model.navigation.KnownPedestrianNavigation.RouteUnavailable(
                io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult.Status.PLANNING,"guard ammunition awaits its declared route");
        return search.selection();
    }
    private static SubjectId accountId(GuardDuty duty) {
        return new SubjectId("custody:guard-ammo/"+UUID.nameUUIDFromBytes((duty.id().value()+"|"+duty.revision()).getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }
    private record Personal(Optional<ActorItemSlot.Pocket> pocket,boolean capacity) {
        static Personal capture(FrontierWorldState state,GuardDuty duty) {
            return new Personal(Ammunition.freePocket(state,duty.execution().actorId()),
                    ActorCarriedResources.canAddAccount(state.inventory().fungibleResources(),duty.execution().actorId(),accountId(duty)));
        }
        boolean ready(){return pocket.isPresent() && capacity;}
    }
    private record LotIdentity(SubjectId owner,String kind) { }
    private record ClaimInputs(SubjectId owner,String kind,Map<SubjectId,Integer> pinned) { }
    private record AccountInputs(CustodyAccount account,Map<SubjectId,LotIdentity> lots,
            Map<SubjectId,ClaimInputs> claims,List<PhysicalStackBinding> bindings) {
        static AccountInputs capture(FungibleResourceLedger resources,CustodyAccount account) {
            var lots=new HashMap<SubjectId,LotIdentity>();var claims=new HashMap<SubjectId,ClaimInputs>();
            account.lotQuantities().keySet().forEach(id->{var lot=resources.lots().get(id);lots.put(id,new LotIdentity(lot.economicOwnerId(),lot.itemKind()));});
            account.claimQuantities().keySet().forEach(id->{var claim=resources.claims().get(id);claims.put(id,new ClaimInputs(claim.economicOwnerId(),claim.itemKind(),claim.lotQuantities()));});
            return new AccountInputs(account,Map.copyOf(lots),Map.copyOf(claims),List.copyOf(resources.bindingsAtAccount(account.id())));
        }
    }
    /** Read declared data/authority only. Validation never discovers or ranks sources. */
    private record StoreInputs(ContainerRecord declaration,ContainerSurface surface,Optional<BodyPosition> mobileBody,
            Optional<ServiceBoundaryProvider.Declaration> service,boolean blocked,boolean live,boolean operational,long epoch,
            Map<SubjectId,AccountInputs> accounts) {
        static StoreInputs capture(FrontierWorldState state,SubjectId id) {
            var surface=state.inventory().surfaces().get(id);var resources=state.inventory().fungibleResources();
            var accounts=new HashMap<SubjectId,AccountInputs>();
            for(var account:FungibleResourceReadIndex.containerAccounts(resources,id))accounts.put(account.id(),AccountInputs.capture(resources,account));
            var lease=state.replicaCustody().custodyByScope().get(ReferenceContainerCustody.scopeId(id));
            return new StoreInputs(state.inventory().containers().get(id),surface,
                    surface!=null && surface.location() instanceof ContainerLocation.Mobile mobile
                            ?Optional.of(state.actorLocations().get(mobile.actorId()).body()):Optional.empty(),
                    ServiceBoundaryComposition.operational(state,id),ReferenceContainerCustody.blocksCanonicalUse(state,id),
                    ReferenceContainerCustody.hasLiveCustody(state,id),ReferenceContainerCustody.hasOperationalCustody(state,id),
                    lease==null?0:lease.authorityEpoch(),Map.copyOf(accounts));
        }
    }
    private record Load(ResourceStorageSelection.Source source,FungibleResourceCustodySupport.LotSelection lots,ResourceCustody custody) { }
    /** Private discovery and common route cursors. No resource reservation occurs here. */
    public static final class Search {
        private final FrontierWorldState snapshot;
        private final GuardDuty duty;
        private final ActorPreparationInputs actor;
        private final Personal personal;
        private final List<SubjectId> stores;
        private final Map<SubjectId,StoreInputs> inputs=new HashMap<>();
        private final List<ResourceStorageRouteSearch.Candidate<Load>> candidates=new ArrayList<>();
        private ResourceStorageRouteSearch<Load> routes;
        private int next;
        public Search(FrontierWorldState snapshot,GuardDuty duty) {
            if(!needsSupply(snapshot,duty))throw new IllegalArgumentException("ammunition search lacks a supply need");
            this.snapshot=snapshot;this.duty=duty;actor=ActorPreparationInputs.capture(snapshot,duty.execution().actorId());
            personal=Personal.capture(snapshot,duty);
            stores=personal.ready()?ResourceStorageSelection.declaredContainers(snapshot.inventory(),duty.home(),ROLES).stream().sorted().toList():List.of();
        }
        public boolean advance(int operations){return advance(io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget.bounded(operations));}
        private boolean advance(io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget budget) {
            var resources=snapshot.inventory().fungibleResources();
            while(next<stores.size()) {
                if(!budget.tryAcquire())return false;
                var id=stores.get(next++);inputs.put(id,StoreInputs.capture(snapshot,id));
                var source=ResourceStorageSelection.withdrawalSource(snapshot,resources,id,duty.home(),ARROW,ROLES);
                if(source.isEmpty())continue;var value=source.orElseThrow();
                var lots=FungibleResourceCustodySupport.selectAtAccount(resources,value.accountId(),duty.home(),ARROW,
                        Math.min(value.quantity(),snapshot.bootstrap().ruleset().ranged().loadSize()));
                if(lots.isPresent() && FungibleResourceCustodySupport.canReserve(snapshot,lots.orElseThrow())) {
                    var load=new Load(value,lots.orElseThrow(),resources.accounts().get(value.accountId()).custody());
                    ResourceStorageAccess.at(snapshot,id).stations().stream().sorted(Comparator.comparingLong(point->point.manhattanDistance(actor.body().supportingSurface())))
                            .forEach(point->candidates.add(new ResourceStorageRouteSearch.Candidate<>(load,value.endpoint().withStation(point))));
                }
            }
            if(routes==null) {
                candidates.sort(Comparator.comparing(candidate->candidate.value().source(),ResourceStorageSelection.withdrawalOrder(snapshot,actor.body().supportingSurface())));
                routes=new ResourceStorageRouteSearch<>(snapshot,duty.execution().actorId(),candidates,ResourceStorageRouteSearch.ContactPolicy.RETAIN_DECLARED_STATION);
            }
            return routes.advance(budget);
        }
        public boolean waiting(){return routes!=null && routes.waiting();}
        public Optional<GuardAmmunitionEvent.Selected> selection() {
            if(routes==null)return Optional.empty();
            return routes.found().map(found->{
                var load=found.value();var endpoint=found.endpoint();
                var order=new ActorContainerItemOrder(duty.id(),duty.execution().actorId(),ActorContainerItemOrder.Direction.TAKE,
                        new ActorContainerItemOrder.Portion.Fungible(load.source().accountId(),load.custody(),accountId(duty),
                                new ResourceCustody.Actor(duty.execution().actorId()),Optional.empty(),ARROW,load.lots().lotQuantities()),
                        new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(endpoint.containerId()),endpoint.station(),personal.pocket().orElseThrow(),
                        GuardDuty.Phase.RESUPPLYING.wireTag(),duty.revision()+1);
                return new GuardAmmunitionEvent.Selected(duty.id(),duty.revision(),new RangedSupply(duty.execution(),duty.method(),duty.home(),order,Optional.empty()));
            });
        }
        public Set<SubjectId> wakeKeys() {
            var keys=new HashSet<>(stores);keys.add(duty.home());keys.add(duty.execution().actorId());keys.add(accountId(duty));
            for(var store:inputs.values())for(var account:store.accounts().values()) {
                keys.add(account.account().id());keys.addAll(account.lots().keySet());keys.addAll(account.claims().keySet());
            }
            return Set.copyOf(keys);
        }
        public java.util.function.Predicate<FrontierWorldState> proof() {
            if(routes==null)throw new IllegalStateException("unfinished ammunition discovery has no proof");
            var expected=Map.copyOf(inputs);var declared=Set.copyOf(stores);var bootstrap=snapshot.bootstrap();
            var expectedActor=actor;var expectedPersonal=personal;var expectedDuty=duty;var routeProof=routes.proof();
            return state->{
                if(state.bootstrap()!=bootstrap || !expectedDuty.equals(state.strategicPlans().guards().get(expectedDuty.id())) || !needsSupply(state,expectedDuty)
                        || !expectedActor.equals(ActorPreparationInputs.capture(state,expectedDuty.execution().actorId()))
                        || !expectedPersonal.equals(Personal.capture(state,expectedDuty)))return false;
                if(expectedPersonal.ready()) {
                    if(!declared.equals(ResourceStorageSelection.declaredContainers(state.inventory(),expectedDuty.home(),ROLES)))return false;
                    for(var entry:expected.entrySet())if(!entry.getValue().equals(StoreInputs.capture(state,entry.getKey())))return false;
                }
                return routeProof.test(state);
            };
        }
    }
    public static RangedSupply require(FrontierWorldState state,GuardDuty duty) {
        var supply=state.combat().ranged().supplies().get(duty.id());
        if(duty.phase()!=GuardDuty.Phase.RESUPPLYING || duty.method()!=CombatMethod.CROSSBOW || supply==null || !supply.execution().equals(duty.execution())
                || supply.method()!=duty.method() || !supply.economicOwner().equals(duty.home()) || !supply.order().movementOrder().equals(duty.order())
                || !supply.order().containerEndpoint().containerId().equals(duty.source().containerId()))throw new IllegalArgumentException("ammunition lost exact guard/goal declaration");
        return supply;
    }
    public static boolean sourceAvailable(FrontierWorldState state,GuardDuty duty) {
        var supply=require(state,duty);var order=supply.order();var p=(ActorContainerItemOrder.Portion.Fungible)order.portion();
        return ResourceStorageSelection.permitsWithdrawal(state.inventory(),duty.source().containerId(),duty.home(),ROLES)
                && !ReferenceContainerCustody.blocksCanonicalUse(state,duty.source().containerId())
                && ResourceStorageAccess.at(state,duty.source().containerId()).stations().contains(duty.source().station())
                && FungibleResourceCustodySupport.canReserve(state,new FungibleResourceCustodySupport.LotSelection(p.sourceAccountId(),p.lotQuantities()));
    }
    public static FrontierWorldState apply(FrontierWorldState state,SubjectId subject,GuardAmmunitionEvent event,long tick) {
        var duty=Optional.ofNullable(state.strategicPlans().guards().get(event.duty())).orElseThrow(()->new IllegalArgumentException("guard ammunition duty is absent"));
        if(!subject.equals(duty.id()))throw new IllegalArgumentException("foreign ammunition subject");
        var ranged=state.combat().ranged();var update=FrontierWorldStateUpdate.begin();
        if(event instanceof GuardAmmunitionEvent.Selected selected) {
            state.actorExecutions().requireCurrent(duty.execution());
            if(duty.revision()!=selected.revision() || duty.phase()!=GuardDuty.Phase.ON_DUTY || state.actorMovements().containsKey(duty.execution().actorId())
                    || GuardAuthority.pending(state,duty) || selected.supply().method()!=duty.method() || !selected.supply().execution().equals(duty.execution())
                    || !selected.supply().economicOwner().equals(duty.home()) || selected.supply().pending().isPresent()
                    || selected.supply().order().goalOrdinal()!=GuardDuty.Phase.RESUPPLYING.wireTag() || selected.supply().order().goalRevision()!=duty.revision()+1
                    || selected.supply().order().portion().quantity()>state.bootstrap().ruleset().ranged().loadSize()
                    || Ammunition.available(state,duty.execution().actorId(),duty.home(),ARROW)>0
                    || !Ammunition.freePocket(state,duty.execution().actorId()).equals(Optional.of(selected.supply().order().actorSlot())))throw new IllegalArgumentException("stale ammunition selection");
            var endpoint=state.inventory().containers().get(selected.supply().order().containerEndpoint().containerId()).storage().orElseThrow().endpoint().withStation(selected.supply().order().station());
            var portion=(ActorContainerItemOrder.Portion.Fungible)selected.supply().order().portion();
            var ledger=state.inventory().fungibleResources();
            ActorCarriedResources.requireNewAccountCapacity(ledger,duty.execution().actorId(),portion.destinationAccountId());
            if(!portion.itemKind().equals(ARROW) || !portion.sourceCustody().equals(endpoint.custody())
                    || !ResourceStorageSelection.permitsWithdrawal(state.inventory(),endpoint.containerId(),duty.home(),ROLES)
                    || !ResourceStorageAccess.at(state,endpoint.containerId()).stations().contains(endpoint.station())
                    || !FungibleResourceCustodySupport.canReserve(state,new FungibleResourceCustodySupport.LotSelection(portion.sourceAccountId(),portion.lotQuantities()))
                    || portion.lotQuantities().keySet().stream().map(ledger.lots()::get).anyMatch(lot->!lot.economicOwnerId().equals(duty.home()) || !lot.itemKind().equals(ARROW)))
                throw new IllegalArgumentException("ammunition admission has no actual unclaimed owned stock");
            return state.withChanges(update.strategicPlans(state.strategicPlans().withGuard(duty.resupplying(endpoint)))
                    .combat(state.combat().releasePosition(duty.id()).withdrawn(duty.execution()).withRanged(ranged.supply(selected.supply()))));
        }
        var supply=require(state,duty);long revision=event.revision();
        if(duty.revision()!=revision)throw new IllegalArgumentException("stale ammunition revision");
        if(event instanceof GuardAmmunitionEvent.Aborted aborted) {
            if(!supply.pending().equals(Optional.of(aborted.step())))throw new IllegalArgumentException("ammunition abort lacks its exact unused preimage");
        }else if(event instanceof GuardAmmunitionEvent.Cancelled) {
            if(supply.pending().isPresent() || state.actorMovements().containsKey(duty.execution().actorId()))throw new IllegalArgumentException("cannot cancel an unsettled ammunition visit");
        } else {
            if(state.actorMovements().containsKey(duty.execution().actorId()) ||
                    !duty.order().arrivedAt(state.actorLocations().get(duty.execution().actorId()).supportingSurface()))throw new IllegalArgumentException("ammunition transfer lacks exact arrival");
            if(event instanceof GuardAmmunitionEvent.Prepared prepared) {
                state.actorExecutions().requireCurrent(duty.execution());var lease=Objects.requireNonNull(state.ambientLeases().get(duty.execution().actorId()),"ammunition HOT scope");
                prepared.step().observation().require(state,duty.execution(),lease.revision(),duty.source().station().standingBody());
                if(supply.pending().isPresent() || !sourceAvailable(state,duty) || !ServiceAccessCoordinator.available(state,GuardAuthority.service(duty))
                        || !MaterialSourceSelection.select(state.inventory().fungibleResources(),supply.order()).equals(prepared.step().source())
                        || prepared.step().destinationEpoch()!=prepared.step().observation().actuation().body().physicalEpoch())throw new IllegalArgumentException("invalid ammunition physical preimage");
                return state.withChanges(update.combat(state.combat().withRanged(ranged.supply(supply.prepared(prepared.step())))));
            }
            var loaded=(GuardAmmunitionEvent.Loaded)event;
            if(loaded.step().isEmpty()) {
                if(supply.pending().isPresent() || !ActorExecutionCoordinator.coldAvailable(state,duty.execution().actorId())
                        || ReferenceContainerCustody.hasLiveCustody(state,duty.source().containerId()) || !sourceAvailable(state,duty)
                        || !ServiceAccessCoordinator.available(state,GuardAuthority.service(duty)))throw new IllegalArgumentException("ammunition COLD take conflicts with native custody");
                update=ActorResourceTransferComposition.cold(state,supply.order());
            } else {
                if(!loaded.step().equals(supply.pending()))throw new IllegalArgumentException("foreign ammunition receipt");
                var step=loaded.step().orElseThrow();
                update=ActorBodyAuthority.retainsPhysicalCustody(state,duty.execution().actorId())
                        ?ActorResourceTransferComposition.observed(state,supply.order(),step.sourceEpoch(),step.destinationEpoch(),loaded.source(),loaded.destination())
                        :ActorResourceTransferComposition.retiredObserved(state,supply.order(),step.observation().actuation(),step.sourceEpoch(),step.destinationEpoch(),loaded.source(),loaded.destination());
            }
        }
        return state.withChanges(update.strategicPlans(state.strategicPlans().withGuard(duty.resupplied()))
                .combat(state.combat().withRanged(ranged.withoutSupply(duty.id()))));
    }
    private GuardAmmunition(){}
}
