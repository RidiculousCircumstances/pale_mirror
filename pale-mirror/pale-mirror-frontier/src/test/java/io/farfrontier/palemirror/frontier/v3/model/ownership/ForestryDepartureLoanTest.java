package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction;
import io.farfrontier.palemirror.frontier.v3.model.forestry.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.BlockVolume;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Regression for R152: native unload between stock Borrow and effect preparation.
 * No missing body/vacancy is fabricated into a successful extraction. */
class ForestryDepartureLoanTest {
    private static final WorldId WORLD = new WorldId("test:departure-loan");
    private static final SubjectId HOME = new SubjectId("settlement:forest"), PERSON = new SubjectId("resident:worker");
    private static final FrontierRuleset RULES = FrontierRulesets.installed("frontier-v3-natural-twelve-r42");
    private static final SurfaceAnchor AT = SurfaceAnchor.at(0, 64, 0);
    private static CanonicalOwnerId owner(CanonicalOwnerId.Kind kind, SubjectId id) { return new CanonicalOwnerId(WORLD, kind, id); }
    private static final class Fixture {
        final CanonicalOwnerId forest = owner(CanonicalOwnerId.Kind.FORESTRY, HOME), physical;
        final ResidentAuthorityChange.Acquire acquire;
        final ResidentAuthorityState authority;
        final ActorBodyOwnerState body;
        final ExactEquipmentState tool;
        final ResourceStockChange.Borrow loan;
        final ResourceStockState stock;
        final ForestryJob job;
        final ForestryOwnerState state;
        Fixture() { this(1); }
        Fixture(int logs) { this(logs, PERSON); }
        Fixture(int logs, SubjectId person) {
            physical = owner(CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, person);
            acquire = new ResidentAuthorityChange.Acquire(owner(CanonicalOwnerId.Kind.ACTOR_EXECUTION, person),
                new OwnerOperationId(forest, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.FORESTRY, new SubjectId("forest-work:departure-" + person.value().replace(':', '-')), ActorActivityCapability.Interruption.RETAIN_CONTINUATION),
                ResidentAuthorityChange.Admission.VACANT, Optional.empty());

            var authority = ResidentAuthorityState.vacant(acquire.target(), Map.of(forest, Set.of(ActorActivityKind.FORESTRY))).opened(acquire);
            for (var party : ResidentAuthorityChange.Party.values()) authority = authority.checkpointed(new ResidentAuthorityChange.Checkpoint(acquire, party,
                    party == ResidentAuthorityChange.Party.PHYSICAL ? physical : forest));
            this.authority = authority.completed();
            var raw = new ActorBodyOwnerState(new ActorBodyState(physical, ActorLocation.standingOn(AT, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER), FencedRecoveryState.empty()), Optional.empty());
            var bounds = new WorldBounds(-16, -16, 32, 32);
            raw = raw.apply(new ActorBodyOwnerEvent(physical, new UUID(0, 1), 0, new ActorBodyOwnerEvent.Prepared(new ActorBodyId(person, 1))), bounds);
            var at = raw.body().location();
            body = raw.apply(new ActorBodyOwnerEvent(physical, new UUID(0, 2), 1, new ActorBodyOwnerEvent.Observed(new ActorBodyPresent(new ActorBodyId(person, 1),
                    at.body(), at.condition().health(), at.body(), at.condition().health(), Optional.empty(), Optional.empty()))), bounds);
            var item = new ExactItemStack(new SubjectId("item:axe-" + person.value().replace(':', '-')), HOME, "minecraft:iron_axe", 1, new InventoryCustody.Actor(person), new ItemCondition(250, 0));
            tool = ExactEquipmentState.fresh(owner(CanonicalOwnerId.Kind.EXACT_CUSTODY, item.id()), item, Map.of(forest, Set.of(ActorActivityKind.FORESTRY)));
            var source = new ShipmentEndpoint.Depot(HOME, new SubjectId("building:depot"), new SubjectId("container:depot"), AT);
            var claim = new ExactEquipmentChange.Reserve(tool.owner(), new OwnerOperationId(forest, OwnerOperationId.Kind.EQUIPMENT_RESERVE, 1), 0, item, acquire, source);
            var resources = ResourceStockState.fresh(owner(CanonicalOwnerId.Kind.RESOURCE_CUSTODY, HOME), FungibleResourceLedger.empty(),
                    Map.of(forest, Set.of(ActorActivityKind.FORESTRY)), ResourceStockSources.fresh(List.of()));
            loan = new ResourceStockChange.Borrow(resources.owner(), new OwnerOperationId(forest, OwnerOperationId.Kind.RESOURCE_BORROW, 1), forest, this.authority.current().orElseThrow());
            stock = resources.apply(loan);
            var log = new BlockExtraction.Block("minecraft:oak_log", Map.of("axis", "y")); var origin = new BlockPosition(1, 65, 0);
            var blocks = new HashMap<BlockPosition, BlockExtraction.Block>();
            for (int y = 0; y < logs; y++) blocks.put(origin.offset(0, y, 0), log);
            var tree = ForestTree.initial(new TreeDescriptor(new TreeId(new UUID(0, 3)), 1, "minecraft:oak", "minecraft:oak", origin, TreeBlocks.capture(origin, blocks)));
            var work = new ForestryJob.Work(TreeFelling.prepareKnown(tree, acquire.successor(), AT, "forestry:departure", RULES.forestry()), 0, WorkProgress.pending(1, 0), Optional.empty(), Optional.empty());
            job = new ForestryJob(acquire, ForestryJob.Phase.WORK, claim, source, new InventoryCustody.ContainerSlot(source.containerId(), 0), Optional.empty(), Optional.of(work),
                    Optional.of(loan), Optional.empty(), AT, Optional.empty(), 1, 0);
            var areaId = new SubjectId("area:forest");
            var area = new SiteUseState.Area(areaId, SiteUseState.Kind.FORESTRY, new BlockVolume(new BlockPosition(0, 64, 0), new BlockPosition(15, 90, 15)), Set.of(HOME));
            var admitted = new ForestryOwnerState.Source(tree, new SiteUseState.Operation(SiteUseState.Kind.FORESTRY, areaId), area,
                    new SiteUseState.Grant(areaId, SiteUseState.Kind.FORESTRY, HOME, 1), Optional.empty());
            state = new ForestryOwnerState(forest, 0, Map.of(tree.declaration().id(), admitted), Optional.empty(), 0, 1, Map.of(person, job));
        }
        Optional<ForestryOwnerState.JobChanged> review(ResourceStockState stock, Optional<ActorStationArrival> arrival) {
            var economy = SettlementEconomyState.fresh(owner(CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME), new ResidentWorkPermissions(Map.of(), Map.of()));
            return ForestryWorkReview.review(state, RULES, new ForestryWorkReview.Input(PERSON, Optional.of(job), authority, body, economy, tool, stock, arrival,
                    Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, true, 10, Optional.empty(), false));
        }
    }
    @Test void completedLabourCannotResumeAtTheTreeUntilTheExitIsPrepared() {
        var f = new Fixture();
        var economy = SettlementEconomyState.fresh(owner(CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME),
                new ResidentWorkPermissions(Map.of(ResidentWorkKind.FORESTRY, Set.of(PERSON))));
        var stock = f.stock.apply(new ResourceStockChange.Release(f.stock.owner(),
                new OwnerOperationId(f.forest, OwnerOperationId.Kind.RESOURCE_RELEASE, 2), f.loan));
        var completed = f.job.work().orElseThrow().labour(new WorkProgress(1000, 1000, 0, 0, 0));
        var job = f.job.transition(ForestryJob.Phase.TO_TREE, Optional.empty(), Optional.of(completed),
                Optional.empty(), Optional.empty(), Optional.empty(), 0);
        var state = new ForestryOwnerState.JobChanged(PERSON, Optional.of(f.job), Optional.of(job)).apply(f.state);
        var arrival = new ActorStationArrival(new ActorHotObservation(new ActorActuationId(new ActorBodyId(PERSON, 1),
                f.acquire.successor()), f.body.sequence()), AT);
        var t = f.tool;
        var tool = new ExactEquipmentState(t.owner(), t.item(), 1, t.permittedUses(), Map.of(f.forest, 1L),
                Optional.of(job.toolClaim()), Optional.of(job.toolClaim()), t.transfer(), t.lastSettled(), t.meleeUse(), t.death(),
                t.rangedUse(), t.groundPickup(), t.playerToss(), t.groundLoss(), t.containerMove(), t.actorDrop(), t.coldUse(), t.lastWork());
        for (boolean exitReady : List.of(false, true)) {
            var input = new ForestryWorkReview.Input(PERSON, Optional.of(job), f.authority, f.body, economy, tool, stock,
                    Optional.of(arrival), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                    Optional.empty(), Optional.empty(), false, true, 10, Optional.empty(), false,
                    Optional.empty(), Optional.empty(), false, exitReady, Optional.empty());
            var changed = ForestryWorkReview.review(state, RULES, input);
            if (!exitReady) assertTrue(changed.isEmpty(), "arrival alone must not consume labour or start a destructive effect");
            else {
                var started = changed.orElseThrow().apply(state).jobs().get(PERSON);
                assertEquals(ForestryJob.Phase.WORK, started.phase());
                assertTrue(started.work().orElseThrow().progress().complete());
                assertEquals(job.admission(), started.admission());
                assertEquals(job.toolClaim(), started.toolClaim());
            }
        }
    }

    @Test void aToolClaimLostToAnotherActivityEndsTheVisitInsteadOfWaitingForever() {
        var f = new Fixture();
        var claim = f.job.toolClaim();
        var job = f.job.transition(ForestryJob.Phase.RESERVING_TOOL, Optional.of(claim), f.job.work(),
                Optional.empty(), Optional.empty(), Optional.empty(), 5);
        var state = new ForestryOwnerState.JobChanged(PERSON, Optional.of(f.job), Optional.of(job)).apply(f.state);
        var stock = f.stock.apply(new ResourceStockChange.Release(f.stock.owner(),
                new OwnerOperationId(f.forest, OwnerOperationId.Kind.RESOURCE_RELEASE, 2), f.loan));
        var other = new ExactEquipmentChange.Reserve(claim.target(), new OwnerOperationId(f.forest, OwnerOperationId.Kind.EQUIPMENT_RESERVE, 2),
                0, claim.expectedItem(), new Fixture(1, new SubjectId("resident:faster")).acquire, claim.source());

        assertTrue(reviewClaim(f, state, job, stock, 0, Optional.empty()).isEmpty(), "an unanswered claim still waits");
        assertEquals(ForestryJob.Phase.TO_TOOL, reviewClaim(f, state, job, stock, 1, Optional.of(claim)).orElseThrow()
                .apply(state).jobs().get(PERSON).phase());
        for (var holder : List.of(Optional.of(other), Optional.<ExactEquipmentChange.Reserve>empty())) {
            var next = reviewClaim(f, state, job, stock, 1, holder).orElseThrow().apply(state).jobs().get(PERSON);
            assertEquals(ForestryJob.Phase.CLEARING, next.phase());
            assertTrue(next.toolRequest().isEmpty());
        }
    }

    private static Optional<ForestryOwnerState.JobChanged> reviewClaim(Fixture f, ForestryOwnerState state, ForestryJob job,
            ResourceStockState stock, long revision, Optional<ExactEquipmentChange.Reserve> holder) {
        var t = f.tool;
        var tool = new ExactEquipmentState(t.owner(), t.item(), revision, t.permittedUses(), Map.of(f.forest, 2L),
                holder, holder.map(ExactEquipmentChange.class::cast), t.transfer(), t.lastSettled(), t.meleeUse(), t.death(),
                t.rangedUse(), t.groundPickup(), t.playerToss(), t.groundLoss(), t.containerMove(), t.actorDrop(), t.coldUse(), t.lastWork());
        var economy = SettlementEconomyState.fresh(owner(CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME),
                new ResidentWorkPermissions(Map.of(ResidentWorkKind.FORESTRY, Set.of(PERSON))));
        return ForestryWorkReview.review(state, RULES, new ForestryWorkReview.Input(PERSON, Optional.of(job), f.authority, f.body, economy, tool, stock,
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), false, true, 10, Optional.empty(), false));
    }

    @Test void completedCutWaitsForExitWithoutBorrowingTheSharedStockSlot() {
        var f = new Fixture();
        var stock = f.stock.apply(new ResourceStockChange.Release(f.stock.owner(),
                new OwnerOperationId(f.forest, OwnerOperationId.Kind.RESOURCE_RELEASE, 2), f.loan));
        var paid = f.job.work().orElseThrow().labour(new WorkProgress(1000, 1000, 0, 0, 0));
        var job = f.job.transition(ForestryJob.Phase.WORK, Optional.empty(), Optional.of(paid),
                Optional.empty(), Optional.empty(), Optional.empty(), 0);
        var state = new ForestryOwnerState.JobChanged(PERSON, Optional.of(f.job), Optional.of(job)).apply(f.state);
        assertTrue(reviewAtTree(f, state, job, stock, false).isEmpty());
        var next = reviewAtTree(f, state, job, stock, true).orElseThrow().apply(state).jobs().get(PERSON);
        assertInstanceOf(ResourceStockChange.Borrow.class, next.stock().orElseThrow());
        assertEquals(paid, next.work().orElseThrow(), "resuming the ready cut must retain paid labour");
    }

    @Test void invalidatedExitReleasesEvenALateBorrowConfirmationWithoutLosingPaidWork() {
        var f = new Fixture();
        var paid = f.job.work().orElseThrow().labour(new WorkProgress(1000, 1000, 0, 0, 0));
        var job = f.job.transition(ForestryJob.Phase.WORK, Optional.empty(), Optional.of(paid),
                Optional.of(f.loan), Optional.empty(), Optional.empty(), 0);
        var state = new ForestryOwnerState.JobChanged(PERSON, Optional.of(f.job), Optional.of(job)).apply(f.state);
        var beforeReply = ResourceStockState.fresh(f.stock.owner(), f.stock.resources(), f.stock.controllers(), f.stock.sources());
        assertTrue(reviewAtTree(f, state, job, beforeReply, false).isEmpty(), "a pending loan cannot be released before confirmation");
        var next = reviewAtTree(f, state, job, f.stock, false).orElseThrow().apply(state).jobs().get(PERSON);
        var release = assertInstanceOf(ResourceStockChange.Release.class, next.stock().orElseThrow());
        var released = f.stock.apply(release);
        assertTrue(released.access().isEmpty());
        assertEquals(f.stock.resources(), released.resources());
        assertEquals(paid, next.work().orElseThrow());
        assertEquals(job.toolClaim(), next.toolClaim());
        assertEquals(ForestryJob.Phase.WORK, next.phase());

        var peerId = new SubjectId("resident:deposit-worker");
        var peer = new Fixture(1, peerId);
        var container = peer.job.toolReturn().containerId();
        var order = new ActorContainerItemOrder(peer.job.id(), peerId, ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(peer.job.cargoAccount(), new ResourceCustody.Actor(peerId),
                        container, new ResourceCustody.Container(container), Optional.empty(), "minecraft:oak_log",
                        Map.of(new SubjectId("lot:peer-timber"), 1)),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(container), AT, new ActorItemSlot.Pocket(0), 1, 1);
        var depositing = peer.job.transition(ForestryJob.Phase.DEPOSIT, Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.of(order), Optional.empty(), 10);
        var waiting = new ForestryOwnerState(f.forest, state.revision() + 1, state.sources(), state.pending(),
                state.nextReviewTick(), state.workSequence(), Map.of(PERSON, next, peerId, depositing));
        var peerArrival = new ActorStationArrival(new ActorHotObservation(new ActorActuationId(new ActorBodyId(peerId, 1),
                peer.acquire.successor()), peer.body.sequence()), AT);
        var economy = SettlementEconomyState.fresh(owner(CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME), new ResidentWorkPermissions(Map.of()));
        var input = new ForestryWorkReview.Input(peerId, Optional.of(depositing), peer.authority, peer.body, economy, peer.tool,
                released, Optional.of(peerArrival), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), false, true, 10, Optional.empty(), false);
        assertTrue(ForestryWorkReview.review(waiting, RULES, input).isEmpty(), "release must settle in both owners before another access");
        var cleared = reviewAtTree(f, waiting, next, released, false).orElseThrow().apply(waiting);
        var admitted = ForestryWorkReview.review(cleared, RULES, input).orElseThrow().apply(cleared).jobs().get(peerId);
        var peerLoan = assertInstanceOf(ResourceStockChange.Borrow.class, admitted.stock().orElseThrow());
        assertTrue(released.apply(peerLoan).accepted(peerLoan), "the ready deposit can proceed while the other worker still awaits an exit");
    }

    private static Optional<ForestryOwnerState.JobChanged> reviewAtTree(Fixture f, ForestryOwnerState state,
            ForestryJob job, ResourceStockState stock, boolean exitReady) {
        var economy = SettlementEconomyState.fresh(owner(CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME),
                new ResidentWorkPermissions(Map.of(ResidentWorkKind.FORESTRY, Set.of(PERSON))));
        var arrival = new ActorStationArrival(new ActorHotObservation(new ActorActuationId(new ActorBodyId(PERSON, 1),
                f.acquire.successor()), f.body.sequence()), AT);
        var t = f.tool;
        var tool = new ExactEquipmentState(t.owner(), t.item(), 1, t.permittedUses(), Map.of(f.forest, 1L),
                Optional.of(job.toolClaim()), Optional.of(job.toolClaim()), t.transfer(), t.lastSettled(), t.meleeUse(), t.death(),
                t.rangedUse(), t.groundPickup(), t.playerToss(), t.groundLoss(), t.containerMove(), t.actorDrop(), t.coldUse(), t.lastWork());
        return ForestryWorkReview.review(state, RULES, new ForestryWorkReview.Input(PERSON, Optional.of(job), f.authority,
                f.body, economy, tool, stock, Optional.of(arrival), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), false, true, 10, Optional.empty(), false,
                Optional.empty(), Optional.empty(), false, exitReady, Optional.empty()));
    }

    @Test void pickupContinuesTheAdmittedTreeWithoutWaitingForAnotherForestSearch() {
        assertPickupContinuation(false);
    }
    @Test void treeRemovedDuringPickupCannotBecomeTheWorkDestination() {
        assertPickupContinuation(true);
    }
    private void assertPickupContinuation(boolean removeTree) { assertPickupContinuation(removeTree, true); }
    private void assertPickupContinuation(boolean removeTree, boolean working) {
        var f = new Fixture();
        var job = f.job.transition(ForestryJob.Phase.TAKE_TOOL, Optional.empty(), f.job.work(),
                Optional.empty(), Optional.empty(), Optional.empty(), 5);
        var state = new ForestryOwnerState.JobChanged(PERSON, Optional.of(f.job), Optional.of(job)).apply(f.state);
        if (removeTree) {
            var source = state.sources().values().iterator().next();
            state = new ForestryOwnerState.LogObserved(source, 0, new BlockExtraction.Block("minecraft:air", Map.of())).apply(state);
        }
        var stock = f.stock.apply(new ResourceStockChange.Release(f.stock.owner(),
                new OwnerOperationId(f.forest, OwnerOperationId.Kind.RESOURCE_RELEASE, 2), f.loan));
        var economy = SettlementEconomyState.fresh(owner(CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME),
                new ResidentWorkPermissions(Map.of(ResidentWorkKind.FORESTRY, Set.of(PERSON))));
        // No new tree/route selection has completed. This must not erase a valid admitted tree.
        var input = new ForestryWorkReview.Input(PERSON, Optional.of(job), f.authority, f.body, economy, f.tool, stock,
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), false, working, 10, Optional.empty(), false, Optional.empty(), Optional.empty(), true);
        var next = ForestryWorkReview.review(state, RULES, input).orElseThrow().apply(state).jobs().get(PERSON);
        assertEquals(job.toolClaim(), next.toolClaim());
        if (removeTree) {
            assertEquals(ForestryJob.Phase.DRAIN, next.phase());
            assertTrue(next.work().isEmpty());
        } else {
            assertEquals(working ? ForestryJob.Phase.TO_TREE : ForestryJob.Phase.DRAIN, next.phase());
            assertEquals(job.work(), next.work());
            if (!working) { assertTrue(next.goal().isEmpty()); return; }
            assertEquals(Optional.of(job.work().orElseThrow().felling().batch().workStation()), next.goal());
            var continued = new ForestryOwnerState.JobChanged(PERSON, Optional.of(job), Optional.of(next)).apply(state);
            var beforeArrival = new ForestryWorkReview.Input(PERSON, Optional.of(next), f.authority, f.body, economy, f.tool, stock,
                    Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                    Optional.empty(), Optional.empty(), false, true, 11, Optional.empty(), false);
            assertTrue(ForestryWorkReview.review(continued, RULES, beforeArrival).isEmpty(),
                    "keeping a destination must not start cutting without an observed arrival");
        }
    }
    @Test void readyTreeReplacesUnstartedPendingApproachWithoutReturningTheAxe() {
        assertAlternative(false, false);
    }
    @Test void paidCuttingCannotBeReplacedByAReadyTree() {
        assertAlternative(true, false);
    }
    @Test void removedAlternativeCannotReplacePendingApproach() {
        assertAlternative(false, true);
    }
    private void assertAlternative(boolean paid, boolean removed) {
        var f = new Fixture();
        var old = f.job.work().orElseThrow();
        if (paid) old = old.labour(new WorkProgress(1000, 500, 0, 0, 0));
        var job = f.job.transition(ForestryJob.Phase.TO_TREE, Optional.empty(), Optional.of(old),
                Optional.empty(), Optional.empty(), Optional.empty(), 5);
        var state = new ForestryOwnerState.JobChanged(PERSON, Optional.of(f.job), Optional.of(job)).apply(f.state);
        var source = f.state.sources().values().iterator().next();
        var origin = new BlockPosition(7, 65, 0);
        var log = new BlockExtraction.Block("minecraft:oak_log", Map.of("axis", "y"));
        var tree = ForestTree.initial(new TreeDescriptor(new TreeId(new UUID(0, 47)), 1, "minecraft:oak", "minecraft:oak", origin,
                TreeBlocks.capture(origin, Map.of(origin, log))));
        var alternative = new ForestryOwnerState.Source(tree, source.operation(), source.area(), source.grant(), source.surface());
        var sources = new HashMap<>(state.sources()); sources.put(tree.declaration().id(), alternative);
        state = new ForestryOwnerState(state.owner(), state.revision(), sources, state.pending(), state.nextReviewTick(), state.workSequence(), state.jobs());
        var next = new ForestryJob.Work(TreeFelling.prepareKnown(tree, f.acquire.successor(), SurfaceAnchor.at(6, 64, 0),
                "forestry:alternative", RULES.forestry()), 0, WorkProgress.pending(1, 5), Optional.empty(), Optional.empty());
        if (removed) state = new ForestryOwnerState.LogObserved(alternative, 0, new BlockExtraction.Block("minecraft:air", Map.of())).apply(state);
        var stock = f.stock.apply(new ResourceStockChange.Release(f.stock.owner(),
                new OwnerOperationId(f.forest, OwnerOperationId.Kind.RESOURCE_RELEASE, 2), f.loan));
        var t = f.tool;
        var tool = new ExactEquipmentState(t.owner(), t.item(), 1, t.permittedUses(), Map.of(f.forest, 1L),
                Optional.of(job.toolClaim()), Optional.of(job.toolClaim()), t.transfer(), t.lastSettled(), t.meleeUse(), t.death(),
                t.rangedUse(), t.groundPickup(), t.playerToss(), t.groundLoss(), t.containerMove(), t.actorDrop(), t.coldUse(), t.lastWork());
        var economy = SettlementEconomyState.fresh(owner(CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME),
                new ResidentWorkPermissions(Map.of(ResidentWorkKind.FORESTRY, Set.of(PERSON))));
        // The original destination is still pending: no failed-route receipt,
        // arrival or fabricated cutting is supplied to authorize replacement.
        var input = new ForestryWorkReview.Input(PERSON, Optional.of(job), f.authority, f.body, economy, tool, stock,
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), false, true, 10, Optional.empty(), false, Optional.of(next), Optional.empty(), false);
        var result = ForestryWorkReview.review(state, RULES, input);
        if (paid || removed) {
            assertTrue(result.isEmpty());
            return;
        }
        var changed = result.orElseThrow().apply(state);
        var selected = changed.jobs().get(PERSON);
        assertEquals(Optional.of(next), selected.work());
        assertEquals(job.toolClaim(), selected.toolClaim());
        assertEquals(job.admission(), selected.admission());
        assertTrue(selected.movementRevision() > job.movementRevision());
        assertEquals(state.sources(), changed.sources(), "a slow approach does not deplete or reject its tree");
        assertEquals(new InventoryCustody.Actor(PERSON), tool.item().custody());
    }

    @Test void aLoadedWorkerCutsAnotherTreeBeforeWalkingHome() {
        assertEquals(ForestryJob.Phase.TO_TREE, afterACut(10, "minecraft:oak", true, false).orElseThrow().phase());
        assertEquals(ForestryJob.Phase.TO_STORE, afterACut(10, "minecraft:oak", true, null).orElseThrow().phase(),
                "without another tree the logs go home");
        assertTrue(afterACut(10, "minecraft:oak", true, true).isEmpty(), "a running search keeps the worker beside the trees");
    }
    @Test void aTreeThatDoesNotFitTheHandsOrTheProductIsLeftForAnotherTrip() {
        assertEquals(ForestryJob.Phase.TO_TREE, afterACut(63, "minecraft:oak", true, false).orElseThrow().phase());
        assertEquals(ForestryJob.Phase.TO_STORE, afterACut(64, "minecraft:oak", true, false).orElseThrow().phase());
        assertEquals(ForestryJob.Phase.TO_STORE, afterACut(10, "minecraft:birch", true, false).orElseThrow().phase());
    }
    @Test void aLoadedWorkerGoesHomeAtTheEndOfTheShift() {
        assertEquals(ForestryJob.Phase.TO_STORE, afterACut(10, "minecraft:oak", false, false).orElseThrow().phase());
    }
    /** A finished tree, logs in hand and a ready store. Null search means that no other tree was found. */
    private static Optional<ForestryJob> afterACut(int carried, String species, boolean working, Boolean searching) {
        var f = new Fixture();
        var job = f.job.transition(ForestryJob.Phase.DRAIN, Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), 5);
        var source = f.state.sources().values().iterator().next();
        var origin = new BlockPosition(7, 65, 0);
        var tree = ForestTree.initial(new TreeDescriptor(new TreeId(new UUID(0, 47)), 1, species, species, origin,
                TreeBlocks.capture(origin, Map.of(origin, new BlockExtraction.Block(species + "_log", Map.of("axis", "y"))))));
        var sources = new HashMap<>(f.state.sources());
        sources.put(tree.declaration().id(), new ForestryOwnerState.Source(tree, source.operation(), source.area(), source.grant(), source.surface()));
        var state = new ForestryOwnerState(f.forest, 1, sources, Optional.empty(), 0, 1, Map.of(PERSON, job));
        var next = new ForestryJob.Work(TreeFelling.prepareKnown(tree, f.acquire.successor(), SurfaceAnchor.at(6, 64, 0),
                "forestry:next", RULES.forestry()), 0, WorkProgress.pending(1, 5), Optional.empty(), Optional.empty());
        var stock = cargo(f, carried);
        var lots = stock.resources().accounts().get(job.cargoAccount()).lotQuantities();
        var store = new ResourceCustody.Container(new SubjectId("container:depot"));
        var order = new ActorContainerItemOrder(job.id(), PERSON, ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(job.cargoAccount(), new ResourceCustody.Actor(PERSON), ContainerResourceAccounts.id(store),
                        store, Optional.empty(), "minecraft:oak_log", lots),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(store.containerId()), AT, new ActorItemSlot.Pocket(0), 1, 1);
        var t = f.tool;
        var tool = new ExactEquipmentState(t.owner(), t.item(), 1, t.permittedUses(), Map.of(f.forest, 1L),
                Optional.of(job.toolClaim()), Optional.of(job.toolClaim()), t.transfer(), t.lastSettled(), t.meleeUse(), t.death(),
                t.rangedUse(), t.groundPickup(), t.playerToss(), t.groundLoss(), t.containerMove(), t.actorDrop(), t.coldUse(), t.lastWork());
        var economy = SettlementEconomyState.fresh(owner(CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME),
                new ResidentWorkPermissions(Map.of(ResidentWorkKind.FORESTRY, Set.of(PERSON))));
        var input = new ForestryWorkReview.Input(PERSON, Optional.of(job), f.authority, f.body, economy, tool, stock,
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(order),
                Optional.empty(), Optional.empty(), false, working, 10, Optional.empty(), false,
                Boolean.FALSE.equals(searching) ? Optional.of(next) : Optional.empty(), Optional.empty(), Boolean.TRUE.equals(searching));
        return ForestryWorkReview.review(state, RULES, input).map(change -> change.apply(state).jobs().get(PERSON));
    }

    @Test void aWorkerWithFreeHandsFillsAGrovePlotInOneVisit() {
        var f = new Fixture(); var wood = f.state.sources().values().iterator().next();
        var log = new BlockExtraction.Block("minecraft:oak_log", Map.of("axis", "y"));
        var sources = new HashMap<>(f.state.sources()); var places = new ArrayList<TreeId>();
        for (int i = 0; i < 2; i++) {
            var origin = new BlockPosition(3 + 4 * i, 65, 3);
            var place = ForestTree.initial(new TreeDescriptor(new TreeId(new UUID(5, i)), 1, TreeDescriptor.GROVE, "minecraft:oak", origin,
                    TreeBlocks.capture(origin, Map.of(origin, log, origin.offset(0, 1, 0), log))));
            places.add(place.declaration().id());
            sources.put(place.declaration().id(), new ForestryOwnerState.Source(place, wood.operation(), wood.area(), wood.grant(), Optional.empty()));
        }
        var idle = f.job.transition(ForestryJob.Phase.DRAIN, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), 5);
        var state = new ForestryOwnerState(f.forest, 1, sources, Optional.empty(), 0, 1, Map.of(PERSON, idle));
        var planting = new ForestryJob.Planting(places, AT, WorkProgress.pending(2, 5), 1_000);
        var stock = f.stock.apply(new ResourceStockChange.Release(f.stock.owner(), new OwnerOperationId(f.forest, OwnerOperationId.Kind.RESOURCE_RELEASE, 2), f.loan));

        state = plantingStep(f, state, stock, planting, false, true, 10);
        assertEquals(ForestryJob.Phase.TO_GROVE, state.jobs().get(PERSON).phase());
        assertEquals(Optional.of(AT), state.jobs().get(PERSON).goal());
        var walking = state;
        assertEquals(ForestryJob.Phase.DRAIN, plantingStep(f, walking, stock, planting, false, false, 11).jobs().get(PERSON).phase(), "the end of the shift stops the walk");
        state = plantingStep(f, state, stock, planting, true, true, 20);
        var working = state.jobs().get(PERSON); assertEquals(ForestryJob.Phase.PLANT, working.phase());
        long done = working.planting().orElseThrow().progress().activeUntilTick(); assertTrue(done > 20);
        var night = plantingStep(f, plantingStep(f, state, stock, planting, true, false, 21), stock, planting, true, true, 22);
        assertTrue(places.stream().allMatch(id -> night.sources().get(id).ripeAt().isEmpty()), "an unfinished visit sets nothing");
        state = plantingStep(f, state, stock, planting, true, true, done);
        assertTrue(state.jobs().get(PERSON).planting().orElseThrow().progress().complete());
        state = plantingStep(f, state, stock, planting, true, true, done);
        assertEquals(ForestryJob.Phase.DRAIN, state.jobs().get(PERSON).phase()); assertTrue(state.jobs().get(PERSON).planting().isEmpty());
        for (var id : places) assertEquals(Optional.of(done + 1_000), state.sources().get(id).ripeAt());
        assertEquals(wood, state.sources().get(wood.tree().declaration().id()), "a forest tree is not touched");
    }
    private static ForestryOwnerState plantingStep(Fixture f, ForestryOwnerState state, ResourceStockState stock, ForestryJob.Planting offer, boolean arrived, boolean working, long tick) {
        var job = state.jobs().get(PERSON); var t = f.tool;
        var tool = new ExactEquipmentState(t.owner(), t.item(), 1, t.permittedUses(), Map.of(f.forest, 1L),
                Optional.of(job.toolClaim()), Optional.of(job.toolClaim()), t.transfer(), t.lastSettled(), t.meleeUse(), t.death(),
                t.rangedUse(), t.groundPickup(), t.playerToss(), t.groundLoss(), t.containerMove(), t.actorDrop(), t.coldUse(), t.lastWork());
        var economy = SettlementEconomyState.fresh(owner(CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME),
                new ResidentWorkPermissions(Map.of(ResidentWorkKind.FORESTRY, Set.of(PERSON))));
        var arrival = new ActorStationArrival(new ActorHotObservation(new ActorActuationId(new ActorBodyId(PERSON, 1), f.acquire.successor()), f.body.sequence()), AT);
        var input = new ForestryWorkReview.Input(PERSON, Optional.of(job), skilled(f.authority), f.body, economy, tool, stock,
                arrived ? Optional.of(arrival) : Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), false, working, tick, Optional.empty(), false, Optional.empty(), Optional.empty(), false, false, Optional.of(offer));
        var change = ForestryWorkReview.review(state, RULES, input);
        if (change.isEmpty()) return state;
        var next = io.farfrontier.palemirror.frontier.v3.persistence.ForestryOwnerCodec.event(
                io.farfrontier.palemirror.frontier.v3.persistence.ForestryOwnerCodec.event(change.orElseThrow())).apply(state);
        assertEquals(next, io.farfrontier.palemirror.frontier.v3.persistence.ForestryOwnerCodec.snapshot(
                io.farfrontier.palemirror.frontier.v3.persistence.ForestryOwnerCodec.snapshot(next)));
        return next;
    }
    private static ResidentAuthorityState skilled(ResidentAuthorityState state) {
        var skills = new EnumMap<ResidentSkill, Integer>(ResidentSkill.class); for (var skill : ResidentSkill.values()) skills.put(skill, 0);
        var combat = new io.farfrontier.palemirror.frontier.v3.model.combat.CombatProfile(new io.farfrontier.palemirror.frontier.v3.model.combat.CombatAttributes(0, 0, 0, 0, 0),
                Map.of(io.farfrontier.palemirror.frontier.v3.model.combat.CombatSkillId.EVASION, 0, io.farfrontier.palemirror.frontier.v3.model.combat.CombatSkillId.WEAPON_DEFENCE, 0));
        var profile = new ResidentProfile(PERSON, new SubjectId("household:forest"), HOME, ResidentRole.CRAFTER, "Worker", 0, skills,
                new io.farfrontier.palemirror.frontier.v3.model.combat.CombatStyleId("frontier:pressing"), combat);
        return new ResidentAuthorityState(state.owner(), state.death(), state.acceptedSequences(), state.permittedActivities(), state.generation(), state.current(),
                state.continuations(), state.pending(), state.lastCompleted(), Optional.of(profile));
    }

    @Test void completedForestryReleasesAtItsFinalContactWithoutAHomeTrip() {
        var f = new Fixture();
        var origin = SurfaceAnchor.at(500, 64, 500);
        var job = new ForestryJob(f.acquire, ForestryJob.Phase.CLEARING, f.job.toolClaim(), f.job.toolReturn(), f.job.returnSlot(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), origin, Optional.empty(), 2, 5);
        var state = new ForestryOwnerState.JobChanged(PERSON, Optional.of(f.job), Optional.of(job)).apply(f.state);
        var stock = f.stock.apply(new ResourceStockChange.Release(f.stock.owner(), new OwnerOperationId(f.forest, OwnerOperationId.Kind.RESOURCE_RELEASE, 2), f.loan));
        var stored = ExactEquipmentState.fresh(f.tool.owner(), f.tool.item().withCustody(f.job.returnSlot()), f.tool.permittedUses());
        var economy = SettlementEconomyState.fresh(owner(CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME), new ResidentWorkPermissions(Map.of(), Map.of()));
        var input = new ForestryWorkReview.Input(PERSON, Optional.of(job), f.authority, f.body, economy, stored, stock, Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, false, 10, Optional.empty(), false);
        var next = ForestryWorkReview.review(state, RULES, input).orElseThrow().apply(state).jobs().get(PERSON);
        assertTrue(job.goal().isEmpty());
        assertNotEquals(origin, f.body.body().location().supportingSurface());
        assertEquals(ForestryJob.Phase.RELEASING, next.phase());
        assertEquals(f.acquire.successor(), next.release().orElseThrow().execution());
    }

    @Test void pendingResumptionPreservesForestryWorkAndCanFinishAnInterruptedRelease() {
        var f = new Fixture(); var house = owner(CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, HOME);
        var authority = ResidentAuthorityState.vacant(f.acquire.target(), Map.of(f.forest, Set.of(ActorActivityKind.FORESTRY), house, Set.of(ActorActivityKind.MEAL)))
                .opened(f.acquire).completed();
        var meal = new ResidentAuthorityChange.Acquire(authority.owner(), new OwnerOperationId(house, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), authority.generation(),
                Optional.of(f.acquire.successor()), new ResidentAuthorityChange.Activity(ActorActivityKind.MEAL, new SubjectId("meal:forest-resume"),
                ActorActivityCapability.Interruption.RETAIN_CONTINUATION), ResidentAuthorityChange.Admission.SUSPEND, Optional.empty());
        authority = authority.opened(meal).checkpointed(new ResidentAuthorityChange.Checkpoint(meal, ResidentAuthorityChange.Party.ACTIVITY, f.forest))
                .checkpointed(new ResidentAuthorityChange.Checkpoint(meal, ResidentAuthorityChange.Party.PHYSICAL, f.physical)).completed();
        var releaseMeal = new ResidentAuthorityChange.Release(authority.owner(), new OwnerOperationId(house, OwnerOperationId.Kind.ACTIVITY_RELEASE, 2), authority.generation(), meal.successor());
        authority = authority.opened(releaseMeal).checkpointed(new ResidentAuthorityChange.Checkpoint(releaseMeal, ResidentAuthorityChange.Party.ACTIVITY, house))
                .checkpointed(new ResidentAuthorityChange.Checkpoint(releaseMeal, ResidentAuthorityChange.Party.PHYSICAL, f.physical)).completed();
        var resume = authority.resumption(f.forest, f.acquire.successor()).orElseThrow(); authority = authority.opened(resume);
        var settled = f.stock.apply(new ResourceStockChange.Release(f.stock.owner(), new OwnerOperationId(f.forest, OwnerOperationId.Kind.RESOURCE_RELEASE, 2), f.loan));
        for (var phase : List.of(ForestryJob.Phase.WORK, ForestryJob.Phase.RELEASING)) {
            var progress = new WorkProgress(1000, 500, 0, 0, 0);
            var work = phase == ForestryJob.Phase.WORK ? Optional.of(f.job.work().orElseThrow().labour(progress)) : Optional.<ForestryJob.Work>empty();
            var release = phase == ForestryJob.Phase.RELEASING ? Optional.of(new ResidentAuthorityChange.Release(authority.owner(),
                    new OwnerOperationId(f.forest, OwnerOperationId.Kind.ACTIVITY_RELEASE, 2), f.acquire.successor().generation(), f.acquire.successor())) : Optional.<ResidentAuthorityChange.Release>empty();
            var cause = new SourceProductionRequest.Use(new SubjectId("source-work:interrupted"), f.forest, "forestry:interrupted", 0);
            var job = f.job.transition(phase, Optional.empty(), work, Optional.empty(), Optional.empty(), release, 0).withSourceUse(cause);
            var state = new ForestryOwnerState.JobChanged(PERSON, Optional.of(f.job), Optional.of(job)).apply(f.state);
            var economy = SettlementEconomyState.fresh(owner(CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME), new ResidentWorkPermissions(Map.of(), Map.of()));
            var in = new ForestryWorkReview.Input(PERSON, Optional.of(job), authority, f.body, economy, f.tool, settled, Optional.empty(), Optional.empty(),
                    Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, true, 10, Optional.empty(), false);
            var next = ForestryWorkReview.review(state, RULES, in).orElseThrow().apply(state).jobs().get(PERSON);
            assertEquals(resume, next.admission()); assertTrue(next.release().isEmpty());
            assertEquals(Optional.of(cause), next.sourceUse());
            var recovered = io.farfrontier.palemirror.frontier.v3.persistence.ForestryOwnerCodec.snapshot(
                    io.farfrontier.palemirror.frontier.v3.persistence.ForestryOwnerCodec.snapshot(
                            new ForestryOwnerState.JobChanged(PERSON, Optional.of(job), Optional.of(next)).apply(state)));
            assertEquals(Optional.of(cause), recovered.jobs().get(PERSON).sourceUse(), "interruption and recovery cannot orphan the accepted source request");
            assertFalse(authority.permitsActuation(next.admission().successor()));
            if (phase == ForestryJob.Phase.RELEASING) assertEquals(ForestryJob.Phase.CLEARING, next.phase());
            else { assertEquals(500, next.work().orElseThrow().progress().completedMilliWork());
                assertEquals(resume.successor(), next.work().orElseThrow().felling().batch().execution()); }
        }
    }
    @Test void aWornAxeCanCutTheTopAndLeaveTheContactForASecondVisit() {
        var f = new Fixture();
        var origin = new BlockPosition(1, 65, 0);
        var log = new BlockExtraction.Block("minecraft:oak_log", Map.of("axis", "y"));
        var tree = ForestTree.initial(new TreeDescriptor(new TreeId(new UUID(0, 4)), 1, "minecraft:oak", "minecraft:oak", origin,
                TreeBlocks.capture(origin, Map.of(origin, log, origin.offset(0, 1, 0), log, origin.offset(0, 2, 0), log, origin.offset(0, 3, 0), log))));
        var axe = new ExactItemStack(new SubjectId("item:worn-axe"), HOME, "minecraft:iron_axe", 1,
                new InventoryCustody.Actor(PERSON), new ItemCondition(250, 247));
        int logs = TreeFelling.affordableLogs(tree, axe, RULES);
        assertEquals(2, logs);
        var cut = TreeFelling.prepareKnown(tree, f.acquire.successor(), AT, "forest:partial", RULES.forestry(), logs);
        assertTrue(cut.matchesCurrent(tree, RULES.forestry()));
        assertEquals(origin, cut.batch().contact());
        assertEquals(List.of(origin.offset(0, 3, 0), origin.offset(0, 2, 0)), cut.batch().effects().stream().map(BlockExtraction::target).toList());
        var first = cut.batch().effects().getFirst();
        int index = tree.declaration().logs().indexOf(origin, first.target());
        assertTrue(cut.matchesProgress(tree.extract(index, first.operationId()), 1, RULES.forestry()));
        assertFalse(cut.matchesProgress(tree.without(index), 1, RULES.forestry()));
    }

    @Test void aDistantUnstartedVisitResumesAfterTheShiftWithoutAnotherAxePickup() {
        var f = new Fixture();
        var economy = SettlementEconomyState.fresh(owner(CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME),
                new ResidentWorkPermissions(Map.of(ResidentWorkKind.FORESTRY, Set.of(PERSON))));
        var stock = f.stock.apply(new ResourceStockChange.Release(f.stock.owner(),
                new OwnerOperationId(f.forest, OwnerOperationId.Kind.RESOURCE_RELEASE, 2), f.loan));
        var travelling = f.job.transition(ForestryJob.Phase.TO_TREE, Optional.empty(), f.job.work(),
                Optional.empty(), Optional.empty(), Optional.empty(), 0);
        var state = new ForestryOwnerState.JobChanged(PERSON, Optional.of(f.job), Optional.of(travelling)).apply(f.state);
        var dusk = new ForestryWorkReview.Input(PERSON, Optional.of(travelling), f.authority, f.body, economy, f.tool, stock,
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), false, false, 12_000, Optional.empty(), false);
        var paused = ForestryWorkReview.review(state, RULES, dusk).orElseThrow().apply(state);
        var retained = paused.jobs().get(PERSON);
        assertEquals(ForestryJob.Phase.DRAIN, retained.phase());
        assertTrue(retained.goal().isEmpty(), "both body modes stop through the ordinary empty goal");
        assertEquals(travelling.work().orElseThrow().felling(), retained.work().orElseThrow().felling());
        assertEquals(0, retained.work().orElseThrow().progress().completedMilliWork());
        assertEquals(travelling.admission(), retained.admission());
        assertEquals(travelling.toolClaim(), retained.toolClaim());
        var night = new ForestryWorkReview.Input(PERSON, Optional.of(retained), f.authority, f.body, economy, f.tool, stock,
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), false, false, 13_000, Optional.empty(), false);
        assertTrue(ForestryWorkReview.review(paused, RULES, night).isEmpty(), "a pause must not dispatch a tool return");
        var dawn = new ForestryWorkReview.Input(PERSON, Optional.of(retained), f.authority, f.body, economy, f.tool, stock,
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), false, true, 24_000, Optional.empty(), false);
        var resumed = ForestryWorkReview.review(paused, RULES, dawn).orElseThrow().apply(paused).jobs().get(PERSON);
        assertEquals(ForestryJob.Phase.TO_TREE, resumed.phase());
        assertEquals(travelling.goal(), resumed.goal());
        assertEquals(retained.work(), resumed.work());
        assertTrue(resumed.toolRequest().isEmpty());
        var removed = new ForestryOwnerState.LogObserved(paused.sources().values().iterator().next(), 0,
                new BlockExtraction.Block("minecraft:air", Map.of())).apply(paused);
        var cancelled = ForestryWorkReview.review(removed, RULES, dawn).orElseThrow().apply(removed).jobs().get(PERSON);
        assertEquals(ForestryJob.Phase.TO_RETURN_TOOL, cancelled.phase());
        assertTrue(cancelled.work().isEmpty());
    }

    @Test void anAxePickupThatFinishesAfterWorkKeepsItsAdmittedTree() {
        assertPickupContinuation(false, false);
    }

    @Test void shiftEndRetainsPaidChoppingAndRestartsFromTheTreeApproach() {
        var f = new Fixture();
        var economy = SettlementEconomyState.fresh(owner(CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME),
                new ResidentWorkPermissions(Map.of(ResidentWorkKind.FORESTRY, Set.of(PERSON))));
        var release = new ResourceStockChange.Release(f.stock.owner(),
                new OwnerOperationId(f.forest, OwnerOperationId.Kind.RESOURCE_RELEASE, 2), f.loan);
        var stock = f.stock.apply(release);
        var progress = new WorkProgress(10000, 0, 0, 1000, 5);
        var working = f.job.transition(ForestryJob.Phase.WORK, Optional.empty(), Optional.of(f.job.work().orElseThrow().labour(progress)),
                Optional.empty(), Optional.empty(), Optional.empty(), 0);
        var state = new ForestryOwnerState.JobChanged(PERSON, Optional.of(f.job), Optional.of(working)).apply(f.state);
        var dusk = new ForestryWorkReview.Input(PERSON, Optional.of(working), f.authority, f.body, economy, f.tool, stock,
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), false, false, 10, Optional.empty(), false);
        var paused = ForestryWorkReview.review(state, RULES, dusk).orElseThrow().apply(state);
        var job = paused.jobs().get(PERSON);
        assertEquals(ForestryJob.Phase.DRAIN, job.phase());
        assertEquals(5000, job.work().orElseThrow().progress().completedMilliWork());
        assertFalse(job.work().orElseThrow().progress().running());
        var dawn = new ForestryWorkReview.Input(PERSON, Optional.of(job), f.authority, f.body, economy, f.tool, stock,
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), false, true, 100, Optional.empty(), false);
        var next = ForestryWorkReview.review(paused, RULES, dawn).orElseThrow().apply(paused).jobs().get(PERSON);
        assertEquals(ForestryJob.Phase.TO_TREE, next.phase());
        assertEquals(job.work(), next.work());
        var resumed = new ForestryOwnerState.JobChanged(PERSON, Optional.of(job), Optional.of(next)).apply(paused);
        var anotherContact = AT.offset(0, 0, 1);
        var rejected = new ForestryWorkReview.Input(PERSON, Optional.of(next), f.authority, f.body, economy, f.tool, stock,
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), false, true, 101, Optional.empty(), true, Optional.empty(), Optional.of(anotherContact), false);
        var alternate = ForestryWorkReview.review(resumed, RULES, rejected).orElseThrow().apply(resumed).jobs().get(PERSON);
        assertEquals(Optional.of(anotherContact), alternate.goal());
        assertEquals(next.work().orElseThrow().progress(), alternate.work().orElseThrow().progress());
        assertEquals(next.toolClaim(), alternate.toolClaim());
    }
    @Test void unloadClosesUnusedLoanBeforeColdVacancyCanExist() {
        var f = new Fixture();
        var next = f.review(f.stock, Optional.empty()).orElseThrow().apply(f.state).jobs().get(PERSON);
        var release = assertInstanceOf(ResourceStockChange.Release.class, next.stock().orElseThrow());
        assertEquals(f.loan, release.access());
        var released = f.stock.apply(release);
        assertTrue(released.access().isEmpty()); assertEquals(f.stock.resources(), released.resources());
        assertTrue(next.work().orElseThrow().execution().isEmpty());
    }
    @Test void delayedBorrowReplyCannotReleaseAnUnacceptedAccessOrInventWork() {
        var f = new Fixture();
        var before = ResourceStockState.fresh(f.stock.owner(), FungibleResourceLedger.empty(), Map.of(f.forest, Set.of(ActorActivityKind.FORESTRY)), ResourceStockSources.fresh(List.of()));
        assertTrue(f.review(before, Optional.empty()).isEmpty());
    }
    private static ResidentProfile forecaster() {
        var boot = FrontierBootstrapper.create(WORLD, 140);
        var value = HumanPopulation.initialProfile(boot, boot.settlements().getFirst().residents().getFirst(), 0);
        return new ResidentProfile(PERSON, value.householdId(), HOME, value.role(), value.name(), value.birthTick(),
                value.skills(), value.capabilities(), value.characteristics(), value.combatStyle(), value.combatProfile());
    }
    private static ResourceStockState cargo(Fixture f, int quantity) {
        var lot = new SubjectId("lot:retained-timber");
        var ledger = new FungibleResourceLedger(Map.of(lot, new ResourceLot(lot, HOME, "minecraft:oak_log", quantity, "actual cut", List.of())), Map.of(),
                Map.of(f.job.cargoAccount(), new CustodyAccount(f.job.cargoAccount(), new ResourceCustody.Actor(PERSON), Map.of(lot, quantity), Map.of())), Map.of());
        return ResourceStockState.fresh(f.stock.owner(), ledger, f.stock.controllers(), f.stock.sources());
    }
    @Test void carriedWoodRemainsDatedSupplyAndPaidTreeWorkIsNotReboughtDuringReplanning() {
        var f = new Fixture(3); var old = f.state.sources().values().iterator().next(); var tree = old.tree();
        var work = f.job.work().orElseThrow();
        for (int i = 0; i < 2; i++) {
            var effect = work.felling().batch().effects().get(i);
            tree = tree.extract(tree.declaration().logs().indexOf(tree.declaration().origin(), effect.target()), effect.operationId());
        }
        long units = RULES.workCatalog().require("minecraft:oak_log", WorkOperation.EXTRACT).workUnits() * 3L * 1000;
        var paid = new ForestryJob.Work(work.felling(), 2, new WorkProgress(units, units, 10, 0, 10), Optional.empty(), Optional.empty());
        var cause = new SourceProductionRequest.Use(new SubjectId("source-work:paid-visit"), f.forest, "forestry:paid-visit", 0);
        var job = f.job.transition(ForestryJob.Phase.WORK, Optional.empty(), Optional.of(paid), Optional.empty(), Optional.empty(), Optional.empty(), 10).withSourceUse(cause);
        var source = new ForestryOwnerState.Source(tree, old.operation(), old.area(), old.grant(), old.surface());
        var forest = new ForestryOwnerState(f.forest, 3, Map.of(tree.declaration().id(), source), Optional.empty(), 0, 1, Map.of(PERSON, job));
        var stores = Map.of("minecraft:oak_log", List.of(AT.support().offset(5, 0, 0)));
        long tick = RULES.residentLife().workTicks() + 1L; // paid cargo can return during FREE
        var stock = cargo(f, 2);
        var snapshot = ForestrySupplyContinuation.capture(RULES, forest, stock, List.of(forecaster()), List.of(f.tool.item()), Map.of(PERSON, f.body), stores, tick);
        var arrival = snapshot.deliveries().arrivals().get("minecraft:oak_log").getFirst();
        assertEquals(2, arrival.quantity(), "only real carried logs are an arrival");
        assertEquals(5L * RULES.resourceHarvestColdTravelTicksPerEdge(), arrival.afterTicks(), "return does not repay cutting or wait for WORK");
        assertEquals(0, snapshot.commitments().workerTicks().get(PERSON.value()));
        assertFalse(snapshot.commitments().absences().isEmpty(), "the same carrier cannot depart on another job before returning");
        assertEquals(snapshot.commitments(), snapshot.commitments().plus(snapshot.commitments()), "reusing the compiled physical prefix cannot charge the same delivery twice");
        var earlyTrip = ProductionCommitments.NONE.away(Map.of(PERSON.value(), List.of(new io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation.Absence(0, 100))));
        var laterTrip = ProductionCommitments.NONE.away(Map.of(PERSON.value(), List.of(new io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation.Absence(arrival.afterTicks(), arrival.afterTicks() + 100))));
        assertFalse(snapshot.commitments().compatibleWith(earlyTrip), "a stale crew proposal conflicts with a physical delivery");
        assertTrue(snapshot.commitments().compatibleWith(laterTrip), "the same worker remains eligible after the physical prefix");
        var capacity = OwnedForestrySupplyCapacity.read(RULES, forest, new BlockPosition(100, 64, 0), List.of(forecaster()), List.of(f.tool.item()),
                stores, new SupplyPlanningWindow(RULES.residentLife().dayTicks() * 4L), tick, Map.of(), snapshot.visits());
        assertEquals(0, capacity.processes().stream().mapToLong(process -> process.recipesAvailableBy(arrival.afterTicks())).sum(),
                "only the two real logs can arrive during FREE; the final effect still needs WORK");
        long nextWork = SettlementDailySchedule.from(RULES.residentLife()).nextWindowBoundaryAfter(tick);
        long ready = nextWork - tick + 10L * RULES.resourceHarvestColdTravelTicksPerEdge();
        assertEquals(1, capacity.processes().stream().mapToLong(process -> process.recipesAvailableBy(ready)).sum());
        assertEquals(10L * RULES.resourceHarvestColdTravelTicksPerEdge(), capacity.processes().getFirst().labourTicks(1),
                "a new approach after depositing cargo is real work; the already paid cutting is not");
        var day = ForestrySupplyContinuation.capture(RULES, forest, stock, List.of(forecaster()), List.of(f.tool.item()), Map.of(PERSON, f.body), stores, 10);
        var dayCapacity = OwnedForestrySupplyCapacity.read(RULES, forest, new BlockPosition(100, 64, 0), List.of(forecaster()), List.of(f.tool.item()), stores,
                new SupplyPlanningWindow(RULES.residentLife().dayTicks() * 4L), 10, Map.of(), day.visits());
        assertEquals(0, dayCapacity.processes().getFirst().labourTicks(1), "during WORK the current effect precedes the already reserved return");
        var witness = (TimberProductionWitness) dayCapacity.witnesses().values().iterator().next();
        assertEquals(List.of(cause), witness.visits().stream().flatMap(visit -> visit.continuation().stream()).toList(),
                "the replacement forecast must link to the actual already admitted job");
        var economicOwner = owner(CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME);
        var plan = new SettlementProductionPlan(economicOwner, 1, Set.of(), Set.of("minecraft:oak_log"), List.of(), Map.of("minecraft:oak_log", 1L),
                List.of(), new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Plan(Map.of()), Map.of(), List.of(), List.of(), List.of(),
                List.of(SourceProductionRequest.selected(witness, 1)));
        var selected = new SettlementEconomyEvent.ProductionPlanned(0, plan);
        assertEquals(selected, io.farfrontier.palemirror.frontier.v3.persistence.SettlementEconomyCodec.event(
                io.farfrontier.palemirror.frontier.v3.persistence.SettlementEconomyCodec.event(selected)), "recovery cannot lose the continuing source operation");
        for (boolean lostSource : new boolean[]{false, true}) {
            var current = lostSource ? new ForestryOwnerState(f.forest, 4, Map.of(), Optional.empty(), 0, 1,
                    Map.of(PERSON, job.transition(ForestryJob.Phase.DRAIN, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), tick))) : forest;
            var returning = ForestrySupplyContinuation.capture(RULES, current, stock, List.of(forecaster()), List.of(), Map.of(PERSON, f.body), stores, tick);
            assertEquals(2, returning.deliveries().arrivals().get("minecraft:oak_log").getFirst().quantity(), "lost axe/source cannot erase physical cargo");
        }
        var blocked = ForestrySupplyContinuation.capture(RULES, forest, stock, List.of(forecaster()), List.of(f.tool.item()), Map.of(PERSON, f.body), Map.of(), tick);
        assertTrue(blocked.deliveries().arrivals().isEmpty(), "an unknown receiver cannot become immediate usable stock");
        assertTrue(blocked.deliveries().accounts().contains(job.cargoAccount()));
        assertTrue(OwnedForestrySupplyCapacity.read(RULES, forest, AT.support(), List.of(forecaster()), List.of(f.tool.item()), stores,
                new SupplyPlanningWindow(24000), tick, Map.of(), blocked.visits()).processes().isEmpty(), "unknown cargo exit does not free the worker");
        assertTrue(OwnedForestrySupplyCapacity.read(RULES, forest, AT.support(), List.of(forecaster()), List.of(f.tool.item()), stores,
                new SupplyPlanningWindow(24000), tick, Map.of(), Map.of()).processes().isEmpty(), "missing admitted body cannot become a fresh worker at origin");
    }

    @Test void resourceReceiptBeforeForestAcknowledgementIsNotASecondUncutLog() {
        var f = new Fixture(); var stock = cargo(f, 1); var work = f.job.work().orElseThrow();
        long units = RULES.workCatalog().require("minecraft:oak_log", WorkOperation.EXTRACT).workUnits() * 1000L;
        var part = stock.resources().lots().values().iterator().next();
        var execution = new ForestryJob.Execution(UUID.randomUUID(), f.authority.current().orElseThrow(),
                Optional.of(new ActorActuationId(new ActorBodyId(PERSON, 1), f.acquire.successor())), Optional.empty(), 0,
                io.farfrontier.palemirror.frontier.v3.model.tooling.ToolUse.prepare(f.tool.item(), RULES.tools(), RULES.forestry().tool()),
                f.loan, Optional.of(new ForestryJob.Cargo(part, f.job.cargoAccount(), new ActorItemSlot.Pocket(0))), work.felling().batch().effects().getFirst());
        var paid = new ForestryJob.Work(work.felling(), 0, new WorkProgress(units, units, 10, 0, 10), Optional.of(execution), Optional.empty());
        var job = f.job.transition(ForestryJob.Phase.EFFECT, Optional.empty(), Optional.of(paid), Optional.empty(), Optional.empty(), Optional.empty(), 10);
        var forest = new ForestryOwnerState.JobChanged(PERSON, Optional.of(f.job), Optional.of(job)).apply(f.state);
        var stores = Map.of("minecraft:oak_log", List.of(AT.support().offset(5, 0, 0)));
        var snapshot = ForestrySupplyContinuation.capture(RULES, forest, stock, List.of(forecaster()), List.of(f.tool.item()), Map.of(PERSON, f.body), stores, 10);
        assertEquals(1, snapshot.visits().get(PERSON).cut().orElseThrow().credited(), "the source baseline must retain the same stock-before-forest offset");
        var capacity = OwnedForestrySupplyCapacity.read(RULES, forest, AT.support(), List.of(forecaster()), List.of(f.tool.item()), stores,
                new SupplyPlanningWindow(24000), 10, Map.of(), snapshot.visits());
        assertTrue(capacity.processes().isEmpty(), "a ledger-confirmed child still present in forest publication cannot be forecast again");
        var due = snapshot.deliveries().arrivals().get("minecraft:oak_log").getFirst().afterTicks();
        var allocation = new io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation(capacity.processes(), Map.of("minecraft:oak_log", 0L), Map.of(), Map.of(), Map.of(), Map.of("minecraft:oak_log", 1L))
                .withArrivals(snapshot.deliveries().arrivals());
        assertEquals(0, allocation.allocate("minecraft:oak_log", 2, due - 1, Set.of()).quantity(), "carried cargo is not warehouse stock now");
        var supplied = allocation.allocate("minecraft:oak_log", 2, due, Set.of());
        assertEquals(1, supplied.quantity(), "only one physical log is supplied despite two independent publications");
        assertEquals(0, supplied.next().allocate("minecraft:oak_log", 1, due, Set.of()).quantity(), "a second consumer cannot spend the same cargo twice");
    }

}
