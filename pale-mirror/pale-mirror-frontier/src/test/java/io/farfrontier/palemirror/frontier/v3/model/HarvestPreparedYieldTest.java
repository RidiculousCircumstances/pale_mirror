package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import io.farfrontier.palemirror.frontier.v3.process.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HarvestPreparedYieldTest {
    @Test void yieldedPreparedFieldScopeClosesWithoutRetiringItsEstablishedBodyOrLosingWork() {
        var start = ResourceSiteHarvestProcessTest.coldHarvestAfterSteps(125, 1); var state = start.state(); var worker = start.job().workerId();
        var home = state.bootstrap().settlements().getFirst();
        // Initial unit fixture: own food avoids a legacy depot endpoint unrelated to this handoff.
        var lot = new SubjectId("lot:field-yield-food"); var account = new SubjectId("custody:field-yield-food");
        var ledger = state.inventory().fungibleResources().issue(
                new ResourceLot(lot, home.id(), FoodCatalog.BREAD, 4, "unit-fixture", java.util.List.of()),
                new CustodyAccount(account, new ResourceCustody.Actor(worker), java.util.Map.of(lot, 4),
                        java.util.Map.of(), java.util.Optional.of(new ActorItemSlot.Pocket(3))));
        state = state.withInventory(state.inventory().withFungibleResources(ledger));
        var lease = ResourceSiteHarvestProcessTest.newHarvestLease(state, start.site(), start.job(), "yielded-preparation").withAmbientHandoff(java.util.Set.of());
        state = ModeledActorBodyFacts.present(state.prepareSceneLease(lease), worker);
        var body = ActorBodyAuthority.current(state, worker);
        var aborted = new ResourceSiteHarvestScenePreparationAborted(lease.id(), start.site(), start.job().id(), body);
        var commandId = new CommandId("command:yielded-field-preparation-aborted");
        var command = new FrontierCommand(FrontierCommand.SCHEMA_VERSION, commandId, state.bootstrap().worldId(), Revision.ZERO,
                new SimInstant(48_000), worker, CauseChain.root(commandId), aborted);
        assertInstanceOf(CommandPlan.Rejected.class, FrontierWorldProcessCatalog.planCommand("resource-sites", state, command),
                "a running body alone cannot authorize abort of its current work");
        state = state.withHumanPopulation(state.humanPopulation().accrueHunger(worker, 48_000));
        var meal = ResidentMealProcess.selectSourceAtYield(state, worker, 48_000).orElseThrow();
        state = ResidentMealProcess.reduceStarted(state, worker, meal);
        assertTrue(FrontierResourceSiteHarvestSceneSupport.yieldedPreparation(state, lease));
        assertFalse(FrontierResourceSiteHarvestSceneSupport.yieldedPreparation(state, lease.withStatus(SceneLeaseStatus.HOT)),
                "an attempted work scene must use its normal physical recovery");
        var hot = state.withChanges(FrontierWorldStateUpdate.begin().sceneLeases(java.util.Map.of(lease.id(), lease.withStatus(SceneLeaseStatus.HOT))));
        assertInstanceOf(CommandPlan.Rejected.class, FrontierWorldProcessCatalog.planCommand("resource-sites", hot, command));
        var staleBody = new ResourceSiteHarvestScenePreparationAborted(lease.id(), start.site(), start.job().id(),
                new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId(worker, body.physicalEpoch() + 1));
        var staleCommand = new FrontierCommand(command.schemaVersion(), command.id(), command.worldId(), command.expectedRevision(),
                command.submittedAt(), command.actor(), command.causes(), staleBody);
        assertInstanceOf(CommandPlan.Rejected.class, FrontierWorldProcessCatalog.planCommand("resource-sites", state, staleCommand));
        var codec = new FrontierWorldStateCodec(); state = codec.decode(codec.encode(state));
        var inventory = state.inventory(); var sites = state.resourceSites(); var executions = state.actorExecutions(); var recovery = state.fencedRecovery();
        var planned = assertInstanceOf(CommandPlan.Accepted.class, FrontierWorldProcessCatalog.planCommand("resource-sites", state, command));
        var event = new FrontierEvent(FrontierEvent.SCHEMA_VERSION, new EventId("event:yielded-field-preparation-aborted"),
                new TransactionId("transaction:yielded-field-preparation-aborted"), state.bootstrap().worldId(), Revision.ZERO,
                new SimInstant(48_000), planned.events().getFirst().subject(), CauseChain.root(commandId), aborted);
        state = FrontierWorldProcessCatalog.reduce("resource-sites", state, event);
        assertEquals(SceneLeaseStatus.CLOSED, state.sceneLeases().get(lease.id()).status());
        assertEquals(inventory, state.inventory()); assertEquals(sites, state.resourceSites()); assertEquals(executions, state.actorExecutions());
        assertEquals(recovery, state.fencedRecovery(), "semantic cancellation never retires or reconstructs an established body");
        assertEquals(meal.meal(), state.humanPopulation().meals().get(worker));
        assertFalse(ActorExecutionCoordinator.coldAvailable(state, worker), "the common body owner still requires independent absence evidence");
        state = ModeledActorBodyFacts.unloaded(state, worker);
        assertTrue(ActorExecutionCoordinator.coldAvailable(state, worker));
        assertFalse(ResidentMealProcess.held(state, ResidentMealProcess.progress(meal.meal(), 48_001)));
    }
}
