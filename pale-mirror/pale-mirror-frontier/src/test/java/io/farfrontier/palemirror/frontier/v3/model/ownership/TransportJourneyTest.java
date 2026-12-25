package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.expedition.*;
import io.farfrontier.palemirror.frontier.v3.model.group.UnitGroup;
import io.farfrontier.palemirror.frontier.v3.model.group.GroupTravelCohesion;
import io.farfrontier.palemirror.frontier.v3.model.group.GroupTravelPolicy;
import io.farfrontier.palemirror.frontier.v3.model.navigation.ActorPositionView;
import io.farfrontier.palemirror.frontier.v3.model.navigation.MovementPermission;
import io.farfrontier.palemirror.frontier.v3.model.navigation.RouteSpatialIndex;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import io.farfrontier.palemirror.frontier.v3.persistence.TransportOwnerCodec;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Pure publication-boundary checks. Explicit COLD positions are inputs;
 * these cases do not claim native pathfinding or a completed economic journey. */
class TransportJourneyTest {
    static final WorldId WORLD = new WorldId("test:transport-journey");
    static final SubjectId HOME = new SubjectId("test:home"), OTHER = new SubjectId("test:other"), GUIDE = new SubjectId("test:guide"), PACK = new SubjectId("test:pack"), MISSION = new SubjectId("test:mission");
    static final CanonicalOwnerId OWNER = owner(CanonicalOwnerId.Kind.TRANSPORT, HOME);
    static final SurfaceAnchor ZERO = SurfaceAnchor.at(0, 64, 0), STEP = SurfaceAnchor.at(1, 65, 0), END = SurfaceAnchor.at(2, 65, 0);
    static CanonicalOwnerId owner(CanonicalOwnerId.Kind kind, SubjectId subject) { return new CanonicalOwnerId(WORLD, kind, subject); }
    static ResidentAuthorityChange.Acquire acquire(SubjectId actor) {
        return new ResidentAuthorityChange.Acquire(owner(CanonicalOwnerId.Kind.ACTOR_EXECUTION, actor), new OwnerOperationId(OWNER, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.GROUP_MEMBER, MISSION, ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.GROUP_MEMBER).interruption()),
                ResidentAuthorityChange.Admission.VACANT, Optional.empty());
    }
    static final class Fixture {
        final Map<SubjectId, ResidentAuthorityState> authorities = new HashMap<>();
        final TransportJob offer;
        TransportOwnerState state;
        Fixture() {
            var requests = Map.of(PACK, acquire(PACK), GUIDE, acquire(GUIDE));
            for (var request : requests.values()) authorities.put(request.target().subject(), ResidentAuthorityState.vacant(request.target(), Map.of(OWNER, Set.of(ActorActivityKind.GROUP_MEMBER))).opened(request).completed());
            var asset = new TransportAsset(PACK, HOME, TransportAsset.Kind.CHEST_DONKEY, new SubjectId("test:chest"), 15, END, Optional.empty());
            var source = new ShipmentEndpoint.Storage(OTHER, new SubjectId("test:source"), ZERO, Optional.empty(), ZERO);
            var destination = new ShipmentEndpoint.Storage(HOME, new SubjectId("test:receiver"), END, Optional.empty(), END);
            var lot = new SubjectId("test:lot");
            var permit = new ResourceCargoPermit(new SubjectId("test:parcel"), owner(CanonicalOwnerId.Kind.RESOURCE_CUSTODY, OTHER), owner(CanonicalOwnerId.Kind.RESOURCE_CUSTODY, HOME),
                    new ResidentAuthorityState.Grant(requests.get(PACK), requests.get(PACK).successor()), ContainerResourceAccounts.id((ResourceCustody.Container) source.custody()), new SubjectId("test:loaded"),
                    new ClaimAllocation(new SubjectId("test:claim"), MISSION, OTHER, "minecraft:wheat", 64, Map.of(lot, 64), ClaimPurpose.GOODS_TRADE), source, destination,
                    Map.of(lot, new SubjectId("test:bought")), Optional.of(asset.containerId()));
            var members = List.of(new UnitGroup.Member(PACK, UnitGroup.Role.CARRIER, ActorActivityKind.GROUP_MEMBER, MISSION), new UnitGroup.Member(GUIDE, UnitGroup.Role.GUIDE, ActorActivityKind.GROUP_MEMBER, MISSION));
            var group = new UnitGroup(new SubjectId("test:group"), new UnitGroup.Mission(UnitGroup.MissionKind.TRANSPORT, MISSION), members, UnitGroup.Formation.COLUMN, UnitGroup.Phase.READY, 1, 0, Optional.empty());
            var plan = new ExpeditionProvisioning.Plan("minecraft:bread", 100, Map.of(GUIDE, new ExpeditionProvisioning.PersonalSupply(GUIDE, 0, 0)), 0, 1,
                    ExpeditionProvisioning.Transport.PACK_ANIMAL, ExpeditionProvisioning.Refusal.NONE);
            offer = new TransportJob(MISSION, owner(CanonicalOwnerId.Kind.TRADE, HOME), new SubjectId("test:deal"), TransportOrganization.Itinerary.DESTINATION_COLLECTION,
                    group, requests, Map.of(), Optional.of(asset.reserve(MISSION)), END, ZERO, END, plan, List.of(), List.of(permit),
                    Map.of(permit.delivery(), new ActorItemSlot.AttachedStorage(asset.containerId())), TransportJob.Phase.ADMITTING, 0, 1);
            state = TransportOwnerState.fresh(OWNER, Set.of(GUIDE), Map.of(PACK, asset)).admit(offer, 1);
        }
        TransportReview.Input input(Map<SubjectId, SurfaceAnchor> positions, Optional<UnitGroup.Journey> journey) {
            var members = new HashMap<SubjectId, TransportReview.Member>();
            for (var entry : positions.entrySet()) {
                var physical = owner(CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, entry.getKey());
                var body = new ActorBodyOwnerState(new ActorBodyState(physical, ActorLocation.standingOn(entry.getValue(), entry.getKey().equals(PACK) ? ActorKind.PACK_ANIMAL : ActorKind.RESIDENT,
                        entry.getKey().equals(PACK) ? UnitNavigationProfile.DONKEY : UnitNavigationProfile.VILLAGER), FencedRecoveryState.empty()), Optional.empty());
                members.put(entry.getKey(), new TransportReview.Member(authorities.get(entry.getKey()), body, Optional.empty(), Optional.of(new ResourceStockColdChange.Actor(body,
                        new ActorBodyTravel.Vacancy(physical, ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0)))));
            }
            var stocks = new HashMap<CanonicalOwnerId, ResourceStockState>();
            for (var stock : List.of(offer.cargo().getFirst().source(), offer.cargo().getFirst().destination())) stocks.put(stock,
                    ResourceStockState.fresh(stock, FungibleResourceLedger.empty(), Map.of(owner(CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, stock.subject()), Set.of(ActorActivityKind.MEAL)),
                            ResourceStockSources.fresh(List.of())));
            return new TransportReview.Input(members, stocks, journey, TransportReview.Inventory.waiting(), Optional.empty(), 10);
        }
        void step(TransportReview.Input input) {
            TransportReview.review(state, input).ifPresent(change -> state = TransportOwnerCodec.event(TransportOwnerCodec.event(change)).apply(state));
            state = TransportOwnerCodec.snapshot(TransportOwnerCodec.snapshot(state));
        }
    }

    @Test void admissionRequiresItsDeclaredFreeAssetAndRejectsAProposalWithInventedCapacity() {
        var fixture = new Fixture(); var reserved = fixture.offer.asset().orElseThrow();
        var declared = reserved.release(MISSION);
        var available = TransportOwnerState.fresh(OWNER, Set.of(GUIDE), Map.of(PACK, declared));
        var admitted = TransportOwnerCodec.snapshot(TransportOwnerCodec.snapshot(available.admit(fixture.offer, 1)));
        assertEquals(reserved, admitted.assets().get(PACK));
        assertThrows(IllegalArgumentException.class, () -> admitted.assets().get(PACK).reserve(new SubjectId("test:other-mission")));
        assertThrows(IllegalArgumentException.class, () -> admitted.assets().get(PACK).release(new SubjectId("test:other-mission")));
        var absent = TransportOwnerState.fresh(OWNER, Set.of(GUIDE), Map.of());
        assertEquals("transport admission lacks its actual free asset",
                assertThrows(IllegalArgumentException.class, () -> absent.admit(fixture.offer, 1)).getMessage());
        var fake = new TransportAsset(PACK, HOME, reserved.kind(), reserved.containerId(), 14, reserved.homeStation(), reserved.missionId());
        var offer = fixture.offer;
        var forged = new TransportJob(offer.id(), offer.requester(), offer.requestId(), offer.itinerary(), offer.group(), offer.admissions(), offer.releases(),
                Optional.of(fake), offer.home(), offer.source(), offer.destination(), offer.provisions(), offer.supplyOrders(), offer.cargo(), offer.cargoSlots(), offer.phase(), offer.item(), offer.transition());
        assertEquals("transport admission lacks its actual free asset",
                assertThrows(IllegalArgumentException.class, () -> available.admit(forged, 1)).getMessage());
        assertEquals(declared, available.assets().get(PACK), "a refused proposal cannot reserve or enlarge the declared asset");
        java.util.function.BiFunction<UnitGroup, Map<SubjectId, ResidentAuthorityChange.Acquire>, TransportJob> candidate = (group, admissions) ->
                new TransportJob(offer.id(), offer.requester(), offer.requestId(), offer.itinerary(), group, admissions, offer.releases(), offer.asset(),
                        offer.home(), offer.source(), offer.destination(), offer.provisions(), offer.supplyOrders(), offer.cargo(), offer.cargoSlots(), offer.phase(), offer.item(), offer.transition());
        var group = offer.group();
        var foreignMission = new UnitGroup(group.id(), new UnitGroup.Mission(UnitGroup.MissionKind.TRANSPORT, new SubjectId("test:foreign-mission")),
                group.members(), group.formation(), group.phase(), group.revision(), group.goalOrdinal(), group.journey());
        assertThrows(IllegalArgumentException.class, () -> candidate.apply(foreignMission, offer.admissions()));
        assertThrows(IllegalArgumentException.class, () -> candidate.apply(group, Map.of(PACK, offer.admissions().get(PACK))), "every actual participant needs its admission");
        assertThrows(IllegalArgumentException.class, () -> candidate.apply(group, Map.of(PACK, offer.admissions().get(PACK), GUIDE, acquire(OTHER))),
                "a foreign participant cannot occupy the named guide's admission");
        assertEquals(declared, available.assets().get(PACK));
    }
    @Test void assemblyRechecksCurrentProvisionsInsteadOfDepartingOnTheOldForecast() {
        var f = new Fixture();
        var journey = new UnitGroup.Journey(END, List.of(STEP, END), 1, Map.of(PACK, END, GUIDE, STEP));
        var assembled = f.offer.phase(TransportJob.Phase.ASSEMBLING).journey(f.offer.group().start(1, journey));
        f.state = f.state.working(assembled, Optional.empty());
        var arrival = f.input(Map.of(PACK, END, GUIDE, STEP), Optional.empty());
        f.step(arrival.withDeparture(new TransportReview.Departure(MISSION, Map.of(GUIDE, 1))));
        assertEquals(TransportJob.Phase.CANCELLING, f.state.job().orElseThrow().phase(), "actual shortage has an explicit cleanup outcome");
        f.state = f.state.working(assembled, Optional.empty());
        f.step(arrival.withDeparture(new TransportReview.Departure(MISSION, Map.of(GUIDE, 0))));
        assertEquals(TransportJob.Phase.TO_SOURCE, f.state.job().orElseThrow().phase(), "sufficient current nutrition allows the same journey");
    }
    @Test void departingCollectionRetiresHomeFoodAccessUntilTheParticipantIsReleased() {
        var fixture = new Fixture(); var participant = fixture.offer.grant(GUIDE);
        fixture.state = fixture.state.working(fixture.offer.phase(TransportJob.Phase.PROVISIONING), Optional.empty());
        assertTrue(fixture.state.job().orElseThrow().permitsHomeFood(participant));
        for (var phase : List.of(TransportJob.Phase.TO_SOURCE, TransportJob.Phase.TAKE, TransportJob.Phase.TO_DESTINATION,
                TransportJob.Phase.RETURNING, TransportJob.Phase.RELEASING)) {
            fixture.state = fixture.state.working(fixture.state.job().orElseThrow().phase(phase), Optional.empty());
            fixture.state = TransportOwnerCodec.snapshot(TransportOwnerCodec.snapshot(fixture.state));
            assertFalse(fixture.state.job().orElseThrow().permitsHomeFood(participant),
                    "a retained mission cannot start a detailed meal search back to home: " + phase);
        }
        var request = acquire(GUIDE);
        var foreign = new ResidentAuthorityChange.Acquire(request.target(),
                new OwnerOperationId(owner(CanonicalOwnerId.Kind.TRANSPORT, OTHER), OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1),
                request.expectedGeneration(), request.predecessor(), request.activity(), request.admission(), request.continuation());
        assertFalse(fixture.offer.phase(TransportJob.Phase.PROVISIONING)
                .permitsHomeFood(new ResidentAuthorityState.Grant(foreign, foreign.successor())),
                "another controller's grant cannot authorize home provisioning");
    }
    @Test void intermediateSegmentAndOneArrivedMemberCannotAwardTheWholeGroupDestination() {
        var f = new Fixture(); var initial = Map.of(PACK, ZERO, GUIDE, ZERO);
        f.step(f.input(initial, Optional.empty()));
        assertEquals(TransportJob.Phase.WAITING_FUNDING, f.state.job().orElseThrow().phase());
        // This movement test starts after funded provisioning and merchandise admission.
        f.state = f.state.working(f.state.job().orElseThrow().phase(TransportJob.Phase.ASSEMBLING), Optional.empty());
        f.step(f.input(initial, Optional.empty()));
        assertEquals(TransportJob.Phase.ASSEMBLING, f.state.job().orElseThrow().phase());
        var partial = new UnitGroup.Journey(END, List.of(ZERO, STEP), 1, Map.of(PACK, STEP, GUIDE, ZERO));
        f.step(f.input(initial, Optional.of(partial)));
        f.step(f.input(Map.of(PACK, STEP, GUIDE, STEP), Optional.empty()));
        assertEquals(partial, f.state.job().orElseThrow().group().journey().orElseThrow());
        f.step(f.input(Map.of(PACK, STEP, GUIDE, ZERO), Optional.empty()));
        assertEquals(TransportJob.Phase.ASSEMBLING, f.state.job().orElseThrow().phase());
        var finalLeg = new UnitGroup.Journey(END, List.of(STEP, END), 1, Map.of(PACK, END, GUIDE, STEP));
        f.step(f.input(Map.of(PACK, STEP, GUIDE, ZERO), Optional.of(finalLeg)));
        assertEquals(finalLeg, f.state.job().orElseThrow().group().journey().orElseThrow());
        f.step(f.input(Map.of(PACK, END, GUIDE, ZERO), Optional.empty()));
        assertEquals(TransportJob.Phase.ASSEMBLING, f.state.job().orElseThrow().phase());
        f.step(f.input(Map.of(PACK, END, GUIDE, STEP), Optional.empty()));
        assertEquals(TransportJob.Phase.TO_SOURCE, f.state.job().orElseThrow().phase());
    }
    @Test void geographicForecastWaitsForEveryExactParticipantContactAcrossSnapshotRecovery() {
        var f = new Fixture();
        f.state = f.state.working(f.offer.phase(TransportJob.Phase.ASSEMBLING), Optional.empty());
        var corridor = new io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor("test:geography",
                List.of(new io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor.Point(.5, 65, .5),
                        new io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor.Point(2.5, 66, .5)), List.of(3.0));
        var journey = UnitGroup.Journey.geographic(END, corridor, Map.of(PACK, END, GUIDE, STEP));
        var origin = Map.of(PACK, ZERO, GUIDE, ZERO);
        f.step(f.input(origin, Optional.of(journey)));
        assertEquals(journey, f.state.job().orElseThrow().group().journey().orElseThrow(), "the mission's coarse corridor survives its real owner codec");
        assertTrue(f.state.job().orElseThrow().group().journey().orElseThrow().route().isEmpty(), "forecast coordinates are not supported pedestrian edges");
        f.step(f.input(origin, Optional.empty()));
        assertEquals(TransportJob.Phase.ASSEMBLING, f.state.job().orElseThrow().phase(), "a forecast endpoint grants no arrival");
        f.step(f.input(Map.of(PACK, END, GUIDE, ZERO), Optional.empty()));
        assertEquals(TransportJob.Phase.ASSEMBLING, f.state.job().orElseThrow().phase());
        f.step(f.input(Map.of(PACK, END, GUIDE, STEP), Optional.empty()));
        assertEquals(TransportJob.Phase.TO_SOURCE, f.state.job().orElseThrow().phase());
        assertTrue(f.state.job().orElseThrow().group().journey().isEmpty());
    }
    @Test void unavailableUnloadedJourneyCancelsButAPendingCalculationKeepsTheSameMission() {
        var f = new Fixture(); f.state = f.state.working(f.offer.phase(TransportJob.Phase.ASSEMBLING), Optional.empty());
        var waiting = f.input(Map.of(PACK, END, GUIDE, STEP), Optional.empty());
        var retained = f.state;
        f.step(waiting);
        assertEquals(retained, f.state, "waiting for a calculation is not a failed transport");
        f.step(waiting.withUnavailableJourney());
        assertEquals(TransportJob.Phase.CANCELLING, f.state.job().orElseThrow().phase(),
                "an unloaded mission must not retain its crew and finance forever after a final route refusal");
        f.step(waiting);
        assertEquals(TransportJob.Phase.RELEASING, f.state.job().orElseThrow().phase());
        assertTrue(f.state.resource().isEmpty(), "cancellation before departure cannot invent a cargo transfer");
        var retainedTrip = new Fixture();
        var journey = new UnitGroup.Journey(ZERO, List.of(END, STEP, ZERO), 2, Map.of(PACK, ZERO, GUIDE, STEP));
        var accepted = retainedTrip.offer.phase(TransportJob.Phase.TO_SOURCE).journey(retainedTrip.offer.group().start(1, journey));
        retainedTrip.state = retainedTrip.state.working(accepted, Optional.empty());
        var input = retainedTrip.input(Map.of(PACK, END, GUIDE, STEP), Optional.empty());
        var unchanged = retainedTrip.state;
        retainedTrip.step(input);
        assertEquals(unchanged, retainedTrip.state, "an unfinished member route remains a wait");
        retainedTrip.step(input.withUnavailableJourney());
        assertEquals(TransportJob.Phase.CANCELLING, retainedTrip.state.job().orElseThrow().phase(), "a failed continuation is not rescued by the historical accepted corridor");
        retainedTrip.step(input);
        assertTrue(retainedTrip.state.job().orElseThrow().group().journey().isEmpty());
        assertEquals(TransportJob.Phase.RETURNING, retainedTrip.state.job().orElseThrow().phase(), "a remote group retains its ordinary return obligation");
        assertTrue(retainedTrip.state.resource().isEmpty(), "withdrawal was never authorized");
        var loaded = new Fixture();
        loaded.state = loaded.state.working(accepted.phase(TransportJob.Phase.TO_DESTINATION), Optional.empty());
        var returning = loaded.state;
        loaded.step(loaded.input(Map.of(PACK, END, GUIDE, STEP), Optional.empty()).withUnavailableJourney());
        var paused = loaded.state.job().orElseThrow();
        assertEquals(TransportJob.Phase.TO_DESTINATION, paused.phase());
        assertEquals(UnitGroup.Phase.PAUSED, paused.group().phase(), "retire the impossible segment without losing the delivery");
        assertEquals(returning.job().orElseThrow().cargo(), paused.cargo());
        assertEquals(returning.job().orElseThrow().admissions(), paused.admissions());
        assertTrue(loaded.state.resource().isEmpty());
        var retry = new UnitGroup.Journey(TransportReview.target(paused), List.of(END, STEP, ZERO), 2, Map.of(PACK, STEP, GUIDE, ZERO));
        loaded.step(loaded.input(Map.of(PACK, END, GUIDE, STEP), Optional.of(retry)));
        assertEquals(Optional.of(retry), loaded.state.job().orElseThrow().group().journey());
        assertEquals(paused.cargo(), loaded.state.job().orElseThrow().cargo());
        loaded.state = loaded.state.working(accepted, Optional.empty());
        var beforeExport = loaded.input(Map.of(PACK, END, GUIDE, STEP), Optional.empty());
        var permit = accepted.cargo().getFirst(); var stock = beforeExport.stock(permit.source());
        var lot = permit.claim().lotQuantities().keySet().iterator().next();
        var account = new CustodyAccount(permit.cargoAccount(), permit.carriedCustody(), Map.of(lot, 64), Map.of());
        var ledger = new FungibleResourceLedger(Map.of(lot, new ResourceLot(lot, OTHER, "minecraft:wheat", 64, "applied-pickup", List.of())), Map.of(), Map.of(account.id(), account), Map.of());
        var actual = new HashMap<>(beforeExport.stocks()); actual.put(stock.owner(), OwnedStockFixtures.fresh(stock.owner(), ledger, stock.controllers()));
        var carried = loaded.state;
        loaded.step(new TransportReview.Input(beforeExport.members(), actual, beforeExport.journey(), beforeExport.inventory(), beforeExport.refused(), beforeExport.tick()).withUnavailableJourney());
        assertEquals(TransportJob.Phase.TO_SOURCE, loaded.state.job().orElseThrow().phase());
        assertEquals(UnitGroup.Phase.PAUSED, loaded.state.job().orElseThrow().group().phase());
        assertEquals(carried.job().orElseThrow().cargo(), loaded.state.job().orElseThrow().cargo(),
                "an applied TAKE is cargo even before its export receipt or phase update");
    }
    @Test void releasingFirstParticipantDoesNotPreventReleaseOfTheSecond() {
        var f = new Fixture(); f.state = f.state.working(f.offer.phase(TransportJob.Phase.RELEASING), Optional.empty());
        for (int i = 0; i < 6 && f.state.job().orElseThrow().phase() == TransportJob.Phase.RELEASING; i++) {
            f.step(f.input(Map.of(PACK, END, GUIDE, STEP), Optional.empty()));
            for (var release : f.state.job().orElseThrow().releases().values()) {
                var authority = f.authorities.get(release.target().subject()); if (authority.lastCompleted().equals(Optional.of(release))) continue;
                authority = authority.opened(release).checkpointed(new ResidentAuthorityChange.Checkpoint(release, ResidentAuthorityChange.Party.ACTIVITY, OWNER))
                        .checkpointed(new ResidentAuthorityChange.Checkpoint(release, ResidentAuthorityChange.Party.PHYSICAL, owner(CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, release.target().subject()))).completed();
                f.authorities.put(release.target().subject(), authority);
            }
        }
        assertEquals(TransportJob.Phase.LOST, f.state.job().orElseThrow().phase());
        assertTrue(f.authorities.values().stream().allMatch(value -> value.current().isEmpty()));
        assertEquals(UnitGroup.Phase.CLOSED, f.state.job().orElseThrow().group().phase());
        assertFalse(f.state.assets().get(PACK).missionId().isEmpty());
        assertTrue(f.state.acknowledged(f.offer.requestId()).assets().get(PACK).missionId().isEmpty());
    }
    @Test void separatedMembersCannotBothWaitWhenJoiningDifferentStationsOfTheSharedRoute() {
        var f = new Fixture(); var left = SurfaceAnchor.at(-10, 64, 0); var right = SurfaceAnchor.at(10, 64, 0);
        var a = SurfaceAnchor.at(-1, 64, 10); var b = SurfaceAnchor.at(1, 64, 10);
        var route = List.of(a, SurfaceAnchor.at(0, 64, 10), b);
        var group = f.offer.group().start(1, new UnitGroup.Journey(b, route, 2, Map.of(PACK, a, GUIDE, b)));
        var positions = (io.farfrontier.palemirror.frontier.v3.model.navigation.ActorPositionView) actor -> (actor.equals(PACK) ? left : right).standingBody();
        var index = new io.farfrontier.palemirror.frontier.v3.model.navigation.RouteSpatialIndex(route);
        var policy = new io.farfrontier.palemirror.frontier.v3.model.group.GroupTravelPolicy(2, 12, 20);
        var permissions = new ArrayList<Boolean>();
        for (var actor : List.of(PACK, GUIDE)) permissions.add(io.farfrontier.palemirror.frontier.v3.model.group.GroupTravelCohesion.assess(group, actor, positions.pointAt(actor), positions,
                io.farfrontier.palemirror.frontier.v3.model.navigation.MovementPermission.allow(), policy, group.members(), UnitNavigationProfile.DONKEY.width(), index).allowed());
        assertTrue(permissions.contains(true), "the lagging member must be allowed to close the gap");
    }

    @Test void physicalCohesionHoldsTheLeaderButLetsTheLaggingMemberCloseTheGap() {
        var route = java.util.stream.IntStream.rangeClosed(0, 40).mapToObj(x -> SurfaceAnchor.at(x, 64, 0)).toList();
        var group = new Fixture().offer.group().start(1, new UnitGroup.Journey(route.getLast(), route, 40,
                Map.of(PACK, route.getLast(), GUIDE, route.get(37))));
        var index = new RouteSpatialIndex(route); var policy = new GroupTravelPolicy(3, 10, 6);
        var behind = cohesionPositions(25, 0);
        var held = GroupTravelCohesion.assess(group, PACK, ActorPositionView.TravelPoint.at(route.get(26).standingBody()), behind,
                MovementPermission.allow(), policy, group.members(), UnitNavigationProfile.DONKEY.width(), index);
        assertFalse(held.allowed()); assertEquals(MovementPermission.Reason.GROUP_SPATIAL_STRETCH, held.reason());
        assertEquals(Optional.of(GUIDE), held.waitingFor());
        assertTrue(GroupTravelCohesion.assess(group, GUIDE, ActorPositionView.TravelPoint.at(route.get(1).standingBody()), behind,
                MovementPermission.allow(), policy, group.members(), UnitNavigationProfile.DONKEY.width(), index).allowed());
        assertTrue(GroupTravelCohesion.assess(group, PACK, ActorPositionView.TravelPoint.at(route.get(26).standingBody()), cohesionPositions(25, 25),
                MovementPermission.allow(), policy, group.members(), UnitNavigationProfile.DONKEY.width(), index).allowed(),
                "the same step must use the current peer observation, not a stale durable position");
    }

    @Test void uBendKeepsItsLeaderBehindTheLaggingMemberWithoutUsingDistanceToDestinationAsProgress() {
        var route = new ArrayList<SurfaceAnchor>();
        for (int x = 0; x <= 20; x++) route.add(SurfaceAnchor.at(x, 64, 0));
        for (int z = 1; z <= 20; z++) route.add(SurfaceAnchor.at(20, 64, z));
        for (int x = 19; x >= 0; x--) route.add(SurfaceAnchor.at(x, 64, 20));
        var group = new Fixture().offer.group().start(1, new UnitGroup.Journey(route.getLast(), route, route.size() - 1,
                Map.of(PACK, route.getLast(), GUIDE, route.get(route.size() - 4))));
        var index = new RouteSpatialIndex(route);
        ActorPositionView positions = actor -> route.get(actor.equals(PACK) ? 20 : 0).standingBody();
        var leader = cohortStep(group, PACK, route.get(20), positions, index);
        assertFalse(leader.allowed()); assertEquals(Optional.of(GUIDE), leader.waitingFor());
        assertTrue(cohortStep(group, GUIDE, route.getFirst(), positions, index).allowed(), "the follower may close the route gap around a bend");
    }
    @Test void lateralClosingAtEqualRankProgressesWithoutJumpingBetweenFoldedRouteBranches() {
        var route = java.util.stream.IntStream.rangeClosed(0, 40).mapToObj(x -> SurfaceAnchor.at(x, 64, 0)).toList();
        var group = new Fixture().offer.group().start(1, new UnitGroup.Journey(route.getLast(), route, route.size() - 1,
                Map.of(PACK, route.getLast(), GUIDE, route.get(37))));
        var index = new RouteSpatialIndex(route); int spacing = 3;
        var lead = SurfaceAnchor.at(10, 64, 16); var follower = SurfaceAnchor.at(10 - spacing, 64, 0);
        ActorPositionView positions = actor -> (actor.equals(PACK) ? lead : follower).standingBody();
        assertFalse(cohortStep(group, PACK, lead, positions, index).allowed());
        assertTrue(cohortStep(group, GUIDE, follower, positions, index).allowed());
        assertTrue(cohortStep(group, GUIDE, follower.offset(1, 0, 0), positions, index).allowed());
        assertFalse(cohortStep(group, PACK, lead.offset(1, 0, 0), positions, index).allowed());
        assertFalse(cohortStep(group, GUIDE, SurfaceAnchor.at(40, 64, 16), positions, index).allowed(), "lateral correction cannot waive along-route progress");
        ActorPositionView aligned = actor -> (actor.equals(PACK) ? lead : SurfaceAnchor.at(10, 64, 0)).standingBody();
        assertTrue(cohortStep(group, PACK, lead.offset(1, 0, 0), aligned, index).allowed());
        assertFalse(cohortStep(group, GUIDE, SurfaceAnchor.at(11, 64, 0), aligned, index).allowed());
        var bend = new ArrayList<SurfaceAnchor>();
        for (int x = 0; x <= 20; x++) bend.add(SurfaceAnchor.at(x, 64, 0));
        for (int z = 1; z <= 10; z++) bend.add(SurfaceAnchor.at(20, 64, z));
        for (int x = 19; x >= 0; x--) bend.add(SurfaceAnchor.at(x, 64, 10));
        var folded = new Fixture().offer.group().start(1, new UnitGroup.Journey(bend.getLast(), bend, bend.size() - 1,
                Map.of(PACK, bend.getLast(), GUIDE, bend.get(bend.size() - 4))));
        ActorPositionView between = actor -> (actor.equals(PACK) ? SurfaceAnchor.at(10, 64, 0) : SurfaceAnchor.at(10 - spacing, 64, 5)).standingBody();
        assertTrue(cohortStep(folded, GUIDE, SurfaceAnchor.at(10 - spacing, 64, 6), between, new RouteSpatialIndex(bend)).allowed(),
                "one physical step toward the shared route cannot count as jumping across the bend");
    }
    private static MovementPermission cohortStep(UnitGroup group, SubjectId actor, SurfaceAnchor next, ActorPositionView positions, RouteSpatialIndex route) {
        return GroupTravelCohesion.assess(group, actor, ActorPositionView.TravelPoint.at(next.standingBody()), positions,
                MovementPermission.allow(), new GroupTravelPolicy(3, 10, 6), group.members(), UnitNavigationProfile.DONKEY.width(), route);
    }

    @Test void aSeparatedMemberKeepsItsHoldUntilReunitedAndElasticPaceHasNoCellBoundaryJump() {
        var route = java.util.stream.IntStream.rangeClosed(0, 40).mapToObj(x -> SurfaceAnchor.at(x, 64, 0)).toList();
        var group = new Fixture().offer.group().start(1, new UnitGroup.Journey(route.getLast(), route, 40,
                Map.of(PACK, route.getLast(), GUIDE, route.get(37))));
        var index = new RouteSpatialIndex(route); var policy = new GroupTravelPolicy(3, 10, 6);
        var far = cohesionPositions(25, 0);
        var held = GroupTravelCohesion.assess(group, PACK, far.pointAt(PACK), far, MovementPermission.allow(),
                policy, group.members(), UnitNavigationProfile.DONKEY.width(), index);
        assertFalse(held.allowed());
        var closer = cohesionPositions(8, 0);
        var recovering = GroupTravelCohesion.assess(group, PACK, closer.pointAt(PACK), closer, held,
                policy, group.members(), UnitNavigationProfile.DONKEY.width(), index);
        assertFalse(recovering.allowed(), "moving below the stop threshold cannot immediately clear a hard hold");
        var soft = GroupTravelCohesion.assess(group, PACK, closer.pointAt(PACK), closer, MovementPermission.allow(),
                policy, group.members(), UnitNavigationProfile.DONKEY.width(), index);
        assertTrue(soft.allowed()); assertTrue(soft.pace().orElseThrow().blocksPerTick() > 0);
        assertTrue(soft.pace().orElseThrow().blocksPerTick() < 1.0 / policy.ticksPerEdge());
        var together = cohesionPositions(2, 0);
        var resumed = GroupTravelCohesion.assess(group, PACK, together.pointAt(PACK), together, recovering,
                policy, group.members(), UnitNavigationProfile.DONKEY.width(), index);
        assertTrue(resumed.allowed()); assertEquals(1.0 / policy.ticksPerEdge(), resumed.pace().orElseThrow().blocksPerTick(), 1e-12);
        var left = cohesionPositions(8.499, 0); var right = cohesionPositions(8.501, 0);
        var a = GroupTravelCohesion.assess(group, PACK, left.pointAt(PACK), left, resumed,
                policy, group.members(), UnitNavigationProfile.DONKEY.width(), index);
        var b = GroupTravelCohesion.assess(group, PACK, right.pointAt(PACK), right, a,
                policy, group.members(), UnitNavigationProfile.DONKEY.width(), index);
        assertTrue(a.allowed() && b.allowed());
        assertEquals(a.pace().orElseThrow().blocksPerTick(), b.pace().orElseThrow().blocksPerTick(), 0.0001,
                "crossing a physical cell centre cannot toggle travel or step its pace");
    }

    private static ActorPositionView cohesionPositions(double pack, double guide) {
        return new ActorPositionView() {
            @Override public BodyPosition bodyAt(SubjectId actor) {
                return new BodyPosition((int) Math.floor(actor.equals(PACK) ? pack : guide), 65, 0);
            }
            @Override public TravelPoint pointAt(SubjectId actor) {
                return new TravelPoint((actor.equals(PACK) ? pack : guide) + .5, 65, .5);
            }
        };
    }

}
