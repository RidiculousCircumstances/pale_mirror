package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.FixedRatio;
import io.farfrontier.palemirror.frontier.v3.api.FixedPosition;
import io.farfrontier.palemirror.frontier.v3.api.FixedScalar;
import io.farfrontier.palemirror.frontier.v3.api.CauseChain;
import io.farfrontier.palemirror.frontier.v3.api.CommandId;
import io.farfrontier.palemirror.frontier.v3.api.FrontierCommand;
import io.farfrontier.palemirror.frontier.v3.api.ProposedEvent;
import io.farfrontier.palemirror.frontier.v3.api.Revision;
import io.farfrontier.palemirror.frontier.v3.api.SimInstant;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntent;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentKind;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentStatus;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalObservationId;
import io.farfrontier.palemirror.frontier.v3.api.SceneLeaseId;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAction;
import io.farfrontier.palemirror.frontier.v3.kernel.CommandPlan;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import io.farfrontier.palemirror.frontier.v3.process.AmbientActorProcess;
import io.farfrontier.palemirror.frontier.v3.process.AmbientLeaseStateProcess;
import io.farfrontier.palemirror.frontier.v3.process.HiveMobilizationProcess;
import io.farfrontier.palemirror.frontier.v3.process.HiveSettlementAssaultProcess;
import io.farfrontier.palemirror.frontier.v3.process.StrategicObjectiveProcess;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HiveMobilizationProcessTest {
    @Test void observedMidLegDepartureRetainsHiveRoutesAndRejectsTheirOldReceiptsAcrossRecovery() {
        for (boolean returning : List.of(false, true)) {
            var state = returning ? returningState() : assemble(fixture()).state();
            var owner = state.hiveColony().mobilizations().values().stream().findFirst().orElseThrow();
            var members = returning ? owner.returnAssembly().orElseThrow().members() : owner.assembly().orElseThrow().members();
            var actor = (returning ? owner.returnAssembly().orElseThrow().safeAdvances()
                    : owner.assembly().orElseThrow().safeAdvances()).getFirst();
            var before = members.get(actor);
            SurfaceAnchor observed = witnessedDetour(state, actor, before, members);
            state = ModeledActorBodyFacts.inspected(ModeledActorBodyFacts.present(state, actor), actor, observed.standingBody());
            state = ModeledActorBodyFacts.unloaded(state, actor);
            var checkpoint = state.hiveColony().mobilizations().get(owner.id());
            var after = (returning ? checkpoint.returnAssembly().orElseThrow().members() : checkpoint.assembly().orElseThrow().members()).get(actor);
            assertEquals(before.topology(), after.topology());
            assertEquals(before.cursor(), after.cursor(), "departure is not a semantic arrival");
            assertEquals(before.routeRevision() + 1, after.routeRevision());
            assertEquals(observed, after.currentSurface());
            assertEquals(before.corridor().get(Math.min(before.cursor() + 1, before.corridor().size() - 1)), after.rejoin().orElseThrow().target());
            assertEquals(owner.memberIds(), checkpoint.memberIds());
            var recovered = new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(state));
            assertEquals(state, recovered, "body checkpoint and its versioned continuation survive together");
            var execution = returning ? HiveReturnExecutionAuthority.current(recovered, owner.id(), actor)
                    : HiveAssemblyExecutionAuthority.current(recovered, owner.id(), actor);
            io.farfrontier.palemirror.frontier.v3.api.FrontierPayload progress = returning
                    ? new HiveMobilizationReturnAdvanced(owner.id(), actor, HiveTraversalStep.cold(after), execution)
                    : new HiveMobilizationAssemblyAdvanced(owner.id(), actor, HiveTraversalStep.cold(after), execution);
            var codecs = FrontierWorldRuntimeDefinition.payloadCodecs();
            assertEquals(progress, codecs.decode(progress.type(), codecs.encode(progress)));
            assertThrows(IllegalArgumentException.class, () -> HiveTraversalAuthority.validate(recovered, execution, after,
                    HiveTraversalStep.cold(before), returning ? AmbientGoalKind.HIVE_TASK_RETURN : AmbientGoalKind.HIVE_TASK_ASSEMBLY, members.keySet()));
            for (int step = 0; step < after.rejoin().orElseThrow().path().size(); step++) {
                var current = state.hiveColony().mobilizations().get(owner.id());
                var member = (returning ? current.returnAssembly().orElseThrow().members() : current.assembly().orElseThrow().members()).get(actor);
                if (member.rejoin().isEmpty()) break;
                if (returning) state = HiveMobilizationProcess.reduceReturnAdvanced(state, owner.hiveId(),
                        new HiveMobilizationReturnAdvanced(owner.id(), actor, HiveTraversalStep.cold(member), execution));
                else state = HiveMobilizationProcess.reduceAssemblyAdvanced(state, owner.hiveId(),
                        new HiveMobilizationAssemblyAdvanced(owner.id(), actor, HiveTraversalStep.cold(member), execution));
            }
            var completed = state.hiveColony().mobilizations().get(owner.id());
            var member = (returning ? completed.returnAssembly().orElseThrow().members() : completed.assembly().orElseThrow().members()).get(actor);
            assertTrue(member.rejoin().isEmpty());
            assertEquals(before.cursor() + 1, member.cursor());
            assertEquals(member.currentSurface(), state.actorLocations().get(actor).supportingSurface());
        }
    }

    private static SurfaceAnchor witnessedDetour(FrontierWorldState state, SubjectId actor, HiveTaskAssembly.Member member,
                                                java.util.Map<SubjectId, HiveTaskAssembly.Member> members) {
        var current = member.currentSurface();
        for (var surface : member.corridor().stream().skip(3).toList()) {
            if (members.values().stream().anyMatch(other -> other.currentSurface().equals(surface))) continue;
            try {
                if (HiveAssemblyCorridor.rejoin(state, actor, surface, member, members).size() > 2) return surface;
            } catch (IllegalArgumentException unavailable) { /* retain exact modeled route geometry */ }
        }
        for (int dx : List.of(-2, 2, -1, 1)) for (int dz : List.of(-2, 2, -1, 1)) {
            var surface = SurfaceAnchor.at(current.x() + dx, state.bootstrap().terrain().supportYAt(current.x() + dx, current.z() + dz), current.z() + dz);
            if (members.values().stream().anyMatch(other -> other.currentSurface().equals(surface))) continue;
            try {
                if (HiveAssemblyCorridor.rejoin(state, actor, surface, member, members).size() > 2) return surface;
            } catch (IllegalArgumentException unavailable) { /* choose another modeled, known standing surface */ }
        }
        throw new IllegalStateException("hive fixture has no known mid-leg detour");
    }

    @Test void returnCasualtyRetiresOnlyItsExecutionAndRemainingSurvivorsContinueWithoutReplay() {
        var state = returningState();
        var parent = state.hiveColony().mobilizations().values().stream().findFirst().orElseThrow();
        var casualty = parent.returnAssembly().orElseThrow().members().keySet().stream().sorted().findFirst().orElseThrow();
        var oldExecution = HiveReturnExecutionAuthority.current(state, parent.id(), casualty);
        var beforeMembers = parent.returnAssembly().orElseThrow().members();
        state = ModeledActorBodyFacts.present(state, casualty);
        state = ModeledActorBodyFacts.died(state, casualty, state.actorLocations().get(casualty).body(), "return-casualty", 10_000L);
        var updated = state.hiveColony().mobilizations().get(parent.id());
        assertEquals(parent.memberIds(), updated.memberIds(), "the original expedition roster still records the casualty");
        assertFalse(updated.returnAssembly().orElseThrow().members().containsKey(casualty));
        assertEquals(ActorLifeStatus.DEAD, state.actorLocations().get(casualty).condition().status());
        assertTrue(state.actorExecutions().actors().get(casualty).current().isEmpty());
        updated.returnAssembly().orElseThrow().members().forEach((actor, member) -> assertEquals(beforeMembers.get(actor), member,
                "a casualty must not replay or advance another participant's return"));
        var restored = new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(state));
        assertEquals(state, restored);
        assertThrows(IllegalArgumentException.class, () -> HiveMobilizationProcess.reduceReturnAdvanced(restored, parent.hiveId(),
                new HiveMobilizationReturnAdvanced(parent.id(), casualty, beforeMembers.get(casualty).cursor(), oldExecution)));
        var planned = HiveMobilizationProcess.planReturnProgress(restored, HiveMobilizationProcess.returnProgress(parent.id(), 10_001L));
        var advance = assertInstanceOf(HiveMobilizationReturnAdvanced.class, planned.getFirst().payload());
        assertFalse(advance.bioformId().equals(casualty));
        var progressed = HiveMobilizationProcess.reduceReturnAdvanced(restored, parent.hiveId(), advance);
        assertEquals(restored.actorLocations().get(casualty), progressed.actorLocations().get(casualty));
        // Separate fatality fork: no remaining body is fabricated when all survivors die.
        var allLost = restored;
        for (var actor : updated.returnAssembly().orElseThrow().members().keySet()) {
            allLost = ModeledActorBodyFacts.present(allLost, actor);
            allLost = ModeledActorBodyFacts.died(allLost, actor, allLost.actorLocations().get(actor).body(),
                    "return-all-lost", 10_001L);
        }
        var terminal = allLost.hiveColony().mobilizations().get(parent.id());
        assertEquals(HiveMobilizationStatus.COMPLETED, terminal.status());
        assertEquals(parent.memberIds(), terminal.memberIds());
        assertTrue(terminal.returnAssembly().orElseThrow().members().isEmpty());
        assertTrue(HiveMobilizationProcess.planReturnProgress(allLost, HiveMobilizationProcess.returnProgress(parent.id(), 10_002L)).isEmpty());
        assertEquals(allLost, new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(allLost)));
    }

    @Test void ownerPreparedReturnIgnoresForeignMotionButRejectsItsChangedEdgeAndConsumedCursor() {
        var state = returningState();
        var parent = state.hiveColony().mobilizations().values().stream().findFirst().orElseThrow();
        var action = HiveMobilizationProcess.returnProgress(parent.id(), 10_001L);
        var planner = FrontierWorldRuntimeDefinition.configuration(state.bootstrap()).scheduledPlanner();
        assertTrue(planner.admissionInPreparation(action));
        var advice = planner.advice(state, action, new SimInstant(10_001L)).orElseThrow();
        assertEquals(new io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner(
                io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner.Kind.HIVE, parent.hiveId()), advice.executionOwner());
        var prepared = advice.prepare();
        var resident = state.bootstrap().settlements().getFirst().residents().getFirst().id();
        var foreign = state.withActorBody(resident, state.actorLocations().get(resident).body().offset(1, 0, 0));
        var events = prepared.revalidate(foreign, new SimInstant(10_002L)).orElseThrow().prepare().get();
        var edge = assertInstanceOf(HiveMobilizationReturnAdvanced.class, events.getFirst().payload());
        var member = parent.returnAssembly().orElseThrow().members().get(edge.bioformId());
        var obstructed = foreign.recordPhysicalDelta(new PhysicalDelta(member.nextSurface().support(), PhysicalDeltaKind.UNKNOWN_SCAR,
                Optional.empty(), Optional.empty(), "fixture:return-support-withdrawn"));
        assertTrue(prepared.revalidate(obstructed, new SimInstant(10_002L)).isEmpty());
        var physical = ActorBodyAuthority.demand(foreign, edge.bioformId());
        assertTrue(prepared.revalidate(physical, new SimInstant(10_002L)).isEmpty());
        var codec = new FrontierWorldStateCodec();
        var restored = codec.decode(codec.encode(foreign));
        var ready = prepared.revalidate(restored, new SimInstant(10_003L)).orElseThrow().prepare().get();
        var progressed = new ModelEventDriver().apply(restored, ready, 10_003L);
        assertEquals(member.nextSurface(), progressed.actorLocations().get(edge.bioformId()).supportingSurface());
        assertEquals(foreign.actorLocations().get(resident), progressed.actorLocations().get(resident));
        assertTrue(prepared.revalidate(progressed, new SimInstant(10_004L)).isEmpty());
        assertEquals(progressed, codec.decode(codec.encode(progressed)));
    }

    @Test void finalReturnCasualtyClosesTheParentAndRetiresAlreadyArrivedSurvivorsAtomically() {
        var state = returningState();
        var parent = state.hiveColony().mobilizations().values().stream().findFirst().orElseThrow();
        // Advance all participants normally until only one unfinished survivor remains.
        // Parking an arbitrarily selected walker first could legitimately block a shared edge.
        for (int step = 0; step < 256; step++) {
            var current = state.hiveColony().mobilizations().get(parent.id());
            var returning = current.returnAssembly().orElseThrow();
            if (returning.members().values().stream().filter(member -> !member.arrived()).count() == 1) break;
            var actor = returning.safeAdvances().getFirst();
            state = HiveMobilizationProcess.reduceReturnAdvanced(state, parent.hiveId(), new HiveMobilizationReturnAdvanced(
                    parent.id(), actor, returning.members().get(actor).cursor(), HiveReturnExecutionAuthority.current(state, parent.id(), actor)));
        }
        var before = state.hiveColony().mobilizations().get(parent.id());
        var unfinished = before.returnAssembly().orElseThrow().members().entrySet().stream()
                .filter(entry -> !entry.getValue().arrived()).map(java.util.Map.Entry::getKey).toList();
        assertEquals(1, unfinished.size());
        var finalWalker = unfinished.getFirst();
        assertTrue(before.returnAssembly().orElseThrow().members().entrySet().stream()
                .allMatch(entry -> entry.getKey().equals(finalWalker) || entry.getValue().arrived()));
        state = ModeledActorBodyFacts.present(state, finalWalker);
        state = ModeledActorBodyFacts.died(state, finalWalker, state.actorLocations().get(finalWalker).body(), "last-return-casualty", 10_000L);
        assertEquals(HiveMobilizationStatus.COMPLETED, state.hiveColony().mobilizations().get(parent.id()).status());
        for (var actor : before.returnAssembly().orElseThrow().members().keySet())
            assertTrue(state.actorExecutions().actors().get(actor).current().isEmpty(), "no terminal parent can retain runnable participant authority");
        assertTrue(HiveMobilizationProcess.planReturnProgress(state, HiveMobilizationProcess.returnProgress(parent.id(), 10_001L)).isEmpty());
        assertEquals(state, new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(state)));
    }

    private static FrontierWorldState returningState() {
        var departed = depart(assemble(fixture()));
        var assault = departed.strategicPlans().settlementAssaults().values().stream().findFirst().orElseThrow();
        return HiveSettlementAssaultProcess.reduceResolved(departed, departed.bootstrap().hive().id(),
                HiveSettlementAssaultProcess.resolution(departed, assault, SettlementAssaultOutcome.ABORTED));
    }

    @Test void oneRetainedParentSurvivesAssemblyTravelHotContactRestartAndReturn() {
        // This lifecycle fixture uses the east nest's adjacent settlement. Crossing
        // other settlements' private fabric is a separate strategic-navigation concern.
        FrontierWorldState state = depart(assemble(fixture(TerrainSurfacePlan.uniform(63), 11)));
        HiveMobilization parent = state.hiveColony().mobilizations().values().stream().findFirst().orElseThrow();
        SettlementAssault assault = state.strategicPlans().settlementAssaults().values().stream().findFirst().orElseThrow();
        SubjectId hive = state.bootstrap().hive().id();
        assertEquals(parent.expeditionId(), assault.expeditionId());
        assertEquals(parent.memberIds(), assault.attackerIds(), "assembly hands the exact retained group to its one parent child");
        var combatGroup = SettlementAssaultExecutionAuthority.current(state, assault);
        FrontierWorldState admittedBattle = state;
        var firstCombatExecution = combatGroup.members().getFirst();
        assertThrows(IllegalArgumentException.class, () -> admittedBattle.withChanges(FrontierWorldStateUpdate.begin()
                .actorExecutions(admittedBattle.actorExecutions().finish(firstCombatExecution))),
                "a retained combat participant cannot lose its owner independently of battle outcome");
        var staleCombatGroup = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionGroup(combatGroup.members().stream()
                .map(id -> new io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId(
                        id.actorId(), id.activityKind(), id.activityOwnerId(), id.generation() + 1)).toList());
        var admittedAssault = assault;
        var partialCombatGroup = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionGroup(List.of(firstCombatExecution));
        assertThrows(IllegalArgumentException.class, () -> HiveSettlementAssaultProcess.reduceAdvanced(admittedBattle, hive,
                new SettlementAssaultAttackerAdvanced(admittedAssault.id(), admittedAssault.overseerId(),
                        ExpeditionMarchStep.capture(admittedAssault.march()), partialCombatGroup)),
                "a single participant cannot grant motion to the whole combat formation");
        assertThrows(IllegalArgumentException.class, () -> HiveSettlementAssaultProcess.reduceAdvanced(admittedBattle, hive,
                new SettlementAssaultAttackerAdvanced(admittedAssault.id(), admittedAssault.overseerId(),
                        ExpeditionMarchStep.capture(admittedAssault.march()), staleCombatGroup)));

        while (!assault.allAttackersAtBattlefield()) {
            state = HiveSettlementAssaultProcess.reduceAdvanced(state, hive,
                    new SettlementAssaultAttackerAdvanced(assault.id(), assault.overseerId(), ExpeditionMarchStep.capture(assault.march()), io.farfrontier.palemirror.frontier.v3.model.SettlementAssaultExecutionAuthority.current(state, assault)));
            assault = state.strategicPlans().settlementAssaults().get(assault.id());
        }
        state = HiveSettlementAssaultProcess.reduceTransition(state, hive,
                new SettlementAssaultTransition(assault.id(), SettlementAssaultStatus.WAITING_FOR_BATTLE, io.farfrontier.palemirror.frontier.v3.model.SettlementAssaultExecutionAuthority.current(state, assault)));
        state = HiveSettlementAssaultProcess.reduceTransition(state, hive,
                new SettlementAssaultTransition(assault.id(), SettlementAssaultStatus.COLD_COMBAT, io.farfrontier.palemirror.frontier.v3.model.SettlementAssaultExecutionAuthority.current(state, assault)));
        assault = state.strategicPlans().settlementAssaults().get(assault.id());

        SubjectId assaultId = assault.id();
        SettlementAssaultSceneCandidate candidate = state.coldSettlementAssaultSceneCandidates().stream()
                .filter(value -> value.assaultId().equals(assaultId)).findFirst().orElseThrow();
        SceneLeaseId leaseId = new SceneLeaseId("lease:integrated-expedition-parent");
        var worldId = state.bootstrap().worldId();
        List<SceneMember> members = candidate.memberPositions().keySet().stream().sorted()
                .map(actor -> new SceneMember(actor, SceneLease.deterministicEntityId(worldId, leaseId, actor))).toList();
        SceneLease lease = SceneLease.forCause(leaseId, worldId, new SettlementAssaultSceneCause(assault.id(), assault.settlementId()),
                candidate.handoffPosition(), new SimInstant(900L), 9L, SceneLeaseStatus.PREPARED, members, Set.of(), Optional.empty());
        state = state.prepareSceneLease(lease);
        for (var sceneMember : members) state = ModeledActorBodyFacts.present(state, sceneMember.actorId());
        state = state.transitionSceneLease(leaseId, SceneLeaseStatus.HOT);
        SubjectId attacker = assault.combatantAttackerIds().stream().sorted().findFirst().orElseThrow();
        SubjectId defender = assault.defenderIds().stream().sorted().findFirst().orElseThrow();
        SubjectId cause = SettlementAssaultCauseIdentity.strike(assault.id(), attacker, assault.nextStrikeEpoch());
        PhysicalIntent intent = new PhysicalIntent(SettlementAssaultStrikeReceiptBinding.intentId(state, lease, cause), PhysicalIntentKind.SCENE_STRIKE,
                PhysicalIntentStatus.PREPARED, cause, io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentRoleBinding.assaultSceneStrike(attacker, defender, lease.id(), lease.revision()), new
                        FixedPosition(FixedScalar.ZERO, FixedScalar.ZERO, FixedScalar.ZERO),
                0, io.farfrontier.palemirror.frontier.v3.api.PhysicalPostcondition.SCENE_STRIKE_OBSERVED,
                io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentLifecycleOwner.SETTLEMENT_ASSAULT);
        state = io.farfrontier.palemirror.frontier.v3.process.PhysicalIntentLifecycleFixture.prepare(state, hive, intent);
        state = io.farfrontier.palemirror.frontier.v3.process.PhysicalIntentLifecycleFixture.transition(state, hive, intent, PhysicalIntentStatus.RUNNING, Optional.empty());
        state = io.farfrontier.palemirror.frontier.v3.process.PhysicalIntentLifecycleFixture.transition(state, hive, intent, PhysicalIntentStatus.CONFIRMED,
                Optional.of(new SceneStrikeObservation(new PhysicalObservationId("observation:integrated-expedition-parent"), intent.id(), attacker,
                        defender, FixedScalar.whole(20), FixedScalar.whole(18))));
        FrontierWorldState draining = state.transitionSceneLease(leaseId, SceneLeaseStatus.DRAINING);
        state = draining.releaseSceneLease(leaseId, members.stream()
                .map(member -> new SceneMemberPosition(member.actorId(), draining.actorLocations().get(member.actorId()).body(),
                        draining.actorLocations().get(member.actorId()).condition().health())).toList());
        // Pure fixture models the adapter's separate exact physical-departure receipts.
        // Closing a scene by itself must not prove that its bodies left Minecraft.
        for (var member : members)
            state = ActorBodyAuthority.released(state, ActorBodyAuthority.current(state, member.actorId()));
        state = new FrontierWorldStateCodec(state.bootstrap()).decode(new FrontierWorldStateCodec(state.bootstrap()).encode(state));
        assault = state.strategicPlans().settlementAssaults().get(assault.id());
        assertEquals(parent.expeditionId(), assault.expeditionId());
        assertEquals(parent.memberIds(), state.hiveColony().mobilizations().get(parent.id()).memberIds());
        assertEquals(SettlementAssaultStatus.COLD_COMBAT, assault.status(), "the HOT receipt returns to the same COLD child rather than replacing it");

        var resolution = HiveSettlementAssaultProcess.resolution(state, assault, SettlementAssaultOutcome.ABORTED);
        var returnAdmission = assertInstanceOf(HiveReturnAdmission.Returning.class, resolution.returnAdmission());
        var codecs = FrontierWorldRuntimeDefinition.payloadCodecs();
        byte[] resolvedBytes = codecs.encode(resolution);
        assertEquals(resolution, codecs.decode(resolution.type(), resolvedBytes));
        assertThrows(IllegalArgumentException.class, () -> codecs.decode(resolution.type(),
                java.util.Arrays.copyOf(resolvedBytes, resolvedBytes.length - 1)));
        FrontierWorldState beforeReturn = state;
        assertThrows(IllegalArgumentException.class, () -> HiveSettlementAssaultProcess.reduceResolved(beforeReturn, hive,
                new SettlementAssaultResolved(resolution.assaultId(), resolution.outcome(), new HiveReturnAdmission.Independent(), resolution.executions())),
                "resolution cannot forget its exact hive parent");
        state = HiveSettlementAssaultProcess.reduceResolved(state, hive, resolution);
        state = new FrontierWorldStateCodec(state.bootstrap()).decode(new FrontierWorldStateCodec(state.bootstrap()).encode(state));
        HiveMobilization returning = state.hiveColony().mobilizations().get(parent.id());
        assertEquals(HiveMobilizationStatus.RETURNING, returning.status());
        assertEquals(parent.expeditionId(), returning.expeditionId());
        assertTrue(state.actorExecutions().current(io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.SETTLEMENT_ASSAULT).isEmpty(),
                "battle outcome releases defenders and replaces surviving attackers in one closed update");
        returnAdmission.executions().requireCurrent(state.actorExecutions());
        FrontierWorldState retainedReturn = state;
        var firstExecution = returnAdmission.executions().members().getFirst();
        assertThrows(IllegalArgumentException.class, () -> retainedReturn.withChanges(FrontierWorldStateUpdate.begin()
                .actorExecutions(retainedReturn.actorExecutions().finish(firstExecution))),
                "a survivor cannot lose its declared return authority independently of its parent");
        var staleExecution = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId(
                firstExecution.actorId(), firstExecution.activityKind(), firstExecution.activityOwnerId(), firstExecution.generation() + 1);
        int retainedCursor = returning.returnAssembly().orElseThrow().members().get(firstExecution.actorId()).cursor();
        assertThrows(IllegalArgumentException.class, () -> HiveMobilizationProcess.reduceReturnAdvanced(retainedReturn, hive,
                new HiveMobilizationReturnAdvanced(parent.id(), firstExecution.actorId(), retainedCursor, staleExecution)));
        while (state.hiveColony().mobilizations().get(parent.id()).status() == HiveMobilizationStatus.RETURNING) {
            HiveMobilization current = state.hiveColony().mobilizations().get(parent.id());
            SubjectId actor = current.returnAssembly().orElseThrow().safeAdvances().getFirst();
            HiveTaskAssembly.Member member = current.returnAssembly().orElseThrow().members().get(actor);
            state = HiveMobilizationProcess.reduceReturnAdvanced(state, hive, new HiveMobilizationReturnAdvanced(parent.id(), actor, member.cursor(), HiveReturnExecutionAuthority.current(state, parent.id(), actor)));
        }
        assertEquals(HiveMobilizationStatus.COMPLETED, state.hiveColony().mobilizations().get(parent.id()).status());
        FrontierWorldState completed = state;
        assertTrue(parent.memberIds().stream().allMatch(actor -> completed.hiveColony().bioformLifecycles().get(actor).phase() == BioformLifecyclePhase.ACTIVE));
        assertTrue(returnAdmission.executions().members().stream().noneMatch(id ->
                completed.actorExecutions().current(id.activityKind()).containsKey(id.actorId())),
                "the terminal home arrival retires the whole exact group without retiring the actors");
    }

    @Test void registeredPhysicalReleaseCommandAdmitsTheExactWakingGroup() {
        Fixture fixture = fixture();
        List<ProposedEvent> planned = HiveSettlementAssaultProcess.planStart(fixture.state(),
                HiveSettlementAssaultProcess.start(fixture.task(), fixture.sighting(), 200L));
        FrontierWorldState state = StrategicObjectiveProcess.reduceTaskTransition(fixture.state(), fixture.hive(),
                assertInstanceOf(StrategicTaskTransition.class, planned.getFirst().payload()));
        HiveMobilizationStarted started = assertInstanceOf(HiveMobilizationStarted.class, planned.get(1).payload());
        state = HiveMobilizationProcess.reduceStarted(state, fixture.hive(), started);
        CommandId commandId = new CommandId("command:hive-mobilization-release");

        CommandPlan plan = FrontierWorldRuntimeDefinition.planCommand(state, new FrontierCommand(1, commandId,
                state.bootstrap().worldId(), Revision.ZERO, new SimInstant(200L), FrontierWorldRuntimeDefinition.PHYSICAL_EXECUTOR,
                CauseChain.root(commandId), new HiveMobilizationReleaseStarted(started.mobilization().id())));

        assertInstanceOf(CommandPlan.Accepted.class, plan);
    }

    @Test void registeredPhysicalAssemblyArrivalAdmitsOnlyTheExactHotCursor() {
        Mobilized assembled = assemble(fixture());
        HiveMobilization mobilization = assembled.mobilization();
        SubjectId actorId = mobilization.assembly().orElseThrow().safeAdvances().getFirst();
        HiveTaskAssembly.Member member = mobilization.assembly().orElseThrow().members().get(actorId);
        AmbientActorLease lease = new AmbientActorLease(actorId, assembled.state().actorLocations().get(actorId).body(),
                new SimInstant(300L), 1L, AmbientLeaseStatus.HOT, AmbientGoalKind.HIVE_TASK_ASSEMBLY,
                member.nextSurface().standingBody());
        FrontierWorldState hot = ModeledActorBodyFacts.inspected(ModeledActorBodyFacts.present(assembled.state(), actorId),
                actorId, member.nextSurface().standingBody()).withChanges(FrontierWorldStateUpdate.begin().ambientLeases(java.util.Map.of(actorId, lease)));
        CommandId commandId = new CommandId("command:hive-mobilization-assembly-arrival");
        HiveMobilizationAssemblyAdvanced arrival = new HiveMobilizationAssemblyAdvanced(mobilization.id(), actorId,
                HiveTraversalStep.hot(member, ActorBodyAuthority.current(hot, actorId), lease.revision()),
                HiveAssemblyExecutionAuthority.current(hot, mobilization.id(), actorId));
        var codecs = FrontierWorldRuntimeDefinition.payloadCodecs();
        assertEquals(arrival, codecs.decode(arrival.type(), codecs.encode(arrival)));
        var body = ActorBodyAuthority.current(hot, actorId);
        var staleBody = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId(actorId, body.physicalEpoch() + 1);
        assertThrows(IllegalArgumentException.class, () -> HiveMobilizationProcess.reduceAssemblyAdvanced(hot, mobilization.hiveId(),
                new HiveMobilizationAssemblyAdvanced(mobilization.id(), actorId, HiveTraversalStep.hot(member, staleBody, lease.revision()), arrival.execution())));
        assertThrows(IllegalArgumentException.class, () -> HiveMobilizationProcess.reduceAssemblyAdvanced(hot, mobilization.hiveId(),
                new HiveMobilizationAssemblyAdvanced(mobilization.id(), actorId, HiveTraversalStep.hot(member, body, lease.revision() + 1), arrival.execution())));

        CommandPlan accepted = FrontierWorldRuntimeDefinition.planCommand(hot, new FrontierCommand(1, commandId,
                hot.bootstrap().worldId(), Revision.ZERO, new SimInstant(300L), FrontierWorldRuntimeDefinition.PHYSICAL_EXECUTOR,
                CauseChain.root(commandId), arrival));
        assertInstanceOf(CommandPlan.Accepted.class, accepted,
                "the registered physical executor may commit only its retained HOT assembly cursor");

        CommandId staleId = new CommandId("command:hive-mobilization-assembly-arrival-stale");
        CommandPlan rejected = FrontierWorldRuntimeDefinition.planCommand(hot, new FrontierCommand(1, staleId,
                hot.bootstrap().worldId(), Revision.ZERO, new SimInstant(300L), FrontierWorldRuntimeDefinition.PHYSICAL_EXECUTOR,
                CauseChain.root(staleId), new HiveMobilizationAssemblyAdvanced(mobilization.id(), actorId, member.cursor() + 1, arrival.execution())));
        assertInstanceOf(CommandPlan.Rejected.class, rejected,
                "a physical executor cannot invent a later assembly cursor without observed arrival");
        var execution = arrival.execution();
        var staleExecution = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId(
                actorId, execution.activityKind(), mobilization.id(), execution.generation() + 1L);
        CommandPlan staleAuthority = FrontierWorldRuntimeDefinition.planCommand(hot, new FrontierCommand(1, staleId,
                hot.bootstrap().worldId(), Revision.ZERO, new SimInstant(300L), FrontierWorldRuntimeDefinition.PHYSICAL_EXECUTOR,
                CauseChain.root(staleId), new HiveMobilizationAssemblyAdvanced(mobilization.id(), actorId, member.cursor(), staleExecution)));
        assertInstanceOf(CommandPlan.Rejected.class, staleAuthority);
        assertThrows(IllegalArgumentException.class, () -> hot.withChanges(FrontierWorldStateUpdate.begin()
                .actorExecutions(hot.actorExecutions().finish(execution))),
                "a released member cannot lose its assembly owner independently of the hive transition");
    }

    @Test void remoteAssaultRequiresOneExactDormantOverseerAndRejectsAnImpostorController() {
        Fixture fixture = fixture();
        List<ProposedEvent> planned = HiveSettlementAssaultProcess.planStart(fixture.state(),
                HiveSettlementAssaultProcess.start(fixture.task(), fixture.sighting(), 200L));
        HiveMobilization valid = assertInstanceOf(HiveMobilizationStarted.class, planned.get(1).payload()).mobilization();

        assertEquals(new SubjectId("bioform:east-23"), valid.overseerId());
        Bioform controller = fixture.state().bootstrap().hive().bioforms().stream()
                .filter(value -> value.id().equals(valid.overseerId())).findFirst().orElseThrow();
        assertTrue(controller.isOverseer());
        assertTrue(valid.memberIds().contains(valid.overseerId()));

        FrontierWorldState active = StrategicObjectiveProcess.reduceTaskTransition(fixture.state(), fixture.hive(),
                assertInstanceOf(StrategicTaskTransition.class, planned.getFirst().payload()));
        HiveMobilization impostor = new HiveMobilization(valid.id(), valid.hiveId(), valid.nestId(), valid.taskId(), valid.sighting(),
                valid.memberIds().getFirst(), valid.memberIds(), valid.releasedMemberIds(), valid.releasingMemberId(), valid.status(), valid.conflictReason(), valid.startedAt());
        assertThrows(IllegalArgumentException.class, () -> HiveMobilizationProcess.reduceStarted(active, fixture.hive(), new HiveMobilizationStarted(impostor)),
                "canonical validation must reject a breach member masquerading as a remote controller");
    }

    @Test void remoteAssaultAdmitsOnlyTheExactSubordinateWeightItsOverseerCanCommand() {
        Fixture fixture = fixture();
        List<ProposedEvent> planned = HiveSettlementAssaultProcess.planStart(fixture.state(),
                HiveSettlementAssaultProcess.start(fixture.task(), fixture.sighting(), 200L));
        HiveMobilization valid = assertInstanceOf(HiveMobilizationStarted.class, planned.get(1).payload()).mobilization();
        java.util.Map<SubjectId, Bioform> bioforms = fixture.state().bootstrap().hive().bioforms().stream()
                .collect(java.util.stream.Collectors.toUnmodifiableMap(Bioform::id, value -> value));

        assertEquals(6, HiveCommandCapacity.usedCapacity(fixture.state().bootstrap().ruleset(), valid.overseerId(), valid.memberIds(), bioforms));
        assertTrue(HiveCommandCapacity.admits(fixture.state().bootstrap().ruleset(), valid.overseerId(), valid.memberIds(), bioforms));

        SubjectId extra = fixture.state().bootstrap().hive().bioforms().stream().filter(value -> value.nestId().equals(valid.nestId()))
                .filter(value -> fixture.state().hiveColony().bioformLifecycles().get(value.id()).phase() == BioformLifecyclePhase.DORMANT)
                .map(Bioform::id).filter(id -> !valid.memberIds().contains(id)).findFirst().orElseThrow();
        java.util.List<SubjectId> overloadedMembers = new java.util.ArrayList<>(valid.memberIds());
        overloadedMembers.add(extra);
        HiveMobilization overloaded = new HiveMobilization(valid.id(), valid.hiveId(), valid.nestId(), valid.taskId(), valid.sighting(),
                valid.overseerId(), overloadedMembers, valid.status(), valid.startedAt());
        FrontierWorldState active = StrategicObjectiveProcess.reduceTaskTransition(fixture.state(), fixture.hive(),
                assertInstanceOf(StrategicTaskTransition.class, planned.getFirst().payload()));

        assertFalse(HiveCommandCapacity.admits(active.bootstrap().ruleset(), overloaded.overseerId(), overloaded.memberIds(), bioforms));
        assertThrows(IllegalArgumentException.class, () -> HiveMobilizationProcess.reduceStarted(active, fixture.hive(), new HiveMobilizationStarted(overloaded)),
                "a forged fifth subordinate must not bypass the exact Overseer capacity");
    }

    @Test void assaultTaskWakesOnlyExactDormantMembersThenAdmitsTheWholeObservedGroupWithoutASyntheticBody() {
        Fixture fixture = fixture();
        List<ProposedEvent> planned = HiveSettlementAssaultProcess.planStart(fixture.state(),
                HiveSettlementAssaultProcess.start(fixture.task(), fixture.sighting(), 200L));
        assertEquals(2, planned.size());
        StrategicTaskTransition active = assertInstanceOf(StrategicTaskTransition.class, planned.getFirst().payload());
        HiveMobilizationStarted started = assertInstanceOf(HiveMobilizationStarted.class, planned.get(1).payload());

        FrontierWorldState state = StrategicObjectiveProcess.reduceTaskTransition(fixture.state(), fixture.hive(), active);
        state = HiveMobilizationProcess.reduceStarted(state, fixture.hive(), started);
        HiveMobilization mobilization = state.hiveColony().mobilizations().get(started.mobilization().id());
        assertEquals(HiveMobilizationStatus.WAKING, mobilization.status());
        FrontierWorldState waking = state;
        assertTrue(mobilization.memberIds().stream().allMatch(member -> waking.hiveColony().bioformLifecycles().get(member).phase() == BioformLifecyclePhase.WAKING));
        SubjectId first = mobilization.memberIds().getFirst();
        HiveCocoonSlot firstSlot = waking.hiveColony().bioformLifecycles().get(first).homeSlot().orElseThrow();
        HiveOrgan firstHibernaculum = waking.bootstrap().hive().organs().stream()
                .filter(organ -> organ.id().equals(firstSlot.hibernaculumId())).findFirst().orElseThrow();
        GrayboxCell retainedCocoon = FrontierGrayboxPlan.compileStructuralBaseline(waking).cells()
                .get(HiveCocoonPlan.cocoonCell(firstHibernaculum, firstSlot));
        assertEquals(first, retainedCocoon.ownerId(), "task selection keeps the same physical cocoon until its release receipt");
        assertEquals(GrayboxSemanticPart.COCOON, retainedCocoon.semanticPart());
        assertFalse(FrontierGrayboxPlan.structuralInput(fixture.state()).equals(FrontierGrayboxPlan.structuralInput(waking)),
                "a waking cocoon changes the retained structural projection input so a naturally loaded projector cannot keep a stale plan");
        assertThrows(IllegalArgumentException.class, () -> AmbientActorProcess.nextLease(waking, first,
                new io.farfrontier.palemirror.frontier.v3.api.SimInstant(201L)), "unconfirmed waking must not create an ambient body");

        state = HiveMobilizationProcess.reduceReleaseStarted(state, fixture.hive(), new HiveMobilizationReleaseStarted(mobilization.id()));
        HiveMobilization releasing = state.hiveColony().mobilizations().get(mobilization.id());
        assertEquals(Optional.of(first), releasing.releasingMemberId());
        state = HiveMobilizationProcess.reduceCocoonReleased(state, fixture.hive(), new HiveMobilizationCocoonReleased(mobilization.id(), first, HiveAssemblyExecutionAuthority.admission(state, mobilization.id(), first)));

        HiveMobilization after = state.hiveColony().mobilizations().get(mobilization.id());
        assertEquals(HiveMobilizationStatus.WAKING, after.status(), "the next exact cocoon remains a separate durable effect");
        assertEquals(List.of(first), after.releasedMemberIds());
        var releaseReceipt = new HiveMobilizationCocoonReleased(mobilization.id(), first,
                HiveAssemblyExecutionAuthority.current(state, mobilization.id(), first));
        var codecs = FrontierWorldRuntimeDefinition.payloadCodecs();
        byte[] receiptBytes = codecs.encode(releaseReceipt);
        assertEquals(releaseReceipt, codecs.decode(releaseReceipt.type(), receiptBytes));
        assertThrows(IllegalArgumentException.class, () -> codecs.decode(releaseReceipt.type(),
                java.util.Arrays.copyOf(receiptBytes, receiptBytes.length - 1)));
        assertEquals(BioformLifecyclePhase.ASSEMBLING, state.hiveColony().bioformLifecycles().get(first).phase());
        FrontierWorldState partial = state;
        assertThrows(IllegalArgumentException.class, () -> AmbientActorProcess.nextLease(partial, first,
                new io.farfrontier.palemirror.frontier.v3.api.SimInstant(202L)), "one confirmed member must wait for the exact group");
        assertFalse(HivePhysiologySupport.permitsAmbientLease(state, after.memberIds().get(1)),
                "the next waking cocoon remains physically closed until its own confirmation");

        for (int index = 1; index < after.memberIds().size(); index++) {
            state = HiveMobilizationProcess.reduceReleaseStarted(state, fixture.hive(), new HiveMobilizationReleaseStarted(after.id()));
            SubjectId member = after.memberIds().get(index);
            state = HiveMobilizationProcess.reduceCocoonReleased(state, fixture.hive(), new HiveMobilizationCocoonReleased(after.id(), member, HiveAssemblyExecutionAuthority.admission(state, after.id(), member)));
        }
        HiveMobilization assembled = state.hiveColony().mobilizations().get(after.id());
        assertEquals(HiveMobilizationStatus.ASSEMBLING, assembled.status());
        HiveTaskAssembly assembly = assembled.assembly().orElseThrow();
        assertEquals(assembled.memberIds(), assembly.members().keySet().stream()
                .sorted(java.util.Comparator.comparingInt(assembled.memberIds()::indexOf)).toList(),
                "assembly retains the same exact group rather than reselecting ambient bioforms");
        assertTrue(assembly.members().values().stream().allMatch(member -> member.topology().edges().stream()
                .allMatch(edge -> edge.kind() == TraversalKind.GROUND_BIOFORM
                        && edge.capabilities().equals(java.util.Set.of(TraversalCapability.GROUND_BIOFORM)))),
                "every retained assembly edge is a distinct bioform topology, not a pedestrian or fixed-coordinate shortcut");
        FrontierWorldState assembledState = state;
        assertTrue(assembled.memberIds().stream().allMatch(member -> HivePhysiologySupport.permitsAmbientLease(assembledState, member)));
        assertTrue(assembled.memberIds().stream().noneMatch(member -> HivePhysiologySupport.availableForIndependentOperation(assembledState, member)),
                "the assembled group remains owned by its original task until its later departure boundary");
        assertTrue(AmbientActorProcess.nextLease(state, first, new io.farfrontier.palemirror.frontier.v3.api.SimInstant(203L)).actorId().equals(first));
        assertEquals(state, new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(state)));
    }

    @Test void finalAssemblyRetainsASurveyedNonFlatGanglionApproach() {
        Mobilized flat = start(fixture());
        SurfaceAnchor raisedStage = HiveAssemblyPortPlan.compile(flat.state().bootstrap(), flat.state().hiveColony(), flat.mobilization())
                .memberStagingSurfaces().get(flat.mobilization().memberIds().getFirst());
        TerrainSurfacePlan steppedTerrain = TerrainSurfacePlan.uniform(63)
                .withSurveyedSupport(raisedStage.x(), raisedStage.z(), 64);

        Mobilized assembled = assemble(fixture(steppedTerrain));
        HiveTaskAssembly plan = assembled.mobilization().assembly().orElseThrow();
        HiveTaskAssembly.Member first = plan.members().get(assembled.mobilization().memberIds().getFirst());

        assertEquals(64, first.destinationSurface().y(), "the semantic Ganglion port consumes its surveyed terrain datum");
        assertTrue(first.topology().edges().stream().anyMatch(edge -> edge.grade() == 1),
                "a retained bioform topology must include the surveyed one-block approach rather than flattening or teleporting it");
        assertTrue(first.topology().edges().stream().allMatch(edge -> edge.grade() <= 1
                        && edge.kind() == TraversalKind.GROUND_BIOFORM
                        && edge.traversableBy(TraversalCapability.GROUND_BIOFORM)),
                "the non-flat approach remains a bounded open bioform topology");
    }

    @Test void coldAssemblyProgressAdvancesOnlyOneRetainedCursorAndNeverReplaysIt() {
        Mobilized assembled = assemble(fixture());
        HiveMobilization mobilization = assembled.mobilization();
        HiveTaskAssembly initial = mobilization.assembly().orElseThrow();
        SubjectId advancing = initial.safeAdvances().getFirst();
        ScheduledAction action = HiveMobilizationProcess.assemblyProgress(mobilization.id(), 300L);

        List<ProposedEvent> planned = HiveMobilizationProcess.planAssemblyProgress(assembled.state(), action);
        HiveMobilizationAssemblyAdvanced advanced = assertInstanceOf(HiveMobilizationAssemblyAdvanced.class, planned.getFirst().payload());
        assertEquals(advancing, advanced.bioformId());
        assertEquals(advanced, FrontierWorldRuntimeDefinition.payloadCodecs().decode(advanced.type(),
                FrontierWorldRuntimeDefinition.payloadCodecs().encode(advanced)), "the exact expected cursor must survive WAL replay");
        assertTrue(planned.stream().anyMatch(event -> event.payload() instanceof io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect.Created),
                "an incomplete task receives only its next retained COLD clock");

        FrontierWorldState progressed = HiveMobilizationProcess.reduceAssemblyAdvanced(assembled.state(), assembled.state().bootstrap().hive().id(), advanced);
        HiveTaskAssembly next = progressed.hiveColony().mobilizations().get(mobilization.id()).assembly().orElseThrow();
        assertEquals(initial.members().get(advancing).cursor() + 1, next.members().get(advancing).cursor());
        assertEquals(next.members().get(advancing).currentSurface(), progressed.actorLocations().get(advancing).supportingSurface());
        assertEquals(initial.members().size(), next.members().size(), "the COLD clock cannot replace or reselect a group member");
        assertThrows(IllegalArgumentException.class, () -> HiveMobilizationProcess.reduceAssemblyAdvanced(progressed,
                progressed.bootstrap().hive().id(), advanced), "a stale event may not replay the same retained edge");
        assertEquals(progressed, new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(progressed)));
    }

    @Test void completeAssemblyAtomicallyTransfersTheSameRosterAndOverseerToItsAssault() {
        Mobilized assembled = assemble(fixture());
        HiveMobilization initial = assembled.mobilization();
        SubjectId hive = assembled.state().bootstrap().hive().id();

        FrontierWorldState state = assembled.state();
        HiveMobilizationDeparted departedEvent = null;
        SettlementAssault started = null;
        HiveTaskAssembly finalAssembly = null;
        FrontierWorldState completeStaging = null;
        for (int step = 0; step < 256; step++) {
            HiveMobilization current = state.hiveColony().mobilizations().get(initial.id());
            List<ProposedEvent> planned = HiveMobilizationProcess.planAssemblyProgress(state,
                    HiveMobilizationProcess.assemblyProgress(initial.id(), 300L + step * 20L));
            HiveMobilizationAssemblyAdvanced advanced = assertInstanceOf(HiveMobilizationAssemblyAdvanced.class, planned.getFirst().payload());
            state = HiveMobilizationProcess.reduceAssemblyAdvanced(state, hive, advanced);
            if (!state.hiveColony().mobilizations().get(initial.id()).assembly().orElseThrow().complete()) continue;
            finalAssembly = state.hiveColony().mobilizations().get(initial.id()).assembly().orElseThrow();
            completeStaging = state;
            HiveMobilizationDeparted departed = planned.stream().map(ProposedEvent::payload)
                    .filter(HiveMobilizationDeparted.class::isInstance).map(HiveMobilizationDeparted.class::cast).findFirst().orElseThrow();
            started = departed.assault();
            departedEvent = departed;
            assertEquals(initial.expeditionId(), started.expeditionId(),
                    "cocoon assembly and the admitted assault retain one expedition parent identity");
            assertEquals(initial.memberIds(), started.attackerIds(), "departure must not reselect nearby forms");
            assertEquals(initial.overseerId(), started.overseerId(), "the retained controller must cross the operation boundary");
            assertEquals(finalAssembly.members().entrySet().stream().collect(java.util.stream.Collectors.toMap(
                    java.util.Map.Entry::getKey, entry -> entry.getValue().destinationSurface().support())),
                    started.attackers().stream().collect(java.util.stream.Collectors.toMap(SettlementAssaultAttacker::actorId,
                            attacker -> attacker.route().getFirst())), "every assault route begins at its exact retained staging surface");
            state = HiveMobilizationProcess.reduceDeparted(state, hive, departed);
            break;
        }
        assertTrue(finalAssembly != null && started != null && departedEvent != null && completeStaging != null,
                "the bounded exact assembly must reach one departure transition");
        HiveMobilizationDeparted exactDeparture = departedEvent;
        var departureCodecs = FrontierWorldRuntimeDefinition.payloadCodecs();
        byte[] departureBytes = departureCodecs.encode(exactDeparture);
        assertEquals(exactDeparture, departureCodecs.decode(exactDeparture.type(), departureBytes));
        assertThrows(IllegalArgumentException.class, () -> departureCodecs.decode(exactDeparture.type(),
                java.util.Arrays.copyOf(departureBytes, departureBytes.length - 1)),
                "the successor combat authority is mandatory in the durable departure payload");
        SettlementAssault exactAssault = started;
        FrontierWorldState exactStaging = completeStaging;
        assertThrows(IllegalArgumentException.class, () -> HiveMobilizationProcess.reduceDeparted(assembled.state(), hive, exactDeparture),
                "an incomplete group may not forge a departure");
        SettlementAssault tamperedAssault = new SettlementAssault(exactAssault.id(), exactAssault.taskId(), exactAssault.hiveId(),
                exactAssault.sighting(), exactAssault.overseerId(), exactAssault.attackers(), exactAssault.defenderUnit(),
                SettlementAssaultStatus.WAITING_FOR_BATTLE, exactAssault.nextStrikeEpoch(), exactAssault.outcome());
        assertThrows(IllegalArgumentException.class, () -> HiveMobilizationProcess.reduceDeparted(exactStaging,
                hive, new HiveMobilizationDeparted(initial.id(), tamperedAssault, exactDeparture.executions(), exactDeparture.assaultExecutions())),
                "a durable departure payload may not alter its deterministic initial assault state");
        HiveMobilization departed = state.hiveColony().mobilizations().get(initial.id());
        assertEquals(HiveMobilizationStatus.DEPARTED, departed.status());
        assertFalse(departed.status().terminal(), "child hand-off is not parent completion");
        assertEquals(HiveMobilizationStatus.COMPLETED, departed.complete().status());
        assertTrue(departed.complete().status().terminal());
        assertEquals(started, state.strategicPlans().settlementAssaults().get(started.id()));
        FrontierWorldState departedState = state;
        assertTrue(initial.memberIds().stream().allMatch(member -> departedState.hiveColony().bioformLifecycles().get(member).phase()
                == BioformLifecyclePhase.ACTIVE && !HivePhysiologySupport.availableForIndependentOperation(departedState, member)),
                "the same materialized organisms become active only after their completed exact transfer, while the live parent retains their operation custody");
        assertTrue(initial.memberIds().stream().allMatch(member -> departedState.ambientLeases().get(member) == null
                || departedState.ambientLeases().get(member).status() == AmbientLeaseStatus.CLOSED),
                "the operation hand-off must close only its obsolete assembly HOT authority");
        assertTrue(initial.memberIds().stream().allMatch(member -> FrontierSceneAdmission.reservedFromGenericAmbient(departedState, member)),
                "the unresolved COLD assault, rather than a generic patrol, exclusively owns its departed roster");
        AmbientActorLease unrelatedAmbient = AmbientActorProcess.nextLease(departedState, initial.memberIds().getFirst(), new SimInstant(9_999L));
        assertThrows(IllegalArgumentException.class, () -> AmbientLeaseStateProcess.prepare(departedState, unrelatedAmbient),
                "a direct ambient command may not bypass COLD assault custody");
        assertThrows(IllegalArgumentException.class, () -> HiveMobilizationProcess.reduceDeparted(departedState, hive,
                new HiveMobilizationDeparted(initial.id(), exactAssault, exactDeparture.executions(), exactDeparture.assaultExecutions())), "a completed hand-off cannot be replayed");
        assertEquals(departedState, new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(departedState)));
        SubjectId departedTaskId = started.taskId();
        assertThrows(IllegalArgumentException.class, () -> departedState.withStrategicPlans(departedState.strategicPlans()
                .transitionTask(departedTaskId, StrategicTaskStatus.BLOCKED)),
                "a terminal task may not detach itself from its still-unresolved exact assault");
        FrontierWorldState released = HiveSettlementAssaultProcess.reduceResolved(departedState, hive,
                HiveSettlementAssaultProcess.resolution(departedState, exactAssault, SettlementAssaultOutcome.ABORTED));
        HiveMobilization returning = released.hiveColony().mobilizations().get(initial.id());
        assertEquals(HiveMobilizationStatus.RETURNING, returning.status(),
                "a surviving expedition cannot complete merely because its child resolved");
        FrontierWorldState returnStarted = released;
        assertTrue(initial.memberIds().stream().allMatch(member -> returnStarted.hiveColony().bioformLifecycles().get(member).phase()
                        == BioformLifecyclePhase.RETURNING && !HivePhysiologySupport.availableForIndependentOperation(returnStarted, member)),
                "the parent retains every surviving physical identity until its exact return cursor reaches home");
        assertEquals(released, new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(released)),
                "the unfinished exact return remains snapshot-recoverable");
        assertFalse(FrontierSceneAdmission.reserved(released, initial.memberIds().getFirst()));
        AmbientActorLease returnLease = AmbientActorProcess.nextLease(returnStarted, initial.memberIds().getFirst(), new SimInstant(10_000L));
        assertEquals(AmbientGoalKind.HIVE_TASK_RETURN, returnLease.goal(),
                "the ordinary provider receives the parent-owned return goal, not a generic replacement purpose");
        assertThrows(IllegalArgumentException.class, () -> AmbientLeaseStateProcess.prepare(returnStarted,
                new AmbientActorLease(returnLease.actorId(), returnLease.handoffBody(), returnLease.handoffInstant(), returnLease.revision(),
                        AmbientLeaseStatus.PREPARED, AmbientGoalKind.WORK, returnLease.goalBody())),
                "a generic ambient purpose may not bypass retained homeward custody");
        ScheduledAction returnTick = HiveMobilizationProcess.returnProgress(returning.id(), 10_000L);
        List<ProposedEvent> returnEvents = HiveMobilizationProcess.planReturnProgress(returnStarted, returnTick);
        assertInstanceOf(HiveMobilizationReturnAdvanced.class, returnEvents.getFirst().payload(),
                "the ordinary durable scheduler advances one stored homeward edge rather than releasing the roster");
        assertTrue(returnEvents.stream().map(ProposedEvent::payload).anyMatch(io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect.Created.class::isInstance),
                "an unfinished parent schedules the next bounded return edge");
        while (released.hiveColony().mobilizations().get(initial.id()).status() == HiveMobilizationStatus.RETURNING) {
            HiveMobilization current = released.hiveColony().mobilizations().get(initial.id());
            SubjectId advancing = current.returnAssembly().orElseThrow().safeAdvances().getFirst();
            int cursor = current.returnAssembly().orElseThrow().members().get(advancing).cursor();
            released = HiveMobilizationProcess.reduceReturnAdvanced(released, hive,
                    new HiveMobilizationReturnAdvanced(current.id(), advancing, cursor, HiveReturnExecutionAuthority.current(released, current.id(), advancing)));
        }
        assertEquals(HiveMobilizationStatus.COMPLETED, released.hiveColony().mobilizations().get(initial.id()).status());
        FrontierWorldState returned = released;
        assertTrue(initial.memberIds().stream().allMatch(member -> returned.hiveColony().bioformLifecycles().get(member).phase()
                        == BioformLifecyclePhase.ACTIVE), "only the completed retained cursor restores independent custody");
        assertEquals(initial.memberIds().getFirst(), AmbientActorProcess.nextLease(released, initial.memberIds().getFirst(),
                new SimInstant(10_000L)).actorId(), "resolved COLD custody returns the same active identity to ordinary ambient admission");
    }

    @Test void finalHotAssemblyArrivalUsesTheSameAtomicDepartureTransaction() {
        PreFinalAssembly preFinal = preFinalAssembly(assemble(fixture()));
        HiveTaskAssembly.Member member = preFinal.mobilization().assembly().orElseThrow().members().get(preFinal.advancingId());
        AmbientActorLease lease = new AmbientActorLease(preFinal.advancingId(),
                preFinal.state().actorLocations().get(preFinal.advancingId()).body(), new SimInstant(700L), 1L,
                AmbientLeaseStatus.HOT, AmbientGoalKind.HIVE_TASK_ASSEMBLY, member.nextSurface().standingBody());
        FrontierWorldState hot = ModeledActorBodyFacts.inspected(ModeledActorBodyFacts.present(preFinal.state(), preFinal.advancingId()),
                preFinal.advancingId(), member.nextSurface().standingBody()).withChanges(FrontierWorldStateUpdate.begin()
                .ambientLeases(java.util.Map.of(preFinal.advancingId(), lease)));
        CommandId commandId = new CommandId("command:hive-mobilization-final-hot-arrival");

        CommandPlan plan = FrontierWorldRuntimeDefinition.planCommand(hot, new FrontierCommand(1, commandId,
                hot.bootstrap().worldId(), Revision.ZERO, new SimInstant(700L), FrontierWorldRuntimeDefinition.PHYSICAL_EXECUTOR,
                CauseChain.root(commandId), new HiveMobilizationAssemblyAdvanced(preFinal.mobilization().id(), preFinal.advancingId(),
                        HiveTraversalStep.hot(member, ActorBodyAuthority.current(hot, preFinal.advancingId()), lease.revision()), HiveAssemblyExecutionAuthority.current(hot,
                        preFinal.mobilization().id(), preFinal.advancingId()))));

        List<ProposedEvent> events = assertInstanceOf(CommandPlan.Accepted.class, plan).events();
        assertInstanceOf(HiveMobilizationAssemblyAdvanced.class, events.getFirst().payload());
        assertInstanceOf(HiveMobilizationDeparted.class, events.get(1).payload());
        HiveMobilizationDeparted departed = assertInstanceOf(HiveMobilizationDeparted.class, events.get(1).payload());
        SettlementAssault started = departed.assault();
        assertEquals(preFinal.mobilization().memberIds(), started.attackerIds());
        assertEquals(preFinal.mobilization().overseerId(), started.overseerId());

        FrontierWorldState state = HiveMobilizationProcess.reduceAssemblyAdvanced(hot, hot.bootstrap().hive().id(),
                assertInstanceOf(HiveMobilizationAssemblyAdvanced.class, events.getFirst().payload()));
        state = HiveMobilizationProcess.reduceDeparted(state, state.bootstrap().hive().id(),
                departed);
        assertEquals(HiveMobilizationStatus.DEPARTED, state.hiveColony().mobilizations().get(preFinal.mobilization().id()).status());
        assertEquals(started, state.strategicPlans().settlementAssaults().get(started.id()));
        assertEquals(AmbientLeaseStatus.CLOSED, state.ambientLeases().get(preFinal.advancingId()).status(),
                "the observed final HOT cursor may not remain an obsolete assembly lease after departure");
    }

    @Test void finalColdAssemblyConflictsInsteadOfReselectingWhenItsRetainedSightingExpires() {
        PreFinalAssembly preFinal = preFinalAssembly(assemble(fixture()));
        FrontierWorldState stale = preFinal.state().withStrategicPlans(preFinal.state().strategicPlans()
                .withHiveSettlementKnowledge(HiveSettlementKnowledge.empty()));

        List<ProposedEvent> events = HiveMobilizationProcess.planAssemblyProgress(stale,
                HiveMobilizationProcess.assemblyProgress(preFinal.mobilization().id(), 700L));

        HiveMobilizationAssemblyAdvanced advanced = assertInstanceOf(HiveMobilizationAssemblyAdvanced.class, events.getFirst().payload());
        HiveMobilizationConflicted conflicted = assertInstanceOf(HiveMobilizationConflicted.class, events.get(1).payload());
        assertEquals(HiveMobilizationConflictReason.DEPARTURE_UNAVAILABLE, conflicted.reason());
        assertTrue(events.stream().map(ProposedEvent::payload).noneMatch(SettlementAssaultStarted.class::isInstance));
        FrontierWorldState afterAdvance = HiveMobilizationProcess.reduceAssemblyAdvanced(stale, stale.bootstrap().hive().id(), advanced);
        FrontierWorldState afterConflict = HiveMobilizationProcess.reduceConflicted(afterAdvance, afterAdvance.bootstrap().hive().id(), conflicted);
        assertEquals(HiveMobilizationStatus.CONFLICT, afterConflict.hiveColony().mobilizations().get(preFinal.mobilization().id()).status());
        assertTrue(afterConflict.strategicPlans().settlementAssaults().isEmpty(), "stale local knowledge may not be replaced by an ambient re-selection");
    }

    @Test void coldAssemblyProgressWaitsForTheWholeExactGroupToLeaveAmbientHotCustody() {
        Mobilized assembled = assemble(fixture());
        HiveMobilization mobilization = assembled.mobilization();
        SubjectId hotMember = mobilization.memberIds().getFirst();
        java.util.Map<SubjectId, AmbientActorLease> leases = new java.util.LinkedHashMap<>();
        leases.put(hotMember, new AmbientActorLease(hotMember, assembled.state().actorLocations().get(hotMember).body(),
                new SimInstant(300L), 1L, AmbientLeaseStatus.HOT, AmbientGoalKind.WORK,
                assembled.state().actorLocations().get(hotMember).body()));
        FrontierWorldState hot = assembled.state().withChanges(FrontierWorldStateUpdate.begin().ambientLeases(leases));

        List<ProposedEvent> deferred = HiveMobilizationProcess.planAssemblyProgress(hot,
                HiveMobilizationProcess.assemblyProgress(mobilization.id(), 300L));

        assertEquals(1, deferred.size(), "one HOT member defers the whole retained group rather than mixing body authorities");
        assertInstanceOf(io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect.Created.class, deferred.getFirst().payload());
        assertThrows(IllegalArgumentException.class, () -> HiveMobilizationProcess.reduceAssemblyAdvanced(hot,
                hot.bootstrap().hive().id(), new HiveMobilizationAssemblyAdvanced(mobilization.id(), hotMember,
                        mobilization.assembly().orElseThrow().members().get(hotMember).cursor(),
                        HiveAssemblyExecutionAuthority.current(hot, mobilization.id(), hotMember))));
    }

    @Test void lostAssemblyParticipantBlocksTheSameGroupWithoutMovingDeadOrSurvivingBodies() {
        Mobilized assembled = assemble(fixture());
        var mobilization = assembled.mobilization();
        SubjectId lost = mobilization.assembly().orElseThrow().safeAdvances().getFirst();
        var actors = new java.util.LinkedHashMap<>(assembled.state().actorLocations());
        actors.put(lost, actors.get(lost).deadAt(actors.get(lost).body()));
        var state = assembled.state().withChanges(FrontierWorldStateUpdate.begin().actorLocations(actors));
        var member = mobilization.assembly().orElseThrow().members().get(lost);
        assertThrows(IllegalArgumentException.class, () -> HiveMobilizationProcess.reduceAssemblyAdvanced(state,
                mobilization.hiveId(), new HiveMobilizationAssemblyAdvanced(mobilization.id(), lost, member.cursor(),
                        HiveAssemblyExecutionAuthority.current(state, mobilization.id(), lost))));
        var events = HiveMobilizationProcess.planAssemblyProgress(state, HiveMobilizationProcess.assemblyProgress(mobilization.id(), 300L));
        assertEquals(1, events.size());
        var conflict = assertInstanceOf(HiveMobilizationConflicted.class, events.getFirst().payload());
        var held = HiveMobilizationProcess.reduceConflicted(state, mobilization.hiveId(), conflict);
        assertEquals(HiveMobilizationStatus.CONFLICT, held.hiveColony().mobilizations().get(mobilization.id()).status());
        assertEquals(state.actorLocations(), held.actorLocations());
        assertEquals(state.actorExecutions(), held.actorExecutions(), "unsettled group remains owned, not reassigned to another task");
    }

    @Test void hotAssemblyArrivalAdvancesTheSameCursorThenRetargetsOnlyThatExactBody() {
        Mobilized assembled = assemble(fixture());
        HiveMobilization mobilization = assembled.mobilization();
        SubjectId actorId = mobilization.assembly().orElseThrow().safeAdvances().getFirst();
        HiveTaskAssembly.Member before = mobilization.assembly().orElseThrow().members().get(actorId);
        AmbientActorLease lease = new AmbientActorLease(actorId, assembled.state().actorLocations().get(actorId).body(), new SimInstant(300L), 1L,
                AmbientLeaseStatus.HOT, AmbientGoalKind.HIVE_TASK_ASSEMBLY, before.nextSurface().standingBody());
        FrontierWorldState hot = ModeledActorBodyFacts.inspected(ModeledActorBodyFacts.present(assembled.state(), actorId),
                actorId, before.nextSurface().standingBody()).withChanges(FrontierWorldStateUpdate.begin().ambientLeases(java.util.Map.of(actorId, lease)));

        assertEquals(AmbientGoalKind.HIVE_TASK_ASSEMBLY, AmbientActorProcess.nextLease(assembled.state(), actorId, new SimInstant(300L)).goal());
        FrontierWorldState advanced = HiveMobilizationProcess.reduceAssemblyAdvanced(hot, hot.bootstrap().hive().id(),
                new HiveMobilizationAssemblyAdvanced(mobilization.id(), actorId,
                        HiveTraversalStep.hot(before, ActorBodyAuthority.current(hot, actorId), lease.revision()),
                        HiveAssemblyExecutionAuthority.current(hot, mobilization.id(), actorId)));

        HiveTaskAssembly.Member after = advanced.hiveColony().mobilizations().get(mobilization.id()).assembly().orElseThrow().members().get(actorId);
        assertEquals(before.cursor() + 1, after.cursor());
        assertEquals(hot.actorLocations(), advanced.actorLocations(), "HOT arrival does not rewrite common body observations");
        assertEquals(after.currentSurface().standingBody(), advanced.actorLocations().get(actorId).body());
        assertEquals(after.arrived() ? after.currentSurface().standingBody() : after.nextSurface().standingBody(),
                advanced.ambientLeases().get(actorId).goalBody(), "the HOT body receives only its next retained edge");
        assertThrows(IllegalArgumentException.class, () -> HiveMobilizationProcess.reduceAssemblyAdvanced(advanced,
                advanced.bootstrap().hive().id(), new HiveMobilizationAssemblyAdvanced(mobilization.id(), actorId, before.cursor(), HiveAssemblyExecutionAuthority.current(hot, mobilization.id(), actorId))),
                "a stale physical arrival must not replay an already observed edge");
    }

    @Test void onlyALoadedAssemblyPathBlockMayConflictAnAssemblingMobilization() {
        Mobilized assembled = assemble(fixture());
        HiveTaskAssembly assembly = assembled.mobilization().assembly().orElseThrow();
        SubjectId actor = assembly.safeAdvances().getFirst();
        HiveTaskAssembly.Member member = assembly.members().get(actor);
        HiveAssemblyBlockage blockage = new HiveAssemblyBlockage(actor, member.cursor(), member.nextSurface());
        FrontierWorldState conflicted = HiveMobilizationProcess.reduceConflicted(assembled.state(), assembled.state().bootstrap().hive().id(),
                HiveMobilizationDiagnosticProducer.ASSEMBLY_PATH_BLOCKED.create(assembled.mobilization().id(), blockage));

        assertEquals(HiveMobilizationStatus.CONFLICT, conflicted.hiveColony().mobilizations().get(assembled.mobilization().id()).status());
        assertEquals(java.util.Optional.of(blockage), conflicted.hiveColony().mobilizations().get(assembled.mobilization().id()).assemblyBlockage());
        assertThrows(IllegalArgumentException.class, () -> HiveMobilizationProcess.reduceConflicted(assembled.state(), assembled.state().bootstrap().hive().id(),
                HiveMobilizationDiagnosticProducer.ASSEMBLY_PATH_BLOCKED.create(assembled.mobilization().id(),
                        new HiveAssemblyBlockage(actor, member.cursor() + 1, member.nextSurface()))));
        assertThrows(IllegalArgumentException.class, () -> HiveMobilizationProcess.reduceConflicted(assembled.state(),
                assembled.state().bootstrap().hive().id(), HiveMobilizationDiagnosticProducer.COCOON_CHANGED.create(assembled.mobilization().id())));
    }

    @Test void playerBrokenCocoonInterruptsOnlyItsInFlightMobilizationAndReleasesTheExactOccupant() {
        Fixture fixture = fixture();
        List<ProposedEvent> planned = HiveSettlementAssaultProcess.planStart(fixture.state(),
                HiveSettlementAssaultProcess.start(fixture.task(), fixture.sighting(), 200L));
        FrontierWorldState state = StrategicObjectiveProcess.reduceTaskTransition(fixture.state(), fixture.hive(),
                assertInstanceOf(StrategicTaskTransition.class, planned.getFirst().payload()));
        HiveMobilizationStarted started = assertInstanceOf(HiveMobilizationStarted.class, planned.get(1).payload());
        state = HiveMobilizationProcess.reduceStarted(state, fixture.hive(), started);
        HiveMobilization mobilization = state.hiveColony().mobilizations().get(started.mobilization().id());
        SubjectId broken = mobilization.memberIds().get(1);
        HiveCocoonSlot slot = state.hiveColony().bioformLifecycles().get(broken).homeSlot().orElseThrow();
        HiveOrgan hibernaculum = state.bootstrap().hive().organs().stream()
                .filter(organ -> organ.id().equals(slot.hibernaculumId())).findFirst().orElseThrow();
        BlockPosition position = HiveCocoonPlan.cocoonCell(hibernaculum, slot);

        state = state.recordPhysicalDelta(new PhysicalDelta(position, PhysicalDeltaKind.KNOWN_SEMANTIC_LOSS,
                Optional.of(new PhysicalDeltaSemanticTarget(PhysicalDeltaSemanticTargetKind.HIVE_COCOON, broken)), Optional.of(GrayboxSemanticPart.COCOON), "player:test"));

        HiveMobilization conflicted = state.hiveColony().mobilizations().get(mobilization.id());
        assertEquals(HiveMobilizationStatus.CONFLICT, conflicted.status());
        assertEquals(Optional.of(HiveMobilizationConflictReason.COCOON_CHANGED), conflicted.conflictReason());
        assertEquals(BioformLifecyclePhase.WAKING, state.hiveColony().bioformLifecycles().get(broken).phase());
        assertTrue(HivePhysiologySupport.permitsAmbientLease(state, broken));
        FrontierWorldState conflictedState = state;
        assertThrows(IllegalArgumentException.class, () -> AmbientActorProcess.nextLease(conflictedState, mobilization.memberIds().getFirst(),
                new io.farfrontier.palemirror.frontier.v3.api.SimInstant(202L)));
    }

    @Test void changedOrRestartUnconfirmedCocoonConflictsWithoutMovingOrLeasingItsExactOccupant() {
        Fixture fixture = fixture();
        List<ProposedEvent> planned = HiveSettlementAssaultProcess.planStart(fixture.state(),
                HiveSettlementAssaultProcess.start(fixture.task(), fixture.sighting(), 200L));
        FrontierWorldState state = StrategicObjectiveProcess.reduceTaskTransition(fixture.state(), fixture.hive(),
                assertInstanceOf(StrategicTaskTransition.class, planned.getFirst().payload()));
        HiveMobilizationStarted started = assertInstanceOf(HiveMobilizationStarted.class, planned.get(1).payload());
        state = HiveMobilizationProcess.reduceStarted(state, fixture.hive(), started);
        HiveMobilization mobilization = state.hiveColony().mobilizations().get(started.mobilization().id());
        SubjectId first = mobilization.memberIds().getFirst();
        BodyPosition original = state.actorLocations().get(first).body();
        state = HiveMobilizationProcess.reduceReleaseStarted(state, fixture.hive(), new HiveMobilizationReleaseStarted(mobilization.id()));
        state = HiveMobilizationProcess.reduceConflicted(state, fixture.hive(),
                HiveMobilizationDiagnosticProducer.UNKNOWN_AFTER_RESTART.create(mobilization.id()));

        HiveMobilization conflicted = state.hiveColony().mobilizations().get(mobilization.id());
        assertEquals(HiveMobilizationStatus.CONFLICT, conflicted.status());
        assertEquals(Optional.of(HiveMobilizationConflictReason.UNKNOWN_AFTER_RESTART), conflicted.conflictReason());
        assertEquals(original, state.actorLocations().get(first).body());
        FrontierWorldState conflictedState = state;
        assertThrows(IllegalArgumentException.class, () -> AmbientActorProcess.nextLease(conflictedState, first,
                new io.farfrontier.palemirror.frontier.v3.api.SimInstant(202L)));
    }

    private static Mobilized start(Fixture fixture) {
        List<ProposedEvent> planned = HiveSettlementAssaultProcess.planStart(fixture.state(),
                HiveSettlementAssaultProcess.start(fixture.task(), fixture.sighting(), 200L));
        FrontierWorldState state = StrategicObjectiveProcess.reduceTaskTransition(fixture.state(), fixture.hive(),
                assertInstanceOf(StrategicTaskTransition.class, planned.getFirst().payload()));
        HiveMobilizationStarted started = assertInstanceOf(HiveMobilizationStarted.class, planned.get(1).payload());
        state = HiveMobilizationProcess.reduceStarted(state, fixture.hive(), started);
        return new Mobilized(state, state.hiveColony().mobilizations().get(started.mobilization().id()));
    }

    private static Mobilized assemble(Fixture fixture) {
        Mobilized started = start(fixture);
        FrontierWorldState state = started.state();
        for (SubjectId member : started.mobilization().memberIds()) {
            HiveMobilization current = state.hiveColony().mobilizations().get(started.mobilization().id());
            state = HiveMobilizationProcess.reduceReleaseStarted(state, fixture.hive(), new HiveMobilizationReleaseStarted(current.id()));
            state = HiveMobilizationProcess.reduceCocoonReleased(state, fixture.hive(), new HiveMobilizationCocoonReleased(current.id(), member, HiveAssemblyExecutionAuthority.admission(state, current.id(), member)));
        }
        HiveMobilization mobilization = state.hiveColony().mobilizations().get(started.mobilization().id());
        return new Mobilized(state, mobilization);
    }

    private static PreFinalAssembly preFinalAssembly(Mobilized assembled) {
        FrontierWorldState state = assembled.state();
        for (int step = 0; step < 256; step++) {
            HiveMobilization mobilization = state.hiveColony().mobilizations().get(assembled.mobilization().id());
            HiveTaskAssembly assembly = mobilization.assembly().orElseThrow();
            SubjectId advancing = assembly.safeAdvances().getFirst();
            if (assembly.advance(advancing).complete()) return new PreFinalAssembly(state, mobilization, advancing);
            state = HiveMobilizationProcess.reduceAssemblyAdvanced(state, state.bootstrap().hive().id(),
                    new HiveMobilizationAssemblyAdvanced(mobilization.id(), advancing, assembly.members().get(advancing).cursor(), HiveAssemblyExecutionAuthority.current(state, mobilization.id(), advancing)));
        }
        throw new AssertionError("bounded retained assembly did not reach its final edge");
    }

    private static FrontierWorldState depart(Mobilized assembled) {
        FrontierWorldState state = assembled.state();
        HiveMobilization initial = assembled.mobilization();
        SubjectId hive = state.bootstrap().hive().id();
        for (int step = 0; step < 256; step++) {
            HiveMobilization current = state.hiveColony().mobilizations().get(initial.id());
            List<ProposedEvent> planned = HiveMobilizationProcess.planAssemblyProgress(state,
                    HiveMobilizationProcess.assemblyProgress(initial.id(), 1_000L + step * 20L));
            HiveMobilizationAssemblyAdvanced advanced = assertInstanceOf(HiveMobilizationAssemblyAdvanced.class, planned.getFirst().payload());
            state = HiveMobilizationProcess.reduceAssemblyAdvanced(state, hive, advanced);
            if (!state.hiveColony().mobilizations().get(initial.id()).assembly().orElseThrow().complete()) continue;
            HiveMobilizationDeparted departed = planned.stream().map(ProposedEvent::payload).filter(HiveMobilizationDeparted.class::isInstance)
                    .map(HiveMobilizationDeparted.class::cast).findFirst().orElseThrow();
            return HiveMobilizationProcess.reduceDeparted(state, hive, departed);
        }
        throw new AssertionError("bounded assembly did not produce one retained expedition departure");
    }

    private static Fixture fixture() { return fixture(TerrainSurfacePlan.uniform(63)); }

    private static Fixture fixture(TerrainSurfacePlan terrain) { return fixture(terrain, 0); }

    private static Fixture fixture(TerrainSurfacePlan terrain, int settlementIndex) {
        FrontierWorldState state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:hive-mobilization"), 8128L,
                FrontierRulesets.production(), terrain));
        Settlement settlement = state.bootstrap().settlements().get(settlementIndex);
        FrontierWorldState initial = state;
        Bioform scout = initial.bootstrap().hive().bioforms().stream().filter(Bioform::isScout)
                .filter(bioform -> initial.hiveColony().bioformLifecycles().get(bioform.id()).phase() == BioformLifecyclePhase.ACTIVE).findFirst().orElseThrow();
        HiveSettlementKnowledge.Sighting sighting = new HiveSettlementKnowledge.Sighting(settlement.id(), scout.id(), settlement.anchor(), 100L);
        InfectionCell cell = InfectionCell.at(settlement.anchor());
        state = state.withInfection(cell, new FixedRatio(FixedScalar.ONE));
        StrategicPlanState plans = StrategicPlanState.empty()
                .withHiveSettlementKnowledge(new HiveSettlementKnowledge(java.util.Map.of(settlement.id(), sighting)))
                .withHiveTerritoryKnowledge(new HiveTerritoryKnowledge(java.util.Map.of(cell,
                        new HiveTerritoryKnowledge.Belief(cell, new FixedRatio(FixedScalar.ONE), scout.id(), settlement.anchor(), 100L))))
                .withHiveDoctrine(new HiveDoctrineState(HiveDoctrine.INTERDICT, 100L));
        SubjectId hive = state.bootstrap().hive().id();
        StrategicObjective objective = new StrategicObjective(new SubjectId("objective:hive-mobilization"), hive,
                StrategicObjectiveKind.HIVE_ASSAULT_SETTLEMENT, Optional.empty(), 1, StrategicObjectiveStatus.ACTIVE);
        StrategicTask task = new StrategicTask(new SubjectId("task:hive-mobilization"), objective.id(), hive,
                StrategicTaskKind.ASSAULT_SETTLEMENT, Optional.empty(), List.of(StrategicTaskRequirement.AVAILABLE_HIVE_GUARD,
                StrategicTaskRequirement.AVAILABLE_HIVE_BOMBER), List.of(), StrategicTaskStatus.PENDING);
        return new Fixture(state.withStrategicPlans(plans.addObjective(objective).addTask(task)), hive, task, sighting);
    }

    private record Fixture(FrontierWorldState state, SubjectId hive, StrategicTask task, HiveSettlementKnowledge.Sighting sighting) { }
    private record Mobilized(FrontierWorldState state, HiveMobilization mobilization) { }
    private record PreFinalAssembly(FrontierWorldState state, HiveMobilization mobilization, SubjectId advancingId) { }
}
