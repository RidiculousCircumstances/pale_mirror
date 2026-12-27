package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.BlockVolume;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import io.farfrontier.palemirror.frontier.v3.persistence.ExtractionOwnerCodec;
import io.farfrontier.palemirror.frontier.v3.worldgen.WorldTerrainSurvey;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MiningClearingTest {
    @Test void clearingOpensItsDependentMineralWithoutInventingStockAndStillConsumesToolWear() {
        var rules = FrontierRulesets.installed("frontier-v3-natural-twelve-r42");
        var world = new WorldId("test:clearing"); var home = new SubjectId("settlement:clear"); var actor = new SubjectId("resident:clearer");
        var mine = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.EXTRACTION, home);
        var at = SurfaceAnchor.at(0, 64, 0);
        var acquire = new ResidentAuthorityChange.Acquire(new CanonicalOwnerId(world, CanonicalOwnerId.Kind.ACTOR_EXECUTION, actor),
                new OwnerOperationId(mine, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.EXTRACTION, new SubjectId("mining-work:clear"), ActorActivityCapability.Interruption.RETAIN_CONTINUATION),
                ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var grant = new ResidentAuthorityState.Grant(acquire, acquire.successor());
        var endpoint = new ShipmentEndpoint.Depot(home, new SubjectId("building:depot"), new SubjectId("container:depot"), at);
        var item = new ExactItemStack(new SubjectId("item:clearer-shovel"), home, "minecraft:iron_shovel", 1,
                new InventoryCustody.ContainerSlot(endpoint.containerId(), 0), new ItemCondition(250, 0));
        var fresh = ExactEquipmentState.fresh(new CanonicalOwnerId(world, CanonicalOwnerId.Kind.EXACT_CUSTODY, item.id()), item, Map.of(mine, Set.of(ActorActivityKind.EXTRACTION)));
        var claim = new ExactEquipmentChange.Reserve(fresh.owner(), new OwnerOperationId(mine, OwnerOperationId.Kind.EQUIPMENT_RESERVE, 1), 0, item, acquire, endpoint);
        var reserved = fresh.apply(claim);
        // Arrange the already-held loan; pickup/navigation are separate boundaries.
        var tool = new ExactEquipmentState(reserved.owner(), item.withCustody(new InventoryCustody.Actor(actor)), 2,
                reserved.permittedUses(), reserved.acceptedSequences(), reserved.reservation(), reserved.lastAccepted(), reserved.transfer(), reserved.lastSettled(),
                reserved.meleeUse(), reserved.death(), reserved.rangedUse(), reserved.groundPickup(), reserved.playerToss(), reserved.groundLoss(),
                reserved.containerMove(), reserved.actorDrop(), reserved.coldUse(), reserved.lastWork());
        var stock = ResourceStockState.fresh(new CanonicalOwnerId(world, CanonicalOwnerId.Kind.RESOURCE_CUSTODY, home), FungibleResourceLedger.empty(),
                Map.of(mine, Set.of(ActorActivityKind.EXTRACTION)), ResourceStockSources.fresh(List.of()));
        var access = new ResourceStockChange.Borrow(stock.owner(), new OwnerOperationId(mine, OwnerOperationId.Kind.RESOURCE_BORROW, 1), mine, grant);
        var borrowed = stock.apply(access);
        var clearing = rules.extraction().nativeSources().orElseThrow().materials().stream().filter(value -> value.before().kind().equals("minecraft:short_grass")).findFirst().orElseThrow();
        var stone = rules.extraction().source(); var sourceId = new SubjectId("mine:clear"); var areaId = new SubjectId("area:clear");
        var soil = rules.extraction().nativeSources().orElseThrow().materials().stream()
                .filter(value -> value.before().kind().equals("minecraft:dirt")).findFirst().orElseThrow();
        var layout = ExtractionLayout.surveyed(List.of(new ExtractionLayout.Cell(1, new BlockPosition(1, 65, 0), at, clearing, Set.of()),
                new ExtractionLayout.Cell(2, new BlockPosition(1, 64, 0), at, stone, Set.of(1L)),
                new ExtractionLayout.Cell(3, new BlockPosition(0, 64, 1), at, soil, Set.of(1L))), List.of(at), at, Map.of(at.support(), stone.before()));
        var site = new ExtractionSite(sourceId, home, layout, Set.of(), new ExtractionOrigin.Surveyed(WorldTerrainSurvey.Producer.NATIVE_GENERATOR, world, "a".repeat(64),
                new NativeMineralTarget(areaId, stone.id(), new BlockPosition(1, 64, 0), FacilityFacing.WEST, at)));
        var deposit = ExtractionDeposit.initial(site, Set.of(1L, 2L, 3L));
        var area = new SiteUseState.Area(areaId, SiteUseState.Kind.EXTRACTION, new BlockVolume(new BlockPosition(-16, 60, -16), new BlockPosition(16, 80, 16)), Set.of(home));
        var saved = new HashMap<BlockPosition, BlockExtraction.Block>();
        for (var position : MiningSurface.footprint(deposit)) saved.put(position, new BlockExtraction.Block("minecraft:air", Map.of()));
        saved.put(at.support(), stone.before()); layout.cells().forEach(cell -> saved.put(cell.source(), cell.definition().before()));
        var source = new ExtractionOwnerState.Source(deposit, new SiteUseState.Operation(SiteUseState.Kind.EXTRACTION, sourceId), Map.of(areaId, area),
                Set.of(new SiteUseState.Grant(areaId, SiteUseState.Kind.EXTRACTION, home, 1)), Optional.of(new MiningSurface(sourceId, 1, saved, Set.of(), Set.of(), true)));
        var work = MiningJob.prepare(source, layout.require(1), 3, acquire.successor(), acquire.activity().owner(), rules, 0);
        work = work.labour(new WorkProgress(work.progress().requiredMilliWork(), work.progress().requiredMilliWork(), 10, 0, 10));
        var job = new MiningJob(acquire, MiningJob.Phase.WORK, claim, endpoint, new InventoryCustody.ContainerSlot(endpoint.containerId(), 0), Optional.empty(),
                Optional.of(work), Optional.of(access), Optional.empty(), at, Optional.empty(), 1, 10);
        var state = new ExtractionOwnerState(mine, 1, Map.of(sourceId, source), Optional.empty(), 0, 1, Map.of(actor, job));
        var physical = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, actor);
        var body = new ActorBodyOwnerState(new ActorBodyState(physical, ActorLocation.standingOn(at, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER), FencedRecoveryState.empty()), Optional.empty());
        var cold = new OwnedWorkEffect.ColdResult(body, new ActorBodyTravel.Vacancy(physical, ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0));
        assertTrue(OwnedMiningWork.cold(rules, state, job, grant, tool, stock, cold).isEmpty(), "an unaccepted stock loan cannot authorize an effect");
        var changedImage=new HashMap<>(saved);
        changedImage.put(layout.require(1).source(),new BlockExtraction.Block("minecraft:air",Map.of()));
        var changed=new ExtractionOwnerState.SourceCaptured(source,changedImage,Set.of()).apply(state);
        assertTrue(changed.sources().get(sourceId).surface().orElseThrow().permitsCold(changed.sources().get(sourceId).deposit()));
        assertTrue(OwnedMiningWork.cold(rules,changed,job,grant,tool,borrowed,cold).isEmpty(),
                "a saved external change must reach normal job cleanup without another cut or a host exception");
        var prepared = OwnedMiningWork.cold(rules, state, job, grant, tool, borrowed, cold).orElseThrow();
        var completion = OwnedMiningWork.completion(job, prepared, tool, borrowed, Optional.empty());
        assertTrue(prepared.cargo().isEmpty()); assertTrue(completion.output().isEmpty());
        var used = tool.apply(completion.tool());
        assertEquals(item.condition().damage() + clearing.toolRequirement().wear(), used.item().condition().damage());
        assertEquals(stock.resources(), borrowed.resources(), "clearing must not add a lot, pocket, or phantom commodity");
        var effect = job.transition(MiningJob.Phase.EFFECT, Optional.empty(), Optional.of(work.prepare(prepared).finish(completion)), job.stock(), Optional.empty(), Optional.empty(), 10);
        state = new ExtractionOwnerState.JobChanged(actor, Optional.of(job), Optional.of(effect)).apply(state);
        state = ExtractionOwnerCodec.snapshot(ExtractionOwnerCodec.snapshot(state));
        var restored = state.jobs().get(actor);
        assertEquals(effect, restored, "the paid cut and its productive target survive a checkpoint");
        var after = new ExtractionOwnerState.ChildApplied(restored, 11).apply(state);
        assertEquals(MiningJob.Phase.ACKNOWLEDGE, after.jobs().get(actor).phase());
        assertEquals(List.of(2L, 3L), after.sources().get(sourceId).deposit().available(Set.of()).stream().map(ExtractionLayout.Cell::id).toList());
        var finished = after.jobs().get(actor).work().orElseThrow();
        var opened = after.sources().get(sourceId);
        var stoneTarget = MiningJob.prepare(source, layout.require(1), 2, acquire.successor(), acquire.activity().owner(), rules, 0)
                .labour(work.progress()).prepare(prepared).finish(completion);
        assertTrue(OwnedMiningWork.followingCut(rules, stoneTarget, opened, used.item(), true,
                Map.of(stone.coldOutput().getFirst().itemKind(), 1L, "minecraft:dirt", 1L)).isEmpty(),
                "an exposed target requiring a pick must not send its shovel to another wanted project");
        assertEquals(3L, OwnedMiningWork.followingCut(rules, finished, opened, used.item(), true, Map.of("minecraft:dirt", 1L)).orElseThrow().cell().id(),
                "the shovel can work the newly exposed soil on this visit");
        assertTrue(OwnedMiningWork.followingCut(rules, finished, opened, used.item(), false, Map.of("minecraft:dirt", 1L)).isEmpty(),
                "bringing up soil needs a free pocket");
        assertThrows(IllegalArgumentException.class, () -> new ExtractionOwnerState.ChildApplied(restored, 12).apply(after), "the same clearing cannot be charged twice");
        // The order can vanish while bare rock is being cleared. Common work still finishes this passage to its ore.
        var common = FrontierRulesets.installed("frontier-v3-natural-solo-30-r15");
        assertEquals(finished.targetCell(), OwnedMiningWork.openingCut(common, after.jobs().get(actor), opened, used.item(), borrowed.resources())
                .orElseThrow().id(), "the next cut leads to the same ore");
        assertTrue(OwnedMiningWork.openingCut(rules, after.jobs().get(actor), opened, used.item(), borrowed.resources()).isEmpty(),
                "earlier rules still walk home at once");
        // After an intermediate delivery the next cut is still unpaid. Resume
        // the same authority/tool loan, including across a saved-world roundtrip.
        var authority = ResidentAuthorityState.vacant(acquire.target(), Map.of(mine, Set.of(ActorActivityKind.EXTRACTION))).opened(acquire);
        for (var party : ResidentAuthorityChange.Party.values()) authority = authority.checkpointed(new ResidentAuthorityChange.Checkpoint(acquire, party,
                party == ResidentAuthorityChange.Party.PHYSICAL ? physical : mine));
        authority = authority.completed();
        var nextWork = MiningJob.prepare(opened, layout.require(3), 3, acquire.successor(), acquire.activity().owner(), rules, 12);
        var drained = restored.transition(MiningJob.Phase.DRAIN, Optional.empty(), Optional.of(nextWork),
                Optional.empty(), Optional.empty(), Optional.empty(), 12);
        var resumedState = ExtractionOwnerCodec.snapshot(ExtractionOwnerCodec.snapshot(new ExtractionOwnerState(after.owner(), after.revision(),
                after.sources(), after.pending(), after.nextReviewTick(), after.workSequence(), Map.of(actor, drained))));
        drained = resumedState.jobs().get(actor);
        var economy = SettlementEconomyState.fresh(new CanonicalOwnerId(world, CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, home),
                new ResidentWorkPermissions(Map.of(ResidentWorkKind.EXTRACTION, Set.of(actor))));
        var settledStock = borrowed.apply(MiningJob.releaseStock(access).orElseThrow());
        var resumed = MiningWorkReview.review(resumedState, rules, new MiningWorkReview.Input(actor, Optional.of(drained), authority, body,
                economy, used, settledStock, Optional.empty(), Optional.of(cold), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), false, true, 13, Optional.empty())).orElseThrow().next().orElseThrow();
        assertEquals(MiningJob.Phase.TO_FACE, resumed.phase());
        assertEquals(drained.admission(), resumed.admission());
        assertEquals(drained.toolClaim(), resumed.toolClaim());
        assertEquals(3L, resumed.work().orElseThrow().cell());
        assertTrue(resumed.work().orElseThrow().execution().isEmpty(), "resuming cannot fabricate the next cut's effect");
        assertTrue(MiningWorkReview.review(resumedState, rules, new MiningWorkReview.Input(actor, Optional.of(drained), authority, body,
                economy, used, settledStock, Optional.empty(), Optional.of(cold), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), false, false, 13, Optional.empty())).isEmpty(),
                "FREE retains the next admitted cut without starting it or returning the tool");
        // The cut spans the shift boundary. Its stock loan is unused, and
        // must be released while the paid half survives a saved-world roundtrip.
        long boundary = 13 + nextWork.progress().requiredMilliWork() / 2_000;
        var half = nextWork.labour(nextWork.progress().resume(13, 1_000, boundary));
        var working = resumed.transition(MiningJob.Phase.WORK, Optional.empty(), Optional.of(half), Optional.of(access),
                Optional.empty(), Optional.empty(), 13);
        var workState = new ExtractionOwnerState(resumedState.owner(), resumedState.revision(), resumedState.sources(),
                resumedState.pending(), resumedState.nextReviewTick(), resumedState.workSequence(), Map.of(actor, working));
        var pausedJob = MiningWorkReview.review(workState, rules, new MiningWorkReview.Input(actor, Optional.of(working), authority, body,
                economy, used, borrowed, Optional.empty(), Optional.of(cold), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), false, false, boundary + 50, Optional.empty())).orElseThrow().next().orElseThrow();
        assertEquals(MiningJob.Phase.DRAIN, pausedJob.phase());
        assertEquals(half.progress().completedAt(boundary), pausedJob.work().orElseThrow().progress().completedMilliWork());
        assertFalse(pausedJob.work().orElseThrow().progress().running());
        var stockRelease = assertInstanceOf(ResourceStockChange.Release.class, pausedJob.stock().orElseThrow());
        var freeStock = borrowed.apply(stockRelease);
        var pausedState = new ExtractionOwnerState.JobChanged(actor, Optional.of(working), Optional.of(pausedJob)).apply(workState);
        pausedState = ExtractionOwnerCodec.snapshot(ExtractionOwnerCodec.snapshot(pausedState));
        var releasedJob = MiningWorkReview.review(pausedState, rules, new MiningWorkReview.Input(actor, Optional.of(pausedJob), authority, body,
                economy, used, freeStock, Optional.empty(), Optional.of(cold), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), false, false, boundary + 51, Optional.empty())).orElseThrow().next().orElseThrow();
        pausedState = new ExtractionOwnerState.JobChanged(actor, Optional.of(pausedJob), Optional.of(releasedJob)).apply(pausedState);
        assertTrue(releasedJob.stock().isEmpty());
        assertTrue(freeStock.access().isEmpty(), "the paused cut cannot block another miner's stock client");
        assertTrue(MiningWorkReview.review(pausedState, rules, new MiningWorkReview.Input(actor, Optional.of(releasedJob), authority, body,
                economy, used, freeStock, Optional.empty(), Optional.of(cold), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), false, false, boundary + 500, Optional.empty())).isEmpty());
        var continuing = MiningWorkReview.review(pausedState, rules, new MiningWorkReview.Input(actor, Optional.of(releasedJob), authority, body,
                economy, used, freeStock, Optional.empty(), Optional.of(cold), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), false, true, boundary + 501, Optional.empty())).orElseThrow().next().orElseThrow();
        assertEquals(MiningJob.Phase.TO_FACE, continuing.phase());
        assertEquals(releasedJob.work(), continuing.work());
        assertEquals(releasedJob.toolClaim(), continuing.toolClaim());
        var withdrawn = SettlementEconomyState.fresh(economy.owner(), new ResidentWorkPermissions(Map.of()));
        var cancelled = MiningWorkReview.review(pausedState, rules, new MiningWorkReview.Input(actor, Optional.of(releasedJob), authority, body,
                withdrawn, used, freeStock, Optional.empty(), Optional.of(cold), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), false, false, boundary + 502, Optional.empty())).orElseThrow().next().orElseThrow();
        assertTrue(cancelled.work().isEmpty(), "actual withdrawal remains cancellation, not an indefinite calendar pause");

        // One long-lived job can deposit several batches. The old batch stays
        // in the warehouse after its actor account has disappeared.
        var paidWork = nextWork.labour(new WorkProgress(nextWork.progress().requiredMilliWork(), nextWork.progress().requiredMilliWork(), 20, 0, 20));
        // Fully earned work can resume at its contact after a pause. The
        // adapter prepares effects only in WORK, and the stock owner must not
        // be caught in an endless TO_FACE borrow/release cycle.
        var paidArrival = resumed.transition(MiningJob.Phase.TO_FACE, Optional.empty(), Optional.of(paidWork), Optional.empty(),
                Optional.empty(), Optional.empty(), 20);
        var paidState = new ExtractionOwnerState(after.owner(), after.revision(), after.sources(), after.pending(),
                after.nextReviewTick(), after.workSequence(), Map.of(actor, paidArrival));
        var attendedState = MiningWorkReview.review(paidState, rules, new MiningWorkReview.Input(actor, Optional.of(paidArrival), authority, body,
                economy, used, settledStock, Optional.empty(), Optional.of(cold), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), false, true, 21, Optional.empty())).orElseThrow().apply(paidState);
        var attended = attendedState.jobs().get(actor);
        assertEquals(MiningJob.Phase.WORK, attended.phase());
        assertEquals(paidWork.progress(), attended.work().orElseThrow().progress(), "resuming neither loses nor repeats paid labour");
        var requestingState = MiningWorkReview.review(attendedState, rules, new MiningWorkReview.Input(actor, Optional.of(attended), authority, body,
                economy, used, settledStock, Optional.empty(), Optional.of(cold), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), false, true, 22, Optional.empty())).orElseThrow().apply(attendedState);
        var requesting = requestingState.jobs().get(actor);
        var acceptedStock = settledStock.apply(assertInstanceOf(ResourceStockChange.Borrow.class, requesting.stock().orElseThrow()));
        assertTrue(MiningWorkReview.review(requestingState, rules, new MiningWorkReview.Input(actor, Optional.of(requesting), authority, body,
                economy, used, acceptedStock, Optional.empty(), Optional.of(cold), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), false, true, 23, Optional.empty())).isEmpty(), "the accepted loan waits for the effect instead of being released");
        var resumedEffect = OwnedMiningWork.cold(rules, requestingState, requesting, grant, used, acceptedStock, cold).orElseThrow();
        var readyState = MiningWorkReview.review(requestingState, rules, new MiningWorkReview.Input(actor, Optional.of(requesting), authority, body,
                economy, used, acceptedStock, Optional.empty(), Optional.of(cold), Optional.empty(), Optional.empty(), Optional.of(resumedEffect), Optional.empty(),
                Optional.empty(), Optional.empty(), false, true, 24, Optional.empty())).orElseThrow().apply(requestingState);
        var readyJob = readyState.jobs().get(actor);
        assertEquals(MiningJob.Phase.EFFECT, readyJob.phase());
        var earned = readyJob.work().orElseThrow().completed().orElseThrow();
        var produced = acceptedStock.apply(earned.output().orElseThrow());
        assertEquals(1, produced.resources().totalQuantity(home, "minecraft:dirt"));
        assertEquals(used.item().condition().damage() + soil.toolRequirement().wear(), used.apply(earned.tool()).item().condition().damage());
        var appliedState = new ExtractionOwnerState.ChildApplied(readyJob, 25).apply(readyState);
        assertFalse(appliedState.sources().get(sourceId).deposit().cells().get(3L).disposition() == ExtractionDeposit.Disposition.PRESENT);
        var firstVisit = resumed.transition(MiningJob.Phase.WORK, Optional.empty(), Optional.of(paidWork), Optional.of(access), Optional.empty(), Optional.empty(), 20);
        var firstBatch = OwnedMiningWork.cold(rules, after, firstVisit, grant, used, borrowed, cold).orElseThrow().cargo().orElseThrow();
        var warehouse = new SubjectId("custody:earlier-mineral-batch");
        var deposited = FungibleResourceLedger.empty().issue(firstBatch.part(), new CustodyAccount(warehouse,
                new ResourceCustody.Container(endpoint.containerId()), Map.of(firstBatch.part().id(), firstBatch.part().quantity()), Map.of()));
        var nextStock = ResourceStockState.fresh(borrowed.owner(), deposited, borrowed.controllers(), ResourceStockSources.fresh(List.of(ResourceStockSource.fresh(borrowed.owner(), endpoint.containerId())))).apply(access);
        var afterDeposit = firstVisit.phase(MiningJob.Phase.DRAIN, 21).phase(MiningJob.Phase.TO_FACE, 22).phase(MiningJob.Phase.WORK, 23);
        var secondBatch = OwnedMiningWork.cold(rules, after, afterDeposit, grant, used, nextStock, cold).orElseThrow().cargo().orElseThrow();
        assertNotEquals(firstBatch.part().id(), secondBatch.part().id(), "a delivered lot cannot become the next batch of the same mining job");
        var secondLedger = nextStock.resources().accrueColdActorExtractionPart(paidWork.extraction().output().getFirst(), secondBatch.part(),
                secondBatch.account(), actor, Optional.of(secondBatch.slot()));
        assertEquals(firstBatch.part().quantity(), secondLedger.accounts().get(warehouse).lotQuantities().get(firstBatch.part().id()));
        assertEquals(firstBatch.part().quantity() + secondBatch.part().quantity(), secondLedger.totalQuantity(home, secondBatch.part().itemKind()));

        // A pick can expose coal while carrying stone. Both fit one visit,
        // in separate pockets and under separate accounts.
        var coal = rules.extraction().nativeSources().orElseThrow().materials().stream()
                .filter(value -> value.before().kind().equals("minecraft:coal_ore")).findFirst().orElseThrow();
        var iron = rules.extraction().nativeSources().orElseThrow().materials().stream()
                .filter(value -> value.before().kind().equals("minecraft:iron_ore")).findFirst().orElseThrow();
        var mixedLayout = ExtractionLayout.surveyed(List.of(
                new ExtractionLayout.Cell(1, new BlockPosition(1, 65, 0), at, stone, Set.of()),
                new ExtractionLayout.Cell(2, new BlockPosition(0, 64, 1), at, iron, Set.of(1L)),
                new ExtractionLayout.Cell(3, new BlockPosition(1, 64, 0), at, coal, Set.of(1L)),
                new ExtractionLayout.Cell(4, new BlockPosition(-1, 64, 0), at, coal, Set.of(3L))), List.of(at), at, Map.of(at.support(), stone.before()));
        var mixedSite = new ExtractionSite(sourceId, home, mixedLayout, Set.of(), site.origin());
        var mixedDeposit = ExtractionDeposit.initial(mixedSite, Set.of(1L, 2L, 3L, 4L));
        var mixedImage = new HashMap<BlockPosition, BlockExtraction.Block>();
        MiningSurface.footprint(mixedDeposit).forEach(point -> mixedImage.put(point, new BlockExtraction.Block("minecraft:air", Map.of())));
        mixedImage.put(at.support(), stone.before()); mixedLayout.cells().forEach(cell -> mixedImage.put(cell.source(), cell.definition().before()));
        var mixedSource = new ExtractionOwnerState.Source(mixedDeposit, source.operation(), source.areas(), source.grants(),
                Optional.of(new MiningSurface(sourceId, 1, mixedImage, Set.of(), Set.of(), true)));
        var pickItem = new ExactItemStack(new SubjectId("item:mixed-pick"), home, "minecraft:iron_pickaxe", 1,
                new InventoryCustody.ContainerSlot(endpoint.containerId(), 0), new ItemCondition(250, 0));
        var pickFresh = ExactEquipmentState.fresh(new CanonicalOwnerId(world, CanonicalOwnerId.Kind.EXACT_CUSTODY, pickItem.id()), pickItem,
                Map.of(mine, Set.of(ActorActivityKind.EXTRACTION)));
        var pickClaim = new ExactEquipmentChange.Reserve(pickFresh.owner(), claim.operation(), 0, pickItem, acquire, endpoint);
        var pickReserved = pickFresh.apply(pickClaim);
        var heldPick = new ExactEquipmentState(pickReserved.owner(), pickItem.withCustody(new InventoryCustody.Actor(actor)), 2,
                pickReserved.permittedUses(), pickReserved.acceptedSequences(), pickReserved.reservation(), pickReserved.lastAccepted(), pickReserved.transfer(), pickReserved.lastSettled(),
                pickReserved.meleeUse(), pickReserved.death(), pickReserved.rangedUse(), pickReserved.groundPickup(), pickReserved.playerToss(), pickReserved.groundLoss(),
                pickReserved.containerMove(), pickReserved.actorDrop(), pickReserved.coldUse(), pickReserved.lastWork());
        var stoneWork = MiningJob.prepare(mixedSource, mixedLayout.require(1), 3, acquire.successor(), acquire.activity().owner(), rules, 0);
        stoneWork = stoneWork.labour(new WorkProgress(stoneWork.progress().requiredMilliWork(), stoneWork.progress().requiredMilliWork(), 10, 0, 10));
        var stoneJob = new MiningJob(acquire, MiningJob.Phase.WORK, pickClaim, endpoint, new InventoryCustody.ContainerSlot(endpoint.containerId(), 0), Optional.empty(),
                Optional.of(stoneWork), Optional.of(access), Optional.empty(), at, Optional.empty(), 1, 10);
        var mixedState = new ExtractionOwnerState(mine, 1, Map.of(sourceId, mixedSource), Optional.empty(), 0, 1, Map.of(actor, stoneJob));
        var stoneEffect = OwnedMiningWork.cold(rules, mixedState, stoneJob, grant, heldPick, borrowed, cold).orElseThrow();
        var stoneCompletion = OwnedMiningWork.completion(stoneJob, stoneEffect, heldPick, borrowed, Optional.empty());
        var cutPick = heldPick.apply(stoneCompletion.tool());
        var seedBoot = FrontierBootstrapper.create(world, 140);
        var seedPerson = HumanPopulation.initialProfile(seedBoot, seedBoot.settlements().getFirst().residents().getFirst(), 0);
        var person = new ResidentProfile(actor, seedPerson.householdId(), home, seedPerson.role(), seedPerson.name(), seedPerson.birthTick(),
                seedPerson.skills(), seedPerson.capabilities(), seedPerson.characteristics(), seedPerson.combatStyle(), seedPerson.combatProfile());
        var sparePickItem = new ExactItemStack(new SubjectId("item:spare-pick"), home, pickItem.itemKind(), 1,
                new InventoryCustody.ContainerSlot(endpoint.containerId(), 1), pickItem.condition());
        var sparePick = ExactEquipmentState.fresh(new CanonicalOwnerId(world, CanonicalOwnerId.Kind.EXACT_CUSTODY, sparePickItem.id()), sparePickItem,
                Map.of(mine, Set.of(ActorActivityKind.EXTRACTION)));
        var capacity = OwnedMiningWork.capacity(rules, mixedState, Map.of(actor.value(), 100_000L), cell -> 0, requirement -> 0,
                List.of(cutPick.item(), sparePickItem), List.of(person), 10);
        var coalWitness = capacity.witnesses().values().stream().filter(value -> value.item().equals("minecraft:coal")).findFirst().orElseThrow();
        var selectedSource = SourceProductionRequest.selected(coalWitness, 1);
        assertEquals(sparePickItem.id(), coalWitness.cuts().get(new MiningProductionWitness.Key(sourceId, 3)).tool(),
                "the solver may alternate identical tools while the retained worker still has spare wear");
        assertEquals(2, coalWitness.prefix(1).size(), "the selected one-unit minimum retains its whole two-coal visit");
        var rawCoalPlan = new SettlementProductionPlan(economy.owner(), 1, Set.of(endpoint.containerId()), Set.of("minecraft:coal"),
                List.of(), Map.of("minecraft:coal", 1L), List.of(), new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Plan(Map.of()), Map.of(),
                List.of(), List.of(), List.of(), List.of(selectedSource));
        var stoneStock = borrowed.apply(stoneCompletion.output().orElseThrow()).apply(new ResourceAllocationChanged(borrowed.owner(),
                new OwnerOperationId(economy.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, 1), rawCoalPlan));
        var coalProgress = MiningProductionRequests.progress(selectedSource, stoneStock, mixedState);
        assertEquals(2, coalProgress.remainingBatches(), "physical progress counts both cuts in the admitted contact");
        var retainedCoal = ProductionRemainder.capture(rawCoalPlan, stoneStock,
                Map.of(selectedSource.use(), coalProgress.remainingBatches())).orElseThrow();
        var remainder = retainedCoal.sources().get(selectedSource.use());
        assertEquals(1, remainder.batches(), "compatible comparison retains the selected economic quantity");
        assertEquals(2, coalWitness.prefix(remainder.batches()).size(), "the retained quantity still pays the full contact visit");
        assertTrue(ProductionRemainder.capture(rawCoalPlan, stoneStock, Map.of(selectedSource.use(), 3L)).isEmpty(),
                "an unproved excess beyond the quoted visit remains invalid");
        var appliedJob = stoneJob.transition(MiningJob.Phase.EFFECT, Optional.empty(), Optional.of(stoneWork.prepare(stoneEffect).finish(stoneCompletion)),
                stoneJob.stock(), Optional.empty(), Optional.empty(), 10);
        mixedState = new ExtractionOwnerState.JobChanged(actor, Optional.of(stoneJob), Optional.of(appliedJob)).apply(mixedState);
        mixedState = new ExtractionOwnerState.ChildApplied(appliedJob, 11).apply(mixedState);
        var ack = mixedState.jobs().get(actor);
        var pendingCoal = OwnedMiningWork.acknowledged(rules, mixedState, ack, cutPick, stoneStock, Optional.of(person), List.of(cutPick, sparePick), 12);
        assertEquals(MiningJob.Phase.TO_FACE, pendingCoal.phase(), "another product joins the visit while a pocket is free");
        var mixedWork = pendingCoal.work().orElseThrow();
        var mixedVisit = pendingCoal.transition(MiningJob.Phase.WORK, Optional.empty(), Optional.of(mixedWork.labour(new WorkProgress(
                mixedWork.progress().requiredMilliWork(), mixedWork.progress().requiredMilliWork(), 13, 0, 13))), Optional.of(access), Optional.empty(), Optional.empty(), 13);
        var carriedStone = stoneEffect.cargo().orElseThrow();
        var carriedCoal = OwnedMiningWork.cold(rules, mixedState, mixedVisit, grant, cutPick, stoneStock, cold).orElseThrow().cargo().orElseThrow();
        assertNotEquals(carriedStone.account(), carriedCoal.account(), "each product keeps its own custody account");
        assertNotEquals(carriedStone.slot(), carriedCoal.slot(), "each product keeps its own pocket");
        assertNotEquals(carriedStone.part().id(), carriedCoal.part().id());
        var mixedLoad = stoneStock.resources().accrueColdActorExtractionPart(mixedWork.extraction().output().getFirst(), carriedCoal.part(),
                carriedCoal.account(), actor, Optional.of(carriedCoal.slot()));
        assertEquals(1, mixedLoad.totalQuantity(home, "minecraft:cobblestone")); assertEquals(1, mixedLoad.totalQuantity(home, "minecraft:coal"));
        assertEquals(Optional.of(carriedStone.account()), mixedVisit.loadedCargo(mixedLoad), "loads leave the pockets one at a time");
        // One coal in hand meets the order; under a declared lot the miner keeps to coal in this mine.
        var lots = FrontierRulesets.withMiningLots(rules, "test-mining-lots");
        var filling = OwnedMiningWork.fillingCut(lots, mixedVisit, mixedState.sources().get(sourceId), cutPick.item(), mixedLoad).orElseThrow();
        assertEquals("minecraft:coal", filling.definition().coldOutput().getFirst().itemKind());
        assertTrue(OwnedMiningWork.fillingCut(rules, mixedVisit, mixedState.sources().get(sourceId), cutPick.item(), mixedLoad).isEmpty(),
                "earlier rules still walk home at once");
        assertTrue(OwnedMiningWork.fillingCut(lots, mixedVisit, mixedState.sources().get(sourceId), used.item(), mixedLoad).isEmpty(),
                "a shovel cannot cut the coal");
        assertTrue(OwnedMiningWork.fillingCut(lots, mixedVisit, mixedState.sources().get(sourceId), cutPick.item(), stoneStock.resources()).isEmpty(),
                "without a load of it there is nothing to fill");
        // The same retained cut can also wait behind an unload, as at a shift boundary.
        pendingCoal = pendingCoal.transition(MiningJob.Phase.DRAIN, Optional.empty(), pendingCoal.work(), pendingCoal.stock(), Optional.empty(), Optional.empty(), 12);
        assertTrue(OwnedMiningWork.canResumeAfterDeposit(rules, mixedState, pendingCoal, economy, cutPick),
                "the actual selected unpaid cut remains productive while its incompatible cargo is unloaded");
        var cleanup = pendingCoal.transition(MiningJob.Phase.DRAIN, Optional.empty(), Optional.empty(), pendingCoal.stock(),
                pendingCoal.delivery(), Optional.empty(), pendingCoal.changedAt());
        assertFalse(OwnedMiningWork.canResumeAfterDeposit(rules, mixedState, cleanup, economy, cutPick),
                "returning cargo without a retained cut cannot back another unit of the quota");
        assertEquals(3L, pendingCoal.work().orElseThrow().cell(), "unrequested earlier-ID iron is not the coal project");
        assertEquals(0, pendingCoal.work().orElseThrow().progress().completedMilliWork());
        assertEquals(1, stoneStock.resources().totalQuantity(home, "minecraft:cobblestone"));
        assertEquals(0, stoneStock.resources().totalQuantity(home, "minecraft:coal"));
        assertEquals(pickClaim, pendingCoal.toolClaim());
        assertEquals(Optional.of(selectedSource.use()), pendingCoal.work().orElseThrow().sourceUse());
        assertTrue(OwnedMiningWork.acknowledged(rules, mixedState, ack, cutPick, borrowed, Optional.of(person), List.of(cutPick, sparePick), 12).work().isEmpty(),
                "withdrawn raw demand must not start an unrelated successor");
        assertTrue(OwnedMiningWork.followingCut(rules, ack.work().orElseThrow(), mixedState.sources().get(sourceId), used.item(), true, Map.of("minecraft:coal", 1L)).isEmpty(),
                "the shovel cannot replace the pick just to retain a continuation");
        // Saving the unpaid next cut, then moving the exact stone lot to a
        // depot, frees this job's pocket. Coal is a different lot under the
        // same grant/loan; the deposited stone remains in the depot.
        var savedState = new ExtractionOwnerState.JobChanged(actor, Optional.of(ack), Optional.of(pendingCoal)).apply(mixedState);
        savedState = ExtractionOwnerCodec.snapshot(ExtractionOwnerCodec.snapshot(savedState));
        pendingCoal = savedState.jobs().get(actor);
        assertEquals(Optional.of(selectedSource.use()), pendingCoal.work().orElseThrow().sourceUse());
        var stoneLot = stoneEffect.cargo().orElseThrow().part();
        var stoneOrder = new ActorContainerItemOrder(stoneJob.id(), actor, ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(stoneJob.cargoAccounts().getFirst(), new ResourceCustody.Actor(actor), warehouse,
                    new ResourceCustody.Container(endpoint.containerId()), Optional.empty(), stoneLot.itemKind(), Map.of(stoneLot.id(), 1)),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(endpoint.containerId()), at, stoneEffect.cargo().orElseThrow().slot(), 2, 1);
        var afterStoneDeposit = stoneStock.resources().transferActorOrderCold(stoneOrder);
        var depositedStock = ResourceStockState.fresh(stoneStock.owner(), afterStoneDeposit, stoneStock.controllers(),
                ResourceStockSources.fresh(List.of(ResourceStockSource.fresh(stoneStock.owner(), endpoint.containerId()))))
                .apply(new ResourceAllocationChanged(stoneStock.owner(),
                        new OwnerOperationId(economy.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, 1), rawCoalPlan));
        var postDeposit = pendingCoal.transition(MiningJob.Phase.DRAIN, Optional.empty(), pendingCoal.work(), Optional.empty(), Optional.empty(), Optional.empty(), 13);
        var postState = new ExtractionOwnerState.JobChanged(actor, Optional.of(pendingCoal), Optional.of(postDeposit)).apply(savedState);
        var coalResume = MiningWorkReview.review(postState, rules, new MiningWorkReview.Input(actor, Optional.of(postDeposit), authority, body,
                economy, cutPick, depositedStock, Optional.empty(), Optional.of(cold), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), false, true, 14, Optional.empty())).orElseThrow().next().orElseThrow();
        assertEquals(MiningJob.Phase.TO_FACE, coalResume.phase());
        assertEquals(stoneJob.admission(), coalResume.admission()); assertEquals(pickClaim, coalResume.toolClaim());
        var coalWork = coalResume.work().orElseThrow();
        var coalReady = coalResume.transition(MiningJob.Phase.WORK, Optional.empty(), Optional.of(coalWork.labour(new WorkProgress(
                coalWork.progress().requiredMilliWork(), coalWork.progress().requiredMilliWork(), 20, 0, 20))), Optional.of(access), Optional.empty(), Optional.empty(), 20);
        var paidCoalStock = depositedStock.apply(access);
        var coalEffect = OwnedMiningWork.cold(rules, postState, coalReady, grant, cutPick, paidCoalStock, cold).orElseThrow();
        var coalCompletion = OwnedMiningWork.completion(coalReady, coalEffect, cutPick, paidCoalStock, Optional.empty());
        var finalStock = paidCoalStock.apply(coalCompletion.output().orElseThrow());
        assertNotEquals(stoneLot.id(), coalEffect.cargo().orElseThrow().part().id());
        assertEquals(1, finalStock.resources().totalQuantity(home, "minecraft:cobblestone"));
        assertEquals(1, finalStock.resources().totalQuantity(home, "minecraft:coal"));
        assertEquals(Map.of(stoneLot.id(), 1), finalStock.resources().accounts().get(warehouse).lotQuantities());
        var coalApplied = coalReady.transition(MiningJob.Phase.EFFECT, Optional.empty(),
                Optional.of(coalReady.work().orElseThrow().prepare(coalEffect).finish(coalCompletion)), coalReady.stock(), Optional.empty(), Optional.empty(), 20);
        var beforeSourceAck = new ExtractionOwnerState.JobChanged(actor, Optional.of(postDeposit), Optional.of(coalApplied)).apply(postState);
        var pendingProgress = MiningProductionRequests.progress(selectedSource, finalStock, beforeSourceAck);
        assertEquals(1, pendingProgress.remainingBatches(), "stock-confirmed pending output leaves only the second target in the full visit");
        assertEquals(1, pendingProgress.outputItems(), "credit uses this extraction, not the cumulative carried portion");
        var coalAppliedState = new ExtractionOwnerState.ChildApplied(coalApplied, 21).apply(beforeSourceAck);
        assertEquals(pendingProgress, MiningProductionRequests.progress(selectedSource, finalStock, coalAppliedState), "source ACK replaces pending credit once");
        var coalAck = coalAppliedState.jobs().get(actor);
        var batched = OwnedMiningWork.acknowledged(rules, coalAppliedState, coalAck, cutPick.apply(coalCompletion.tool()), finalStock, Optional.of(person), List.of(cutPick.apply(coalCompletion.tool()), sparePick), 22);
        assertEquals(MiningJob.Phase.TO_FACE, batched.phase(), "finishing a target must preserve a same-contact coal batch");
        assertEquals(4, batched.work().orElseThrow().cell());
        assertEquals(4, batched.work().orElseThrow().targetCell());
        assertEquals(coalAck.toolClaim(), batched.toolClaim());
        var releasedStock = finalStock.apply(batched.stock().orElseThrow());
        var secondAccess = new ResourceStockChange.Borrow(finalStock.owner(), new OwnerOperationId(mine, OwnerOperationId.Kind.RESOURCE_BORROW,
                releasedStock.accessSequences().getOrDefault(mine, 0L) + 1), mine, grant);
        var secondStock = releasedStock.apply(secondAccess);
        var secondWork = batched.work().orElseThrow();
        secondWork = secondWork.labour(new WorkProgress(secondWork.progress().requiredMilliWork(), secondWork.progress().requiredMilliWork(), 30, 0, 30));
        var secondJob = batched.transition(MiningJob.Phase.WORK, Optional.empty(), Optional.of(secondWork), Optional.of(secondAccess), Optional.empty(), Optional.empty(), 30);
        var secondState = new ExtractionOwnerState.JobChanged(actor, Optional.of(coalAck), Optional.of(secondJob)).apply(coalAppliedState);
        var secondTool = cutPick.apply(coalCompletion.tool());
        var secondEffect = OwnedMiningWork.cold(rules, secondState, secondJob, grant, secondTool, secondStock, cold).orElseThrow();
        assertEquals(2, secondEffect.cargo().orElseThrow().part().quantity());
        var secondCompletion = OwnedMiningWork.completion(secondJob, secondEffect, secondTool, secondStock, Optional.empty());
        var secondFinished = secondJob.transition(MiningJob.Phase.EFFECT, Optional.empty(), Optional.of(secondWork.prepare(secondEffect).finish(secondCompletion)),
                secondJob.stock(), Optional.empty(), Optional.empty(), 30);
        var secondPending = new ExtractionOwnerState.JobChanged(actor, Optional.of(secondJob), Optional.of(secondFinished)).apply(secondState);
        var two = MiningProductionRequests.progress(selectedSource, secondStock.apply(secondCompletion.output().orElseThrow()), secondPending);
        assertEquals(0, two.remainingBatches()); assertEquals(2, two.outputItems(), "pending second extraction credits one new item, not the carried stack of two again");
    }
}
