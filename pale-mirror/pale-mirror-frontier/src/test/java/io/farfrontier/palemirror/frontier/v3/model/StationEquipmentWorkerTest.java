package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import io.farfrontier.palemirror.frontier.v3.process.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** A real worker carries target and materials separately; recipe completion alone is insufficient. */
class StationEquipmentWorkerTest {
    @Test void hungryWorkerKeepsRepairTargetWhileEatingFromAnotherInventorySlot() {
        var f = fixture(true); var state = f.state(); var job = f.job();
        for (long tick = 300; tick < 10_000 && state.productionJobs().get(job.id()).stationWork().orElseThrow().phase()
                == StationWorkState.Phase.TARGET_PICKUP; tick += 20) {
            state = BakeryTestClock.arrive(state, job, tick);
            var step = ProductionProcess.planCompletion(state, ProductionProcess.complete(job, tick)).stream()
                    .map(ProposedEvent::payload).filter(BakeryColdStep.class::isInstance).map(BakeryColdStep.class::cast).findFirst().orElseThrow();
            state = ProductionProcess.reduceBakeryColdStep(state, job.settlementId(), step);
        }
        assertEquals(StationWorkState.Phase.TARGET_LOAD, state.productionJobs().get(job.id()).stationWork().orElseThrow().phase());
        var tool = state.inventory().items().get(f.target());
        assertEquals(new InventoryCustody.Actor(job.workerId()), tool.custody());
        var bread = new SubjectId("lot:tool-worker-food"); var pocket = new SubjectId("custody:tool-worker-food");
        var resources = state.inventory().fungibleResources().issue(new ResourceLot(bread, job.settlementId(),
                FoodCatalog.BREAD, 3, "fixture:personal-food", List.of()), new CustodyAccount(pocket,
                new ResourceCustody.Actor(job.workerId()), Map.of(bread, 3), Map.of(), Optional.of(new ActorItemSlot.Pocket(0))));
        state = state.withChanges(FrontierWorldStateUpdate.begin().inventory(state.inventory().withFungibleResources(resources))
                .humanPopulation(state.humanPopulation().accrueHunger(job.workerId(), 27_000)));
        var meal = ResidentMealProcess.selectSourceAtYield(state, job.workerId(), 27_000).orElseThrow();
        assertTrue(meal.meal().portable());
        state = ResidentMealProcess.reduceStarted(state, job.workerId(), meal);
        var codec = new FrontierWorldStateCodec(); state = codec.decode(codec.encode(state));
        assertTrue(ProductionProcess.planCompletion(state, ProductionProcess.complete(job, 27_001)).stream()
                .noneMatch(event -> event.payload() instanceof BakeryColdStep));
        for (long tick = 27_001; tick < 28_000 && state.humanPopulation().meals().containsKey(job.workerId()); tick++) {
            var step = ResidentMealProcess.planColdStep(state, job.workerId(), tick);
            if (step.isPresent()) state = ResidentMealProcess.reduceColdStep(state, job.workerId(), step.orElseThrow());
        }
        assertFalse(state.humanPopulation().meals().containsKey(job.workerId()));
        assertEquals(tool, state.inventory().items().get(f.target()));
        assertEquals(StationWorkState.Phase.TARGET_LOAD, state.productionJobs().get(job.id()).stationWork().orElseThrow().phase());
        var resumed = ResidentActivityProcess.plan(state, ResidentActivityProcess.review(job.workerId(), 28_000)).stream()
                .map(ProposedEvent::payload).filter(io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionResumed.class::isInstance)
                .map(io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionResumed.class::cast).findFirst().orElseThrow();
        state = FrontierWorldProcessCatalog.reduce("actor-execution", state, new FrontierEvent(1,
                new EventId("event:tool-worker-resume"), new TransactionId("transaction:tool-worker-resume"), state.bootstrap().worldId(),
                new Revision(1), new SimInstant(resumed.atTick()), job.workerId(),
                CauseChain.root(new CommandId("command:tool-worker-resume")), resumed));
        assertTrue(state.actorExecutions().owns(job.workerId(),
                io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.PRODUCTION, job.id()));
    }
    private static EquipmentWorkFixture.Fixture fixture(boolean repair) {
        return EquipmentWorkFixture.create(new WorldId("frontier:equipment-worker"), 41, repair);
    }
}
