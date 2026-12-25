package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ForestryReviewReadinessTest {
    private static FrontierWorldState emptyReserve() {
        return FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:forestry-idle-publication"),126,
                FrontierRulesets.installed("frontier-v3-forestry-graybox-r28")));
    }
    private static FrontierWorldState filled(FrontierWorldState state, SubjectId home) {
        int quantity = state.bootstrap().ruleset().forestry().reserveItems();
        var ledger = state.inventory().fungibleResources(); var container = FrontierWorldState.depotId(home); int index=0;
        for (var kind : state.bootstrap().ruleset().forestry().harvests().stream().map(p -> p.outputItem()).distinct().toList()) {
            var lot = new SubjectId("lot:forestry-ready-" + index); var account = new SubjectId("custody:forestry-ready-" + index++);
            ledger = ledger.issue(new ResourceLot(lot,home,kind,quantity,"fixture:arrived-owned-reserve",List.of()),
                    new CustodyAccount(account,new ResourceCustody.Container(container),Map.of(lot,quantity),Map.of()));
            var destination = ReferenceContainerCustody.scopeId(container);
            ledger = ledger.accounts().containsKey(destination) ? ledger.transfer(account,destination,Map.of(lot,quantity),Map.of())
                    : ledger.transferToNewAccount(account,new CustodyAccount(destination,new ResourceCustody.Container(container),Map.of(lot,quantity),Map.of()));
        }
        return state.withInventory(state.inventory().withFungibleResources(ledger));
    }
    @Test void anIdleReviewCommitsWithAnUnavailableExactWorkerAndPreservesItsNextDeadlineAndStock() {
        var home = new SubjectId("settlement:7"); var state = filled(emptyReserve(),home); var at = new SimInstant(100);
        assertFalse(ForestryWorkPlanning.demanded(state,home));
        var base = FrontierWorldRuntimeDefinition.configuration(state.bootstrap()); var policy = base.scheduledPlanner();
        var action = ForestryContinuation.review(home,at.ticks());
        var unavailableWorker = new ScheduledActionPlanner<FrontierWorldState>() {
            public List<ProposedEvent> plan(FrontierWorldState s,ScheduledAction a) { throw new AssertionError("registered preparation bypass"); }
            @Override public ScheduledCalculation begin(FrontierWorldState s,ScheduledAction a,SimInstant now) {
                var preparation = policy.preparation(s,a,now).orElseThrow();
                // Model the real host's busy exact lane. Only a checked owner
                // publication can progress without getting a worker result.
                return preparation instanceof ScheduledPreparation.Ready
                        ? ScheduledActionPlanner.super.beginPreparation(preparation) : () -> Optional.empty();
            }
        };
        var engine = FrontierEngines.createCanonicalStateAccess(new FrontierEngineConfiguration<>(base.worldId(),state,SimInstant.ZERO,
                base.commandPlanner(),unavailableWorker,base.reducer(),base.stateCodec(),base.projectionMapper(),base.limits(),
                List.of(action),base.transactionCommitter(),base.stateValidator()));
        engine.advanceTo(at,new WorkBudget(64,64));
        assertFalse(engine.hasPendingCalculation());
        assertEquals(at,engine.checkpoint().instant());
        assertEquals(List.of(ForestryContinuation.review(home,at.ticks()+state.bootstrap().ruleset().forestry().reviewTicks())),engine.checkpoint().schedules());
        assertEquals(state.inventory(),engine.canonicalState().state().inventory());
        assertTrue(engine.canonicalState().state().forest().work().isEmpty());
        var restored = base.stateCodec().decode(base.stateCodec().encode(engine.canonicalState().state()));
        assertFalse(ForestryWorkPlanning.demanded(restored,home));
    }
    @Test void checkedPublicationStillRejectsForeignEmissionsAndNormalizesEmptyCompletion() {
        var state = emptyReserve(); var home = new SubjectId("settlement:7"); var action = ForestryContinuation.review(home,100);
        var registry = FrontierWorldRuntimeDefinition.processRegistry();
        var forbidden = new NavigationGeometryObserved(0,Map.of(new BlockPosition(1,65,1),NavigationObservation.known(NavigationCell.AIR)));
        var producer = new FrontierScheduledPlanner() {
            public List<ProposedEvent> plan(FrontierWorldState s,ScheduledAction a) { throw new AssertionError("ready publication cannot replan"); }
            public Optional<ScheduledPreparation> preparation(FrontierWorldState s,ScheduledAction a,SimInstant at) {
                return Optional.of(new ScheduledPreparation.Ready(() -> List.of(new ProposedEvent(NavigationGeometryObserved.OWNER,forbidden))));
            }
        };
        var prepared = ScheduledPlanningPreparation.prepare(registry,producer,state,action,new SimInstant(100)).orElseThrow();
        assertThrows(IllegalStateException.class,()->prepared.prepare().get(),"readiness cannot bypass registered family emission validation");
        var empty = new FrontierScheduledPlanner() {
            public List<ProposedEvent> plan(FrontierWorldState s,ScheduledAction a) { throw new AssertionError("empty checked publication cannot replan"); }
            public Optional<ScheduledPreparation> preparation(FrontierWorldState s,ScheduledAction a,SimInstant at) {
                return Optional.of(new ScheduledPreparation.Ready(List::of));
            }
        };
        var cancelled = ScheduledPlanningPreparation.prepare(registry,empty,state,action,new SimInstant(100)).orElseThrow().prepare().get();
        assertEquals(List.of(new ProposedEvent(home,new ScheduleEffect.Cancelled(action.id()))),cancelled);
    }
    @Test void currentPositiveDemandAndForgedOrFutureDeclarationsCannotUseIdlePublication() {
        var home = new SubjectId("settlement:7"); var empty = emptyReserve(); var full = filled(empty,home);
        var policy = FrontierWorldRuntimeDefinition.configuration(empty.bootstrap()).scheduledPlanner();
        var action = ForestryContinuation.review(home,100);
        assertTrue(ForestryWorkPlanning.demanded(empty,home));
        assertFalse(policy.preparation(empty,action,new SimInstant(100)).orElseThrow() instanceof ScheduledPreparation.Ready,
                "an old empty-demand observation cannot select a current positive review's publication path");
        assertThrows(IllegalArgumentException.class,()->policy.preparation(full,action,new SimInstant(99)));
        var forged = new ScheduledAction(new ScheduleId("schedule:foreign-ready"),action.dueAt(),action.priority(),home,action.kind(),action.weight());
        assertThrows(IllegalArgumentException.class,()->policy.preparation(full,forged,new SimInstant(100)));
        var foreign = ForestryContinuation.review(full.bootstrap().hive().id(),100);
        assertThrows(IllegalArgumentException.class,()->policy.preparation(full,foreign,new SimInstant(100)));
    }
}
