package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRoutePlanning;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DiningStorageAvailabilityTest {
    private static ResidentWorkAvailabilityPort.Read read(FrontierWorldState state, ResidentProfile worker) {
        var calculation = DiningStorageAvailability.prepare(state, worker, 1200);
        for (int turn = 0; turn < 4096; turn++)
            if (calculation.advance(PreparationSliceBudget.bounded(1))) return calculation.result().orElseThrow();
        throw new AssertionError("dining availability did not resume its bounded inquiry");
    }
    @Test void partialReservationClosesTheFlowUntilRealReceiptIncludingRecovery() throws Exception {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:dining-availability"),
                20260918065L, FrontierRulesets.installed("frontier-v3-quarry-graybox-r6")));
        var home = state.bootstrap().settlements().getFirst().id();
        var worker = state.humanPopulation().residents().values().stream().filter(value -> value.settlementId().equals(home)
                && value.capability(HumanCapability.LOGISTICS) > 0 && value.capability(HumanCapability.SECURITY) > 0)
                .sorted(Comparator.comparing(ResidentProfile::id)).findFirst().orElseThrow();
        state = state.withStrategicPlans(state.strategicPlans().withWorkPermissions(home, new ResidentWorkPermissions(Map.of(
                ResidentWorkKind.LOGISTICS, Map.of(worker.id(), 1), ResidentWorkKind.GUARD, Map.of(worker.id(), 2)), Map.of())));
        var empty = read(state, worker); assertFalse(empty.available()); assertTrue(empty.current(state, 1201));
        var source = FrontierWorldState.depotId(home);
        assertFalse(ResidentDiningPlaces.pantry(state, home, source));
        var policy = state.inventory().containers().get(source).storage().orElseThrow();
        state = new ResourceStoragePolicyChanged(source, policy, new ResourceStoragePolicy(policy.endpoint(),
                policy.filter().excluding(Set.of("minecraft:bread")), policy.priority(), policy.role())).apply(state, home);
        var account = FungibleResourceCustodySupport.accountAtContainer(state, source).orElseThrow();
        var lot = new SubjectId("lot:dining-availability"); var staging = new SubjectId("custody:dining-availability");
        var ledger = state.inventory().fungibleResources().issue(new ResourceLot(lot, home, "minecraft:bread", 3,
                "fixture:misplaced-food", List.of()), new CustodyAccount(staging, new ResourceCustody.Container(source), Map.of(lot, 3), Map.of()));
        state = state.withInventory(state.inventory().withFungibleResources(ledger.transfer(staging, account.id(), Map.of(lot, 3), Map.of())));
        assertFalse(empty.current(state, 1201), "new stock invalidates a closed negative inquiry");
        var request = DiningStorageSupply.requests(state, home).stream().filter(value -> value.kind().equals("minecraft:bread")
                && value.source().container().orElseThrow().equals(source)).findFirst().orElseThrow();
        // Keep one real pantry so another eligible destination cannot hide a duplicate-flow defect.
        for (var id : ResourceStorageSelection.declaredContainers(state.inventory(), home, Set.of(ResourceStorageRole.WAREHOUSE))) {
            if (id.equals(request.receiver().containerId()) || !ResidentDiningPlaces.pantry(state, home, id)) continue;
            var before = state.inventory().containers().get(id).storage().orElseThrow();
            state = new ResourceStoragePolicyChanged(id, before, new ResourceStoragePolicy(before.endpoint(), before.filter(),
                    before.priority(), ResourceStorageRole.LOCAL_BUFFER)).apply(state, home);
        }
        ResidentWorkAvailabilityPort.Read positive;
        try (var forbidden = PedestrianRoutePlanning.bind((geometry, start, target) -> { throw new AssertionError("availability started route search"); })) {
            positive = read(state, worker); assertTrue(positive.available()); assertTrue(positive.current(state, 1201));
            var preference = ResidentWorkComposition.SELECTION.readPreference(state, worker, ResidentWorkKind.GUARD, 1200).orElseThrow();
            assertFalse(preference.preferred(), "the actual guard selector respects higher-priority food hauling");
        }
        var offer = InternalShipmentPlanning.prepare(state, worker, request.source(), request.receiver(), "minecraft:bread", 2, 1200).orElseThrow();
        state = InternalShipmentStateSupport.dispatch(state, home, offer);
        assertEquals(1, state.inventory().fungibleResources().unclaimedQuantity(account.id(), home, "minecraft:bread"));
        assertFalse(positive.current(state, 1201), "an accepted flow invalidates its ready existence witness");
        var blocked = read(state, worker); assertFalse(blocked.available(), "remaining stock cannot recruit another courier for this flow");
        assertTrue(blocked.current(state, 1201));
        var codec = new FrontierWorldStateCodec(); state = codec.decode(codec.encode(state));
        assertFalse(read(state, worker).available(), "restored reservations still suppress duplicate couriers");
        var shipment = offer.shipment(); var actor = shipment.execution().actorId();
        state = state.withActorBody(actor, shipment.sender().station().standingBody());
        state = ShipmentStateSupport.transferCold(state, shipment.id(), shipment.id(), 1, Shipment.Status.AWAITING_LOAD);
        state = state.withActorBody(actor, shipment.receiver().station().standingBody());
        state = ShipmentStateSupport.transferCold(state, shipment.id(), shipment.id(), 2, Shipment.Status.CARRYING);
        var delivered = state.shipments().shipments().get(shipment.id());
        state = InternalShipmentStateSupport.receive(state, shipment.id(), new InternalShipmentReceived(shipment.id(),
                delivered.revision(), delivered.reception().orElseThrow().id()));
        assertTrue(read(state, worker).available(), "the remaining partial batch becomes eligible after actual receipt");
    }
}
