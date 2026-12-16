package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.persistence.*;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ClockOwnerPreparationTest {








    private static FrontierWorldState initial() {
        return FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:independent-clock-owners"), 125));
    }
    private static ScheduledAction need(FrontierWorldState state, Resident resident) {
        var rules = state.bootstrap().ruleset().residentLife();
        return ResidentNeedProcess.review(resident.id(), state.humanPopulation().nutrition(resident.id()).nextThresholdTick(
                rules, state.humanPopulation().resident(resident.id()).characteristics().effectiveMetabolismPermille(0)));
    }
    private static FrontierWorldState prepared(FrontierWorldState state, SubjectId site) {
        var events = ResourceSiteProcess.planPreparation(state, ResourceSiteProcess.preparation(site, 4000));
        state = ResourceSiteProcess.reducePreparationStarted(state, site, (ResourceSitePreparationStarted) events.getFirst().payload());
        return ResourceSiteProcess.reducePrepared(state, site, (ResourceSitePrepared) events.get(1).payload());
    }
    private static FrontierWorldState grow(FrontierWorldState state, ScheduledAction action) {
        for (var event : ResourceFieldGrowthProcess.plan(state, action))
            if (event.payload() instanceof ResourceSiteGrowthAdvanced growth)
                state = ResourceFieldGrowthProcess.reduce(state, action.subject(), growth);
        return state;
    }
    private static FrontierWorldState nutrition(FrontierWorldState state, ScheduledAction action) {
        for (var event : ResidentNeedProcess.plan(state, action)) {
            if (event.payload() instanceof ResidentStarvationIntegrated starvation)
                state = ResidentStarvationProcess.reduce(state, action.subject(), starvation);
            if (event.payload() instanceof ResidentNeedIntegrated nutrition)
                state = ResidentNeedProcess.reduce(state, action.subject(), nutrition);
        }
        return state;
    }
    private static FrontierWorldState growthTask(FrontierWorldState state) {
        var hive = state.bootstrap().hive().id();
        var objective = new StrategicObjective(new SubjectId("objective:owner-growth"), hive,
                StrategicObjectiveKind.HIVE_GROW_ORGANISM, Optional.empty(), 2, StrategicObjectiveStatus.ACTIVE);
        var task = new StrategicTask(new SubjectId("task:owner-growth"), objective.id(), hive, StrategicTaskKind.GROW_HIVE_ORGANISM,
                Optional.empty(), List.of(StrategicTaskRequirement.EXACT_HIVE_BIOMASS), List.of(), StrategicTaskStatus.PENDING);
        return state.withStrategicPlans(StrategicPlanState.empty().addObjective(objective).addTask(task))
                .withInventory(state.inventory().withFungibleResources(FungibleResourceLedger.empty()));
    }
    private static FrontierWorldState biomass(FrontierWorldState state) {
        var lot = new ResourceLot(new SubjectId("lot:owner-biomass"), state.bootstrap().hive().id(), "minecraft:rotten_flesh", 64, "fixture", List.of());
        var account = new CustodyAccount(new SubjectId("custody:owner-biomass"),
                new ResourceCustody.Container(new SubjectId("container:hive-west-store")), Map.of(lot.id(), 64), Map.of());
        return state.withInventory(state.inventory().withFungibleResources(state.inventory().fungibleResources().issue(lot, account)));
    }
}
