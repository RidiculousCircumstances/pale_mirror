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
        final CanonicalOwnerId forest = owner(CanonicalOwnerId.Kind.FORESTRY, HOME), physical = owner(CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, PERSON);
        final ResidentAuthorityChange.Acquire acquire = new ResidentAuthorityChange.Acquire(owner(CanonicalOwnerId.Kind.ACTOR_EXECUTION, PERSON),
                new OwnerOperationId(forest, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.FORESTRY, new SubjectId("forest-work:departure"), ActorActivityCapability.Interruption.RETAIN_CONTINUATION),
                ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        final ResidentAuthorityState authority;
        final ActorBodyOwnerState body;
        final ExactEquipmentState tool;
        final ResourceStockChange.Borrow loan;
        final ResourceStockState stock;
        final ForestryJob job;
        final ForestryOwnerState state;
        Fixture() {
            var authority = ResidentAuthorityState.vacant(acquire.target(), Map.of(forest, Set.of(ActorActivityKind.FORESTRY))).opened(acquire);
            for (var party : ResidentAuthorityChange.Party.values()) authority = authority.checkpointed(new ResidentAuthorityChange.Checkpoint(acquire, party,
                    party == ResidentAuthorityChange.Party.PHYSICAL ? physical : forest));
            this.authority = authority.completed();
            var raw = new ActorBodyOwnerState(new ActorBodyState(physical, ActorLocation.standingOn(AT, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER), FencedRecoveryState.empty()), Optional.empty());
            var bounds = new WorldBounds(-16, -16, 32, 32);
            raw = raw.apply(new ActorBodyOwnerEvent(physical, new UUID(0, 1), 0, new ActorBodyOwnerEvent.Prepared(new ActorBodyId(PERSON, 1))), bounds);
            var at = raw.body().location();
            body = raw.apply(new ActorBodyOwnerEvent(physical, new UUID(0, 2), 1, new ActorBodyOwnerEvent.Observed(new ActorBodyPresent(new ActorBodyId(PERSON, 1),
                    at.body(), at.condition().health(), at.body(), at.condition().health(), Optional.empty(), Optional.empty()))), bounds);
            var item = new ExactItemStack(new SubjectId("item:axe"), HOME, "minecraft:iron_axe", 1, new InventoryCustody.Actor(PERSON), new ItemCondition(250, 0));
            tool = ExactEquipmentState.fresh(owner(CanonicalOwnerId.Kind.EXACT_CUSTODY, item.id()), item, Map.of(forest, Set.of(ActorActivityKind.FORESTRY)));
            var source = new ShipmentEndpoint.Depot(HOME, new SubjectId("building:depot"), new SubjectId("container:depot"), AT);
            var claim = new ExactEquipmentChange.Reserve(tool.owner(), new OwnerOperationId(forest, OwnerOperationId.Kind.EQUIPMENT_RESERVE, 1), 0, item, acquire, source);
            var resources = ResourceStockState.fresh(owner(CanonicalOwnerId.Kind.RESOURCE_CUSTODY, HOME), FungibleResourceLedger.empty(),
                    Map.of(forest, Set.of(ActorActivityKind.FORESTRY)), ResourceStockSources.fresh(List.of()));
            loan = new ResourceStockChange.Borrow(resources.owner(), new OwnerOperationId(forest, OwnerOperationId.Kind.RESOURCE_BORROW, 1), forest, this.authority.current().orElseThrow());
            stock = resources.apply(loan);
            var log = new BlockExtraction.Block("minecraft:oak_log", Map.of("axis", "y")); var origin = new BlockPosition(1, 65, 0);
            var tree = ForestTree.initial(new TreeDescriptor(new TreeId(new UUID(0, 3)), 1, "minecraft:oak", "minecraft:oak", origin, TreeBlocks.capture(origin, Map.of(origin, log))));
            var work = new ForestryJob.Work(TreeFelling.prepareKnown(tree, acquire.successor(), AT, "forestry:departure", RULES.forestry()), 0, WorkProgress.pending(1, 0), Optional.empty(), Optional.empty());
            job = new ForestryJob(acquire, ForestryJob.Phase.WORK, claim, source, new InventoryCustody.ContainerSlot(source.containerId(), 0), Optional.empty(), Optional.of(work),
                    Optional.of(loan), Optional.empty(), AT, Optional.empty(), 1, 0);
            var areaId = new SubjectId("area:forest");
            var area = new SiteUseState.Area(areaId, SiteUseState.Kind.FORESTRY, new BlockVolume(new BlockPosition(0, 64, 0), new BlockPosition(15, 90, 15)), Set.of(HOME));
            var admitted = new ForestryOwnerState.Source(tree, new SiteUseState.Operation(SiteUseState.Kind.FORESTRY, areaId), area,
                    new SiteUseState.Grant(areaId, SiteUseState.Kind.FORESTRY, HOME, 1), Optional.empty());
            state = new ForestryOwnerState(forest, 0, Map.of(tree.declaration().id(), admitted), Optional.empty(), 0, 1, Map.of(PERSON, job));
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
                    Optional.empty(), Optional.empty(), false, exitReady);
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
            var job = f.job.transition(phase, Optional.empty(), work, Optional.empty(), Optional.empty(), release, 0);
            var state = new ForestryOwnerState.JobChanged(PERSON, Optional.of(f.job), Optional.of(job)).apply(f.state);
            var economy = SettlementEconomyState.fresh(owner(CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME), new ResidentWorkPermissions(Map.of(), Map.of()));
            var in = new ForestryWorkReview.Input(PERSON, Optional.of(job), authority, f.body, economy, f.tool, settled, Optional.empty(), Optional.empty(),
                    Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, true, 10, Optional.empty(), false);
            var next = ForestryWorkReview.review(state, RULES, in).orElseThrow().apply(state).jobs().get(PERSON);
            assertEquals(resume, next.admission()); assertTrue(next.release().isEmpty());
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
}
