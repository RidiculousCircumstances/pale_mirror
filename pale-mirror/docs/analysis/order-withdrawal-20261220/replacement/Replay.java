package io.farfrontier.palemirror.internal.frontier.v3;
import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import io.farfrontier.palemirror.frontier.v3.model.economy.HouseholdServiceValuation;
import java.util.*;
import io.farfrontier.palemirror.internal.frontier.v3.FrontierV3OwnedManufacturing.Market;
import io.farfrontier.palemirror.internal.frontier.v3.FrontierV3OwnedManufacturing.Market.*;
class Replay {
    static final FrontierRuleset RULES=FrontierRulesets.installed("frontier-v3-natural-twelve-r43");
    static final FrontierBootstrap BOOTSTRAP=FrontierBootstrapper.create(new WorldId("test:withdraw"),140);
    private static final SubjectId HOME = BOOTSTRAP.settlements().getFirst().id(), STORE = new SubjectId("container:materials");
    private static final CanonicalOwnerId HOUSE = new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, HOME);
    private static final CanonicalOwnerId STOCK = new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.RESOURCE_CUSTODY, HOME);
    private static final SurfaceAnchor FLOOR = new SurfaceAnchor(new BlockPosition(0, 64, 0));
    private static ProductionStationOwnerState station(String name, ProductionEquipment.Id equipment, ProductionStationSpec.Capability capability) {
        var spec = new ProductionStationSpec(new SubjectId("station:" + name), new SubjectId("facility:" + name), new SubjectId("container:" + name), equipment, capability,
                new ProductionStationSpec.WorkplaceId(name), FLOOR, new SurfaceAnchor(new BlockPosition(0, 64, 1)), FacilityFacing.NORTH, List.of(0, 1), 2,
                capability == ProductionStationSpec.Capability.WOODWORKING ? OptionalInt.empty() : OptionalInt.of(3),
                OptionalInt.of(capability == ProductionStationSpec.Capability.WOODWORKING ? 3 : 4));
        var registration = new WorldRegistration(new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.WORLD_REGISTRATION, new SubjectId("world:test")), UUID.randomUUID(), 140, "a".repeat(64));
        return ProductionStationOwnerState.fresh(registration, HOME, spec);
    }
    private record BatchStock(ResourceStockState stock, List<ContainerRecord> stores) { }
    private static SettlementEconomyState guardEconomy(int count) {
        return new SettlementEconomyState(new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME),
                0, ResidentWorkPermissions.none(), count, 0, Optional.empty(), Optional.empty());
    }
    @SafeVarargs
    private static BatchStock batchStock(Map<String, Integer>... warehouses) {
        var lots = new TreeMap<SubjectId, ResourceLot>(); var accounts = new TreeMap<SubjectId, CustodyAccount>(); var stores = new ArrayList<ContainerRecord>();
        for (int i = 0; i < warehouses.length; i++) {
            var store = new SubjectId("container:batch-" + i); var quantities = new TreeMap<SubjectId, Integer>();
            warehouses[i].forEach((kind, count) -> {
                var id = new SubjectId("lot:batch-" + lots.size()); lots.put(id, new ResourceLot(id, HOME, kind, count, "finite-test-input", List.of())); quantities.put(id, count);
            });
            var account = new SubjectId("custody:batch-" + i); accounts.put(account, new CustodyAccount(account, new ResourceCustody.Container(store), quantities, Map.of()));
            stores.add(ContainerRecord.storage(store, HOME, 27, StorageBlockKind.BARREL, new ResourceStoragePolicy(
                    new ShipmentEndpoint.Storage(HOME, store, FLOOR, Optional.empty(), FLOOR), ResourceStorageFilter.all(), 0, ResourceStorageRole.WAREHOUSE)));
        }
        return new BatchStock(OwnedStockFixtures.fresh(STOCK, new FungibleResourceLedger(lots, Map.of(), accounts, Map.of()), Map.of(HOUSE, Set.of(ActorActivityKind.PRODUCTION))), stores);
    }
    static final String PLANK="minecraft:birch_planks", B=FoodCatalog.BREAD;
    static void check(boolean yes){if(!yes)throw new AssertionError();}
    static void run(int coal,boolean delivered){
        int planks=2;
        System.out.println("coal="+coal+" planks="+planks+" delivered="+delivered);
        var stock=new TreeMap<String,Integer>(Map.of(PLANK,planks,"minecraft:wheat",6,"pale_mirror:cloth",1,"pale_mirror:iron_arrowhead",4));if(coal>0)stock.put("minecraft:coal",coal);
        var f=batchStock(stock);
        var people=BOOTSTRAP.settlements().getFirst().residents().stream().limit(3).map(r->HumanPopulation.initialProfile(BOOTSTRAP,r,0)).toList();
        var act=SettlementActivityState.fresh(HOUSE,people.stream().map(ResidentProfile::id).toList(),RULES.residentLife());
        var wood=station("wood",ProductionEquipment.WOODWORKING,ProductionStationSpec.Capability.WOODWORKING);
        var oven=station("oven",ProductionEquipment.BENCH,ProductionStationSpec.Capability.BAKING);
        var forge=station("forge",ProductionEquipment.FORGE,ProductionStationSpec.Capability.FABRICATION);
        var old=guardEconomy(2);var win=new SupplyPlanningWindow(24000);
        var init=OwnedProductionDemand.calculate(new OwnedProductionDemand.Input(RULES,HOME,f.stock(),f.stores(),List.of(),List.of(),act,List.of(wood,forge),people,Map.of("minecraft:arrow",4L),List.of(),23999,win));
        var first=SettlementProductionPlanning.choose(RULES,old,f.stock(),f.stores(),List.of(),people,act,List.of(wood,forge),List.of(),init,23999);
        var order=first.step(wood.owner()).orElseThrow().preparation().orElseThrow();
        var active=wood.prepared(order).apply(wood);
        var baseStock=f.stock();
        if(delivered){
            var ledger=baseStock.resources();
            var lot=ledger.lots().values().stream().filter(l->l.itemKind().equals(PLANK)).findFirst().orElseThrow();
            var port=wood.station().custody(ActorContainerItemOrder.StationPort.INPUT);
            var moved=ledger.transferToNewAccount(ledger.accounts().keySet().iterator().next(),new CustodyAccount(ContainerResourceAccounts.id(port),port,Map.of(lot.id(),2),Map.of()));
            baseStock=OwnedStockFixtures.fresh(STOCK,moved,baseStock.controllers());
        }
        var admitted=baseStock.apply(new ResourceAllocationChanged(STOCK,new OwnerOperationId(old.owner(),OwnerOperationId.Kind.RESOURCE_ALLOCATE,first.sequence()),first));
        check(admitted.allocations().acceptsPreparation(order));
        var economy=new SettlementEconomyState(old.owner(),old.revision(),old.permissions(),old.guardTarget(),old.offerSequence(),old.pending(),old.lastSettled(),Optional.of(first),first.sequence());
        var stations=List.of(active,oven,forge);
        var in=new OwnedProductionDemand.Input(RULES,HOME,admitted,f.stores(),List.of(),List.of(),act,stations,people,Map.of("minecraft:arrow",4L,B,2L),List.of(),24000,win);
        var frame=OwnedProductionDemand.prepareComparison(in,SourcingMarket.none(),Map.of(),OwnedProductionDemand.TimedSupply.EMPTY);
        var advice=frame.portfolio().orElseThrow();
        var values=HouseholdServiceValuation.read(RULES,frame.definition().orElseThrow().processes(),frame.coverage().orElseThrow());
        var list=new ArrayList<ProductionPortfolioChoice.Result>();
        var alt=advice.alternative(0);
        var pubs=new ArrayList<DomesticPrefix>();
        var cont=new ProductionPlanningContinuation(DomesticPrefix.class,pubs::add); Optional<ProductionPortfolioChoice.Result> terminal=Optional.empty();
        for(int visit=0;visit<512 && terminal.isEmpty();visit++)terminal=cont.advance(()->ProductionPortfolioChoice.optimize(alt,values.unitValues(),p->{if(!p.commonWitness())return;
           var decision=advice.project(p.alternatives().getFirst().allocation());
           if(!decision.coverage().orElseThrow().obligationsCovered()||decision.requests().isEmpty()&&decision.chain().isEmpty())return;
           var cp=new DomesticPrefix(decision.withoutPortfolio(),DomesticCheckpoint.LOCAL_RENEWAL,Optional.of(new DomesticWitness(alt,values.unitValues(),p.alternatives().getFirst())));
           int before=pubs.size();
           ProductionPlanningContinuation.publishStage(DomesticPrefix.class,cp.checkpoint().ordinal(),cp,(previous,next)->next.improves(previous));
           if(pubs.size()>before)list.add(p);}));
        var done=terminal.orElseThrow();
        check(list.size()>=2);
        check(list.getLast().alternatives().getFirst().equals(done.alternatives().getFirst()));
        list.set(list.size()-1,done);
        ProductionExecutionProgramme firstProgramme=null;
        SettlementProductionPlan firstRelease=null;
        ResourceStockState post=null;
        for(var x:list){
            var eval=x.alternatives().getFirst();
            if(!x.commonWitness()){System.out.println("no witness");continue;}
            var proposal=advice.project(eval.allocation());
            if(firstProgramme==null)System.out.println("initial chain="+proposal.chain());
            var ex=OwnedProductionDemand.projectExecution(in,proposal,Map.of(),OwnedProductionDemand.TimedSupply.EMPTY);
            var plan=SettlementProductionPlanning.choose(RULES,economy,admitted,f.stores(),List.of(),people,act,stations,List.of(),ex,24000);
            var allowance=ProductionExecutionProgramme.open(economy.owner(),2,48000,proposal).admit(plan,ProductionExecutionProgramme.existing(economy,stations));
            var result=admitted.apply(new ResourceAllocationChanged(STOCK,new OwnerOperationId(economy.owner(),OwnerOperationId.Kind.RESOURCE_ALLOCATE,plan.sequence()),plan));
            var released=active.withdrawUnbacked(result.allocations()).isPresent();
            check(allowance.isPresent());
            if(firstProgramme==null){
                firstProgramme=allowance.orElseThrow();firstRelease=plan;post=result;
                check(released && firstProgramme.charges().size()>0);
                check(FrontierV3OwnedProductionAllocation.addsSupplyWork(plan,Optional.of(first)));
            }
            System.out.println((x==done?"final":"prefix")+" early="+eval.earlyService()+" score="+eval.score()+" steps="+plan.steps().stream().map(s->s.recipe().value()).toList()+" charges="+allowance.orElseThrow().charges().size()+" withdrawn="+released);
            if(x==done){
                var bread=proposal.chain().stream().filter(step->step.product().equals(B)).findFirst().orElseThrow();
                check(bread.batches()==2 && bread.fuels().equals(coal==0?Map.of(PLANK,2L):Map.of("minecraft:coal",1L)));
                System.out.println("bread fuel="+bread.fuels());
            }
            if(x==done)check(released==(coal==0));
        }
        check(firstProgramme.current(2,24000));
        check(post.allocations().acceptsPreparation(firstRelease.step(oven.owner()).orElseThrow().preparation().orElseThrow()));
        check(!post.allocations().acceptsPreparation(order));
        var releasedWood=active.withdrawUnbacked(post.allocations()).orElseThrow().apply(active);
        var bakedOrder=firstRelease.step(oven.owner()).orElseThrow().preparation().orElseThrow();
        var busy=oven.prepared(bakedOrder).apply(oven);
        var econ2=new SettlementEconomyState(old.owner(),old.revision(),old.permissions(),old.guardTarget(),old.offerSequence(),old.pending(),old.lastSettled(),Optional.of(firstRelease),firstRelease.sequence());
        var nextStations=List.of(releasedWood,busy,stations.getLast());
        var in2=new OwnedProductionDemand.Input(RULES,HOME,post,f.stores(),List.of(),List.of(),act,nextStations,people,Map.of("minecraft:arrow",4L,B,2L),List.of(),24001,win);
        var fin=advice.project(done.alternatives().getFirst().allocation());
        var limit=firstProgramme.refine(3,48000,fin);
        var exec=OwnedProductionDemand.projectExecution(in2,fin,Map.of(),OwnedProductionDemand.TimedSupply.EMPTY,limit.remaining());
        var next=SettlementProductionPlanning.choose(RULES,econ2,post,f.stores(),List.of(),people,act,nextStations,List.of(),exec,24001);
        var ok=limit.admit(next,ProductionExecutionProgramme.existing(econ2,nextStations));
        check(ok.isPresent() && next.step(wood.owner()).isEmpty());
        if(coal==1){
            var observed=post;
            check(fin.definition().orElseThrow().completions().stream().anyMatch(c->c.preparation().filter(order::equals).isPresent() && c.current(releasedWood,observed).isEmpty()));
            check(limit.remaining().get(order.recipe().value())==0L);
            var probe=new TreeMap<>(limit.remaining());
            probe.put(order.recipe().value(),1L);
            var restored=OwnedProductionDemand.projectExecution(in2,fin,Map.of(),OwnedProductionDemand.TimedSupply.EMPTY,probe);
            var retry=SettlementProductionPlanning.choose(RULES,econ2,post,f.stores(),List.of(),people,act,nextStations,List.of(),restored,24001);
            System.out.println("probe only: quota=1 wood="+retry.step(wood.owner()).isPresent()+" original allowance accepts="+limit.admit(retry,ProductionExecutionProgramme.existing(econ2,nextStations)).isPresent());
        }
        System.out.println("after withdrawal, same invocation: remaining="+new TreeMap<>(limit.remaining())+" steps="+next.steps().stream().map(s->s.recipe().value()).toList()+" allowance="+ok.isPresent()+" completions="+fin.definition().orElseThrow().completions().size());
        var fresh=OwnedProductionDemand.calculate(in2);
        var replan=SettlementProductionPlanning.choose(RULES,econ2,post,f.stores(),List.of(),people,act,nextStations,List.of(),fresh,24001);
        var again=replan.step(wood.owner()).flatMap(SettlementProductionPlan.Step::preparation);
        System.out.println("new calculation: woodshop="+again.map(o->o.recipe().value()+" #"+o.sequence())+" original="+order.sequence());
        check(again.isPresent()==(coal==1));
        again.ifPresent(o->check(!o.output().equals(order.output()) && o.recipe().equals(order.recipe())));

    }
    public static void main(String[] args){try{run(0,false);run(1,false);run(1,true);}catch(Throwable e){e.printStackTrace();System.exit(2);}}
}
