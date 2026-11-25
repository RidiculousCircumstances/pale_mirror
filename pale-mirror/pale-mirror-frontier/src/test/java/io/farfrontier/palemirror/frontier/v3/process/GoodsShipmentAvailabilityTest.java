package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GoodsShipmentAvailabilityTest {
    private record Fixture(FrontierWorldState state, ResidentProfile worker, GoodsParticipant seller, GoodsParticipant buyer) { }
    private static Fixture initial() {
        var state = ConsolidatedTradeFixture.initial(new WorldId("frontier:shipping-availability"), 20260918065L, false);
        var seller = state.companies().goodsTrade().participants().participants().get(new SubjectId("settlement:1"));
        var buyer = state.companies().goodsTrade().participants().participants().get(seller.known().getFirst().party().id());
        var home = seller.settlementId();
        var worker = state.humanPopulation().residents().values().stream().filter(value -> value.settlementId().equals(home)
                && value.capability(HumanCapability.LOGISTICS) > 0 && value.capability(HumanCapability.SECURITY) > 0)
                .sorted(Comparator.comparing(ResidentProfile::id)).findFirst().orElseThrow();
        state = state.withStrategicPlans(state.strategicPlans().withWorkPermissions(home, new ResidentWorkPermissions(Map.of(
                ResidentWorkKind.LOGISTICS, Map.of(worker.id(), 1), ResidentWorkKind.GUARD, Map.of(worker.id(), 2)), Map.of())));
        assertTrue(SettlementLabourAllocation.canCommitToMission(state, home, ResidentWorkKind.LOGISTICS, List.of(worker.id())));
        return new Fixture(state, worker, seller, buyer);
    }
    private static FrontierWorldState reserve(Fixture fixture) {
        var state = fixture.state(); var seller = fixture.seller(); var buyer = fixture.buyer();
        var source = FrontierWorldState.depotId(seller.settlementId()); var destination = FrontierWorldState.depotId(buyer.settlementId());
        var sell = new GoodsTradeOrder(new SubjectId("order:availability-ask"), seller.party(), GoodsTradeOrder.Side.SELL, source,
                "minecraft:bread", 1, 0, FixedScalar.ONE, 1000);
        var buy = new GoodsTradeOrder(new SubjectId("order:availability-bid"), buyer.party(), GoodsTradeOrder.Side.BUY, destination,
                "minecraft:bread", 1, 0, FixedScalar.ONE, 1000);
        state = state.withCompanies(state.companies().withGoodsTrade(state.companies().goodsTrade().place(sell).place(buy)));
        var contract = new SubjectId("contract:availability"); var claim = new SubjectId("claim:availability");
        var account = FungibleResourceCustodySupport.accountAtContainer(state, source).orElseThrow();
        var resources = state.inventory().fungibleResources();
        var lot = account.lotQuantities().keySet().stream().filter(id -> resources.lots().get(id).itemKind().equals("minecraft:bread"))
                .sorted().findFirst().orElseThrow();
        var declaration = new GoodsTradeContract(contract, sell.id(), buy.id(), seller.party(), buyer.party(),
                new GoodsTradeFulfillment(GoodsTradeFulfillment.Mode.SELLER_DELIVERY, seller.party()), source, destination,
                "minecraft:bread", 1, FixedScalar.ONE, new SubjectId("reservation:availability"), 0, Map.of(claim, 1), Map.of());
        var allocation = new ClaimAllocation(claim, contract, seller.party().id(), "minecraft:bread", 1, Map.of(lot, 1), ClaimPurpose.GOODS_TRADE);
        var payload = new GoodsTradeReserved(declaration, List.of(new GoodsTradeStockAllocation(account.id(), allocation,
                GoodsTradeStockAllocation.Authority.COLD, 0)));
        return FrontierWorldRuntimeDefinition.reduce(state, new FrontierEvent(FrontierEvent.SCHEMA_VERSION,
                new EventId("event:availability"), new TransactionId("transaction:availability"), state.bootstrap().worldId(),
                new Revision(1), new SimInstant(1), seller.party().id(), CauseChain.root(new CommandId("command:availability")), payload));
    }
    private static ResidentWorkAvailabilityPort.Read read(FrontierWorldState state, ResidentProfile worker) {
        var calculation = GoodsShipmentAvailability.prepare(state, worker, 2);
        for (int turns = 0; turns < 4096; turns++) if (calculation.advance(PreparationSliceBudget.bounded(1)))
            return calculation.result().orElseThrow();
        throw new AssertionError("bounded shipment inquiry made no progress");
    }
    private static void warm(FrontierWorldState state, Fixture fixture, CooperativePedestrianPlanner routes) {
        var source = GoodsParticipantStorage.endpoint(state, FrontierWorldState.depotId(fixture.seller().settlementId()));
        var receiver = GoodsParticipantStorage.endpoint(state, FrontierWorldState.depotId(fixture.buyer().settlementId()));
        GoodsShipmentPlanning.routeStatus(state, source, receiver, new SubjectId("shipment:goods/claim-availability"));
        for (int slice = 0; slice < 4096 && (routes.pendingCount() + routes.deferredCount()) > 0; slice++) routes.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK, () -> true);
        assertEquals(0, (routes.pendingCount() + routes.deferredCount()));
        assertEquals(PedestrianRouteResult.Status.FOUND, GoodsShipmentPlanning.routeStatus(state, source, receiver,
                new SubjectId("shipment:goods/claim-availability")));
    }
    @Test void aNewAcceptedDeliveryRetiresTheClosedEmptyInquiryWithoutSearchingOnPublication() throws Exception {
        var fixture = initial(); var before = fixture.state(); var after = reserve(fixture);
        try (var forbidden = PedestrianRoutePlanning.bind((geometry, start, target) -> { throw new AssertionError("availability acquired a route"); })) {
            var empty = read(before, fixture.worker()); assertFalse(empty.available()); assertTrue(empty.current(before, 3));
            assertFalse(empty.current(after, 3)); assertTrue(before.companies().goodsTrade().contracts().isEmpty());
        }
    }
    @Test void unresolvedDeliveryRetainsNoRouteReservationAndReadyEvidenceInvalidatesItWithoutAWorldEvent() throws Exception {
        var fixture = initial(); var state = reserve(fixture);
        try (var routes = new CooperativePedestrianPlanner(); var binding = PedestrianRoutePlanning.bind(routes)) {
            var absent = read(state, fixture.worker()); assertFalse(absent.available()); assertTrue(absent.current(state, 3));
            assertEquals(0, (routes.pendingCount() + routes.deferredCount()), "only the selected operation may acquire a route");
            warm(state, fixture, routes);
            assertFalse(absent.current(state, 3), "operational readiness can change without a canonical revision");
            assertTrue(read(state, fixture.worker()).available());
        }
    }
    @Test void readyDeliveryFeedsRealWorkPreferenceAndKeepsItsProofAfterForeignMotionAndCacheRelease() throws Exception {
        var fixture = initial(); var state = reserve(fixture); ResidentWorkAvailabilityPort.Read chosen;
        ResidentWorkSelection.Preference preference;
        try (var routes = new CooperativePedestrianPlanner(); var binding = PedestrianRoutePlanning.bind(routes)) {
            warm(state, fixture, routes); chosen = read(state, fixture.worker()); assertTrue(chosen.available());
            preference = ResidentWorkComposition.SELECTION.readPreference(state, fixture.worker(), ResidentWorkKind.GUARD, 2).orElseThrow();
            assertFalse(preference.preferred());
        }
        var foreign = state.bootstrap().settlements().getLast().residents().getLast().id();
        var changed = state.withActorBody(foreign, state.actorLocations().get(foreign).body().offset(1, 0, 0));
        try (var forbidden = PedestrianRoutePlanning.bind((geometry, start, target) -> { throw new AssertionError("publication restarted delivery planning"); })) {
            assertTrue(chosen.current(changed, 3)); assertTrue(preference.current(changed, 3));
            var revoked = state.withStrategicPlans(state.strategicPlans().withWorkPermissions(fixture.seller().settlementId(),
                    new ResidentWorkPermissions(Map.of(ResidentWorkKind.GUARD, Map.of(fixture.worker().id(), 2)), Map.of())));
            assertFalse(chosen.current(revoked, 3));
        }
    }
}
