package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import static org.junit.jupiter.api.Assertions.*;

/** R177: native source invalidation can drain an admission before it ever
 * reserves or takes the shovel. No fabricated return transfer may pin its body. */
class AbandonedMiningToolReturnTest {
    private static final WorldId WORLD = new WorldId("test:unborrowed-mining-tool");
    private static final SubjectId HOME = new SubjectId("settlement:mine"), ACTOR = new SubjectId("resident:miner");
    private static final SurfaceAnchor AT = SurfaceAnchor.at(0, 64, 0);
    private static final FrontierRuleset RULES = FrontierRulesets.installed("frontier-v3-natural-twelve-r42");
    private static CanonicalOwnerId owner(CanonicalOwnerId.Kind kind, SubjectId id) { return new CanonicalOwnerId(WORLD, kind, id); }
    private static final class Fixture {
        final CanonicalOwnerId mine = owner(CanonicalOwnerId.Kind.EXTRACTION, HOME);
        final ResidentAuthorityChange.Acquire acquire = new ResidentAuthorityChange.Acquire(owner(CanonicalOwnerId.Kind.ACTOR_EXECUTION, ACTOR),
                new OwnerOperationId(mine, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.EXTRACTION, new SubjectId("mining-work:abandoned"), ActorActivityCapability.Interruption.RETAIN_CONTINUATION),
                ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        final ResidentAuthorityState authority;
        final ActorBodyOwnerState body;
        final ExactEquipmentState tool;
        final ExactEquipmentChange.Reserve claim;
        final ShipmentEndpoint endpoint = new ShipmentEndpoint.Depot(HOME, new SubjectId("building:depot"), new SubjectId("container:depot"), AT);
        Fixture() {
            var physical = owner(CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, ACTOR);
            var authority = ResidentAuthorityState.vacant(acquire.target(), Map.of(mine, Set.of(ActorActivityKind.EXTRACTION))).opened(acquire);
            for (var party : ResidentAuthorityChange.Party.values()) authority = authority.checkpointed(new ResidentAuthorityChange.Checkpoint(acquire, party,
                    party == ResidentAuthorityChange.Party.PHYSICAL ? physical : mine));
            this.authority = authority.completed();
            body = new ActorBodyOwnerState(new ActorBodyState(physical, ActorLocation.standingOn(AT, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER),
                    FencedRecoveryState.empty()), Optional.empty());
            var item = new ExactItemStack(new SubjectId("item:shovel"), HOME, "minecraft:iron_shovel", 1,
                    new InventoryCustody.ContainerSlot(endpoint.containerId(), 0), new ItemCondition(250, 0));
            tool = ExactEquipmentState.fresh(owner(CanonicalOwnerId.Kind.EXACT_CUSTODY, item.id()), item, Map.of(mine, Set.of(ActorActivityKind.EXTRACTION)));
            claim = new ExactEquipmentChange.Reserve(tool.owner(), new OwnerOperationId(mine, OwnerOperationId.Kind.EQUIPMENT_RESERVE, 1), 0, item, acquire, endpoint);
        }
        Optional<ExtractionOwnerState.JobChanged> review(MiningJob.Phase phase, ExactEquipmentState current, Optional<ExactEquipmentChange> pending) {
            return review(phase, current, pending, body);
        }
        Optional<ExtractionOwnerState.JobChanged> review(MiningJob.Phase phase, ExactEquipmentState current, Optional<ExactEquipmentChange> pending, ActorBodyOwnerState observedBody) {
            var job = new MiningJob(acquire, phase, claim, endpoint, new InventoryCustody.ContainerSlot(endpoint.containerId(), 0), pending,
                    Optional.empty(), Optional.empty(), Optional.empty(), SurfaceAnchor.at(500, 64, 500), Optional.empty(), 1, 0);
            var state = new ExtractionOwnerState(mine, 0, Map.of(), Optional.empty(), 0, 1, Map.of(ACTOR, job));
            var economy = SettlementEconomyState.fresh(owner(CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME), new ResidentWorkPermissions(Map.of(), Map.of()));
            var stock = ResourceStockState.fresh(owner(CanonicalOwnerId.Kind.RESOURCE_CUSTODY, HOME), FungibleResourceLedger.empty(),
                    Map.of(mine, Set.of(ActorActivityKind.EXTRACTION)), ResourceStockSources.fresh(List.of()));
            return MiningWorkReview.review(state, RULES, new MiningWorkReview.Input(ACTOR, Optional.of(job), authority, observedBody, economy, current, stock,
                    Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, false, 10, Optional.empty()));
        }
    }
    @Test void aToolClaimLostToAnotherActivityEndsTheVisitInsteadOfWaitingForever() {
        var f = new Fixture();
        assertTrue(f.review(MiningJob.Phase.RESERVING_TOOL, f.tool, Optional.of(f.claim)).isEmpty(), "an unanswered claim still waits");
        var reserved = f.tool.apply(f.claim);
        assertEquals(MiningJob.Phase.TO_TOOL, f.review(MiningJob.Phase.RESERVING_TOOL, reserved, Optional.of(f.claim)).orElseThrow().next().orElseThrow().phase());
        var other = new ExactEquipmentChange.Reserve(f.tool.owner(), new OwnerOperationId(f.mine, OwnerOperationId.Kind.EQUIPMENT_RESERVE, 2),
                0, f.tool.item(), f.acquire, f.endpoint);
        var taken = f.tool.apply(other);
        assertTrue(taken.claimLost(f.claim));
        assertThrows(IllegalArgumentException.class, () -> taken.apply(f.claim));
        var next = f.review(MiningJob.Phase.RESERVING_TOOL, taken, Optional.of(f.claim)).orElseThrow().next().orElseThrow();
        assertEquals(MiningJob.Phase.CLEARING, next.phase());
        assertTrue(next.toolRequest().isEmpty());
        assertTrue(f.review(MiningJob.Phase.DRAIN, taken, Optional.of(f.claim)).orElseThrow().next().orElseThrow().toolRequest().isEmpty());
    }

    @Test void freshToolRouteRefusalReleasesAnUnissuedLoanWithoutInventingACut() {
        var f = new Fixture(); var reserved = f.tool.apply(f.claim);
        var job = new MiningJob(f.acquire, MiningJob.Phase.TO_TOOL, f.claim, f.endpoint, new InventoryCustody.ContainerSlot(f.endpoint.containerId(), 0),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), AT, Optional.empty(), 1, 0);
        var owner = new ExtractionOwnerState(f.mine, 0, Map.of(), Optional.empty(), 0, 1, Map.of(ACTOR, job));
        var origin = SurfaceAnchor.at(2, 64, 0);
        var body = new ActorBodyOwnerState(new ActorBodyState(f.body.body().owner(), ActorLocation.standingOn(origin, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER),
                FencedRecoveryState.empty()), Optional.empty());
        var economy = SettlementEconomyState.fresh(owner(CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME), ResidentWorkPermissions.none());
        var stock = ResourceStockState.fresh(owner(CanonicalOwnerId.Kind.RESOURCE_CUSTODY, HOME), FungibleResourceLedger.empty(),
                Map.of(f.mine, Set.of(ActorActivityKind.EXTRACTION)), ResourceStockSources.fresh(List.of()));
        var refusal = new ActivityRouteRefusal(f.authority.current().orElseThrow(), job.movementOrder().orElseThrow(), origin,
                io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult.Status.NO_PATH);
        java.util.function.Function<Optional<ActivityRouteRefusal>, MiningWorkReview.Input> input = rejected -> new MiningWorkReview.Input(ACTOR, Optional.of(job),
                f.authority, body, economy, reserved, stock, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), false, true, 10, Optional.empty(), rejected);
        assertTrue(MiningWorkReview.review(owner, RULES, input.apply(Optional.empty())).isEmpty());
        var changed = MiningWorkReview.review(owner, RULES, input.apply(Optional.of(refusal))).orElseThrow().apply(owner);
        changed = io.farfrontier.palemirror.frontier.v3.persistence.ExtractionOwnerCodec.snapshot(io.farfrontier.palemirror.frontier.v3.persistence.ExtractionOwnerCodec.snapshot(changed));
        var releasing = changed.jobs().get(ACTOR);
        assertEquals(MiningJob.Phase.RELEASE_TOOL, releasing.phase());
        var release = assertInstanceOf(ExactEquipmentChange.Release.class, releasing.toolRequest().orElseThrow());
        assertEquals(f.claim.operation(), release.reservation());
        assertEquals(f.tool.item(), reserved.apply(release).item());
        assertTrue(reserved.apply(release).reservation().isEmpty());
        assertTrue(MiningWorkReview.review(changed, RULES, input.apply(Optional.of(refusal))).isEmpty());
        assertFalse(refusal.current(f.authority, f.body, job.movementOrder().orElseThrow()), "arrival invalidates the older origin");
        assertTrue(stock.resources().accounts().isEmpty());
    }

    @Test void forecastUsesTheAdmittedReturnRouteAndDoesNotInventAReleaseFromAnUnknownWorksite() {
        var f = new Fixture();
        var job = new MiningJob(f.acquire, MiningJob.Phase.TO_RETURN_TOOL, f.claim, f.endpoint,
                new InventoryCustody.ContainerSlot(f.endpoint.containerId(), 0), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), AT, Optional.empty(), 1, 0);
        var from = SurfaceAnchor.at(1, 64, 0);
        var order = new io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder(f.acquire.activity().owner(), ACTOR, 1, 1,
                List.of(AT), TraversalCapability.PEDESTRIAN,
                io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder.ArrivalPolicy.EXACT_STATION);
        var grant = f.authority.current().orElseThrow();
        var route = new io.farfrontier.palemirror.frontier.v3.model.navigation.TimedKnownRoute(order, List.of(from, AT), 0, 20, grant.execution().generation());
        var travel = new ActorBodyTravel(grant, route, new ActorBodyTravel.Vacancy(f.body.body().owner(), ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0));
        var calendar = SettlementDailySchedule.from(RULES.residentLife());
        var forecast = job.forecastHandoff(from, Optional.of(travel), 10, .1, OptionalLong.empty(), false, List.of(), calendar).orElseThrow();
        assertEquals(12, forecast.afterTicks());
        assertEquals(AT, forecast.position());
        assertTrue(job.phase(MiningJob.Phase.ADMITTING, 10).forecastHandoff(from, Optional.empty(), 10, .1, OptionalLong.empty(), false, List.of(), calendar).isEmpty());
    }

    @ParameterizedTest @EnumSource(value = MiningJob.Phase.class, names = {"TO_RETURN_TOOL", "RETURN_TOOL"})
    void neverBorrowedToolCannotPinTheWorkerAtStorage(MiningJob.Phase phase) {
        var f = new Fixture();
        var next = f.review(phase, f.tool, Optional.empty()).orElseThrow().next().orElseThrow();
        assertEquals(MiningJob.Phase.CLEARING, next.phase());
        assertTrue(next.toolRequest().isEmpty(), "cleanup cannot invent a transfer or release a nonexistent loan");
        assertTrue(f.tool.reservation().isEmpty());
        assertInstanceOf(InventoryCustody.ContainerSlot.class, f.tool.item().custody());
    }
    @Test void settledJobReleasesWhereItStoppedRatherThanWaitingForItsOldPosition() {
        var f = new Fixture();
        var next = f.review(MiningJob.Phase.CLEARING, f.tool, Optional.empty()).orElseThrow().next().orElseThrow();
        assertNotEquals(AT, next.returnTo());
        assertEquals(MiningJob.Phase.RELEASING, next.phase());
        assertTrue(next.goal().isEmpty(), "cleanup must not schedule a trip to the optional pre-job contact");
        var release = next.release().orElseThrow();
        assertEquals(f.acquire.successor(), release.execution());
        var settled = f.authority.opened(release)
                .checkpointed(new ResidentAuthorityChange.Checkpoint(release, ResidentAuthorityChange.Party.ACTIVITY, f.mine))
                .checkpointed(new ResidentAuthorityChange.Checkpoint(release, ResidentAuthorityChange.Party.PHYSICAL, f.body.body().owner())).completed();
        assertTrue(settled.current().isEmpty());
        assertTrue(settled.released(release));
    }

    @Test void cleanupWaitsForThePhysicalOwnerToSettleAnExistingJourney() {
        var f = new Fixture(); var grant = f.authority.current().orElseThrow();
        var destination = SurfaceAnchor.at(1, 64, 0);
        var order = new io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder(f.acquire.activity().owner(), ACTOR, 1, 1,
                List.of(destination), TraversalCapability.PEDESTRIAN,
                io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder.ArrivalPolicy.EXACT_STATION);
        var route = new io.farfrontier.palemirror.frontier.v3.model.navigation.TimedKnownRoute(order, List.of(AT, destination), 0, 20, grant.execution().generation());
        var travel = new ActorBodyTravel(grant, route, new ActorBodyTravel.Vacancy(f.body.body().owner(), ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0));
        var moving = new ActorBodyOwnerState(f.body.body(), f.body.lastAccepted(), Optional.of(travel));
        assertTrue(f.review(MiningJob.Phase.CLEARING, f.tool, Optional.empty(), moving).isEmpty());
        assertEquals(MiningJob.Phase.RELEASING,
                f.review(MiningJob.Phase.CLEARING, f.tool, Optional.empty(), f.body).orElseThrow().next().orElseThrow().phase());
    }

    @Test void anOwnedLoanStillRequiresNormalRelease() {
        var f = new Fixture(); var reserved = f.tool.apply(f.claim);
        assertTrue(f.review(MiningJob.Phase.TO_RETURN_TOOL, reserved, Optional.empty()).isEmpty());
        var next = f.review(MiningJob.Phase.RETURN_TOOL, reserved, Optional.empty()).orElseThrow().next().orElseThrow();
        assertEquals(MiningJob.Phase.RELEASE_TOOL, next.phase());
        assertInstanceOf(ExactEquipmentChange.Release.class, next.toolRequest().orElseThrow());
    }
    @Test void aSubmittedReservationCannotBeMistakenForNeverBorrowed() {
        var f = new Fixture();
        assertTrue(f.review(MiningJob.Phase.RETURN_TOOL, f.tool, Optional.of(f.claim)).isEmpty());
    }
    @Test void missingReservationDoesNotDiscardAnItemStillInTheHand() {
        var f = new Fixture();
        var held = ExactEquipmentState.fresh(f.tool.owner(), f.tool.item().withCustody(new InventoryCustody.Actor(ACTOR)), Map.of(f.mine, Set.of(ActorActivityKind.EXTRACTION)));
        assertTrue(f.review(MiningJob.Phase.RETURN_TOOL, held, Optional.empty()).isEmpty());
    }
    @Test void cancellationWaitsForItsSubmittedReservationBeforeDraining() {
        var f = new Fixture();
        assertTrue(f.review(MiningJob.Phase.DRAIN, f.tool, Optional.of(f.claim)).isEmpty());
        var reserved = f.tool.apply(f.claim);
        var next = f.review(MiningJob.Phase.DRAIN, reserved, Optional.of(f.claim)).orElseThrow().next().orElseThrow();
        assertEquals(MiningJob.Phase.DRAIN, next.phase());
        assertTrue(next.toolRequest().isEmpty());
        assertEquals(Optional.of(f.claim), reserved.reservation(), "the acknowledged loan remains owned until ordinary return/release");
    }

    @ParameterizedTest @EnumSource(value = ExactEquipmentChange.Outcome.class, names = {"APPLIED", "UNUSED"})
    void cancelledPickupSettlesWithoutRestartingTheAbandonedCut(ExactEquipmentChange.Outcome outcome) {
        var f = new Fixture(); var reserved = f.tool.apply(f.claim);
        var physical = owner(CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, ACTOR);
        var custody = new PhysicalCustodyLease(ReferenceContainerCustody.scopeId(f.endpoint.containerId()), f.endpoint.containerId(),
                ReferenceContainerCustody.PROVIDER_ID, 1, 0, 0, PhysicalCustodyLeaseStatus.ACQUIRED, null);
        var visit = new EquipmentVisit(ActorContainerItemOrder.Direction.TAKE,
                new EquipmentServiceRequest(new ServiceAccessDemand.Identity(ServiceAccessDemand.Kind.EXTRACTION, f.acquire.activity().owner(), ACTOR, f.endpoint.containerId()), 0),
                new FixedPosition(FixedScalar.ZERO, FixedScalar.ZERO, FixedScalar.ZERO));
        var transfer = new ExactEquipmentChange.Transfer(reserved.owner(), new OwnerOperationId(f.mine, OwnerOperationId.Kind.EQUIPMENT_TRANSFER, 2),
                f.claim.operation(), reserved.revision(), reserved.item(), new ActorActuationId(new ActorBodyId(ACTOR, 1), f.acquire.successor()), visit,
                f.endpoint, (InventoryCustody.ContainerSlot) reserved.item().custody(), custody);
        var pending = reserved.apply(transfer);
        assertTrue(f.review(MiningJob.Phase.DRAIN, pending, Optional.of(transfer)).isEmpty());
        var observed = new ExactEquipmentChange.Observed(transfer, new OwnerOperationId(physical, OwnerOperationId.Kind.EQUIPMENT_NATIVE_OUTCOME, 1),
                outcome, new UUID(0, 1), "a".repeat(64));
        var closed = pending.apply(observed).apply(new ExactEquipmentChange.Closed(observed,
                new OwnerOperationId(physical, OwnerOperationId.Kind.EQUIPMENT_NATIVE_CLOSED, 1)));
        var next = f.review(MiningJob.Phase.DRAIN, closed, Optional.of(transfer)).orElseThrow().next().orElseThrow();
        assertEquals(MiningJob.Phase.DRAIN, next.phase(), "settling a pickup must not resurrect the cancelled source or borrowing step");
        assertTrue(next.toolRequest().isEmpty()); assertTrue(next.work().isEmpty());
        assertEquals(outcome == ExactEquipmentChange.Outcome.APPLIED,
                closed.item().custody().equals(new InventoryCustody.Actor(ACTOR)));
    }

}
