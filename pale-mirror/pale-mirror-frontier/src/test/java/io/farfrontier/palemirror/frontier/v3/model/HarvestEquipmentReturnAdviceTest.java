package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.process.*;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HarvestEquipmentReturnAdviceTest {
    private static FrontierWorldState returning() {
        var fixture = ResourceSiteHarvestProcessTest.coldHarvestAfterSteps(125L, 0);
        var state = fixture.state(); var job = fixture.job();
        return state.withResourceSites(state.resourceSites().replace(state.resourceSites().site(job.siteId()).endHarvestOffer(job)));
    }
    private static ResourceSiteHarvestJob job(FrontierWorldState state) {
        return state.resourceSites().site(new SubjectId("site:1-wheat-field")).harvestJobs().values().iterator().next();
    }
    private static ScheduledAdvisory.Completion<FrontierWorldState> prepare(FrontierWorldState state) {
        var action = ResourceSiteHarvestProcess.coldProgress(job(state), 22_301);
        return FrontierWorldRuntimeDefinition.configuration(state.bootstrap()).scheduledPlanner()
                .advice(state, action, new SimInstant(22_301)).orElseThrow().prepare();
    }
    @Test void independentActorDoesNotCancelTheChoiceAndPublicationDoesNotSearchOrTransfer() throws Exception {
        var state = returning(); var job = job(state); var choice = prepare(state);
        var foreign = state.actorLocations().entrySet().stream().filter(a -> !a.getKey().equals(job.workerId())).findFirst().orElseThrow();
        var current = state.withActorBody(foreign.getKey(), foreign.getValue().body().offset(1, 0, 0));
        var publication = choice.revalidate(current, new SimInstant(22_302)).orElseThrow();
        assertInstanceOf(ScheduledPreparation.Ready.class, publication);
        List<ProposedEvent> events;
        try (var binding = io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRoutePlanning.bind((geometry, from, to) -> {
            throw new AssertionError("current publication must not start another route search");
        })) { events = publication.prepare().get(); }
        var selection = events.stream().map(ProposedEvent::payload).filter(FieldEquipmentChanged.class::isInstance)
                .map(FieldEquipmentChanged.class::cast).findFirst().orElseThrow();
        assertEquals(FieldEquipmentChanged.Action.SELECT_RETURN, selection.action());
        var after = FieldEquipmentProcess.reduce(current, job.siteId(), selection, 22_302);
        assertEquals(current.inventory(), after.inventory(), "port selection cannot transfer the tool");
        assertEquals(current.actorLocations(), after.actorLocations(), "port selection cannot award arrival");
        assertNotEquals(job.equipment().returnTarget(), job(after).equipment().returnTarget());
    }
    @Test void changedOriginToolAndLostStorageRejectThePreparedChoice() {
        var state = returning(); var job = job(state); var choice = prepare(state); var at = new SimInstant(22_302);
        assertTrue(choice.revalidate(state.withActorBody(job.workerId(), state.actorLocations().get(job.workerId()).body().offset(1, 0, 0)), at).isEmpty());
        var tool = FieldEquipment.held(state, job);
        assertTrue(choice.revalidate(state.withInventory(state.inventory().changeCondition(tool,
                new ItemCondition(tool.condition().maximumDamage(), tool.condition().damage() + 1))), at).isEmpty());
        var selection = choice.revalidate(state, at).orElseThrow().prepare().get().stream().map(ProposedEvent::payload)
                .filter(FieldEquipmentChanged.class::isInstance).map(FieldEquipmentChanged.class::cast).findFirst().orElseThrow();
        var selected = FieldEquipmentProcess.reduce(state, job.siteId(), selection, at.ticks());
        assertTrue(choice.revalidate(selected, at).isEmpty(), "a later retained selection owns this job");
        var target = selection.returnTarget().orElseThrow(); var inventory = state.inventory();
        var container = inventory.containers().get(target.containerId()); var policy = container.storage().orElseThrow();
        var refused = container.withStorage(new ResourceStoragePolicy(policy.endpoint(),
                ResourceStorageFilter.all().excluding(Set.of(tool.itemKind())), policy.priority(), policy.role()));
        var changed = new ExactInventory(ImmutableLookupMap.withEntry(inventory.containers(), container.id(), refused),
                inventory.items(), inventory.cargo(), inventory.playerItems(), inventory.worldCarrierItems(), inventory.conflicts(),
                inventory.surfaces(), inventory.economics(), inventory.fungibleResources());
        assertTrue(choice.revalidate(state.withInventory(changed), at).isEmpty());
        assertTrue(choice.revalidate(state, new SimInstant(22_300)).isEmpty(), "publication cannot move time backwards");
    }
}
