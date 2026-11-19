package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.clinical.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import io.farfrontier.palemirror.frontier.v3.process.*;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Complete causal path with actual material consumption, station work, travel and custody. */
class GuardDutyTest {
    @Test void responseBeforeFirstMissionHasNoArrivalAndRetainedMissionDoesNotAuthorizeResupplyArrival() {
        var actor=new SubjectId("resident:arrival");var home=new SubjectId("settlement:arrival");var id=new SubjectId("guard:arrival");
        var station=SurfaceAnchor.at(0,63,0);
        var source=new ShipmentEndpoint.Depot(home,new SubjectId("facility:arrival"),new SubjectId("container:arrival"),station);
        var duty=new GuardDuty(id,home,new ActorExecutionId(actor,ActorActivityKind.GUARD,id,1),new SubjectId("weapon:arrival"),
                source,GuardDuty.Phase.ON_DUTY,1,io.farfrontier.palemirror.frontier.v3.model.combat.CombatMethod.CROSSBOW);
        assertFalse(duty.missionArrivedAt(station));
        var planned=duty.withMission(new io.farfrontier.palemirror.frontier.v3.model.security.GuardMission(
                io.farfrontier.palemirror.frontier.v3.model.security.ProtectedTarget.Kind.SETTLEMENT,home,station,0,0,
                io.farfrontier.palemirror.frontier.v3.model.security.GuardMission.Stage.PATROL));
        assertTrue(planned.missionArrivedAt(station));assertFalse(planned.missionArrivedAt(station.offset(1,0,0)));
        assertFalse(planned.resupplying(source).missionArrivedAt(station));
    }
    @Test void assignedSecurityResponseCannotYieldToCareBeforeThePatrolMissionRedirects() {
        var state=armed();var duty=state.strategicPlans().guards().values().iterator().next();
        var actor=duty.execution().actorId();
        assertTrue(duty.mission().flatMap(io.farfrontier.palemirror.frontier.v3.model.security.GuardMission::response).isEmpty());
        assertTrue(ActorExecutionComposition.LIFECYCLE.mayBegin(state,actor));
        var target=new io.farfrontier.palemirror.frontier.v3.model.combat.CombatTarget(
                io.farfrontier.palemirror.frontier.v3.model.combat.CombatTarget.Kind.PLAYER,new UUID(9,17),"pale_mirror:frontier_graybox");
        var contact=new io.farfrontier.palemirror.frontier.v3.model.security.SecurityState.Contact(duty.home(),target,
                state.actorLocations().get(actor).supportingSurface().support(),21001,1);
        var key=new io.farfrontier.palemirror.frontier.v3.model.security.SecurityState.ContactKey(duty.home(),target);
        var response=new io.farfrontier.palemirror.frontier.v3.model.security.SecurityState.Response(duty.id(),key,21001,
                new io.farfrontier.palemirror.frontier.v3.model.combat.CombatEnvelope(target,
                    io.farfrontier.palemirror.frontier.v3.model.combat.CombatEnvelope.Kind.SELF_DEFENCE,
                    new SurfaceAnchor(contact.position()),16));
        var security=state.security().offence(duty.home(),target.entity(),21001);
        state=state.withChanges(FrontierWorldStateUpdate.begin().security(new io.farfrontier.palemirror.frontier.v3.model.security.SecurityState(
                security.hostility(),Map.of(key,contact),Map.of(duty.id(),response),1,security.awareness())));
        assertFalse(ActorExecutionComposition.LIFECYCLE.mayBegin(state,actor),"assigned defence owns the handoff boundary before the mission projection catches up");
        assertFalse(ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.GUARD).checkpoint(state,duty.execution()).ready(),
                "stationary defence must also veto optional native service parking");
        var successor=state.actorExecutions().next(actor,ActorActivityKind.CLINICAL_CARE,new SubjectId("clinical:guard-gap"));
        var fighting=state;assertThrows(IllegalArgumentException.class,()->ActorExecutionComposition.LIFECYCLE.prepareBegin(fighting,successor,21001));
        state=new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(state));
        assertFalse(ActorExecutionComposition.LIFECYCLE.mayBegin(state,actor));
        state=state.withChanges(FrontierWorldStateUpdate.begin().security(state.security().retired(duty.id())));
        assertTrue(ActorExecutionComposition.LIFECYCLE.mayBegin(state,actor),"actual security withdrawal restores ordinary care admission");
    }
    @Test void aSuspendedArmedPatientStillReceivesSafetyWithoutChangingCareOrEquipment() {
        var state=armed(FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:guard-care-unload"),41,
                FrontierRulesets.installed("frontier-v3-clinical-care-r35"))));
        var duty=state.strategicPlans().guards().values().iterator().next();var actor=duty.execution().actorId();
        var location=state.actorLocations().get(actor);
        state=state.withChanges(FrontierWorldStateUpdate.begin().actorLocations(ImmutableLookupMap.withEntry(state.actorLocations(),actor,
                location.withObserved(location.body(),location.condition().withHealth(FixedScalar.whole(12))))));
        state=io.farfrontier.palemirror.frontier.v3.model.clinical.ClinicalTransitions.apply(state,actor,
                new io.farfrontier.palemirror.frontier.v3.model.clinical.ClinicalEvent.Vitality(actor,Optional.empty(),21001),21001);
        var taskId=new SubjectId("clinical:guard-body-departure");
        var execution=state.actorExecutions().next(actor,ActorActivityKind.CLINICAL_CARE,taskId);
        var task=new io.farfrontier.palemirror.frontier.v3.model.clinical.ClinicalTask(taskId,duty.home(),actor,execution,
                io.farfrontier.palemirror.frontier.v3.model.clinical.ClinicalTask.Role.PATIENT,
                io.farfrontier.palemirror.frontier.v3.model.clinical.ClinicalTask.Phase.SELECT,1,location.supportingSurface(),Optional.empty(),Optional.empty(),21001);
        state=io.farfrontier.palemirror.frontier.v3.model.clinical.ClinicalTransitions.apply(state,taskId,
                new io.farfrontier.palemirror.frontier.v3.model.clinical.ClinicalEvent.Started(task),21001);
        assertFalse(io.farfrontier.palemirror.frontier.v3.model.security.SecurityDispatch.eligible(state,duty));
        assertEquals(GuardDuty.Phase.ON_DUTY,state.strategicPlans().guards().get(duty.id()).phase());
        assertTrue(GuardEquipment.held(state,duty));
        var before=state;
        var enemy=new io.farfrontier.palemirror.frontier.v3.model.combat.CombatTarget(
                io.farfrontier.palemirror.frontier.v3.model.combat.CombatTarget.Kind.PLAYER,new java.util.UUID(19,44),"pale_mirror:frontier_graybox");
        state=ActorBodyAuthority.demand(state,actor);var body=ActorBodyAuthority.current(state,actor);state=ActorBodyAuthority.running(state,body);
        var id=new io.farfrontier.palemirror.frontier.v3.api.CommandId("test:patient-harmed");
        var incident=new io.farfrontier.palemirror.frontier.v3.model.security.SecurityEvent.Incident(
                duty.home(),body,enemy,location.supportingSurface().support(),Optional.of(location.supportingSurface().offset(1,0,0).support()),1);
        var command=new io.farfrontier.palemirror.frontier.v3.api.FrontierCommand(
                io.farfrontier.palemirror.frontier.v3.api.FrontierCommand.SCHEMA_VERSION,id,state.bootstrap().worldId(),
                io.farfrontier.palemirror.frontier.v3.api.Revision.ZERO,new io.farfrontier.palemirror.frontier.v3.api.SimInstant(21002),
                io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition.PHYSICAL_EXECUTOR,
                io.farfrontier.palemirror.frontier.v3.api.CauseChain.root(id),incident);
        var accepted=assertInstanceOf(io.farfrontier.palemirror.frontier.v3.kernel.CommandPlan.Accepted.class,
                io.farfrontier.palemirror.frontier.v3.process.FrontierWorldProcessCatalog.planCommand("security",state,command));
        var events=io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition.processRegistry().validateEmissions("security",accepted.events());
        assertTrue(events.stream().anyMatch(e->e.payload() instanceof io.farfrontier.palemirror.frontier.v3.model.combat.EvasionEvent.Threatened));
        assertTrue(events.contains(io.farfrontier.palemirror.frontier.v3.process.EvasionProcess.wake(actor,21002)));
        assertEquals(before.humanPopulation().clinical(),state.humanPopulation().clinical());assertEquals(before.inventory(),state.inventory());
        assertEquals(before.actorExecutions(),state.actorExecutions());assertEquals(before.strategicPlans(),state.strategicPlans());
    }
    @Test void hungryPatientResumesExactSuspendedCareWithoutFoodAfterPassivePresence() {
        var state = armed(FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:guard-care-resume"), 41,
                FrontierRulesets.installed("frontier-v3-clinical-care-r35"))));
        var duty = state.strategicPlans().guards().values().iterator().next();
        var actor = duty.execution().actorId();
        var body = state.actorLocations().get(actor);
        state = state.withChanges(FrontierWorldStateUpdate.begin().actorLocations(ImmutableLookupMap.withEntry(state.actorLocations(),
                actor, body.withObserved(body.body(), body.condition().withHealth(FixedScalar.whole(12))))));
        state = ClinicalTransitions.apply(state, actor, new ClinicalEvent.Vitality(actor, Optional.empty(), 21_001), 21_001);
        var taskId = new SubjectId("clinical:guard-care-resume");
        var task = new ClinicalTask(taskId, duty.home(), actor, state.actorExecutions().next(actor, ActorActivityKind.CLINICAL_CARE, taskId),
                ClinicalTask.Role.PATIENT, ClinicalTask.Phase.SELECT, 1, body.supportingSurface(), Optional.empty(), Optional.empty(), 21_001);
        state = ClinicalTransitions.apply(state, taskId, new ClinicalEvent.Started(task), 21_001);
        var presence = state.actorExecutions().next(actor, ActorActivityKind.PRESENCE, actor);
        var executions = new ActorExecutionState(ImmutableLookupMap.withEntry(state.actorExecutions().actors(), actor,
                new ActorExecution(actor, presence.generation(), Optional.of(presence), List.of(task.execution(), duty.execution()))));
        state = state.withChanges(FrontierWorldStateUpdate.begin().actorExecutions(executions));
        var stock = state.inventory().fungibleResources();
        var originalLots = stock.lots();
        for (var account : stock.accounts().values()) {
            var bread = new HashMap<SubjectId, Integer>();
            account.lotQuantities().forEach((lot, quantity) -> {
                if (originalLots.get(lot).itemKind().equals(FoodCatalog.BREAD)) bread.put(lot, quantity);
            });
            if (!bread.isEmpty()) stock = stock.destroy(account.id(), bread, Map.of());
        }
        state = state.withInventory(state.inventory().withFungibleResources(stock));
        long now = 100_000;
        var review = ResidentActivityProcess.review(actor, now);
        assertTrue(state.humanPopulation().nutrition(actor).accrueThrough(now,
                state.bootstrap().ruleset().residentLife()).wantsFood(state.bootstrap().ruleset().residentLife()));
        assertEquals(HumanAssignmentKind.GUARD, HumanAssignmentProjection.compile(state).assignment(actor).kind());
        assertEquals(ResidentActivityChoice.Kind.CARE, ResidentActivityCoordinator.assess(state, actor, now).kind());
        assertInstanceOf(ResidentActivityAdmission.Ready.class,
                ResidentActivityProcess.admission(state, review),
                "food admission cannot hold the independent return to retained care");
        var plan = ResidentActivityProcess.plan(state, review, now);
        var resumed = plan.stream().map(e -> e.payload()).filter(ActorExecutionResumed.class::isInstance)
                .map(ActorExecutionResumed.class::cast).findFirst().orElseThrow();
        assertEquals(task.execution(), resumed.suspended());
        assertEquals(Optional.of(presence), resumed.releasing());
        var following = ResidentRoutineProcessTest.apply(state, plan, now);
        assertTrue(ClinicalAuthority.current(following, following.humanPopulation().clinical().tasks().get(task.id())));
        assertEquals(state.actorLocations(), following.actorLocations());
        assertEquals(state.inventory(), following.inventory());
        assertEquals(List.of(duty.execution()), following.actorExecutions().actors().get(actor).continuations());
        assertFalse(following.humanPopulation().meals().containsKey(actor));
        var decoded = new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(following));
        assertEquals(following.actorExecutions(), decoded.actorExecutions());
        assertEquals(following.humanPopulation().clinical(), decoded.humanPopulation().clinical());
    }
    @Test void clinicalMovementCanLeaveItsNativeBodyWhileGuardDutyRemainsSuspended() {
        var state=armed(FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:guard-care-unload"),41,
                FrontierRulesets.installed("frontier-v3-clinical-care-r35"))));
        var duty=state.strategicPlans().guards().values().iterator().next();var actor=duty.execution().actorId();
        var location=state.actorLocations().get(actor);
        state=state.withChanges(FrontierWorldStateUpdate.begin().actorLocations(ImmutableLookupMap.withEntry(state.actorLocations(),actor,
                location.withObserved(location.body(),location.condition().withHealth(FixedScalar.whole(12))))));
        state=io.farfrontier.palemirror.frontier.v3.model.clinical.ClinicalTransitions.apply(state,actor,
                new io.farfrontier.palemirror.frontier.v3.model.clinical.ClinicalEvent.Vitality(actor,Optional.empty(),21001),21001);
        var taskId=new SubjectId("clinical:guard-body-departure");
        var execution=state.actorExecutions().next(actor,ActorActivityKind.CLINICAL_CARE,taskId);
        var task=new io.farfrontier.palemirror.frontier.v3.model.clinical.ClinicalTask(taskId,duty.home(),actor,execution,
                io.farfrontier.palemirror.frontier.v3.model.clinical.ClinicalTask.Role.PATIENT,
                io.farfrontier.palemirror.frontier.v3.model.clinical.ClinicalTask.Phase.SELECT,1,location.supportingSurface(),Optional.empty(),Optional.empty(),21001);
        state=io.farfrontier.palemirror.frontier.v3.model.clinical.ClinicalTransitions.apply(state,taskId,
                new io.farfrontier.palemirror.frontier.v3.model.clinical.ClinicalEvent.Started(task),21001);
        var movement=new io.farfrontier.palemirror.frontier.v3.model.navigation.ActorMovement(task.order(),21002,
                new io.farfrontier.palemirror.frontier.v3.model.navigation.ActorMovementContext.ClinicalLeg(taskId,task.revision()),execution);
        state=ActorMovementProcess.reduceStarted(state,actor,new io.farfrontier.palemirror.frontier.v3.model.navigation.ActorMovementStarted(movement));
        state=ActorBodyAuthority.demand(state,actor);var body=ActorBodyAuthority.current(state,actor);state=ActorBodyAuthority.running(state,body);
        var codec=new FrontierWorldStateCodec();state=codec.decode(codec.encode(state));
        var running=state;var currentLocation=state.actorLocations().get(actor);
        var request=new io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityBodyCheckpoint.Request(state,duty.execution(),body,currentLocation.body());
        assertTrue(new ActorMovementBodyCheckpoint().acknowledge(request).changes().changedComponents().isEmpty());
        var stale=new io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId(actor,ActorActivityKind.GUARD,duty.id(),duty.execution().generation()+50);
        assertThrows(IllegalArgumentException.class,()->new ActorMovementBodyCheckpoint().acknowledge(
                new io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityBodyCheckpoint.Request(running,stale,body,currentLocation.body())));
        var unloaded=new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyUnloaded(body,currentLocation.body(),currentLocation.condition().health(),
                currentLocation.body(),currentLocation.condition().health(),Optional.of(execution), java.util.Optional.empty(), java.util.Optional.empty());
        var departed=ActorBodyAuthority.unloaded(state,unloaded);
        assertFalse(ActorBodyAuthority.retainsPhysicalCustody(departed,actor));
        assertEquals(state.actorExecutions(),departed.actorExecutions());assertEquals(state.inventory(),departed.inventory());
        assertEquals(movement.executionId(),departed.actorMovements().get(actor).executionId());
        assertEquals(currentLocation,departed.actorLocations().get(actor));assertTrue(departed.actorExecutions().retainsSuspended(actor,ActorActivityKind.GUARD,duty.id()));
        assertEquals(departed,codec.decode(codec.encode(departed)));
    }
    private static FrontierWorldState initial() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:peaceful-guards"), 41,
                FrontierRulesets.installed("frontier-v3-simulation-baseline-r31")));
        var home=state.bootstrap().settlements().getFirst().id();
        var staffing=SettlementStaffingComposition.change(state,home,1);
        return staffing.isPresent()?SettlementStaffingComposition.reduce(state,home,staffing.orElseThrow()):state;
    }
    @Test void emptyGuardPlacesCreateFiniteMaterialDemandWithoutGenesisSwordsOrWear() {
        var state = initial(); var home = state.bootstrap().settlements().getFirst().id();
        assertTrue(state.inventory().items().values().stream().noneMatch(item -> item.itemKind().equals("minecraft:iron_sword")));
        var deficit = EquipmentStockProjection.deficits(state, home).stream().filter(d -> d.demand().pool().equals("guard-melee")).findFirst().orElseThrow();
        assertEquals(SettlementWorkPolicy.permissions(state,home).workers(ResidentWorkKind.GUARD).size(), deficit.missingUnits()); assertEquals(0, deficit.missingWear());
        assertTrue(deficit.demand().workWear().isEmpty());
        var order = EquipmentProductionPlanning.planned(state, home, 300).stream().filter(p -> p.request().pool().equals("guard-melee")).findFirst().orElseThrow();
        assertTrue(order.operations() >= 1 && order.operations() <= 2, "unfunded future inputs may start with one obtainable sword");
        assertEquals("minecraft:iron_sword", order.request().recipe().product().itemKind());
        assertTrue(EquipmentRenewalForecast.read(state, home, 300).values().stream().allMatch(q -> q >= 0));
    }
    @Test void forgeMakesTwoSwordsResidentsCollectThemAndRecoveryPreservesExactlyTwoAppointments() {
        var state = armed(); var home = state.bootstrap().settlements().getFirst().id();
        assertEquals(2, GuardEquipment.in(state, home).size());
        for (var duty : GuardEquipment.in(state, home)) {
            assertEquals(GuardDuty.Phase.ON_DUTY, duty.phase()); assertTrue(GuardEquipment.held(state, duty));
            assertEquals(HumanAssignmentKind.GUARD, HumanAssignmentProjection.compile(state).assignment(duty.execution().actorId()).kind());
            assertEquals("Sword guard", ResidentPresentation.from(state, duty.execution().actorId()).role());
            assertTrue(ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.GUARD).checkpoint(state, duty.execution()).ready());
        }
        assertEquals(Math.max(0,SettlementWorkPolicy.permissions(state,home).workers(ResidentWorkKind.GUARD).size()-2),
                EquipmentStockProjection.deficits(state,home).stream().filter(d->d.demand().pool().equals("guard-melee")).mapToInt(EquipmentStockProjection.Deficit::missingUnits).sum());
        assertEquals(0,state.inventory().fungibleResources().totalQuantity(home,"minecraft:iron_ingot"));
        var unchanged = state.inventory();
        state = apply(state, GuardWorkProcess.review(state, GuardContinuation.review(home, 6000), 6000), 6000);
        assertSame(unchanged, state.inventory()); assertEquals(2, GuardEquipment.in(state, home).size());
        var codec = new FrontierWorldStateCodec(); assertEquals(state, codec.decode(codec.encode(state)));
    }
    @Test void actualKernelRunsEquipmentApproachIssueAndExitWithoutManuallyDrivingMovement() {
        var state = armed(); var duty = state.strategicPlans().guards().values().iterator().next();
        var sword = state.inventory().items().get(duty.weapon());
        state = state.withInventory(state.inventory().moveObservedItem(sword.id(), sword.custody(),
                new InventoryCustody.ContainerSlot(duty.source().containerId(), state.inventory().firstFreeSlot(duty.source().containerId()).orElseThrow())));
        duty = duty.acquiring(sword.id(), duty.source());
        state = state.withStrategicPlans(state.strategicPlans().withGuard(duty));
        var base = FrontierWorldRuntimeDefinition.configuration(state.bootstrap());
        var engine = FrontierEngines.createCanonicalStateAccess(new FrontierEngineConfiguration<>(base.worldId(), state, new SimInstant(6000),
                base.commandPlanner(), base.scheduledPlanner(), base.reducer(), base.stateCodec(), base.projectionMapper(), base.limits(),
                List.of(GuardContinuation.progress(duty.id(), 6001), ResidentActivityProcess.review(duty.execution().actorId(), 20000)),
                base.transactionCommitter(), base.stateValidator(),
                base.executionMetrics(), base.kernelQuarantineReporter()));
        for (long tick = 6001; tick < 20000; tick += 20) {
            var result = engine.advanceTo(new SimInstant(tick), new WorkBudget(1000, 1000));
            assertEquals(EngineStatus.Kind.ACTIVE, result.status().kind(), result.status().toString());
            var current = engine.canonicalState().state();
            if (current.strategicPlans().guards().get(duty.id()).phase() == GuardDuty.Phase.ON_DUTY
                    && !current.actorMovements().containsKey(duty.execution().actorId())) break;
        }
        var completed = engine.canonicalState().state();
        var ready = completed.strategicPlans().guards().get(duty.id());
        assertEquals(GuardDuty.Phase.ON_DUTY, ready.phase(), "the real queue must execute both approach and post-issue clearance: " + engine.checkpoint().schedules()
                + " movement=" + completed.actorMovements().get(duty.execution().actorId())
                + " actor=" + completed.actorLocations().get(duty.execution().actorId())
                + " access=" + ServiceAccessCoordinator.available(completed, GuardAuthority.service(ready)));
        assertTrue(GuardEquipment.held(completed, ready));
        assertFalse(completed.actorMovements().containsKey(duty.execution().actorId()));
        assertTrue(ServiceAccessCoordinator.boundary(completed, duty.source().containerId())
                .cleared(completed.actorLocations().get(duty.execution().actorId()).body()));
    }
    @Test void lostWeaponLowersReadinessWithoutInventingAReplacementAndStaleExecutionFails() {
        var state = armed(); var duty = state.strategicPlans().guards().values().iterator().next();
        var item = state.inventory().items().get(duty.weapon());
        state = state.withInventory(state.inventory().moveObservedItem(item.id(), item.custody(), new InventoryCustody.Player(new UUID(1, 2))));
        assertFalse(GuardEquipment.held(state, duty));
        assertEquals(SettlementWorkPolicy.permissions(state,duty.home()).workers(ResidentWorkKind.GUARD).size()-1, EquipmentStockProjection.deficits(state,
            duty.home()).stream().filter(d -> d.demand().pool().equals("guard-melee")).findFirst().orElseThrow().missingUnits());
        state = apply(state, GuardWorkProcess.progress(state, GuardContinuation.progress(duty.id(), 6000), 6000), 6000);
        assertEquals(item.withCustody(new InventoryCustody.Player(new UUID(1, 2))), state.inventory().items().get(item.id()));
        var finalState = state;
        assertThrows(IllegalArgumentException.class, () -> GuardAuthority.require(finalState, new ActorExecutionId(duty.execution().actorId(), ActorActivityKind.GUARD,
                duty.id(), duty.execution().generation() + 1)));
        assertThrows(IllegalArgumentException.class, () -> finalState.withStrategicPlans(finalState.strategicPlans().withoutGuard(duty.id())));
        assertEquals(state, new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(state)));
    }
    @Test void withdrawnUnarmedAppointmentReleasesTheResidentButCannotAbandonACarriedSword() {
        var state=armed();var duty=state.strategicPlans().guards().values().iterator().next();
        var permissions=SettlementWorkPolicy.permissions(state,duty.home()).withoutResident(duty.execution().actorId());
        state=state.withStrategicPlans(state.strategicPlans().withWorkPermissions(duty.home(),permissions));
        var stillArmed=state;
        var ended=new GuardDutyEvent.Changed(duty.id(),duty.revision(),GuardDutyEvent.Change.ENDED,Optional.empty());
        assertThrows(IllegalArgumentException.class,()->GuardDutyTransitions.apply(stillArmed,duty.id(),ended,21001));
        var item=state.inventory().items().get(duty.weapon());
        state=state.withInventory(state.inventory().moveObservedItem(item.id(),item.custody(),new InventoryCustody.Player(new UUID(23,17))));
        var acquiring=duty.acquiring(item.id(),duty.source());
        state=state.withStrategicPlans(state.strategicPlans().withGuard(acquiring));
        state=apply(state,GuardWorkProcess.progress(state,GuardContinuation.progress(duty.id(),21001),21001),21001);
        assertFalse(state.strategicPlans().guards().containsKey(duty.id()));
        assertTrue(state.actorExecutions().actors().get(duty.execution().actorId()).current().isEmpty());
        assertEquals(new InventoryCustody.Player(new UUID(23,17)),state.inventory().items().get(item.id()).custody());
        assertEquals(state,new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(state)));
    }
    @Test void guardEatsFromPocketAndResumesTheSameAppointmentWithTheSameSword() {
        var state = armed(); var duty = state.strategicPlans().guards().values().iterator().next(); var actor = duty.execution().actorId();
        var sword = state.inventory().items().get(duty.weapon());
        state=ActorBodyAuthority.demand(state,actor);
        var body=ActorBodyAuthority.current(state,actor);state=ActorBodyAuthority.running(state,body);
        var origin=state.actorLocations().get(actor).supportingSurface();
        var maneuver=new io.farfrontier.palemirror.frontier.v3.model.combat.MeleeManeuver(new ActorActuationId(body,duty.execution()),duty.weapon(),
            new io.farfrontier.palemirror.frontier.v3.model.combat.CombatTarget(io.farfrontier.palemirror.frontier.v3.model.combat.CombatTarget.Kind.PLAYER,new UUID(42,17),"pale_mirror:frontier_graybox"),
            io.farfrontier.palemirror.frontier.v3.model.combat.MeleeManeuver.Kind.BACKSTEP,26001,origin,origin.offset(1,0,0),26000,26004,26020,0,26060,26040,0);
        state=state.withChanges(FrontierWorldStateUpdate.begin().combat(state.combat().maneuver(maneuver)));
        state=ActorBodyAuthority.released(state,body);
        var lot = new SubjectId("lot:guard-food"); var pocket = new SubjectId("custody:guard-food");
        var resources = state.inventory().fungibleResources().issue(new ResourceLot(lot, duty.home(), FoodCatalog.BREAD, 3,
                "fixture:guard-food", List.of()), new CustodyAccount(pocket, new ResourceCustody.Actor(actor), Map.of(lot, 3), Map.of(), Optional.of(new ActorItemSlot.Pocket(0))));
        state = state.withChanges(FrontierWorldStateUpdate.begin().inventory(state.inventory().withFungibleResources(resources))
                .humanPopulation(state.humanPopulation().accrueHunger(actor, 27000)));
        var meal = ResidentMealProcess.selectSourceAtYield(state, actor, 27000).orElseThrow();
        state = ResidentMealProcess.reduceStarted(state, actor, meal);
        var codec = new FrontierWorldStateCodec(); state = codec.decode(codec.encode(state));
        assertTrue(state.actorExecutions().retainsSuspended(actor, ActorActivityKind.GUARD, duty.id()));
        var deathBasis = ActorBodyAuthority.demand(state, actor);
        var deathBody = ActorBodyAuthority.current(deathBasis, actor);
        deathBasis = ActorBodyAuthority.running(deathBasis, deathBody);
        var location = deathBasis.actorLocations().get(actor);
        var eating = deathBasis.actorExecutions().actors().get(actor).current();
        var died = ActorBodyAuthority.died(deathBasis, new ActorBodyDied(deathBody, location.body(),
                location.condition().health(), Optional.empty(), eating, "fixture:guard-dies-during-meal"),
                FrontierActorDeathConsequences.INSTANCE, 27001);
        died = apply(died, GuardWorkProcess.progress(died, GuardContinuation.progress(duty.id(), 27002), 27002), 27002);
        assertFalse(died.strategicPlans().guards().containsKey(duty.id()));
        assertFalse(died.actorExecutions().retainsSuspended(actor, ActorActivityKind.GUARD, duty.id()));
        assertEquals(died, codec.decode(codec.encode(died)));
        long mealTick = 27001;
        for (int transition = 0; transition < 32 && state.humanPopulation().meals().containsKey(actor); transition++) {
            var remaining = state.humanPopulation().meals().get(actor);
            mealTick = Math.max(mealTick, remaining.coldTravel().map(TimedKnownRoute::arrivalTick).orElse(mealTick));
            var events = ResidentMealProcess.planProgress(state, ResidentMealProcess.progress(remaining, mealTick));
            state = apply(state, events, mealTick);
            mealTick = events.stream().map(ProposedEvent::payload).filter(ScheduleEffect.Rescheduled.class::isInstance)
                    .map(ScheduleEffect.Rescheduled.class::cast).map(ScheduleEffect.Rescheduled::replacement)
                    .filter(next -> next.kind().equals(ResidentMealProcess.PROGRESS)).mapToLong(next -> next.dueAt().ticks())
                    .min().orElse(mealTick + 1);
        }
        assertFalse(state.humanPopulation().meals().containsKey(actor));
        long resumeTick = Math.max(28000, mealTick);
        state = apply(state, ResidentActivityProcess.plan(state, ResidentActivityProcess.review(actor, resumeTick)), resumeTick);
        assertEquals(sword, state.inventory().items().get(duty.weapon()));
        var resumed = state.strategicPlans().guards().get(duty.id());
        assertEquals(duty.weapon(), resumed.weapon()); assertTrue(resumed.execution().generation() > duty.execution().generation());
        assertTrue(state.actorExecutions().owns(actor, ActorActivityKind.GUARD, duty.id()));
        assertEquals(maneuver,state.combat().maneuvers().get(duty.id()),"completed attempt remains original history, never relabelled as the resumed body's actuation");
        assertTrue(maneuver.retainedBy(resumed.execution(),resumed.weapon()));
        assertFalse(new io.farfrontier.palemirror.frontier.v3.model.combat.MeleeManeuver(maneuver.actor(),maneuver.weapon(),maneuver.target(),maneuver.kind(),maneuver.attemptOrdinal(),
            maneuver.origin(),maneuver.station(),26000,26004,0,0,26060,26040,0).retainedBy(resumed.execution(),resumed.weapon()),"an open attempt cannot cross execution generations");
        assertEquals(state, codec.decode(codec.encode(state)));
    }
    @Test void wornSwordReturnsThroughStorageThenReleasesItsRepairReservation() {
        var state = armed(); var duty = state.strategicPlans().guards().values().iterator().next();
        var sword = state.inventory().items().get(duty.weapon());
        state = state.withInventory(state.inventory().changeCondition(sword, new ItemCondition(250, 249)));
        for (long tick = 6000; tick < 20000 && state.strategicPlans().guards().containsKey(duty.id()); tick += 100) {
            state = apply(state, GuardWorkProcess.progress(state, GuardContinuation.progress(duty.id(), tick), tick), tick);
            state = move(state, duty.execution().actorId(), tick);
            state = new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(state));
        }
        assertFalse(state.strategicPlans().guards().containsKey(duty.id()), "returned equipment must not remain permanently reserved");
        assertInstanceOf(InventoryCustody.ContainerSlot.class, state.inventory().items().get(duty.weapon()).custody());
        assertFalse(WorkEquipmentClaimComposition.reserved(state).contains(duty.weapon()));
        int expected=SettlementWorkPolicy.permissions(state,duty.home()).workers(ResidentWorkKind.GUARD).size()-1;
        assertTrue(EquipmentStockProjection.deficits(state, duty.home()).stream().anyMatch(d -> d.demand().pool().equals("guard-melee") && d.missingUnits() == expected));
    }
    @org.junit.jupiter.params.ParameterizedTest @org.junit.jupiter.params.provider.ValueSource(booleans={false,true})
    void preparedTransferRecoversAndPreventsMealOrBodyReleaseBeforeItsExactReceipt(boolean foreignStorageImage) {
        var state = armed(); var previous = state.strategicPlans().guards().values().iterator().next(); var actor = previous.execution().actorId();
        var item = state.inventory().items().get(previous.weapon());
        var slot = new InventoryCustody.ContainerSlot(previous.source().containerId(), state.inventory().firstFreeSlot(previous.source().containerId()).orElseThrow());
        state = state.withInventory(state.inventory().moveObservedItem(item.id(), item.custody(), slot));
        var duty = previous.acquiring(item.id(), previous.source());
        // A player's sword in a bread-only store is existing stock, not a new deposit admission.
        var inventory = state.inventory(); var container = inventory.containers().get(slot.containerId());
        var policy = container.storage().orElseThrow();
        var breadOnly = new ResourceStoragePolicy(policy.endpoint(), new ResourceStorageFilter(false,
                Set.of(FoodCatalog.BREAD), Map.of()), policy.priority(), policy.role());
        state = state.withInventory(new ExactInventory(ImmutableLookupMap.withEntry(inventory.containers(), container.id(),
                container.withStorage(breadOnly)), inventory.items(), inventory.cargo(), inventory.playerItems(),
                inventory.worldCarrierItems(), inventory.conflicts(), inventory.surfaces(), inventory.economics(), inventory.fungibleResources()));
        assertTrue(WorkEquipmentStorage.sourceAvailable(state, state.inventory().items().get(item.id()), slot.containerId()));
        assertFalse(WorkEquipmentStorage.available(state, item, duty.source()), "the return must still respect receiving filters");
        state = state.withStrategicPlans(state.strategicPlans().withGuard(duty));
        state = state.withChanges(FrontierWorldStateUpdate.begin().actorLocations(ImmutableLookupMap.withEntry(state.actorLocations(), actor,
                state.actorLocations().get(actor).withBody(duty.source().station().standingBody()))));
        state=ReferenceContainerCustodyFixtures.observedAndHeld(state,slot.containerId());
        var intent = GuardEquipmentStateSupport.issue(state, duty, 6000);
        state = apply(state, List.of(new ProposedEvent(duty.home(), new PhysicalIntentPrepared(intent))), 6000);
        assertTrue(GuardAuthority.pending(state, duty));
        var pendingState=state;
        var waitingAction=GuardContinuation.progress(duty.id(),6001);
        var ownerWait=FrontierWorldRuntimeDefinition.configuration(state.bootstrap()).scheduledPlanner().advice(state,waitingAction,new SimInstant(6001))
                .orElseThrow().prepare().hold(state,new SimInstant(6001)).orElseThrow().proof();
        assertTrue(ownerWait.stillHeld().test(state));assertTrue(ownerWait.wakeKeys().contains(duty.home()));
        for(var peer:GuardEquipment.in(state,duty.home()))if(!peer.id().equals(duty.id()))
            assertFalse(GuardAuthority.equipmentPending(state,peer),"another guard's physical transfer cannot block this guard");
        var displaced=state.withActorBody(actor,new SurfaceAnchor(duty.source().station().support().offset(1,0,1)).standingBody());
        var capability=ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.GUARD);
        assertEquals(duty.source().station(),capability.stationaryAmbientTarget(displaced,duty.execution()).orElseThrow().station());
        assertEquals(Optional.of(duty.order()),capability.navigationOrder(displaced,duty.execution()),
                "a pending effect retains its exact source approach after body displacement");
        assertFalse(ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.GUARD).checkpoint(state, duty.execution()).ready());
        var finalState = state;
        assertThrows(IllegalArgumentException.class, () -> ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.GUARD).validateAmbientRelease(finalState, duty.execution()));
        assertEquals(state, new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(state)));
        var requested = new PhysicalIntentTransition(intent.id(), PhysicalIntentStatus.RUNNING, Optional.empty());
        var command = command(state, requested, 6001);
        var plan = accepted(FrontierWorldProcessCatalog.planCommand("physical-observation", state, command));
        state = apply(state, FrontierWorldRuntimeDefinition.processRegistry().validateEmissions("physical-observation", plan.events()), 6001);
        intent = state.physicalIntents().get(intent.id());
        var receipt = new EquipmentIssueObservation(new PhysicalObservationId("observation:guard-issued"), intent.id(), duty.id(), actor, item.id(), slot);
        var lease=state.replicaCustody().custodyByScope().get(ReferenceContainerCustody.scopeId(slot.containerId()));
        var nativeExpected=state.withInventory(state.inventory().moveObservedItem(item.id(),slot,new InventoryCustody.Actor(actor)));
        var physical=new PhysicalIntentStorageConfirmed(intent,receipt,lease,foreignStorageImage?"foreign-whole-image":ReferenceContainerCustody.canonicalFingerprint(nativeExpected,slot.containerId()),
                state.replicaCustody().replicas().get(slot.containerId()).provenance());
        var codecs=io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldPayloadCodecs.create();
        assertEquals(physical,codecs.decode(physical.type(),codecs.encode(physical)));
        var wrongProvider=new PhysicalCustodyLease(lease.scopeId(),lease.objectId(),new SubjectId("provider:foreign"),lease.authorityEpoch(),lease.expectedCanonicalRevision(),lease.expectedReplicaRevision(),lease.status(),
                lease.unresolvedReason());
        var capturedIntent=intent;
        assertThrows(IllegalArgumentException.class,()->new PhysicalIntentStorageConfirmed(capturedIntent,receipt,wrongProvider,physical.fingerprint(),physical.provenance()));
        assertThrows(NullPointerException.class,()->new PhysicalIntentStorageConfirmed(null,receipt,lease,physical.fingerprint(),physical.provenance()));
        var staleLease=new PhysicalCustodyLease(lease.scopeId(),lease.objectId(),lease.providerId(),lease.authorityEpoch()+1,lease.expectedCanonicalRevision(),lease.expectedReplicaRevision(),lease.status(),lease.unresolvedReason());
        var stale=new PhysicalIntentStorageConfirmed(intent,receipt,staleLease,physical.fingerprint(),physical.provenance());
        assertInstanceOf(CommandPlan.Rejected.class,FrontierWorldProcessCatalog.planCommand("physical-observation",state,command(state,stale,6002,new Revision(2))));
        plan = accepted(FrontierWorldProcessCatalog.planCommand("physical-observation", state, command(state, physical, 6002,new Revision(2))));
        state = apply(state, FrontierWorldRuntimeDefinition.processRegistry().validateEmissions("physical-observation", plan.events()), 6002);
        assertEquals(foreignStorageImage?PhysicalCustodyLeaseStatus.UNRESOLVED:PhysicalCustodyLeaseStatus.RELEASED,
                state.replicaCustody().custodyByScope().get(lease.scopeId()).status(),"effect and exact storage disposition commit in one command");
        assertInstanceOf(CommandPlan.Rejected.class,FrontierWorldProcessCatalog.planCommand("physical-observation",state,command(state,physical,6003,new Revision(3))));
        assertEquals(state,new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(state)));
        assertFalse(GuardAuthority.pending(state, duty)); assertTrue(GuardEquipment.held(state, duty));
        assertFalse(ownerWait.stillHeld().test(state),"the exact native receipt releases the equipment wait immediately");
        assertTrue(GuardAuthority.equipmentPending(pendingState,duty),"reading a newer confirmed image cannot overwrite an older immutable snapshot");
        assertFalse(GuardAuthority.equipmentPending(state,duty),"returning to the current image must retain its exact confirmed status");
        state = apply(state, GuardWorkProcess.progress(state, GuardContinuation.progress(duty.id(), 6003), 6003), 6003);
        assertEquals(GuardDuty.Phase.ON_DUTY, state.strategicPlans().guards().get(duty.id()).phase());
    }
    @Test void equipmentApproachUsesThreeDimensionalGeometryRejectsDamageAndWithdrawsLostSource() {
        var state = armed(); var previous = state.strategicPlans().guards().values().iterator().next(); var actor = previous.execution().actorId();
        var home = FrontierWorldStateSupport.settlement(state.bootstrap(), previous.home());
        var ground = DeclaredRouteFixtures.openStreet(state, home);
        var id = new SubjectId("container:guard-raised-contact");
        var contact = KnownPedestrianGround.forFrontier(state).at(ground.x() + 1, ground.z());
        var endpoint = new ShipmentEndpoint.Storage(home.id(), id, contact, Optional.empty(), contact);
        var record = ContainerRecord.storage(id, home.id(), 27, io.farfrontier.palemirror.frontier.v3.model.StorageBlockKind.CHEST, new ResourceStoragePolicy(endpoint, ResourceStorageFilter.all(), 0, ResourceStorageRole.WAREHOUSE));
        var block = ground.support().offset(0, 1, 0);
        state = new ResourceStorageDeclared(record, block).apply(state, home.id());
        var sword = state.inventory().items().get(previous.weapon());
        state = state.withInventory(state.inventory().moveObservedItem(sword.id(), sword.custody(), new InventoryCustody.ContainerSlot(id, 0)));
        var duty = previous.acquiring(sword.id(), endpoint);
        state = state.withStrategicPlans(state.strategicPlans().withGuard(duty)).withActorBody(actor, new SurfaceAnchor(block).standingBody());
        state = apply(state, GuardWorkProcess.progress(state, GuardContinuation.progress(duty.id(), 6000), 6000), 6000);
        var movement = state.actorMovements().get(actor); assertNotNull(movement);
        var provider = new GuardMovementProvider(); var route = provider.route(state, movement, new SurfaceAnchor(block));
        assertEquals(new SurfaceAnchor(block), route.getFirst()); assertEquals(contact, route.getLast());
        provider.requireRoute(state, movement, route);
        var damaged = state.recordPhysicalDelta(new PhysicalDelta(block.offset(0, 1, 0), PhysicalDeltaKind.UNKNOWN_SCAR,
                Optional.empty(), Optional.empty(), "test:guard-blocked-departure"));
        assertThrows(KnownPedestrianNavigation.RouteUnavailable.class, () -> provider.requireRoute(damaged, movement, route));
        var blockedSource = state.withInventory(state.inventory().withSurfaceStatus(id, ContainerSurfaceStatus.CONFLICT));
        ServiceAccessCoordinator.requireDeclared(blockedSource, GuardAuthority.service(duty));
        assertFalse(ServiceAccessCoordinator.available(blockedSource, GuardAuthority.service(duty)));
        var stored = state.inventory().items().get(sword.id()); var player = new InventoryCustody.Player(new UUID(3, 4));
        state = state.withInventory(state.inventory().moveObservedItem(stored.id(), stored.custody(), player));
        ServiceAccessCoordinator.requireDeclared(state, GuardAuthority.service(duty));
        assertFalse(ServiceAccessCoordinator.available(state, GuardAuthority.service(duty)), "a lost source is a retained wait until its owner withdraws the order");
        state = apply(state, GuardWorkProcess.progress(state, GuardContinuation.progress(duty.id(), 6001), 6001), 6001);
        assertFalse(state.actorMovements().containsKey(actor)); assertEquals(duty, state.strategicPlans().guards().get(duty.id()));
        assertEquals(player, state.inventory().items().get(sword.id()).custody()); assertFalse(GuardEquipment.held(state, duty));
        assertEquals(state, new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(state)));
    }
    @Test void deathDuringEquipmentApproachRetiresTheOrderAndAppointmentWithoutAwardingTheSword() {
        var state = armed(); var previous = state.strategicPlans().guards().values().iterator().next();
        var actor = previous.execution().actorId(); var item = state.inventory().items().get(previous.weapon());
        var slot = new InventoryCustody.ContainerSlot(previous.source().containerId(), state.inventory().firstFreeSlot(previous.source().containerId()).orElseThrow());
        state = state.withInventory(state.inventory().moveObservedItem(item.id(), item.custody(), slot));
        var duty = previous.acquiring(item.id(), previous.source());
        state = state.withStrategicPlans(state.strategicPlans().withGuard(duty));
        var away = duty.source().station().support().offset(5, 0, 0);
        state = state.withActorBody(actor, new SurfaceAnchor(away).standingBody());
        state = apply(state, GuardWorkProcess.progress(state, GuardContinuation.progress(duty.id(), 6000), 6000), 6000);
        assertNotNull(state.actorMovements().get(actor));
        var capability = ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.GUARD);
        var wrongGoal = new AmbientActorLease(actor, state.actorLocations().get(actor).body(), new SimInstant(6000), 1,
                AmbientLeaseStatus.HOT, AmbientGoalKind.GUARD, duty.source().station().standingBody());
        assertFalse(capability.permitsAmbientMotion(state, duty.execution(), wrongGoal));
        state = ActorBodyAuthority.demand(state, actor); var body = ActorBodyAuthority.current(state, actor);
        state = ActorBodyAuthority.running(state, body); var location = state.actorLocations().get(actor);
        state = ActorBodyAuthority.died(state, new ActorBodyDied(body, location.body(), location.condition().health(),
                Optional.empty(), Optional.of(duty.execution()), "fixture:guard-death"), FrontierActorDeathConsequences.INSTANCE, 6001);
        assertFalse(state.actorMovements().containsKey(actor));
        state = apply(state, GuardWorkProcess.progress(state, GuardContinuation.progress(duty.id(), 6002), 6002), 6002);
        assertFalse(state.strategicPlans().guards().containsKey(duty.id()));
        assertEquals(slot, state.inventory().items().get(item.id()).custody());
        assertFalse(WorkEquipmentClaimComposition.reserved(state).contains(item.id()));
        assertEquals(state, new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(state)));
    }
    @Test void pendingEquipmentRouteKeepsItsDependencyAndAppointsOnlyAfterARealResult() throws Exception {
        var state = armed(); var home = state.bootstrap().settlements().getFirst().id();
        for (var duty : GuardEquipment.in(state, home)) {
            var item = state.inventory().items().get(duty.weapon());
            var inventory = state.inventory().moveObservedItem(item.id(), item.custody(),
                    new InventoryCustody.ContainerSlot(duty.source().containerId(), state.inventory().firstFreeSlot(duty.source().containerId()).orElseThrow()));
            state = state.withChanges(FrontierWorldStateUpdate.begin().inventory(inventory)
                    .actorExecutions(state.actorExecutions().finish(duty.execution()))
                    .strategicPlans(state.strategicPlans().withoutGuard(duty.id())));
        }
        var ready = new java.util.concurrent.atomic.AtomicBoolean();
        try (var ignored = PedestrianRoutePlanning.bind((geometry, start, target) -> ready.get()
                ? PedestrianRoutePlanning.calculate(geometry, start, target)
                : new PedestrianRouteResult(PedestrianRouteResult.Status.PLANNING, List.of(), 0L, 0, "test:route-pending"))) {
            var basis = state;
            var pending = PedestrianRoutePlanning.observe(() -> GuardWorkProcess.review(basis, GuardContinuation.review(home, 6000), 6000));
            assertFalse(pending.requests().isEmpty(), "waiting must retain the actual route dependency");
            assertTrue(pending.result().stream().noneMatch(event -> event.payload() instanceof GuardDutyEvent.Appointed));
            assertSame(basis.inventory(), state.inventory());
            ready.set(true);
            var completed = GuardWorkProcess.review(state, GuardContinuation.review(home, 6001), 6001);
            state = apply(state, completed, 6001);
            assertEquals(2, GuardEquipment.in(state, home).size());
        }
    }
    private static CommandPlan.Accepted accepted(CommandPlan plan) {
        assertInstanceOf(CommandPlan.Accepted.class, plan, plan.toString()); return (CommandPlan.Accepted) plan;
    }
    private static FrontierCommand command(FrontierWorldState state, FrontierPayload payload, long tick) {return command(state,payload,tick,Revision.ZERO);}
    private static FrontierCommand command(FrontierWorldState state, FrontierPayload payload, long tick,Revision revision) {
        var id = new CommandId("command:guard-test");
        return new FrontierCommand(FrontierCommand.SCHEMA_VERSION, id, state.bootstrap().worldId(), revision, new SimInstant(tick),
                FrontierWorldRuntimeDefinition.PHYSICAL_EXECUTOR, CauseChain.root(id), payload);
    }
    private static FrontierWorldState move(FrontierWorldState state, SubjectId actor, long tick) {
        var movement = state.actorMovements().get(actor);
        if (movement == null) return state;
        long now = Math.max(tick + 1, movement.coldTravel().map(TimedKnownRoute::arrivalTick).orElse(tick + 1));
        return apply(state, FrontierWorldProcessCatalog.planScheduled(FrontierWorldRuntimeDefinition.processRegistry(), state,
                ActorMovementProcess.progress(movement, now), new SimInstant(now)), now);
    }
    static FrontierWorldState armed() { return armed(initial()); }
    private static FrontierWorldState armed(FrontierWorldState state) {
        var home = state.bootstrap().settlements().getFirst();
        var depot = state.inventory().containers().get(FrontierWorldState.depotId(home.id()));
        state = AutomaticStationProductionTest.supply(state, depot, "minecraft:iron_ingot", 4, "guard-metal");
        state = AutomaticStationProductionTest.supply(state, depot, "minecraft:stick", 2, "guard-handles");
        var facility = home.structures().stream().filter(value -> value.kind() == StructureKind.FORGE).findFirst().orElseThrow();
        var station = ProductionFacilityLayout.station(facility);
        state = AutomaticStationProductionTest.supply(state, state.inventory().containers().get(station.containerId()), ContainerSectionId.FUEL,
                "minecraft:coal", 8, "guard-fuel");
        var recipe = state.bootstrap().ruleset().production().require(new ProductionRecipe.Id("pale_mirror:make_iron_sword"));
        long tick = 300;
        for (int n = 0; n < 2; n++) {
            var objective = new StrategicObjective(new SubjectId("objective:guard-sword-" + n), home.id(),
                    StrategicObjectiveKind.SETTLEMENT_MAINTAIN_EQUIPMENT, Optional.empty(), 1, StrategicObjectiveStatus.ACTIVE);
            var task = new StrategicTask(new SubjectId("task:guard-sword-" + n), objective.id(), home.id(), StrategicTaskKind.PRODUCE_AT_STATION,
                    Optional.empty(), StrategicOperationSpecifications.requirements(objective.kind()), List.of(), StrategicTaskStatus.ACTIVE);
            state = state.withStrategicPlans(state.strategicPlans().addObjective(objective).addTask(task));
            var worker = state.humanPopulation().resident(SettlementWorkPolicy.permissions(state, home.id()).workers(ResidentWorkKind.PRODUCTION).iterator().next());
            var bundle = ProductionMaterialSupply.select(state, home.id(), station, recipe, 1).orElseThrow();
            var job = StationWorkOrders.propose(state, task, facility, worker, ResidentWorkKind.PRODUCTION, recipe, bundle, Optional.empty(), ProductionRights.publicService(home.id()));
            state = ProductionProcess.reduceStarted(state, home.id(), new ProductionStarted(job, job.consumedItemId(), Optional.of(StationWorkAdmissionNavigation.propose(state, job))));
            for (int step = 0; state.productionJobs().containsKey(job.id()) && step < 800; step++, tick += 20) {
                var current = state.productionJobs().get(job.id()); tick = BakeryTestClock.due(state, current, tick);
                var burn = ProductionStationEnergy.next(state, station.id(), tick);
                if (burn.isPresent()) state = ProductionStationEnergy.apply(state, station.id(), new ProductionStationFuelChanged(
                        ProductionStationFuelChanged.Stage.COLD_CONSUMED, burn.orElseThrow(), List.of(), tick));
                state = BakeryTestClock.arrive(state, current, tick);
                var events = ProductionProcess.planCompletion(state, ProductionProcess.complete(current, tick));
                var stepEvent = events.stream().map(ProposedEvent::payload).filter(BakeryColdStep.class::isInstance).map(BakeryColdStep.class::cast).findFirst();
                if (stepEvent.isPresent()) state = ProductionProcess.reduceBakeryColdStep(state, home.id(), stepEvent.orElseThrow());
            }
            assertFalse(state.productionJobs().containsKey(job.id()), "sword must be produced and physically delivered");
        }
        assertEquals(0, state.inventory().fungibleResources().totalQuantity(home.id(), "minecraft:iron_ingot"));
        assertEquals(0, state.inventory().fungibleResources().totalQuantity(home.id(), "minecraft:stick"));
        tick = 5000;
        var staffing = SettlementStaffingComposition.change(state, home.id(), tick);
        if (staffing.isPresent()) state = SettlementStaffingComposition.reduce(state, home.id(), staffing.orElseThrow());
        state = apply(state, GuardWorkProcess.review(state, GuardContinuation.review(home.id(), tick), tick), tick);
        assertEquals(2, GuardEquipment.in(state, home.id()).size(), "staffing must authorize existing residents");
        for (int step = 0; step < 100; step++, tick += 100) {
            for (var duty : GuardEquipment.in(state, home.id())) {
                state = apply(state, GuardWorkProcess.progress(state, GuardContinuation.progress(duty.id(), tick), tick), tick);
                var movement = state.actorMovements().get(duty.execution().actorId());
                if (movement != null) {
                    long now = Math.max(tick + 1, movement.coldTravel().map(TimedKnownRoute::arrivalTick).orElse(tick + 1));
                    state = apply(state, FrontierWorldProcessCatalog.planScheduled(FrontierWorldRuntimeDefinition.processRegistry(), state,
                            ActorMovementProcess.progress(movement, now), new SimInstant(now)), now);
                }
            }
            if (GuardEquipment.in(state, home.id()).stream().allMatch(d -> d.phase() == GuardDuty.Phase.ON_DUTY)
                    && state.actorMovements().isEmpty()) return state;
        }
        throw new AssertionError("guard equipment/clearance failed to finish");
    }
    private static FrontierWorldState apply(FrontierWorldState state, List<ProposedEvent> events, long tick) {
        var before = state;
        var registry = FrontierWorldRuntimeDefinition.processRegistry();
        var schedules = new LinkedHashMap<ScheduleId, ScheduledAction>();
        for (var event : events) if (event.payload() instanceof ScheduleEffect effect) {
            FrontierWorldStateTransitionValidator.INSTANCE.validateScheduleEffect(state, event.subject(), effect);
            switch (effect) {
                case ScheduleEffect.Created created -> schedules.put(created.action().id(), created.action());
                case ScheduleEffect.Rescheduled rescheduled -> { schedules.remove(rescheduled.scheduleId()); schedules.put(rescheduled.replacement().id(), rescheduled.replacement()); }
                case ScheduleEffect.ReconsiderationRequested requested -> schedules.put(requested.action().id(), requested.action());
                case ScheduleEffect.Cancelled cancelled -> schedules.remove(cancelled.scheduleId());
                case ScheduleEffect.Consumed consumed -> schedules.remove(consumed.scheduleId());
            }
        } else {
            var owner = registry.requireReducedEventOwner(event.payload().type());
            state = FrontierWorldProcessCatalog.reduce(owner, state, new FrontierEvent(1, new EventId("event:guard-test"), new TransactionId("transaction:guard-test"),
                    state.bootstrap().worldId(), new Revision(1), new SimInstant(tick), event.subject(), CauseChain.root(new CommandId("command:guard-test")), event.payload()));
        }
        FrontierWorldStateTransitionValidator.INSTANCE.validateTransition(before, state);
        FrontierReferenceClosure.validateTransition(before, state, List.copyOf(schedules.values()));
        return state;
    }
}
