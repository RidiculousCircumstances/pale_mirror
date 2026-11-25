package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.BlockInteractionReach;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import io.farfrontier.palemirror.frontier.v3.process.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** A real upper pantry port with a retained invalid container-top preferred contact. */
class UpperStorageEquipmentTest {
    @Test void emptyWorkContactsDistinguishMissingTerrainFromKnownObstacles() {
        record Geometry(boolean columnKnown, boolean clearanceKnown, boolean blocked)
                implements io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteGeometry {
            public WorldBounds bounds() { return new WorldBounds(-5, -5, 11, 11); }
            public SurfaceAnchor supportAt(int x, int z) { return x == 0 && z == 0 ? SurfaceAnchor.at(0, 0, 0) : null; }
            public boolean supportColumnKnown(int x, int z) { return columnKnown; }
            public boolean clearanceKnown(SurfaceAnchor surface) { return clearanceKnown; }
            public boolean blocked(SurfaceAnchor surface) { return blocked; }
        }
        var target = new BlockPosition(0, 1, 0);
        var reach = BlockInteractionReach.VANILLA_ADULT_PEDESTRIAN;
        var blocked = io.farfrontier.palemirror.frontier.v3.model.geometry.BlockWorkAccess.assess(new Geometry(true, true, true), target, reach);
        assertTrue(blocked.candidates().isEmpty());
        assertTrue(blocked.coverageComplete(), "known obstacles can rule out every contact");
        var missingBody = io.farfrontier.palemirror.frontier.v3.model.geometry.BlockWorkAccess.assess(new Geometry(true, false, false), target, reach);
        assertTrue(missingBody.candidates().isEmpty());
        assertFalse(missingBody.coverageComplete(), "missing clearance cannot prove inaccessibility");
        var partial = io.farfrontier.palemirror.frontier.v3.model.geometry.BlockWorkAccess.assess(new Geometry(false, true, false), target, reach);
        assertEquals(List.of(SurfaceAnchor.at(0, 0, 0)), partial.candidates(), "an independently known contact remains usable in a partial survey");
        assertFalse(partial.coverageComplete(), "a usable contact does not certify the surrounding unknown columns");
    }
    @Test void repeatedPantryApproachFactsStayBoundToExactGeometryProfileScopeAndReach() {
        var state = donated(); var container = upper(state);
        var endpoint = state.inventory().containers().get(container).storage().orElseThrow().endpoint();
        var target = state.inventory().surfaces().get(container).position();
        var reach = BlockInteractionReach.VANILLA_ADULT_PEDESTRIAN;
        var knowledge = ResourceStorageNavigation.forEndpoint(state, endpoint)
                .forProfile(io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile.VILLAGER);
        var contacts = knowledge.interactionStations(target, reach);
        assertFalse(contacts.isEmpty(), "the actual upper pantry has reachable floor contacts");
        assertSame(contacts, knowledge.interactionStations(new BlockPosition(target.x(), target.y(), target.z()),
                new BlockInteractionReach(reach.radiusMilli(), reach.eyeAboveSupportMilli(), reach.horizontalSupportExtentMilli())),
                "cooperative pending polls must reuse unchanged candidate facts by value");
        var contact = contacts.getFirst();
        var unknown = state.recordPhysicalDelta(new PhysicalDelta(contact.support(), PhysicalDeltaKind.UNKNOWN_SCAR,
                Optional.empty(), Optional.empty(), "test:pantry-contact-lost"));
        var changed = ResourceStorageNavigation.forEndpoint(unknown, endpoint)
                .forProfile(io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile.VILLAGER);
        assertFalse(changed.interactionStations(target, reach).contains(contact), "missing support invalidates the old candidate");
        assertTrue(knowledge.interactionStations(target, reach).contains(contact), "a retained immutable view stays unchanged");
        var excluded = knowledge.withTaskExclusions(Set.of(contact));
        assertFalse(excluded.interactionStations(target, reach).contains(contact), "another task scope cannot borrow contacts");
        var tall = knowledge.forProfile(new io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile(
                600_000, 8_000_000, 1, 1, Set.of(TraversalCapability.PEDESTRIAN), true));
        assertNotEquals(contacts, tall.interactionStations(target, reach), "body clearance belongs to the exact declared profile");
        var shortReach = new BlockInteractionReach(1000, reach.eyeAboveSupportMilli(), reach.horizontalSupportExtentMilli());
        assertNotEquals(contacts, knowledge.interactionStations(target, shortReach), "all reach fields participate in the query");
        var shifted = target.offset(8, 0, 0);
        assertNotEquals(contacts, knowledge.interactionStations(shifted, reach), "another target cannot borrow a pantry result");
        // Eviction can only recompute facts; it never changes the result or grants access.
        for (int x = 0; x < 65; x++) knowledge.interactionStations(target.offset(x, 0, 8), shortReach);
        assertEquals(contacts, knowledge.interactionStations(target, reach));
        var codec = new FrontierWorldStateCodec(); var recovered = codec.decode(codec.encode(state));
        assertEquals(contacts, ResourceStorageNavigation.forEndpoint(recovered, endpoint)
                .forProfile(io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile.VILLAGER)
                .interactionStations(target, reach), "recovery derives the same facts without retaining a mutable cache");
    }

    private static FrontierWorldState donated() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:upper-pantry"), 139,
                FrontierRulesets.installed("frontier-v3-clinical-care-r35")));
        var home = state.bootstrap().settlements().getFirst();
        var change = SettlementStaffingComposition.change(state, home.id(), 1);
        if (change.isPresent()) state = SettlementStaffingComposition.reduce(state, home.id(), change.orElseThrow());
        var container = upper(state); var inventory = state.inventory(); var items = new HashMap<>(inventory.items());
        for (int slot = 0; slot < 2; slot++) {
            var item = new ExactItemStack(new SubjectId("item:upper-donation-" + slot), home.id(), "minecraft:iron_sword", 1,
                    new InventoryCustody.ContainerSlot(container, slot), new ItemCondition(250, 0));
            items.put(item.id(), item);
        }
        // Retain the old failure mode on the current building's actual upper store.
        // Its container top is not a legal standing contact, even when within reach.
        var historical = new SurfaceAnchor(inventory.surfaces().get(container).position());
        var record = inventory.containers().get(container); var policy = record.storage().orElseThrow();
        var records = ImmutableLookupMap.withEntry(inventory.containers(), container, record.withStorage(new ResourceStoragePolicy(
                policy.endpoint().withStation(historical), policy.filter(), policy.priority(), policy.role())));
        return state.withInventory(new ExactInventory(records, items, inventory.cargo(), inventory.playerItems(),
                inventory.worldCarrierItems(), inventory.conflicts(), inventory.surfaces(), inventory.economics(), inventory.fungibleResources()));
    }
    private static SubjectId upper(FrontierWorldState state) {
        var kitchen = state.bootstrap().settlements().getFirst().structures().stream()
                .filter(building -> building.kind() == StructureKind.KITCHEN).findFirst().orElseThrow();
        var food = CommunalDiningPlan.initialFoodStorage(state.bootstrap(), kitchen.settlementId());
        return state.inventory().containers().values().stream()
                .filter(record -> !record.id().equals(food))
                .filter(record -> record.storage().filter(policy -> policy.endpoint() instanceof ShipmentEndpoint.Storage endpoint
                        && endpoint.facilityId().filter(kitchen.id()::equals).isPresent()).isPresent())
                .filter(record -> {
                    var surface = state.inventory().surfaces().get(record.id());
                    return surface != null && surface.fixed() && surface.position().y() >= kitchen.anchor().y() + 2;
                })
                .sorted(Comparator.comparing(ContainerRecord::id))
                .map(ContainerRecord::id).findFirst().orElseThrow();
    }
    @Test void upperPantryWeaponsAppointGuardsUsingReachableFloorContactsAndKeepThoseContactsAcrossRecovery() {
        var state = donated(); var home = state.bootstrap().settlements().getFirst().id(); var container = upper(state);
        var declared = state.inventory().containers().get(container).storage().orElseThrow().endpoint();
        var profile = state.actorLocations().get(new SubjectId("resident:1-16")).navigationProfile();
        assertTrue(ResourceStorageNavigation.forEndpoint(state, declared).forProfile(profile).geometry().supportExcluded(declared.station()),
                "the production fixture must retain the original container-top contact");
        var before = state.inventory();
        for (var event : GuardWorkProcess.review(state, GuardContinuation.review(home, 2000), 2000))
            if (event.payload() instanceof GuardDutyEvent appointed) state = GuardWorkProcess.reduce(state, event.subject(), appointed, 2000);
        var duties = GuardEquipment.in(state, home);
        assertEquals(2, duties.size());
        assertSame(before, state.inventory(), "appointment selects stock; it cannot issue or manufacture it");
        for (var duty : duties) {
            assertEquals(container, duty.source().containerId());
            assertNotEquals(declared.station(), duty.source().station());
            assertTrue(BlockInteractionReach.VANILLA_ADULT_PEDESTRIAN.contains(duty.source().station(), state.inventory().surfaces().get(container).position()));
            assertFalse(state.inventory().surfaces().values().stream().anyMatch(surface -> surface.fixed() && surface.position().equals(duty.source().station().support())));
            assertTrue(GuardAuthority.sourceAvailable(state, duty));
            var actor = state.actorLocations().get(duty.execution().actorId());
            assertEquals(duty.source().station(), ResourceStorageNavigation.plannedPath(state, actor.supportingSurface(), actor.navigationProfile(), duty.source()).getLast());
            assertEquals(duty.source().station(), GuardAuthority.order(state, duty).station());
        }
        var codec = new FrontierWorldStateCodec(); var recovered = codec.decode(codec.encode(state));
        assertEquals(state, recovered);
        for (var duty : duties) assertTrue(GuardAuthority.sourceAvailable(recovered, duty));
        var exact = recovered; var duty = duties.getFirst();
        assertThrows(IllegalArgumentException.class, () -> ResourceStorageAccess.at(exact,
                duty.source().withStation(SurfaceAnchor.at(duty.source().station().x() + 20, duty.source().station().y(), duty.source().station().z()))));
        var blocked = state.withInventory(state.inventory().withSurfaceStatus(container, ContainerSurfaceStatus.CONFLICT));
        assertFalse(WorkEquipmentSelection.hasAvailable(blocked, home, GuardEquipment.REQUIREMENTS, Set.of()));
    }
    @Test void foodInTheRetainedUpperBarrelReachesNutritionWithoutMovingTheContainerOrItsContentsToAnotherStore() {
        var state=donated();var home=state.bootstrap().settlements().getFirst();var target=upper(state);
        var original=CommunalDiningPlan.initialFoodStorage(state.bootstrap(),home.id());
        var source=FungibleResourceCustodySupport.accountAtContainer(state,original).orElseThrow();
        var ledger=state.inventory().fungibleResources();var destination=ReferenceContainerCustody.scopeId(target);
        var moved=ledger.transferToNewAccount(source.id(),new CustodyAccount(destination,new ResourceCustody.Container(target),source.lotQuantities(),Map.of()));
        state=state.withInventory(state.inventory().withFungibleResources(moved));
        var access=ResourceStorageAccess.at(state,target);var actor=new SubjectId("resident:1-14");
        assertTrue(ResourceStorageNavigation.forEndpoint(state,access.endpoint()).forActor(state,actor).clearStation(access.interactionStation(state)));
        var point=ServiceBoundaryComposition.geometry(state,ServiceBoundaryComposition.declaration(state,target).identity());
        assertEquals(access.interactionStation(state),point.station());
        state=state.withActorBody(actor,point.waitingSurfaces().getFirst().standingBody());
        state=state.withHumanPopulation(state.humanPopulation().accrueHunger(actor,27000,state.bootstrap().ruleset().residentLife()));
        var start=ResidentMealProcess.selectSourceAtYield(state,actor,27000).orElseThrow();
        assertEquals(target,start.meal().depotId());
        state=ResidentMealProcess.reduceStarted(state,actor,start);
        var completed=ConcurrentMealAccessTest.finishMeals(state,List.of(actor));
        assertFalse(completed.humanPopulation().meals().containsKey(actor));
        assertEquals(ResidentNutritionStatus.NOURISHED,completed.humanPopulation().nutrition(actor).status());
        assertEquals(state.inventory().surfaces().get(target),completed.inventory().surfaces().get(target));
        assertEquals(2,completed.inventory().items().values().stream().filter(item->item.custody() instanceof InventoryCustody.ContainerSlot slot&&slot.containerId().equals(target)).count());
    }

}
