package io.farfrontier.palemirror.frontier.v3.model;
import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRoutePlanning;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.security.*;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import io.farfrontier.palemirror.frontier.v3.process.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
/** Canonical preconditions are unit fixtures, not native evidence. Tests exercise real owned transitions. */
class RangedGuardTest {
    private record Ready(FrontierWorldState state,GuardDuty duty){}
    private static Ready guard(){
        var s=FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:ranged-test"),139,FrontierRulesets.installed("frontier-v3-ranged-guards-r34")));
        var home=s.bootstrap().settlements().getFirst().id();var staffing=SettlementStaffingComposition.change(s,home,1);
        if(staffing.isPresent())s=SettlementStaffingComposition.reduce(s,home,staffing.orElseThrow());
        var actor=SettlementWorkPolicy.permissions(s,home).workers(ResidentWorkKind.GUARD).stream().sorted().findFirst().orElseThrow();
        var endpoint=ResourceStorageAccess.at(s,FrontierWorldState.depotId(home)).endpoint();
        var id=new SubjectId("guard-duty:ranged-test");var execution=s.actorExecutions().next(actor,ActorActivityKind.GUARD,id);
        var sourceSlot=new InventoryCustody.ContainerSlot(endpoint.containerId(),s.inventory().firstFreeSlot(endpoint.containerId()).orElseThrow());
        var weapon=new ExactItemStack(new SubjectId("item:test-crossbow"),home,"minecraft:crossbow",1,new InventoryCustody.Actor(actor),new ItemCondition(465,0));
        var duty=new GuardDuty(id,home,execution,weapon.id(),endpoint,GuardDuty.Phase.ON_DUTY,1,CombatMethod.CROSSBOW);
        s=ActorExecutionComposition.LIFECYCLE.prepareVacant(s,execution).commit(s,FrontierWorldStateUpdate.begin()
                .inventory(s.inventory().store(weapon.withCustody(sourceSlot)).moveObservedItem(weapon.id(),sourceSlot,weapon.custody())).strategicPlans(s.strategicPlans().withGuard(duty)));
        s=s.withActorBody(actor,endpoint.station().standingBody());
        return new Ready(s,duty);
    }
    private static Ready selected(int count){var r=guard();var s=AutomaticStationProductionTest.supply(r.state(),r.state().inventory().containers().get(r.duty().source().containerId()),GuardAmmunition.ARROW,count,"ranged-stock");
        var selected=GuardAmmunition.select(s,r.duty()).orElseThrow();s=GuardAmmunition.apply(s,r.duty().id(),selected,100);
        var duty=s.strategicPlans().guards().get(r.duty().id());s=s.withActorBody(duty.execution().actorId(),duty.source().station().standingBody());return new Ready(s,duty);}
    @Test void staffingHasSeparateRealWeaponsAndNoGenesisAmmunition(){
        var r=guard();var s=r.state();int total=SettlementWorkPolicy.permissions(s,r.duty().home()).workers(ResidentWorkKind.GUARD).size();
        var demands=new GuardEquipmentDemand().read(s,r.duty().home());assertEquals(total,demands.stream().mapToInt(d->d.concurrentUnits()).sum());
        assertEquals(2,demands.size());assertEquals(0,Ammunition.available(s,r.duty().execution().actorId(),r.duty().home(),GuardAmmunition.ARROW));
        assertTrue(GuardAmmunition.select(s,r.duty()).isEmpty());assertEquals("Crossbow guard",ResidentPresentation.from(s,r.duty().execution().actorId()).role());
        var codec=new FrontierWorldStateCodec();assertEquals(s,codec.decode(codec.encode(s)));
    }
    @Test void coldSupplyMovesOneRealLoadAndSurvivesRecoveryWithoutDuplicatingIt() throws Exception {
        var r=selected(40);var s=r.state();var codec=new FrontierWorldStateCodec();s=codec.decode(codec.encode(s));
        var supply=GuardAmmunition.require(s,r.duty());assertEquals(32,supply.order().portion().quantity());
        var config=io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition.configuration(s.bootstrap());
        var action=GuardContinuation.progress(r.duty().id(),101);
        var prepared=config.scheduledPlanner().advice(s,action,new SimInstant(101)).orElseThrow().prepare();
        var nativeBody=ActorBodyAuthority.demand(s,r.duty().execution().actorId());
        assertTrue(prepared.revalidate(nativeBody,new SimInstant(107)).isEmpty(),"native custody cannot receive an old COLD transfer");
        var wait=config.scheduledPlanner().advice(nativeBody,action,new SimInstant(107)).orElseThrow().prepare();
        assertTrue(wait.hold(nativeBody,new SimInstant(107)).orElseThrow().proof().stillHeld().test(nativeBody));
        assertTrue(wait.revalidate(nativeBody,new SimInstant(107)).isEmpty());
        var other=s.bootstrap().settlements().getLast().residents().getLast().id();
        s=s.withActorBody(other,s.actorLocations().get(other).body().offset(1,0,0));
        List<ProposedEvent> events;
        try(var noSearch=PedestrianRoutePlanning.bind((geometry,from,to)->{throw new AssertionError("ammunition publication searched for a route");})) {
            var current=prepared.revalidate(s,new SimInstant(109)).orElseThrow();assertInstanceOf(ScheduledPreparation.Ready.class,current);
            events=current.prepare().get();
        }
        var loaded=new GuardAmmunitionEvent.Loaded(r.duty().id(),r.duty().revision(),Optional.empty(),List.of(),List.of());
        assertTrue(events.stream().anyMatch(event->loaded.equals(event.payload())));
        s=new ModelEventDriver().apply(s,events,109);
        assertEquals(32,Ammunition.available(s,r.duty().execution().actorId(),r.duty().home(),GuardAmmunition.ARROW));
        assertEquals(40,s.inventory().fungibleResources().totalQuantity(r.duty().home(),GuardAmmunition.ARROW));
        assertTrue(s.combat().ranged().supplies().isEmpty());assertEquals(GuardDuty.Phase.ON_DUTY,s.strategicPlans().guards().get(r.duty().id()).phase());
        assertTrue(prepared.revalidate(s,new SimInstant(110)).isEmpty(),"the prepared load cannot be delivered twice");
        var after=s;assertThrows(IllegalArgumentException.class,()->GuardAmmunition.apply(after,r.duty().id(),loaded,110));
        assertEquals(s,codec.decode(codec.encode(s)));
    }
    @Test void ammunitionWaitsForProjectionAndExactBindingThenCanBeAdmittedAfterRecovery(){
        var r=guard();var container=r.state().inventory().containers().get(r.duty().source().containerId());
        var s=AutomaticStationProductionTest.supply(r.state(),container,GuardAmmunition.ARROW,40,"loading-ammo");
        var selected=GuardAmmunition.select(s,r.duty()).orElseThrow();
        var expected=PhysicalReplicaRecord.expected(container.id(),ReferenceContainerCustody.semanticKind(s,container.id()),1,
                ReferenceContainerCustody.canonicalFingerprint(s,container.id()),ReferenceContainerCustody.provenance(container.id()));
        var scope=ReferenceContainerCustody.scopeId(container.id());
        var custody=s.replicaCustody().declare(expected).prepareProjection(new PhysicalCustodyLease(scope,container.id(),
                ReferenceContainerCustody.PROVIDER_ID,1,1,1,PhysicalCustodyLeaseStatus.PREPARING,null));
        s=s.withChanges(FrontierWorldStateUpdate.begin().replicaCustody(custody));
        assertFalse(ResourceStorageSelection.withdrawalSources(s,s.inventory().fungibleResources(),r.duty().home(),GuardAmmunition.ARROW,
                r.duty().source().station(),Set.of(ResourceStorageRole.WAREHOUSE,ResourceStorageRole.LOCAL_BUFFER)).isEmpty(),
                "read-only discovery includes loading stores but cannot grant physical stock authority");
        assertTrue(GuardAmmunition.select(s,r.duty()).isEmpty());
        var preparing=s;assertThrows(IllegalArgumentException.class,()->GuardAmmunition.apply(preparing,r.duty().id(),selected,100));
        s=ReferenceContainerCustodyFixtures.observedAndHeld(r.state().withInventory(s.inventory()),container.id());
        assertTrue(GuardAmmunition.select(s,r.duty()).isEmpty(),"acquired custody still awaits exact material bindings");
        var account=FungibleResourceCustodySupport.accountAtContainer(s,container.id()).orElseThrow();
        var ledger=s.inventory().fungibleResources();
        var occupied=new HashSet<Integer>();
        for(var item:s.inventory().items().values())if(item.custody() instanceof InventoryCustody.ContainerSlot address
                && address.containerId().equals(container.id()))occupied.add(address.slot());
        var stacks=new ArrayList<FungiblePhysicalObservation.Stack>();int slot=0;
        for(var entry:account.lotQuantities().entrySet()) {
            var kind=ledger.lots().get(entry.getKey()).itemKind();int remaining=entry.getValue();
            while(remaining>0){while(occupied.contains(slot))slot++;int count=Math.min(64,remaining);stacks.add(new FungiblePhysicalObservation.Stack(
                    new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(container.id(),slot++)),kind,count));remaining-=count;}
        }
        ledger=ledger.rebind(account.id(),1,FungiblePhysicalObservation.bind(ledger,account.id(),1,stacks));
        s=s.withInventory(s.inventory().withFungibleResources(ledger));
        var codec=new FrontierWorldStateCodec();s=codec.decode(codec.encode(s));
        var admitted=GuardAmmunition.select(s,r.duty()).orElseThrow();s=GuardAmmunition.apply(s,r.duty().id(),admitted,101);
        assertEquals(GuardDuty.Phase.RESUPPLYING,s.strategicPlans().guards().get(r.duty().id()).phase());
        assertEquals(32,GuardAmmunition.require(s,s.strategicPlans().guards().get(r.duty().id())).order().portion().quantity());
        assertEquals(40,s.inventory().fungibleResources().totalQuantity(r.duty().home(),GuardAmmunition.ARROW));
    }
    @Test void playerTakingStockInvalidatesTheVisitWithoutInventingArrows(){
        var r=selected(8);var s=r.state();var supply=GuardAmmunition.require(s,r.duty());var p=(ActorContainerItemOrder.Portion.Fungible)supply.order().portion();
        var config=io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition.configuration(s.bootstrap());
        var action=GuardContinuation.progress(r.duty().id(),101);
        var previous=config.scheduledPlanner().advice(s,action,new SimInstant(101)).orElseThrow().prepare();
        var ledger=s.inventory().fungibleResources().destroy(p.sourceAccountId(),p.lotQuantities(),Map.of());s=s.withInventory(s.inventory().withFungibleResources(ledger));
        assertFalse(GuardAmmunition.sourceAvailable(s,r.duty()));var before=s;
        assertTrue(previous.revalidate(s,new SimInstant(102)).isEmpty(),"withdrawn stock rejects the prepared load before mutation");
        assertThrows(IllegalArgumentException.class,()->GuardAmmunition.apply(before,r.duty().id(),new GuardAmmunitionEvent.Loaded(r.duty().id(),r.duty().revision(),Optional.empty(),List.of(),List.of()),101));
        var cancelled=config.scheduledPlanner().advice(s,action,new SimInstant(102)).orElseThrow().prepare()
                .revalidate(s,new SimInstant(103)).orElseThrow();assertInstanceOf(ScheduledPreparation.Ready.class,cancelled);
        s=new ModelEventDriver().apply(s,cancelled.prepare().get(),103);
        assertEquals(0,Ammunition.available(s,r.duty().execution().actorId(),r.duty().home(),GuardAmmunition.ARROW));assertTrue(s.combat().ranged().supplies().isEmpty());
    }
    @Test void selectedSupplyCannotChangeWeaponRoleOrEconomicOwner(){
        var r=selected(8);var supply=GuardAmmunition.require(r.state(),r.duty());
        assertThrows(IllegalArgumentException.class,()->new RangedSupply(supply.execution(),CombatMethod.MELEE,supply.economicOwner(),supply.order(),Optional.empty()));
        assertThrows(NullPointerException.class,()->new GuardDuty(r.duty().id(),r.duty().home(),r.duty().execution(),r.duty().weapon(),r.duty().source(),GuardDuty.Phase.ON_DUTY,1,null));
        assertThrows(IllegalArgumentException.class,()->CombatMethod.require(0));
        assertThrows(IllegalArgumentException.class,()->CombatPositioning.register(List.of()));
    }
    @Test void bowstringAndArrowAssemblyParticipateInTheSameMaterialDependencyGraph(){
        var r=guard();var s=r.state();var targets=SettlementReservePlanning.read(s,r.duty().home(),100);
        assertTrue(targets.get(GuardAmmunition.ARROW).quantity()>0,"unfilled quivers create a finite ammunition obligation");
        var flows=SettlementReservePlanning.retainedBasis(s,r.duty().home()).flows();
        var assembly=flows.stream().filter(f->f.product().equals(GuardAmmunition.ARROW)).findFirst().orElseThrow();
        assertEquals(Set.of("pale_mirror:iron_arrowhead","minecraft:stick","pale_mirror:cloth"),assembly.inputsPerOutput().keySet());
        var heads=flows.stream().filter(f->f.product().equals("pale_mirror:iron_arrowhead")).findFirst().orElseThrow();
        assertTrue(heads.inputsPerOutput().containsKey("minecraft:iron_ingot"));
        assertTrue(heads.inputsPerOutput().containsKey("minecraft:coal"),"attended forging includes real combustion");
        var catalog=s.bootstrap().ruleset().production();var arrow=catalog.require(new ProductionRecipe.Id("pale_mirror:cloth_arrows"));
        assertEquals(Map.of("pale_mirror:iron_arrowhead",4,"minecraft:stick",4,"pale_mirror:cloth",1),ProductionRecipeInputs.select(arrow,k->0L));
        assertEquals(4,arrow.product().quantity());assertFalse(arrow.requiresCombustion());
    }
    @Test void permanentPreparationChangesReloadAndAccuracyWithoutChangingCosts(){
        var rules=RangedRules.initial();
        var novice=new CombatProfile(new CombatAttributes(50,10,50,10,50),Map.of(CombatSkillId.CROSSBOW,10,CombatSkillId.EVASION,0,CombatSkillId.WEAPON_DEFENCE,0));
        var veteran=new CombatProfile(new CombatAttributes(50,90,50,90,50),Map.of(CombatSkillId.CROSSBOW,90,CombatSkillId.EVASION,0,CombatSkillId.WEAPON_DEFENCE,0));
        assertTrue(RangedMechanics.reloadTicks(veteran,rules)<RangedMechanics.reloadTicks(novice,rules));
        assertTrue(RangedMechanics.aimTicks(veteran,rules)<RangedMechanics.aimTicks(novice,rules));
        assertTrue(RangedMechanics.inaccuracy(veteran,rules)<RangedMechanics.inaccuracy(novice,rules));
    }
    private record Aimed(FrontierWorldState state,GuardDuty duty,RangedShot shot){}
    private static Aimed positioning() {
        var fixture=aimed();var state=fixture.state();var duty=fixture.duty();var actor=duty.execution().actorId();
        var origin=DeclaredRouteFixtures.openStreet(state,FrontierWorldStateSupport.settlement(state.bootstrap(),duty.home()));
        state=state.withActorBody(actor,origin.standingBody());
        var actuation=new ActorActuationId(ActorBodyAuthority.current(state,actor),duty.execution());
        state=SecurityTransitions.apply(state,duty.home(),new SecurityEvent.Seen(actuation,
                new SecurityState.Contact(duty.home(),fixture.shot().target(),origin.offset(2,0,0).support(),10002,2),origin.support()),10002);
        state=new SecurityResponsesAllocated(duty.home(),SecurityAllocation.prepare(SecurityAllocation.inputs(state,duty.home(),10002),10002),10002).apply(state,duty.home(),10002);
        var protectedTarget=ProtectionObligations.read(state,duty.home()).getFirst();
        duty=duty.withMission(new GuardMission(protectedTarget.kind(),protectedTarget.id(),protectedTarget.observationAnchor(),0,0,GuardMission.Stage.PATROL));
        state=state.withStrategicPlans(state.strategicPlans().withGuard(duty));
        return new Aimed(state,duty,fixture.shot());
    }
    @Test void rangedPositionResumesCpuSlicesAndPublicationRejectsLostArrowsOrANewServiceClaim() throws Exception {
        var fixture=positioning();var state=fixture.state();var duty=fixture.duty();
        var planner=io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition.configuration(state.bootstrap()).scheduledPlanner();
        var action=GuardContinuation.progress(duty.id(),10003);var work=planner.advice(state,action,new SimInstant(10003)).orElseThrow();
        assertEquals(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.COMBAT,duty.home()),work.executionOwner());
        assertEquals(ScheduledExecutionUrgency.COMBAT,work.executionUrgency());
        ScheduledAdvisory.Completion<FrontierWorldState> completed=null;
        try(var grant=PreparationSliceBudget.bind(()->false)) {
            assertTrue(work.advance().isEmpty(),"ring discovery must yield on a revoked CPU grant");
            for(int turn=0;turn<2000 && completed==null;turn++)completed=work.advance().orElse(null);
        }
        assertNotNull(completed,"retaining the same ring/bearing cursor must make progress");
        var other=state.actorLocations().keySet().stream().filter(id->!id.equals(duty.execution().actorId())).findFirst().orElseThrow();
        var changed=state.withActorBody(other,state.actorLocations().get(other).body().offset(1,0,0));
        List<ProposedEvent> events;
        try(var forbidden=PedestrianRoutePlanning.bind((g,a,b)->{throw new AssertionError("ranged publication searched again");})) {
            events=completed.revalidate(changed,new SimInstant(10004)).orElseThrow().prepare().get();
        }
        var selected=events.stream().map(ProposedEvent::payload).filter(GuardMissionSelected.class::isInstance).map(GuardMissionSelected.class::cast).findFirst().orElseThrow();
        var after=new ModelEventDriver().apply(changed,events,10004);
        assertEquals(changed.actorLocations(),after.actorLocations(),"station selection cannot invent physical arrival");
        assertEquals(changed.inventory(),after.inventory());
        assertEquals(Optional.of(fixture.shot().target()),selected.mission().response());
        var occupied=state.withActorBody(other,selected.mission().station().standingBody());
        assertTrue(completed.revalidate(occupied,new SimInstant(10004)).isEmpty(),"a new service claim must veto the exact firing station");
        var ledger=state.inventory().fungibleResources();var account=ledger.accounts().get(fixture.shot().ammunitionAccount());
        var empty=state.withInventory(state.inventory().withFungibleResources(ledger.consumeUnclaimedObserved(account.id(),fixture.shot().binding().authorityEpoch(),account.lotQuantities(),List.of())));
        assertTrue(completed.revalidate(empty,new SimInstant(10004)).isEmpty(),"empty ammunition returns control to resupply instead of publishing an old patrol choice");
        assertTrue(completed.revalidate(after,new SimInstant(10005)).isEmpty(),"accepted station generation cannot be applied twice");
    }
    @Test void admittedRangedDestinationSurvivesApproachButNotAnOccupiedOrInvalidDestination() {
        var fixture=positioning();var state=fixture.state();var duty=fixture.duty();long tick=10003;
        var original=CombatComposition.CAPABILITIES.current(state,duty.execution(),tick).orElseThrow();var rules=state.bootstrap().ruleset().ranged();
        var station=original.targetPosition().offset(rules.minimumRange()+1,0,0);
        var order=new CombatOrder(original.execution(),original.revision(),original.weapon(),original.party(),original.engagement(),
                original.targetPosition(),original.observedAt(),original.lifetime(),original.actorPosition(),original.navigation(),Optional.of(station),
                original.style(),original.profile(),original.use());
        assertTrue(RangedTactics.legalStation(order,station,rules));
        var sight=new RangedStance(new ActorActuationId(ActorBodyAuthority.current(state,duty.execution().actorId()),duty.execution()),
                order.target(),order.targetPosition(),true,true,false,false,false,false,-1,tick);
        assertFalse(RangedTactics.needsReplacement(state.combat().ranged(),order,Optional.of(sight),tick,rules,point->true),
                "being too close during approach must not discard the already admitted firing destination");
        assertTrue(RangedTactics.needsReplacement(state.combat().ranged(),order,Optional.of(sight),tick,rules,point->false),
                "a lost spatial claim still requires a new destination");
        assertTrue(RangedTactics.needsReplacement(state.combat().ranged(),order.atActorObservation(station),Optional.of(sight),tick,rules,point->true),
                "failed native range at the destination requires replanning");
        var moved=new CombatOrder(order.execution(),order.revision(),order.weapon(),order.party(),order.engagement(),station,
                tick,order.lifetime(),order.actorPosition(),order.navigation(),order.station(),order.style(),order.profile(),order.use());
        assertTrue(RangedTactics.needsReplacement(state.combat().ranged(),moved,Optional.empty(),tick,rules,point->true),
                "target movement that invalidates the selected station must not be ignored");
    }
    @Test void negativeRangedPositionKeepsLocalProofAndExpiresItsRelocationCondition() throws Exception {
        var fixture=positioning();var state=fixture.state();var duty=fixture.duty();long tick=10003;
        var order=CombatComposition.CAPABILITIES.current(state,duty.execution(),tick).orElseThrow();
        var ranged=state.combat().ranged();
        var followup=new RangedFollowup(duty.execution(),duty.weapon(),order.target(),order.actorPosition(),RangedTechnique.REPOSITIONING_SEQUENCE,tick);
        state=state.withChanges(FrontierWorldStateUpdate.begin().combat(state.combat().withRanged(new RangedState(ranged.supplies(),ranged.pending(),ranged.nextAttack(),ranged.stances(),Map.of(duty.id(),followup)))));
        var knowledge=KnownPedestrianRouteKnowledge.forPublicJourney(state,duty.home(),List.of()).forActor(state,duty.execution().actorId());
        PreparedCombatPosition completed;
        try(var routes=PedestrianRoutePlanning.bind((g,a,b)->new PedestrianRouteResult(PedestrianRouteResult.Status.NO_PATH,List.of(),1,1,"fixture:completed-ranged-no-path"))) {
            completed=PreparedCombatPosition.prepare(state,order,knowledge,List.of(order),tick);
        }
        assertTrue(completed.choice().station().isEmpty());
        var other=state.bootstrap().settlements().getLast().residents().getLast().id();
        var changed=state.withActorBody(other,state.actorLocations().get(other).body().offset(1,0,0));
        try(var forbidden=PedestrianRoutePlanning.bind((g,a,b)->{throw new AssertionError("negative ranged validation searched again");})) {
            var current=KnownPedestrianRouteKnowledge.forPublicJourney(changed,duty.home(),List.of()).forActor(changed,duty.execution().actorId());
            assertTrue(completed.acceptsNegative(changed,order,current,List.of(order),tick+1));
            assertFalse(completed.acceptsNegative(changed,order,current,List.of(order),tick+81),"expiry changes the admissible retreat rings without a world publication");
        }
    }
    @Test void rangedRouteReadinessResumesTheRetainedActionWithoutEnteringExactPreparation() throws Exception {
        var fixture=positioning();var state=new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(fixture.state()));
        var duty=fixture.duty();var action=GuardContinuation.progress(duty.id(),10003);
        var base=io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition.configuration(state.bootstrap());
        var actual=base.scheduledPlanner();
        var checked=new ScheduledActionPlanner<FrontierWorldState>() {
            public List<ProposedEvent> plan(FrontierWorldState s,ScheduledAction a){return actual.plan(s,a);}
            public Optional<ScheduledAdvisory<FrontierWorldState>> advice(FrontierWorldState s,ScheduledAction a,SimInstant t){return actual.advice(s,a,t);}
            public ScheduledCalculation begin(FrontierWorldState s,ScheduledAction a,SimInstant t){throw new AssertionError("ranged wait entered the global exact lane");}
            public ScheduledCalculation beginPreparation(ScheduledPreparation p){assertInstanceOf(ScheduledPreparation.Ready.class,p);return ScheduledActionPlanner.super.beginPreparation(p);}
        };
        var engine=FrontierEngines.createCanonicalStateAccess(new FrontierEngineConfiguration<>(base.worldId(),state,new SimInstant(10002),
                base.commandPlanner(),checked,base.reducer(),base.stateCodec(),base.projectionMapper(),base.limits(),List.of(action),
                base.transactionCommitter(),base.stateValidator(),base.executionMetrics(),base.kernelQuarantineReporter()));
        var waits=new PedestrianPlanningWakeIndex();
        try(var routes=new CooperativePedestrianPlanner();var binding=PedestrianRoutePlanning.bind(routes);var wake=PedestrianPlanningContinuations.bind(waits)) {
            var waiting=engine.advanceTo(new SimInstant(10004),new WorkBudget(1,1000));
            assertEquals(EngineStatus.Kind.ACTIVE,waiting.status().kind(),waiting.status().toString());
            assertEquals(state,engine.canonicalState().state(),"waiting cannot reserve a station or move a body");
            assertTrue(engine.retainsScheduledAction(action));assertFalse(engine.hasPendingCalculation());
            assertTrue((routes.pendingCount() + routes.deferredCount())>0);assertTrue(waits.waitingCount()>0);
            for(int slice=0;slice<4000 && (routes.pendingCount() + routes.deferredCount())>0;slice++)routes.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK,()->true);
            assertEquals(0,(routes.pendingCount() + routes.deferredCount()));
            waits.changed(routes.drainChanges(),PedestrianRoutePlanning::readFact);
            assertTrue(waits.ready(new SimInstant(10004),engine::retainsScheduledAction).contains(action));
            assertTrue(engine.signalScheduledReadiness(action));waits.resumed(action,action);
            var resumed=engine.advanceTo(new SimInstant(10004),new WorkBudget(1,1000));
            assertEquals(EngineStatus.Kind.ACTIVE,resumed.status().kind(),resumed.status().toString());
            var mission=engine.canonicalState().state().strategicPlans().guards().get(duty.id()).mission().orElseThrow();
            assertEquals(Optional.of(fixture.shot().target()),mission.response());
            assertEquals(state.actorLocations(),engine.canonicalState().state().actorLocations());
            assertFalse(engine.retainsScheduledAction(action),"publication must retire this exact due generation");
        }
    }
    @Test void aNewServiceClaimInterruptsTheRetainedFiringApproachBeforeItsPositionIsRenewed(){
        var r=guard();var s=r.state();var duty=r.duty();var actor=duty.execution().actorId();long tick=10002;
        var home=FrontierWorldStateSupport.settlement(s.bootstrap(),duty.home());
        var origin=DeclaredRouteFixtures.openStreet(s,home);s=s.withActorBody(actor,origin.standingBody());
        s=ActorBodyAuthority.demand(s,actor);var incarnation=ActorBodyAuthority.current(s,actor);s=ActorBodyAuthority.running(s,incarnation);
        var body=new ActorActuationId(incarnation,duty.execution());
        var target=new CombatTarget(CombatTarget.Kind.PLAYER,new UUID(42,23),"pale_mirror:frontier_graybox");
        s=SecurityTransitions.apply(s,duty.home(),new SecurityEvent.Incident(duty.home(),incarnation,target,origin.support(),Optional.empty(),1),tick-2);
        s=SecurityTransitions.apply(s,duty.home(),new SecurityEvent.Seen(body,
                new SecurityState.Contact(duty.home(),target,origin.offset(10,0,0).support(),tick-1,1),origin.support()),tick-1);
        s=new SecurityResponsesAllocated(duty.home(),SecurityAllocation.prepare(SecurityAllocation.inputs(s,duty.home(),tick-1),tick-1),tick-1).apply(s,duty.home(),tick-1);
        var initialOrder=CombatComposition.CAPABILITIES.current(s,duty.execution(),tick).orElseThrow();var before=s;
        var knowledge=KnownPedestrianRouteKnowledge.forPublicJourney(s,duty.home(),List.of()).forActor(s,actor);
        var station=io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianInteractionStations.within(knowledge.geometry(),origin,3,Set.of()).stream()
                .filter(point->!point.equals(origin) && CombatPositioning.permitsClaim(before,initialOrder,point,tick)).findFirst().orElseThrow();
        var protectedTarget=ProtectionObligations.read(s,duty.home()).getFirst();
        var post=new GuardMission(protectedTarget.kind(),protectedTarget.id(),protectedTarget.observationAnchor(),0,0,GuardMission.Stage.PATROL);
        duty=duty.withMission(post.responding(station,target));
        s=s.withChanges(FrontierWorldStateUpdate.begin().strategicPlans(s.strategicPlans().withGuard(duty)));
        var order=CombatComposition.CAPABILITIES.current(s,duty.execution(),tick).orElseThrow();
        s=s.withChanges(FrontierWorldStateUpdate.begin().combat(s.combat().positioned(order,Optional.of(station),MeleePosition.Reason.RESERVED,tick,s.bootstrap().ruleset().melee())));
        var movement=new io.farfrontier.palemirror.frontier.v3.model.navigation.ActorMovement(duty.missionOrder(),tick,
                new io.farfrontier.palemirror.frontier.v3.model.navigation.ActorMovementContext.GuardMissionLeg(duty.id(),duty.revision()),duty.execution());
        s=s.withChanges(FrontierWorldStateUpdate.begin().actorMovements(Map.of(actor,movement)));
        assertFalse(GuardResponse.redirect(s,duty,tick));
        var other=s.actorLocations().keySet().stream().filter(id->!id.equals(actor)).findFirst().orElseThrow();
        var blocked=s.withActorBody(other,station.standingBody());
        assertTrue(CombatPositioning.legal(blocked,order,station,tick));
        assertTrue(CombatPositioning.available(blocked,order,station,tick),"the competing claim belongs to the shared service owner, not combat");
        assertFalse(ServiceAccessCoordinator.transientDestinations(blocked,actor).test(station));
        assertTrue(CombatPositioning.needsReplacement(blocked,order,tick));assertTrue(GuardResponse.redirect(blocked,duty,tick));
        assertThrows(IllegalArgumentException.class,()->CombatPositioning.requireClaim(blocked,order,station,tick),"publication keeps its strict claim fence");
        var events=GuardWorkProcess.progress(blocked,GuardContinuation.progress(duty.id(),tick),tick);
        assertTrue(events.stream().anyMatch(event->event.payload() instanceof io.farfrontier.palemirror.frontier.v3.model.navigation.ActorMovementInterrupted));
        assertFalse(events.stream().anyMatch(event->event.payload() instanceof CombatEvent.PositionPlanned p && p.station().equals(Optional.of(station))));
        var after=new ModelEventDriver().apply(blocked,events,tick);
        assertFalse(after.actorMovements().containsKey(actor));assertEquals(blocked.actorLocations(),after.actorLocations(),"interruption cannot invent arrival at the rejected firing station");
    }
    private static Aimed aimed(){return aimed(10,true,false);}
    private static Aimed aimed(int distance,boolean withinRange,boolean openStreet){
        var r=guard();var s=r.state();var duty=r.duty();var actor=duty.execution().actorId();
        if(openStreet)s=s.withActorBody(actor,DeclaredRouteFixtures.openStreet(s,FrontierWorldStateSupport.settlement(s.bootstrap(),duty.home())).standingBody());
        s=ActorBodyAuthority.demand(s,actor);var body=ActorBodyAuthority.current(s,actor);s=ActorBodyAuthority.running(s,body);
        var actuation=new ActorActuationId(body,duty.execution());
        var target=new CombatTarget(CombatTarget.Kind.PLAYER,new UUID(42,19),"pale_mirror:frontier_graybox");
        var origin=s.actorLocations().get(actor).supportingSurface();var point=origin.offset(distance,0,0);
        s=SecurityTransitions.apply(s,duty.home(),new SecurityEvent.Incident(duty.home(),body,target,origin.support(),Optional.empty(),1),10000);
        s=SecurityTransitions.apply(s,duty.home(),new SecurityEvent.Seen(actuation,new SecurityState.Contact(duty.home(),target,point.support(),10001,1),origin.support()),10001);
        s=new SecurityResponsesAllocated(duty.home(),SecurityAllocation.prepare(SecurityAllocation.inputs(s,duty.home(),10001),10001),10001).apply(s,duty.home(),10001);
        var lot=new SubjectId("lot:ranged-pocket");var account=new SubjectId("custody:ranged-pocket");var pocket=new ActorItemSlot.Pocket(3);
        var ledger=s.inventory().fungibleResources().issue(new ResourceLot(lot,duty.home(),GuardAmmunition.ARROW,2,"fixture:arrows",List.of()),
                new CustodyAccount(account,new ResourceCustody.Actor(actor),Map.of(lot,2),Map.of(),Optional.of(pocket)));
        var stack=new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.ActorPocket(actor,ActorBodyId.entityId(s.bootstrap().worldId(),actor),3),GuardAmmunition.ARROW,2);
        ledger=ledger.rebind(account,body.physicalEpoch(),FungiblePhysicalObservation.bind(ledger,account,body.physicalEpoch(),List.of(stack)));
        s=s.withInventory(s.inventory().withFungibleResources(ledger));
        var order=CombatComposition.CAPABILITIES.current(s,duty.execution(),10001).orElseThrow();
        s=RangedTransitions.apply(s,duty.id(),new RangedEvent.Observed(new RangedStance(actuation,target,order.targetPosition(),true,true,withinRange,false,false,false,-1,10001)),10001,CombatComposition.CAPABILITIES);
        var binding=Ammunition.spendable(s,actor,duty.home(),GuardAmmunition.ARROW).orElseThrow();
        var shot=new RangedShot(actuation,CombatMethod.CROSSBOW,duty.revision(),duty.weapon(),s.inventory().items().get(duty.weapon()).condition(),target,7,account,lot,GuardAmmunition.ARROW,binding,10002,10001,
                order.profile(),RangedTactics.choose(s.combat().ranged(),order,s.combat().ranged().stances().get(duty.id()),10001,s.bootstrap().ruleset().ranged()),origin);
        return new Aimed(s,duty,shot);
    }
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(ints={5,22})
    void roundedLegalDistanceCannotHoldOrPrepareAStationOutsideActualRange(int distance){
        var ready=aimed(distance,true,true);var blocked=aimed(distance,false,true);long tick=10001;
        var readyOrder=CombatComposition.CAPABILITIES.current(ready.state(),ready.duty().execution(),tick).orElseThrow();
        var order=CombatComposition.CAPABILITIES.current(blocked.state(),blocked.duty().execution(),tick).orElseThrow();
        assertTrue(CombatPositioning.legal(blocked.state(),order,order.actorPosition(),tick),"rounded anchors are inside the inclusive firing range");
        assertTrue(CombatPositioning.holding(ready.state(),readyOrder,tick));
        assertFalse(CombatPositioning.holding(blocked.state(),order,tick),"native range must not leave a guard holding an unusable firing position");
        var codec=new FrontierWorldStateCodec();var recovered=codec.decode(codec.encode(blocked.state()));
        assertFalse(recovered.combat().ranged().stances().get(blocked.duty().id()).withinRange());
        assertFalse(CombatPositioning.holding(recovered,order,tick));
        assertThrows(IllegalArgumentException.class,()->RangedTransitions.apply(recovered,blocked.duty().id(),new RangedEvent.Prepared(blocked.shot()),tick,CombatComposition.CAPABILITIES));
        assertDoesNotThrow(()->RangedTransitions.apply(ready.state(),ready.duty().id(),new RangedEvent.Prepared(ready.shot()),tick,CombatComposition.CAPABILITIES));
    }
    @Test void rangedEmissionDebitsOneArrowAndWeaponWearOnceAcrossRecovery(){
        var r=aimed();var s=RangedTransitions.apply(r.state(),r.duty().id(),new RangedEvent.Prepared(r.shot()),10001,CombatComposition.CAPABILITIES);
        assertTrue(GuardAuthority.pendingEffect(s,r.duty()));var pending=s;
        assertThrows(IllegalArgumentException.class,()->ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.GUARD).validateAmbientRelease(pending,r.duty().execution()));
        var codec=new FrontierWorldStateCodec();s=codec.decode(codec.encode(s));assertEquals(r.shot(),s.combat().ranged().pending().get(r.duty().id()));
        var remaining=List.of(new FungiblePhysicalObservation.Stack(r.shot().binding().address(),GuardAmmunition.ARROW,1));
        var receipt=new RangedEvent.Completed(r.duty().id(),r.shot().attemptOrdinal(),true,remaining);
        s=RangedTransitions.apply(s,r.duty().id(),receipt,10040,CombatComposition.CAPABILITIES);
        assertEquals(1,Ammunition.available(s,r.duty().execution().actorId(),r.duty().home(),GuardAmmunition.ARROW));
        assertEquals(1,s.inventory().items().get(r.duty().weapon()).condition().damage());assertFalse(GuardAuthority.pendingEffect(s,r.duty()));
        assertEquals(r.shot().technique(),s.combat().ranged().followups().get(r.duty().id()).technique());
        var after=s;assertThrows(IllegalArgumentException.class,()->RangedTransitions.apply(after,r.duty().id(),receipt,10041,CombatComposition.CAPABILITIES));
        assertEquals(s,codec.decode(codec.encode(s)));
    }
    @Test void pendingRangedEffectWaitIsLocalRestartableAndSurvivesDeathUntilCancellation() {
        var fixture=aimed();var duty=fixture.duty();var actor=duty.execution().actorId();
        var state=RangedTransitions.apply(fixture.state(),duty.id(),new RangedEvent.Prepared(fixture.shot()),10001,CombatComposition.CAPABILITIES);
        var action=GuardContinuation.progress(duty.id(),10002);
        var planner=io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition.configuration(state.bootstrap()).scheduledPlanner();
        var advice=planner.advice(state,action,new SimInstant(10002)).orElseThrow();
        assertEquals(ScheduledExecutionUrgency.COMBAT,advice.executionUrgency());
        var completed=advice.prepare();var proof=completed.hold(state,new SimInstant(10002)).orElseThrow().proof();
        assertTrue(proof.wakeKeys().contains(duty.id()));assertTrue(proof.wakeKeys().contains(actor));
        assertTrue(completed.revalidate(state,new SimInstant(10003)).isEmpty());
        var other=state.bootstrap().settlements().getLast().residents().getLast().id();
        var moved=state.withActorBody(other,state.actorLocations().get(other).body().offset(1,0,0));
        assertTrue(proof.stillHeld().test(moved),"foreign motion cannot restart an unchanged pending shot");
        state=new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(moved));
        var restarted=planner.advice(state,action,new SimInstant(10003)).orElseThrow().prepare();
        var body=state.actorLocations().get(actor);
        state=ActorBodyAuthority.died(state,new ActorBodyDied(ActorBodyAuthority.current(state,actor),body.body(),body.condition().health(),Optional.empty(),Optional.of(duty.execution()),"environment"),
                FrontierActorDeathConsequences.INSTANCE,10004);
        assertTrue(restarted.hold(state,new SimInstant(10004)).orElseThrow().proof().stillHeld().test(state),"death does not abandon a possibly-applied effect");
        assertFalse(GuardWorkProcess.progress(state,action,10004).stream().anyMatch(e->e.payload() instanceof GuardDutyEvent.Changed c && c.change()==GuardDutyEvent.Change.ENDED));
        var cancelled=RangedTransitions.apply(state,duty.id(),new RangedEvent.Completed(duty.id(),fixture.shot().attemptOrdinal(),false,List.of()),10005,CombatComposition.CAPABILITIES);
        assertTrue(restarted.hold(cancelled,new SimInstant(10005)).isEmpty());
        assertEquals(state.inventory(),cancelled.inventory(),"unused cancellation spends no ammunition or weapon wear");
        var retirement=planner.advice(cancelled,action,new SimInstant(10005)).orElseThrow().prepare();
        var retired=new ModelEventDriver().apply(cancelled,retirement.revalidate(cancelled,new SimInstant(10006)).orElseThrow().prepare().get(),10006);
        assertFalse(retired.strategicPlans().guards().containsKey(duty.id()),"receipt completion must release the dead guard through its conditional owner");
        assertEquals(cancelled.inventory(),retired.inventory());
        assertEquals(retired,new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(retired)));
    }
    @Test void pendingShotParksItsCanonicalActionAndNativeReceiptReleasesItWithoutExactPreparation() {
        var fixture=aimed();var duty=fixture.duty();
        var state=RangedTransitions.apply(fixture.state(),duty.id(),new RangedEvent.Prepared(fixture.shot()),10001,CombatComposition.CAPABILITIES);
        var base=io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition.configuration(state.bootstrap());var actual=base.scheduledPlanner();
        var checked=new ScheduledActionPlanner<FrontierWorldState>() {
            public List<ProposedEvent> plan(FrontierWorldState s,ScheduledAction a){return actual.plan(s,a);}
            public Optional<ScheduledAdvisory<FrontierWorldState>> advice(FrontierWorldState s,ScheduledAction a,SimInstant t){return actual.advice(s,a,t);}
            public ScheduledCalculation begin(FrontierWorldState s,ScheduledAction a,SimInstant t){
                if(a.kind().equals(GuardContinuation.PROGRESS))throw new AssertionError("pending shot entered exact preparation");
                return actual.begin(s,a,t);
            }
            public Set<SubjectId> wakeKeys(FrontierWorldState previous,FrontierWorldState next,FrontierEvent event){return actual.wakeKeys(previous,next,event);}
        };
        var action=GuardContinuation.progress(duty.id(),10002);
        var engine=FrontierEngines.createCanonicalStateAccess(new FrontierEngineConfiguration<>(base.worldId(),state,new SimInstant(10001),base.commandPlanner(),checked,
                base.reducer(),base.stateCodec(),base.projectionMapper(),base.limits(),List.of(action),base.transactionCommitter(),base.stateValidator(),base.executionMetrics(),base.kernelQuarantineReporter()));
        var result=engine.advanceTo(new SimInstant(10003),new WorkBudget(1,1000));
        assertEquals(EngineStatus.Kind.ACTIVE,result.status().kind(),result.status().toString());
        assertTrue(engine.retainsScheduledAction(action));assertFalse(engine.hasPendingCalculation());assertEquals(state,engine.canonicalState().state());
        var id=new CommandId("test:ranged-unused-receipt");
        assertInstanceOf(CommandResult.Accepted.class,engine.submit(new FrontierCommand(FrontierCommand.SCHEMA_VERSION,id,base.worldId(),engine.canonicalState().revision(),
                engine.canonicalState().instant(),io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition.PHYSICAL_EXECUTOR,CauseChain.root(id),
                new RangedEvent.Completed(duty.id(),fixture.shot().attemptOrdinal(),false,List.of()))));
        assertFalse(engine.canonicalState().state().combat().ranged().unsettled(duty.id()));
        for(int turn=0;turn<20 && engine.retainsScheduledAction(action);turn++)result=engine.advanceTo(new SimInstant(10005),new WorkBudget(2,1000));
        assertEquals(EngineStatus.Kind.ACTIVE,result.status().kind(),result.status().toString());
        assertFalse(engine.retainsScheduledAction(action));assertEquals(state.inventory(),engine.canonicalState().state().inventory());
    }
    @Test void ownAmmunitionLoadSurvivesForeignConsumptionOfTheSameLotButRejectsLocalWithdrawal() throws Exception {
        var fixture=guard();var duty=fixture.duty();var state=AutomaticStationProductionTest.supply(fixture.state(),
                fixture.state().inventory().containers().get(duty.source().containerId()),GuardAmmunition.ARROW,48,"owner-source");
        var resources=state.inventory().fungibleResources();var source=FungibleResourceCustodySupport.accountAtContainer(state,duty.source().containerId()).orElseThrow();
        var admittedResources=resources;
        var lot=source.lotQuantities().keySet().stream().filter(id->admittedResources.lots().get(id).itemKind().equals(GuardAmmunition.ARROW)).findFirst().orElseThrow();
        var foreignHome=state.bootstrap().settlements().getLast().id();assertNotEquals(duty.home(),foreignHome);
        var foreign=FungibleResourceCustodySupport.accountAtContainer(state,FrontierWorldState.depotId(foreignHome));
        SubjectId foreignAccount;
        if(foreign.isPresent()) {
            foreignAccount=foreign.orElseThrow().id();resources=resources.transfer(source.id(),foreignAccount,Map.of(lot,8),Map.of());
        } else {
            var holder=new ResourceCustody.Container(FrontierWorldState.depotId(foreignHome));foreignAccount=ContainerResourceAccounts.id(holder);
            resources=resources.transferToNewAccount(source.id(),new CustodyAccount(foreignAccount,holder,Map.of(lot,8),Map.of()));
        }
        state=state.withInventory(state.inventory().withFungibleResources(resources));
        var planner=io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition.configuration(state.bootstrap()).scheduledPlanner();
        var action=GuardContinuation.progress(duty.id(),101);var work=planner.advice(state,action,new SimInstant(101)).orElseThrow();
        ScheduledAdvisory.Completion<FrontierWorldState> completed=null;
        try(var grant=PreparationSliceBudget.bind(()->false)) {
            assertTrue(work.advance().isEmpty(),"store and route discovery must yield before exhausting all candidates");
            for(int turn=0;turn<2000 && completed==null;turn++)completed=work.advance().orElse(null);
        }
        assertNotNull(completed);
        resources=state.inventory().fungibleResources().destroy(foreignAccount,Map.of(lot,8),Map.of());
        var changed=state.withInventory(state.inventory().withFungibleResources(resources));
        List<ProposedEvent> events;
        try(var forbidden=PedestrianRoutePlanning.bind((g,a,b)->{throw new AssertionError("ammunition publication rediscovered a route");})) {
            events=completed.revalidate(changed,new SimInstant(109)).orElseThrow().prepare().get();
        }
        var selected=events.stream().map(ProposedEvent::payload).filter(GuardAmmunitionEvent.Selected.class::isInstance).map(GuardAmmunitionEvent.Selected.class::cast).findFirst().orElseThrow();
        assertEquals(32,selected.supply().order().portion().quantity());
        var after=new ModelEventDriver().apply(changed,events,109);assertEquals(changed.inventory(),after.inventory());assertEquals(changed.actorLocations(),after.actorLocations());
        assertEquals(GuardDuty.Phase.RESUPPLYING,after.strategicPlans().guards().get(duty.id()).phase());
        var withdrawn=changed.withInventory(changed.inventory().withFungibleResources(resources.destroy(source.id(),Map.of(lot,40),Map.of())));
        assertTrue(completed.revalidate(withdrawn,new SimInstant(109)).isEmpty());
        assertThrows(IllegalArgumentException.class,()->GuardAmmunition.apply(withdrawn,duty.id(),selected,109));
    }
    @Test void anEmptySourceChoiceStillPatrolsButNewStockRetiresThatChoice() throws Exception {
        var fixture=guard();var state=fixture.state();var duty=fixture.duty();var action=GuardContinuation.progress(duty.id(),101);
        var planner=io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition.configuration(state.bootstrap()).scheduledPlanner();
        var completed=planner.advice(state,action,new SimInstant(101)).orElseThrow().prepare();
        List<ProposedEvent> events;
        try(var forbidden=PedestrianRoutePlanning.bind((g,a,b)->{throw new AssertionError("empty-stock publication searched again");})) {
            events=completed.revalidate(state,new SimInstant(109)).orElseThrow().prepare().get();
        }
        assertTrue(events.stream().anyMatch(event->event.payload() instanceof GuardMissionSelected),"no arrows must not immobilize an otherwise ready patrol");
        var patrolling=new ModelEventDriver().apply(state,events,109);
        assertEquals(state.inventory(),patrolling.inventory());assertEquals(state.actorLocations(),patrolling.actorLocations());
        var supplied=AutomaticStationProductionTest.supply(state,state.inventory().containers().get(duty.source().containerId()),GuardAmmunition.ARROW,40,"new-arrows");
        assertTrue(completed.revalidate(supplied,new SimInstant(109)).isEmpty(),"new usable stock must replace the old negative source choice");
        var ready=planner.advice(supplied,action,new SimInstant(109)).orElseThrow().prepare().revalidate(supplied,new SimInstant(109)).orElseThrow().prepare().get();
        var after=new ModelEventDriver().apply(supplied,ready,109);
        assertEquals(GuardDuty.Phase.RESUPPLYING,after.strategicPlans().guards().get(duty.id()).phase());
        assertEquals(supplied.inventory(),after.inventory());
    }
    @Test void ammunitionRouteReadinessResumesTheRetainedActionWithoutExactPreparation() throws Exception {
        var fixture=guard();var duty=fixture.duty();
        var stocked=AutomaticStationProductionTest.supply(fixture.state(),fixture.state().inventory().containers().get(duty.source().containerId()),GuardAmmunition.ARROW,40,"route-arrows");
        var ground=DeclaredRouteFixtures.openStreet(stocked,FrontierWorldStateSupport.settlement(stocked.bootstrap(),duty.home()));
        var knowledge=ResourceStorageNavigation.forDeparture(stocked,ground,duty.source()).forActor(stocked,duty.execution().actorId());
        var origin=java.util.stream.IntStream.range(24,64).mapToObj(dx->KnownPedestrianGround.forFrontier(stocked).at(ground.x()+dx,ground.z()))
                .filter(knowledge::clearStation).findFirst().orElseThrow();
        var state=stocked.withActorBody(duty.execution().actorId(),origin.standingBody());var action=GuardContinuation.progress(duty.id(),101);
        var base=io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition.configuration(state.bootstrap());var actual=base.scheduledPlanner();
        var checked=new ScheduledActionPlanner<FrontierWorldState>() {
            public List<ProposedEvent> plan(FrontierWorldState s,ScheduledAction a){return actual.plan(s,a);}
            public Optional<ScheduledAdvisory<FrontierWorldState>> advice(FrontierWorldState s,ScheduledAction a,SimInstant t){return actual.advice(s,a,t);}
            public ScheduledCalculation begin(FrontierWorldState s,ScheduledAction a,SimInstant t){throw new AssertionError("ammunition selection entered exact preparation");}
        };
        var engine=FrontierEngines.createCanonicalStateAccess(new FrontierEngineConfiguration<>(base.worldId(),state,new SimInstant(100),base.commandPlanner(),checked,
                base.reducer(),base.stateCodec(),base.projectionMapper(),base.limits(),List.of(action),base.transactionCommitter(),base.stateValidator(),base.executionMetrics(),base.kernelQuarantineReporter()));
        var waits=new PedestrianPlanningWakeIndex();
        try(var routes=new CooperativePedestrianPlanner();var binding=PedestrianRoutePlanning.bind(routes);var wake=PedestrianPlanningContinuations.bind(waits)) {
            var pending=engine.advanceTo(new SimInstant(101),new WorkBudget(1,1000));
            assertEquals(EngineStatus.Kind.ACTIVE,pending.status().kind(),pending.status().toString());
            assertTrue((routes.pendingCount() + routes.deferredCount())>0);assertTrue(waits.waitingCount()>0);assertFalse(engine.hasPendingCalculation());
            assertTrue(engine.retainsScheduledAction(action));assertEquals(state,engine.canonicalState().state(),"a route wait cannot become an empty-stock patrol or reserve resources");
            for(int turn=0;turn<16 && engine.retainsScheduledAction(action);turn++) {
                for(int slice=0;slice<4000 && (routes.pendingCount() + routes.deferredCount())>0;slice++)routes.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK,()->true);
                assertEquals(0,(routes.pendingCount() + routes.deferredCount()));waits.changed(routes.drainChanges(),PedestrianRoutePlanning::readFact);
                assertTrue(waits.ready(new SimInstant(101),engine::retainsScheduledAction).contains(action));
                assertTrue(engine.signalScheduledReadiness(action));waits.resumed(action,action);
                var resumed=engine.advanceTo(new SimInstant(101),new WorkBudget(1,1000));
                assertEquals(EngineStatus.Kind.ACTIVE,resumed.status().kind(),resumed.status().toString());
            }
            assertFalse(engine.retainsScheduledAction(action));
            assertEquals(GuardDuty.Phase.RESUPPLYING,engine.canonicalState().state().strategicPlans().guards().get(duty.id()).phase());
            assertEquals(state.inventory(),engine.canonicalState().state().inventory());assertEquals(state.actorLocations(),engine.canonicalState().state().actorLocations());
        }
    }
    @Test void crossbowKickUsesCommonContactReceiptCooldownAndRecoveryWithoutSpendingArrows(){
        var r=aimed();var s=r.state();var duty=r.duty();var tick=10001L;
        var order=CombatComposition.CAPABILITIES.current(s,duty.execution(),tick).orElseThrow();
        assertTrue(CombatContactDefence.permits(order,MeleeAttack.KICK),"selected generated guard is trained for contact defence");
        var observer=r.shot().attacker();
        s=s.withActorBody(duty.execution().actorId(),order.targetPosition().offset(-1,0,0).standingBody());
        var profile=new WeaponProfile("minecraft:crossbow",1,5,3,1,CombatSkillId.CROSSBOW);
        s=CombatTransitions.apply(s,duty.id(),new CombatEvent.WeaponObserved(observer,duty.weapon(),profile),tick,CombatComposition.CAPABILITIES);
        s=CombatTransitions.apply(s,duty.id(),new CombatEvent.StanceObserved(new MeleeStance(observer,order.target(),true,true,tick,Optional.empty(),CombatThreatObservation.none())),tick,CombatComposition.CAPABILITIES);
        order=CombatComposition.CAPABILITIES.current(s,duty.execution(),tick).orElseThrow();assertTrue(CombatContactDefence.ready(s,order,observer,tick));
        var strike=new MeleeStrike(duty.id(),duty.revision(),observer,order.target(),duty.weapon(),r.shot().before(),profile,MeleeAttack.KICK,7,tick+1,tick,order.profile(),List.of());
        s=CombatTransitions.apply(s,duty.id(),new CombatEvent.Prepared(strike),tick,CombatComposition.CAPABILITIES);
        assertTrue(GuardAuthority.pendingEffect(s,duty));assertTrue(s.combat().engagements().isEmpty(),"self-defence does not enlist a bow in a sword formation");
        var codec=new FrontierWorldStateCodec();s=codec.decode(codec.encode(s));assertEquals(strike,s.combat().pending().get(duty.id()));
        var outcome=new CombatEvent.Completed(duty.id(),strike.attemptOrdinal(),MeleeOutcome.HIT,strike.before());
        s=CombatTransitions.apply(s,duty.id(),outcome,10040,CombatComposition.CAPABILITIES);
        assertEquals(2,Ammunition.available(s,duty.execution().actorId(),duty.home(),GuardAmmunition.ARROW));assertEquals(0,s.inventory().items().get(duty.weapon()).condition().damage());
        assertTrue(s.combat().recovering(duty.id(),10040));assertFalse(CombatContactDefence.ready(s,order,observer,10040));
        var completed=s;assertThrows(RuntimeException.class,()->CombatTransitions.apply(completed,duty.id(),outcome,10041,CombatComposition.CAPABILITIES));
        assertEquals(s,codec.decode(codec.encode(s)));
    }
    @Test void aRetainedArrowPreparationCannotAlsoAdmitTheContactKick(){
        var r=aimed();var s=RangedTransitions.apply(r.state(),r.duty().id(),new RangedEvent.Prepared(r.shot()),10001,CombatComposition.CAPABILITIES);
        var order=CombatComposition.CAPABILITIES.current(s,r.duty().execution(),10001).orElseThrow();
        assertFalse(CombatContactDefence.ready(s,order,r.shot().attacker(),10001));
        var profile=new WeaponProfile("minecraft:crossbow",1,5,3,1,CombatSkillId.CROSSBOW);
        var kick=new MeleeStrike(order.owner(),order.revision(),r.shot().attacker(),order.target(),order.weapon(),r.shot().before(),profile,MeleeAttack.KICK,7,10002,10001,order.profile(),List.of());
        var pending=s;assertThrows(IllegalArgumentException.class,()->CombatTransitions.apply(pending,order.owner(),new CombatEvent.Prepared(kick),10001,CombatComposition.CAPABILITIES));
        assertEquals(r.shot(),s.combat().ranged().pending().get(order.owner()));assertTrue(s.combat().pending().isEmpty());
    }
    @Test void cancelledShotCannotConsumeOrDamageAndForeignReceiptsFailBeforeMutation(){
        var r=aimed();var s=RangedTransitions.apply(r.state(),r.duty().id(),new RangedEvent.Prepared(r.shot()),10001,CombatComposition.CAPABILITIES);var before=s;
        assertThrows(IllegalArgumentException.class,()->RangedTransitions.apply(before,r.duty().id(),new RangedEvent.Completed(r.duty().id(),r.shot().attemptOrdinal()+1,true,List.of()),10040,CombatComposition.CAPABILITIES));
        assertThrows(IllegalArgumentException.class,()->RangedTransitions.apply(before,r.duty().id(),new RangedEvent.Completed(r.duty().id(),r.shot().attemptOrdinal(),true,List.of()),10040,CombatComposition.CAPABILITIES));
        s=RangedTransitions.apply(s,r.duty().id(),new RangedEvent.Completed(r.duty().id(),r.shot().attemptOrdinal(),false,List.of()),10040,CombatComposition.CAPABILITIES);
        assertEquals(2,Ammunition.available(s,r.duty().execution().actorId(),r.duty().home(),GuardAmmunition.ARROW));assertEquals(0,s.inventory().items().get(r.duty().weapon()).condition().damage());
                assertTrue(s.combat().ranged().followups().isEmpty());
    }

}
