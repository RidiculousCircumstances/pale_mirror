package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import io.farfrontier.palemirror.frontier.v3.process.*;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GuardReviewAdviceTest {
    private static final class Base {
        static final FrontierWorldState PARTIAL=GuardDutyTest.armed();
        static final FrontierWorldState STATE=completeApprovedRoster(PARTIAL);
    }
    private static FrontierWorldState completeApprovedRoster(FrontierWorldState state) {
        var home=state.bootstrap().settlements().getFirst().id();
        for(var actor:SettlementWorkPolicy.permissions(state,home).workers(ResidentWorkKind.GUARD).stream().sorted().toList()) {
            if(GuardEquipment.in(state,home).stream().anyMatch(duty->duty.execution().actorId().equals(actor)))continue;
            state=appoint(state,home,actor);
        }
        return state;
    }
    private static FrontierWorldState appoint(FrontierWorldState state,SubjectId home,SubjectId actor) {
        var execution=state.actorExecutions().next(actor,ActorActivityKind.GUARD,new SubjectId("guard-duty:review-fixture/"+actor.value().replace(':','-')));
        var endpoint=ResourceStorageAccess.at(state,FrontierWorldState.depotId(home)).endpoint();
        var slot=new InventoryCustody.ContainerSlot(endpoint.containerId(),state.inventory().firstFreeSlot(endpoint.containerId()).orElseThrow());
        var weapon=new ExactItemStack(new SubjectId("item:review-fixture/"+actor.value().replace(':','-')),home,"minecraft:iron_sword",1,new InventoryCustody.Actor(actor),new ItemCondition(250,0));
        var duty=new GuardDuty(execution.activityOwnerId(),home,execution,weapon.id(),endpoint,GuardDuty.Phase.ON_DUTY,1,
                io.farfrontier.palemirror.frontier.v3.model.combat.CombatMethod.MELEE);
        return ActorExecutionComposition.LIFECYCLE.prepareVacant(state,execution).commit(state,FrontierWorldStateUpdate.begin()
                .inventory(state.inventory().store(weapon.withCustody(slot)).moveObservedItem(weapon.id(),slot,weapon.custody()))
                .strategicPlans(state.strategicPlans().withGuard(duty)));
    }
    private static ScheduledAdvisory<FrontierWorldState> advice(FrontierWorldState state,ScheduledAction action,long tick) {
        return FrontierWorldRuntimeDefinition.configuration(state.bootstrap()).scheduledPlanner().advice(state,action,new SimInstant(tick)).orElseThrow();
    }
    @Test void noStoredWeaponAvoidsWorkerSearchDespiteHeldWearAndForeignSupply() throws Exception {
        var state=Base.PARTIAL;var home=state.bootstrap().settlements().getFirst().id();var action=GuardContinuation.review(home,21000);
        assertFalse(GuardEquipment.vacancies(state,home).isEmpty());
        var absence=WorkEquipmentSelection.storedAbsence(state,home,GuardEquipment.RECRUITMENT_REQUIREMENTS).orElseThrow();
        assertFalse(absence.current(state,state.bootstrap().settlements().getLast().id(),GuardEquipment.RECRUITMENT_REQUIREMENTS));
        assertFalse(absence.current(state,home,GuardEquipment.REQUIREMENTS),"another declared capability set cannot borrow this proof");
        var completed=advice(state,action,21000).prepare();var duty=GuardEquipment.in(state,home).getFirst();
        var weapon=state.inventory().items().get(duty.weapon());
        state=state.withInventory(state.inventory().changeCondition(weapon,weapon.condition().wear(1)));
        var foreign=state.bootstrap().settlements().getLast().id();var foreignDepot=FrontierWorldState.depotId(foreign);
        var stock=new ExactItemStack(new SubjectId("item:foreign-review-stock"),foreign,"minecraft:iron_sword",1,
                new InventoryCustody.ContainerSlot(foreignDepot,state.inventory().firstFreeSlot(foreignDepot).orElseThrow()),new ItemCondition(250,0));
        state=state.withInventory(state.inventory().store(stock));
        try(var forbidden=PedestrianRoutePlanning.bind((g,a,b)->{throw new AssertionError("no recruitment weapon can justify worker route discovery");})) {
            var ready=completed.revalidate(state,new SimInstant(21001)).orElseThrow();assertInstanceOf(ScheduledPreparation.Ready.class,ready);
            var events=ready.prepare().get();assertEquals(GuardWorkProcess.review(state,action,21001),events);
            assertEquals(GuardEquipment.in(state,home).size()+1,events.size());
            assertEquals(state,new ModelEventDriver().apply(state,events,21001));
        }
        var codec=new FrontierWorldStateCodec();var restored=codec.decode(codec.encode(state));
        assertEquals(state,restored);
        assertInstanceOf(ScheduledPreparation.Ready.class,advice(restored,action,21002).prepare().revalidate(restored,new SimInstant(21002)).orElseThrow());
    }
    @Test void supplyingEitherWeaponOrRepairingStoredEquipmentInvalidatesTheAbsence() {
        var state=FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:guard-review-weapons"),139,
                FrontierRulesets.installed("frontier-v3-ranged-guards-r34")));
        var home=state.bootstrap().settlements().getFirst().id();var depot=FrontierWorldState.depotId(home);
        var staffing=SettlementStaffingComposition.change(state,home,1);
        if(staffing.isPresent())state=SettlementStaffingComposition.reduce(state,home,staffing.orElseThrow());
        assertFalse(SettlementWorkPolicy.permissions(state,home).workers(ResidentWorkKind.GUARD).isEmpty());
        var action=GuardContinuation.review(home,21000);var completed=advice(state,action,21000).prepare();
        for(var kind:List.of("minecraft:iron_sword","minecraft:crossbow")) {
            var item=new ExactItemStack(new SubjectId("item:incoming-review-"+kind.replace(':','-')),home,kind,1,
                    new InventoryCustody.ContainerSlot(depot,state.inventory().firstFreeSlot(depot).orElseThrow()),
                    new ItemCondition(state.bootstrap().ruleset().tools().require(kind).durability(),0));
            var supplied=state.withInventory(state.inventory().store(item));
            assertTrue(completed.revalidate(supplied,new SimInstant(21001)).isEmpty(),"new locally stored capability requires reconsideration");
            assertTrue(WorkEquipmentSelection.storedAbsence(supplied,home,GuardEquipment.RECRUITMENT_REQUIREMENTS).isEmpty());
        }
        var broken=new ExactItemStack(new SubjectId("item:broken-review-stock"),home,"minecraft:iron_sword",1,
                new InventoryCustody.ContainerSlot(depot,state.inventory().firstFreeSlot(depot).orElseThrow()),new ItemCondition(250,250));
        state=state.withInventory(state.inventory().store(broken));var repairable=advice(state,action,21000).prepare();
        assertInstanceOf(ScheduledPreparation.Ready.class,repairable.revalidate(state,new SimInstant(21001)).orElseThrow());
        var repaired=state.withInventory(state.inventory().changeCondition(broken,
                broken.condition().restore(state.bootstrap().ruleset().tools().require(broken.itemKind()).maintenanceReserve()+1)));
        assertTrue(repairable.revalidate(repaired,new SimInstant(21002)).isEmpty(),"repair adds a serviceable capability without changing item identity");
        assertTrue(WorkEquipmentSelection.storedAbsence(repaired,home,GuardEquipment.RECRUITMENT_REQUIREMENTS).isEmpty());
    }
    @Test void aFullRosterPublishesOnlyCurrentWakesDespiteOwnAndForeignMotion() throws Exception {
        var state=Base.STATE;var home=state.bootstrap().settlements().getFirst().id();var action=GuardContinuation.review(home,21000);
        assertEquals(SettlementWorkPolicy.permissions(state,home).workers(ResidentWorkKind.GUARD),
                GuardEquipment.in(state,home).stream().map(duty->duty.execution().actorId()).collect(java.util.stream.Collectors.toSet()));
        var completed=advice(state,action,21000).prepare();
        var guard=GuardEquipment.in(state,home).getFirst().execution().actorId();
        var foreign=state.bootstrap().settlements().getLast().residents().getLast().id();
        var changed=state.withActorBody(guard,state.actorLocations().get(guard).body().offset(1,0,0));
        changed=changed.withActorBody(foreign,changed.actorLocations().get(foreign).body().offset(1,0,0));
        List<ProposedEvent> events;
        try(var forbidden=PedestrianRoutePlanning.bind((g,a,b)->{throw new AssertionError("a full roster searched other work or routes");})) {
            events=completed.revalidate(changed,new SimInstant(21017)).orElseThrow().prepare().get();
            assertEquals(GuardWorkProcess.review(changed,action,21017),events,"the ordinary owner and conditional path must both avoid irrelevant selection");
        }
        assertEquals(GuardEquipment.in(state,home).size()+1,events.size());
        for(var duty:GuardEquipment.in(state,home))assertTrue(events.contains(GuardContinuation.wake(duty.id(),21017)));
        var next=(ScheduleEffect.Rescheduled)events.getLast().payload();
        assertEquals(21017+state.bootstrap().ruleset().cadence().strategicReviewInterval(),next.replacement().dueAt().ticks());
        assertEquals(changed,new ModelEventDriver().apply(changed,events,21017));
        assertTrue(completed.revalidate(changed,new SimInstant(20999)).isEmpty());
    }
    @Test void aRetainedDeadDutyPreventsReassignmentUntilRetirementAndForeignDutiesAreIndependent() {
        var state=Base.STATE;var home=state.bootstrap().settlements().getFirst().id();var action=GuardContinuation.review(home,21000);
        var completed=advice(state,action,21000).prepare();var local=GuardEquipment.in(state,home);
        var duty=local.getFirst();var actor=duty.execution().actorId();
        var running=ActorBodyAuthority.demand(state,actor);var body=ActorBodyAuthority.current(running,actor);running=ActorBodyAuthority.running(running,body);
        var location=running.actorLocations().get(actor);
        var dead=ActorBodyAuthority.died(running,new ActorBodyDied(body,location.body(),location.condition().health(),Optional.empty(),
                Optional.of(duty.execution()),"environment"),FrontierActorDeathConsequences.INSTANCE,21001);
        assertTrue(completed.revalidate(dead,new SimInstant(21002)).isPresent(),"death alone does not release the retained guard appointment");
        var retired=new ModelEventDriver().apply(dead,GuardWorkProcess.progress(dead,GuardContinuation.progress(duty.id(),21002),21002),21002);
        assertTrue(completed.revalidate(retired,new SimInstant(21003)).isEmpty(),"retiring the exact appointment reopens staffing review");
        var home2=state.bootstrap().settlements().getLast().id();
        var staffing=SettlementStaffingComposition.change(state,home2,21000);
        var other=staffing.isPresent()?SettlementStaffingComposition.reduce(state,home2,staffing.orElseThrow()):state;
        var foreignActor=SettlementWorkPolicy.permissions(other,home2).workers(ResidentWorkKind.GUARD).stream().sorted().findFirst().orElseThrow();
        var execution=other.actorExecutions().next(foreignActor,ActorActivityKind.GUARD,new SubjectId("guard-duty:foreign-review-proof"));
        var endpoint=ResourceStorageAccess.at(other,FrontierWorldState.depotId(home2)).endpoint();
        var slot=new InventoryCustody.ContainerSlot(endpoint.containerId(),other.inventory().firstFreeSlot(endpoint.containerId()).orElseThrow());
        var weapon=new ExactItemStack(new SubjectId("item:foreign-guard-weapon"),home2,"minecraft:iron_sword",1,new InventoryCustody.Actor(foreignActor),new ItemCondition(250,0));
        var foreignDuty=new GuardDuty(execution.activityOwnerId(),home2,execution,weapon.id(),endpoint,GuardDuty.Phase.ON_DUTY,1,
                io.farfrontier.palemirror.frontier.v3.model.combat.CombatMethod.MELEE);
        other=ActorExecutionComposition.LIFECYCLE.prepareVacant(other,execution).commit(other,FrontierWorldStateUpdate.begin()
                .inventory(other.inventory().store(weapon.withCustody(slot)).moveObservedItem(weapon.id(),slot,weapon.custody()))
                .strategicPlans(other.strategicPlans().withGuard(foreignDuty)));
        assertEquals(local,GuardEquipment.in(other,home),"another home's appointment does not change this home's roster");
        assertTrue(completed.revalidate(other,new SimInstant(21002)).isPresent());
    }
    @Test void coveredPostsWithASpareApprovedWorkerStillRejectLaterGuardDeath() throws Exception {
        var base=Base.STATE.bootstrap().ruleset();var security=base.security();
        var coverage=new io.farfrontier.palemirror.frontier.v3.model.security.SecurityRules(security.observationRadius(),security.pursuitMargin(),security.homePursuitLimit(),
                security.watchTicks(),security.contactLifetime(),1000000,security.observationInterval(),security.contactRefreshTicks(),security.investigationTicks(),
                security.responsePercent(),security.respondersPerThreat(),security.searchProbes(),security.searchRadius(),security.searchPauseTicks(),
                security.harmMemoryTicks(),security.reassignmentAdvantage(),security.rangedGuardPercent());
        var rules=new FrontierRuleset("frontier-v3-guard-coverage-test",base.schemaVersion(),base.cadence(),base.spatial(),base.rates(),base.facilityCapacity(),base.combat(),
                base.hiveCommand(),base.residentLife(),base.resourceHarvestColdTravelTicksPerEdge(),base.workCatalog(),base.goodsTrade(),base.initialSettlementStocks(),
                base.labour(),base.expedition(),base.extraction(),base.execution(),base.production(),base.fields(),base.tools(),base.worldLayout(),base.forestry(),
                coverage,base.ranged(),base.clinical(),base.genesis());
        var state=FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:guard-coverage-test"),41,rules));
        var home=state.bootstrap().settlements().getFirst().id();
        var staffing=SettlementStaffingComposition.change(state,home,1);
        if(staffing.isPresent())state=SettlementStaffingComposition.reduce(state,home,staffing.orElseThrow());
        var free=state.humanPopulation().residentsIn(home).stream().filter(resident->resident.capability(HumanCapability.SECURITY)>0)
                .sorted(Comparator.comparing(ResidentProfile::id)).toList();
        assertEquals(1,GuardEquipment.target(state,home),"this case exercises one covered post with a spare permitted worker");
        state=appoint(state,home,free.getFirst().id());int cursor=1;
        var spare=free.get(cursor).id();var permissions=SettlementWorkPolicy.permissions(state,home);
        var priorities=new EnumMap<ResidentWorkKind,Map<SubjectId,Integer>>(ResidentWorkKind.class);priorities.putAll(permissions.priorities());
        var guards=new HashMap<>(priorities.get(ResidentWorkKind.GUARD));guards.put(free.getFirst().id(),3);guards.put(spare,3);priorities.put(ResidentWorkKind.GUARD,guards);
        state=state.withStrategicPlans(state.strategicPlans().withWorkPermissions(home,new ResidentWorkPermissions(priorities,permissions.minimumLocalStaff())));
        assertTrue(HumanAssignmentProjection.compile(state).idle(spare));
        var action=GuardContinuation.review(home,21000);var snapshot=state;
        ScheduledAdvisory.Completion<FrontierWorldState> completed;
        try(var worker=java.util.concurrent.Executors.newSingleThreadExecutor()) {
            completed=worker.submit(()->{
                var preparation=advice(snapshot,action,21000);
                try(var grant=PreparationSliceBudget.bind(()->false)) {
                    assertTrue(preparation.advance().isEmpty(),"a cold worker must yield its retained coverage cursor");
                    for(int turn=0;turn<100_000;turn++) {
                        var result=preparation.advance();if(result.isPresent())return result.orElseThrow();
                    }
                }
                throw new AssertionError("coverage preparation lost its progress after a CPU yield");
            }).get(10,java.util.concurrent.TimeUnit.SECONDS);
        }
        try(var forbidden=PedestrianRoutePlanning.bind((g,a,b)->{throw new AssertionError("covered posts must not inspect the spare worker's routes");})) {
            assertInstanceOf(ScheduledPreparation.Ready.class,completed.revalidate(state,new SimInstant(21003)).orElseThrow());
        }
        var duty=GuardEquipment.in(state,home).getFirst();var actor=duty.execution().actorId();
        var running=ActorBodyAuthority.demand(state,actor);var body=ActorBodyAuthority.current(running,actor);running=ActorBodyAuthority.running(running,body);
        var location=running.actorLocations().get(actor);
        var dead=ActorBodyAuthority.died(running,new ActorBodyDied(body,location.body(),location.condition().health(),Optional.empty(),Optional.of(duty.execution()),"environment"),
                FrontierActorDeathConsequences.INSTANCE,21004);
        assertTrue(completed.revalidate(dead,new SimInstant(21005)).isEmpty(),"a living coverage count changes before its duty is retired");
    }
    @Test void aLargerPermissionPoolCannotExceedFundedAppointmentsOrCreateExtraEquipmentDemand() throws Exception {
        var state=Base.STATE;var home=state.bootstrap().settlements().getFirst().id();
        var spare=state.humanPopulation().residentsIn(home).stream().filter(resident->resident.capability(HumanCapability.SECURITY)>0)
                .filter(resident->HumanAssignmentProjection.compile(Base.STATE).idle(resident.id())).findFirst().orElseThrow();
        var permissions=SettlementWorkPolicy.permissions(state,home);var priorities=new EnumMap<ResidentWorkKind,Map<SubjectId,Integer>>(ResidentWorkKind.class);
        priorities.putAll(permissions.priorities());var approved=new HashMap<>(permissions.priorities().get(ResidentWorkKind.GUARD));approved.put(spare.id(),3);
        priorities.put(ResidentWorkKind.GUARD,approved);
        state=state.withStrategicPlans(state.strategicPlans().withWorkPermissions(home,new ResidentWorkPermissions(priorities,permissions.minimumLocalStaff())));
        int cap=state.bootstrap().ruleset().labour().entries().get(ResidentWorkKind.GUARD).targetWorkers();
        assertEquals(cap,GuardEquipment.in(state,home).size());assertTrue(approved.size()>cap);
        assertTrue(io.farfrontier.palemirror.frontier.v3.model.security.SecurityCoverage.required(state,home)>cap,"territorial demand and the funded slots differ in this real fixture");
        assertEquals(cap,GuardEquipment.target(state,home));assertTrue(GuardEquipment.vacancies(state,home).isEmpty());
        assertFalse(GuardWorkProcess.availableWork(state,spare,5000));
        assertEquals(cap,new GuardEquipmentDemand().read(state,home).stream().mapToInt(demand->demand.concurrentUnits()).sum());
        var action=GuardContinuation.review(home,5000);var completed=advice(state,action,5000).prepare();
        try(var forbidden=PedestrianRoutePlanning.bind((g,a,b)->{throw new AssertionError("a full funded roster searched for a seventh appointment");})) {
            var preparation=completed.revalidate(state,new SimInstant(5001)).orElseThrow();assertInstanceOf(ScheduledPreparation.Ready.class,preparation);
            var events=preparation.prepare().get();assertEquals(GuardWorkProcess.review(state,action,5001),events);
            assertTrue(events.stream().noneMatch(event->event.payload() instanceof GuardDutyEvent.Appointed));
            assertEquals(state,new ModelEventDriver().apply(state,events,5001));
        }
    }
    @Test void recoveryRebuildsTheFullRosterCapabilityAndKernelNeverEntersTheExactWorker() {
        var codec=new FrontierWorldStateCodec();var state=codec.decode(codec.encode(Base.STATE));var home=state.bootstrap().settlements().getFirst().id();
        var action=GuardContinuation.review(home,21000);var base=FrontierWorldRuntimeDefinition.configuration(state.bootstrap());var actual=base.scheduledPlanner();
        var checked=new ScheduledActionPlanner<FrontierWorldState>() {
            public List<ProposedEvent> plan(FrontierWorldState s,ScheduledAction a){return actual.plan(s,a);}
            public Optional<ScheduledAdvisory<FrontierWorldState>> advice(FrontierWorldState s,ScheduledAction a,SimInstant at){return actual.advice(s,a,at);}
            public ScheduledCalculation begin(FrontierWorldState s,ScheduledAction a,SimInstant at){throw new AssertionError("full roster entered exact preparation");}
            public ScheduledCalculation beginPreparation(ScheduledPreparation value){assertInstanceOf(ScheduledPreparation.Ready.class,value);return ScheduledActionPlanner.super.beginPreparation(value);}
        };
        var engine=FrontierEngines.createCanonicalStateAccess(new FrontierEngineConfiguration<>(base.worldId(),state,new SimInstant(20999),base.commandPlanner(),checked,
                base.reducer(),base.stateCodec(),base.projectionMapper(),base.limits(),List.of(action),base.transactionCommitter(),base.stateValidator(),base.executionMetrics(),base.kernelQuarantineReporter()));
        var advanced=engine.advanceTo(new SimInstant(21000),new WorkBudget(1,1000));
        assertEquals(EngineStatus.Kind.ACTIVE,advanced.status().kind(),advanced.status().toString());assertFalse(engine.hasPendingCalculation());
        assertFalse(engine.retainsScheduledAction(action));assertEquals(state,engine.canonicalState().state());
    }
}
